import argparse
import hashlib
import json
import sqlite3
import subprocess
import unicodedata
import urllib.request
import zipfile
from datetime import date
from functools import cache
from math import cos, hypot, radians
from pathlib import Path

import osmium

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
SEARCH = """
    CREATE TABLE entries (
        id INTEGER PRIMARY KEY, title TEXT, detail TEXT, kind TEXT, rank INTEGER,
        lat DOUBLE, lon DOUBLE
    );
    CREATE VIRTUAL TABLE names USING fts4(text, prefix="2,3");
"""
PLACES = """
    SELECT name, lat, lon, categories, free, water, shelter, sources FROM places
    WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?
"""


def run(*command, output=None):
    subprocess.run([str(part) for part in command], check=True, stdout=output)


def build_map(region, maps, target):
    box = ",".join(str(region[side]) for side in ("west", "south", "east", "north"))
    run("pmtiles", "extract", maps, target, f"--bbox={box}", "--maxzoom=14")


def build_roads(region, work, target):
    extract, config = work / "extract.osm.pbf", work / "valhalla.json"
    if not extract.exists():
        urllib.request.urlretrieve(region["extract"], extract)

    box = ",".join(str(region[side]) for side in ("west", "south", "east", "north"))
    elevation = work / "elevation"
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


def build_places(region, database, target):
    box = [region[side] for side in ("south", "north", "west", "east")]
    features = [feature(row) for row in sqlite3.connect(database).execute(PLACES, box)]
    collection = {"type": "FeatureCollection", "features": features}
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
            yield dict(entity.tags), middle.lat, middle.lon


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
    files = [
        work / name
        for name in ("map.pmtiles", "roads.tar", "places.geojson", "search.db")
    ]
    archive = out / f"{region['id']}.zip"
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as target:
        for file in files:
            target.write(file, file.name)

    data = archive.read_bytes()
    kept = {key: value for key, value in region.items() if key != "extract"}
    return {
        **kept,
        "updated": date.today().isoformat(),
        "bytes": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
    }


def main():
    parser = argparse.ArgumentParser(description="Build the offline regions of the app")
    parser.add_argument("--places", type=Path, required=True, help="bivouac.gpkg")
    parser.add_argument("--maps", required=True, help="Protomaps build, file or URL")
    parser.add_argument("--out", type=Path, default=Path("build/regions"))
    arguments = parser.parse_args()

    index = []
    for region in json.loads(Path(__file__).with_name("regions.json").read_text()):
        work = arguments.out / "work" / region["id"]
        work.mkdir(parents=True, exist_ok=True)
        work = work.resolve()
        build_map(region, arguments.maps, work / "map.pmtiles")
        build_roads(region, work, work / "roads.tar")
        build_places(region, arguments.places, work / "places.geojson")
        build_search(region, work / "extract.osm.pbf", work / "search.db")
        index.append(pack(region, work, arguments.out))
    (arguments.out / "regions.json").write_text(json.dumps(index, indent=2))


if __name__ == "__main__":
    main()
