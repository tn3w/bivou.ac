import argparse
import hashlib
import json
import sqlite3
import subprocess
import sys
import unicodedata
import zipfile
from datetime import date, timedelta
from functools import cache
from math import cos, hypot, radians
from pathlib import Path

import osmium

INDEX = "https://download.geofabrik.de/index-v1.json"
MAPS = "https://build.protomaps.com/{:%Y%m%d}.pmtiles"
LARGEST = 2 * 1024**3
SOURCES = ("osm", "camptocamp", "kartevonmorgen", "refuges", "watrify")
ORDER = [
    "shelter",
    "camping",
    "water",
    "toilet",
    "shower",
    "food",
    "power",
    "picnic",
    "parking",
    "fruit",
    "wifi",
]
TOWNS = ("city", "town", "village", "suburb", "hamlet")
KINDS = [
    ("place", "city", "town", 100),
    ("place", "town", "town", 90),
    ("place", "village", "town", 80),
    ("place", "suburb", "town", 70),
    ("place", "hamlet", "town", 60),
    ("place", "*", "town", 45),
    ("railway", "station", "station", 75),
    ("natural", "peak", "peak", 55),
    ("mountain_pass", "yes", "peak", 55),
    ("highway", "bus_stop", "station", 20),
    ("highway", "*", "street", 40),
    ("tourism", "*", "place", 50),
    ("amenity", "*", "place", 35),
    ("natural", "*", "place", 35),
    ("leisure", "*", "place", 35),
    ("historic", "*", "place", 35),
    ("shop", "*", "place", 30),
    ("aeroway", "aerodrome", "place", 70),
]
TAGS = {"name", "addr:city", "addr:street", "addr:housenumber"}
TAGS |= {key for key, *_ in KINDS}
SEARCH = """
    CREATE TABLE entries (
        id INTEGER PRIMARY KEY, title TEXT, detail TEXT, kind TEXT, rank INTEGER,
        lat DOUBLE, lon DOUBLE
    );
    CREATE VIRTUAL TABLE names USING fts4(text, prefix="2,3");
"""
PLACES = """
    SELECT name, lat, lon, categories, free, water, shelter, sources FROM places
"""


def run(*command, output=None):
    subprocess.run([str(part) for part in command], check=True, stdout=output)


def download(url, target):
    run("curl", "-fsSL", "--retry", "8", "--retry-all-errors", "-o", target, url)


def bounds(ring):
    longitudes, latitudes = zip(*ring)
    return min(latitudes), min(longitudes), max(latitudes), max(longitudes)


def read_region(identifier, index):
    download(INDEX, index)
    features = json.loads(index.read_text())["features"]
    area = next(f for f in features if f["properties"]["id"] == identifier)
    boxes = [bounds(polygon[0]) for polygon in area["geometry"]["coordinates"]]
    south, west, north, east = max(boxes, key=lambda b: (b[2] - b[0]) * (b[3] - b[1]))
    region = {
        "id": identifier,
        "name": area["properties"]["name"],
        "south": min(box[0] for box in boxes),
        "west": min(box[1] for box in boxes),
        "north": max(box[2] for box in boxes),
        "east": max(box[3] for box in boxes),
        "lat": (south + north) / 2,
        "lon": (west + east) / 2,
    }
    return region, area


def newest_maps():
    for age in range(7):
        url = MAPS.format(date.today() - timedelta(days=age))
        check = subprocess.run(["pmtiles", "show", url], capture_output=True, check=False)
        if check.returncode == 0:
            return url
    raise SystemExit("no recent Protomaps build found")


def build_map(area, work, target):
    outline = work / "outline.geojson"
    outline.write_text(json.dumps({**area, "properties": {}}))
    run("pmtiles", "extract", newest_maps(), target,
        f"--region={outline}", "--maxzoom=14")  # fmt: skip


def build_roads(region, extract, work, target):
    config, elevation = work / "valhalla.json", work / "elevation"
    box = ",".join(str(region[side]) for side in ("west", "south", "east", "north"))
    run("valhalla_build_elevation", "--from-bbox", box,
        "--outdir", elevation, "--decompress")  # fmt: skip
    with config.open("w") as file:
        run("valhalla_build_config",
            "--mjolnir-tile-dir", work / "tiles", "--mjolnir-tile-extract", target,
            "--mjolnir-admin", work / "admins.sqlite",
            "--additional-data-elevation", elevation, output=file)  # fmt: skip
    run("valhalla_build_admins", "-c", config, extract)
    run("valhalla_build_tiles", "-c", config, extract)
    run("valhalla_build_extract", "-c", config, "--overwrite")


def icon(categories, water):
    main = min(categories, key=ORDER.index)
    return water if main == "water" and water in ("treat", "undrinkable") else main


def feature(row):
    name, lat, lon, categories, free, water, shelter, sources = row
    categories = json.loads(categories)
    properties = {
        "name": name,
        "categories": ",".join(categories),
        "icon": icon(categories, water),
        "free": None if free is None else bool(free),
        "water": water,
        "shelter": shelter,
        "sources": ", ".join(sorted({ref["source"] for ref in json.loads(sources)})),
    }
    return {
        "type": "Feature",
        "geometry": {"type": "Point", "coordinates": [lon, lat]},
        "properties": {
            key: value for key, value in properties.items() if value is not None
        },
    }


def build_places(region, extract, bivouac, work, target):
    sides = ("south", "west", "north", "east")
    box = ",".join(str(region[side]) for side in sides)
    run(sys.executable, bivouac / "fetch.py", *SOURCES, f"--bbox={box}",
        "--extract", extract, "--out", work / "raw")  # fmt: skip
    run(sys.executable, bivouac / "unify.py", "--published", "--out", work)

    rows = sqlite3.connect(work / "bivouac.gpkg").execute(PLACES)
    collection = {"type": "FeatureCollection", "features": [feature(r) for r in rows]}
    target.write_text(json.dumps(collection, ensure_ascii=False))


def fold(text):
    plain = unicodedata.normalize("NFKD", text.casefold())
    plain = "".join(char for char in plain if not unicodedata.combining(char))
    return " ".join("".join(char if char.isalnum() else " " for char in plain).split())


def rank(tags):
    for key, value, kind, score in KINDS:
        if key in tags and value in (tags[key], "*"):
            return kind, score
    return None


def spots(extract):
    entities = osmium.FileProcessor(str(extract)).with_locations()
    for entity in entities.with_filter(
        osmium.filter.KeyFilter("name", "addr:housenumber")
    ):
        if entity.is_relation():
            continue
        nodes = [entity] if entity.is_node() else entity.nodes
        points = [node.location for node in nodes if node.location.valid()]
        if points:
            middle = points[len(points) // 2]
            tags = {tag.k: tag.v for tag in entity.tags if tag.k in TAGS}
            yield tags, middle.lat, middle.lon


def entries(extract, region):
    found = [
        spot
        for spot in spots(extract)
        if region["south"] <= spot[1] <= region["north"]
        and region["west"] <= spot[2] <= region["east"]
    ]
    towns = [
        (tags["name"], lat, lon)
        for tags, lat, lon in found
        if tags.get("place") in TOWNS and "name" in tags
    ]

    @cache
    def town(lat, lon):
        shrink = cos(radians(lat))
        nearest = min(towns, key=lambda t: hypot(t[1] - lat, (t[2] - lon) * shrink))
        return nearest[0]

    seen = set()
    for tags, lat, lon in found:
        near = tags.get("addr:city") or (
            town(round(lat, 2), round(lon, 2)) if towns else ""
        )
        street, number = tags.get("addr:street"), tags.get("addr:housenumber")
        address = f"{street} {number}" if street and number else None
        ranked = rank(tags)
        rows = []
        if ranked and "name" in tags:
            parts = [] if ranked[0] == "town" else [address, near]
            detail = ", ".join(part for part in parts if part and part != tags["name"])
            rows.append((tags["name"], detail, *ranked))
        if address:
            rows.append((address, near, "address", 10))
        for title, detail, kind, score in rows:
            key = (
                (title, near, kind)
                if kind in ("street", "address")
                else (title, lat, lon)
            )
            if key not in seen:
                seen.add(key)
                yield title, detail, kind, score, lat, lon


def build_search(region, extract, target):
    target.unlink(missing_ok=True)
    database = sqlite3.connect(target)
    database.executescript(SEARCH)
    for number, row in enumerate(entries(extract, region), 1):
        database.execute(
            "INSERT INTO entries VALUES (?, ?, ?, ?, ?, ?, ?)", (number, *row)
        )
        database.execute(
            "INSERT INTO names (docid, text) VALUES (?, ?)",
            (number, fold(f"{row[0]} {row[1]}")),
        )
    database.commit()
    database.execute("VACUUM")
    database.close()


def pack(region, work, out):
    archive = work / "region.zip"
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as target:
        for name in ("map.pmtiles", "roads.tar", "places.geojson", "search.db"):
            target.write(work / name, name)
    if archive.stat().st_size >= LARGEST:
        raise SystemExit(f"{region['id']} is too large for a GitHub release")

    with archive.open("rb") as file:
        digest = hashlib.file_digest(file, "sha256").hexdigest()
    entry = {
        **region,
        "file": f"{region['id']}-{digest[:8]}.zip",
        "updated": date.today().isoformat(),
        "bytes": archive.stat().st_size,
        "sha256": digest,
    }
    archive.rename(out / entry["file"])
    (out / f"{region['id']}.json").write_text(json.dumps(entry))


def main():
    parser = argparse.ArgumentParser(description="Build one offline region of the app")
    parser.add_argument("region", help="Geofabrik id, for example bremen")
    parser.add_argument("--bivouac", type=Path, default=Path("bivouac"))
    parser.add_argument("--out", type=Path, default=Path("build/regions"))
    arguments = parser.parse_args()

    work = (arguments.out / "work" / arguments.region).resolve()
    work.mkdir(parents=True, exist_ok=True)
    region, area = read_region(arguments.region, work / "index.json")
    extract = work / "extract.osm.pbf"
    if not extract.exists():
        download(area["properties"]["urls"]["pbf"], extract)

    build_places(region, extract, arguments.bivouac, work, work / "places.geojson")
    build_search(region, extract, work / "search.db")
    build_map(area, work, work / "map.pmtiles")
    build_roads(region, extract, work, work / "roads.tar")
    pack(region, work, arguments.out)


if __name__ == "__main__":
    main()
