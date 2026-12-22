import argparse
import hashlib
import json
import sqlite3
import subprocess
import sys
import unicodedata
import zipfile
from datetime import date, timedelta
from itertools import batched
from math import cos, radians
from pathlib import Path

import osmium
import shapely
from osmium.filter import KeyFilter

EXTRACTS = (
    "https://download.geofabrik.de/europe/{}-latest.osm.pbf",
    "https://download.openstreetmap.fr/extracts/europe/{}-latest.osm.pbf",
)
MAPS = "https://build.protomaps.com/{:%Y%m%d}.pmtiles"
LARGEST = 2 * 1024**3
TILE_DEGREES = (4, 1, 0.25)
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


def download(network, target):
    for url in EXTRACTS:
        command = ["curl", "-fsSL", "--retry", "3", "-o", target, url.format(network)]
        if subprocess.run(command, check=False).returncode == 0:
            return
    raise SystemExit(f"could not download {network}")


def newest_maps():
    for age in range(7):
        url = MAPS.format(date.today() - timedelta(days=age))
        check = subprocess.run(["pmtiles", "show", url], capture_output=True, check=False)
        if check.returncode == 0:
            return url
    raise SystemExit("no recent Protomaps build found")


def build_map(maps, region, target):
    outline = target.with_name("outline.geojson")
    outline.write_text(shapely.to_geojson(region["outline"]))
    run("pmtiles", "extract", maps, target, f"--region={outline}", "--maxzoom=14")


def build_roads(box, extract, work):
    config, elevation = work / "valhalla.json", work / "elevation"
    run("valhalla_build_elevation", "--from-bbox", ",".join(map(str, box)),
        "--outdir", elevation, "--decompress")  # fmt: skip
    with config.open("w") as file:
        run("valhalla_build_config",
            "--mjolnir-tile-dir", work / "roads", "--mjolnir-tile-extract", "",
            "--mjolnir-admin", work / "admins.sqlite",
            "--additional-data-elevation", elevation, output=file)  # fmt: skip
    run("valhalla_build_admins", "-c", config, extract)
    run("valhalla_build_tiles", "-c", config, extract)


def tile_box(path):
    level, *digits = path.with_suffix("").parts
    degrees = TILE_DEGREES[int(level)]
    row, column = divmod(int("".join(digits)), round(360 / degrees))
    west, south = column * degrees - 180, row * degrees - 90
    return shapely.box(west, south, west + degrees, south + degrees)


def road_tiles(roads, outline):
    tiles = [path.relative_to(roads) for path in roads.rglob("*.gph")]
    return [tile for tile in tiles if outline.intersects(tile_box(tile))]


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


def build_places(box, extract, bivouac, work, regions):
    west, south, east, north = box
    run(sys.executable, bivouac / "fetch.py", *SOURCES,
        f"--bbox={south},{west},{north},{east}",
        "--extract", extract, "--out", work / "raw")  # fmt: skip
    run(sys.executable, bivouac / "unify.py", "--published", "--out", work)

    rows = sqlite3.connect(work / "bivouac.gpkg").execute(PLACES).fetchall()
    latitudes, longitudes = [row[1] for row in rows], [row[2] for row in rows]
    for region in regions:
        inside = shapely.contains_xy(region["outline"], longitudes, latitudes)
        features = [feature(row) for row, kept in zip(rows, inside) if kept]
        collection = {"type": "FeatureCollection", "features": features}
        target = region["folder"] / "places.geojson"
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


def spots(extract, index):
    entities = osmium.FileProcessor(str(extract))
    entities.with_locations(f"sparse_file_array,{index}")
    for entity in entities.with_filter(KeyFilter("name", "addr:housenumber")):
        if entity.is_relation():
            continue
        nodes = [entity] if entity.is_node() else entity.nodes
        points = [node.location for node in nodes if node.location.valid()]
        if points:
            middle = points[len(points) // 2]
            tags = {tag.k: tag.v for tag in entity.tags if tag.k in TAGS}
            yield tags, middle.lat, middle.lon


class Towns:
    def __init__(self, extract, latitude):
        nodes = osmium.FileProcessor(str(extract), osmium.osm.NODE)
        towns = [
            (node.tags["name"], node.lat, node.lon)
            for node in nodes.with_filter(KeyFilter("place"))
            if node.tags["place"] in TOWNS and "name" in node.tags
        ]
        self.names = [name for name, *_ in towns]
        self.shrink = cos(radians(latitude))
        self.tree = shapely.STRtree(self.points(towns))

    def points(self, spots):
        return shapely.points([(lon * self.shrink, lat) for _, lat, lon in spots])

    def nearest(self, spots):
        return [self.names[index] for index in self.tree.nearest(self.points(spots))]


def entries(tags, town):
    near = tags.get("addr:city", town)
    street, number = tags.get("addr:street"), tags.get("addr:housenumber")
    address = f"{street} {number}" if street and number else None
    ranked = rank(tags)
    if ranked and "name" in tags:
        parts = [] if ranked[0] == "town" else [address, near]
        detail = ", ".join(part for part in parts if part and part != tags["name"])
        yield tags["name"], detail, *ranked
    if address:
        yield address, near, "address", 10


def build_search(extract, latitude, work, regions):
    towns = Towns(extract, latitude)
    databases = []
    for region in regions:
        target = region["folder"] / "search.db"
        target.unlink(missing_ok=True)
        databases.append(sqlite3.connect(target))
        databases[-1].executescript(SEARCH)

    seen = set()
    for batch in batched(spots(extract, work / "nodes.index"), 100_000):
        latitudes, longitudes = [spot[1] for spot in batch], [spot[2] for spot in batch]
        rows = []
        for number, (tags, town) in enumerate(zip(batch, towns.nearest(batch))):
            for entry in entries(tags[0], town):
                title, detail, kind, _ = entry
                spread = kind in ("street", "address")
                key = hash((title, detail, kind, None if spread else tags[1:]))
                if key not in seen:
                    seen.add(key)
                    rows.append((number, entry, tags[1:]))
        for region, database in zip(regions, databases):
            inside = shapely.contains_xy(region["outline"], longitudes, latitudes)
            insert(database, [row for row in rows if inside[row[0]]])

    for database in databases:
        database.commit()
        database.close()
    (work / "nodes.index").unlink()


def insert(database, rows):
    for _, (title, detail, kind, score), (lat, lon) in rows:
        cursor = database.execute(
            "INSERT INTO entries VALUES (NULL, ?, ?, ?, ?, ?, ?)",
            (title, detail, kind, score, lat, lon),
        )
        database.execute(
            "INSERT INTO names (docid, text) VALUES (?, ?)",
            (cursor.lastrowid, fold(f"{title} {detail}")),
        )


def pack(region, version, roads, out):
    folder, outline = region["folder"], region["outline"]
    archive = folder / "region.zip"
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as target:
        for name in ("map.pmtiles", "places.geojson", "search.db"):
            target.write(folder / name, name)
        for tile in road_tiles(roads, outline):
            target.write(roads / tile, Path("roads") / tile)
    if archive.stat().st_size >= LARGEST:
        raise SystemExit(f"{region['id']} is too large for a GitHub release")

    with archive.open("rb") as file:
        digest = hashlib.file_digest(file, "sha256").hexdigest()
    west, south, east, north = outline.bounds
    middle = max(shapely.get_parts(outline), key=lambda part: part.area).envelope.centroid
    entry = {
        "id": region["id"],
        "name": region["name"],
        "network": version,
        "south": south,
        "west": west,
        "north": north,
        "east": east,
        "lat": middle.y,
        "lon": middle.x,
        "file": f"{region['id']}-{digest[:8]}.zip",
        "updated": date.today().isoformat(),
        "bytes": archive.stat().st_size,
        "sha256": digest,
    }
    archive.rename(out / entry["file"])
    (out / f"{region['id']}.json").write_text(json.dumps(entry))


def read_regions(network, work):
    text = Path(__file__).with_name("regions.geojson").read_text()
    regions = []
    for area in json.loads(text)["features"]:
        if area["properties"]["network"] != network:
            continue
        outline = shapely.make_valid(shapely.geometry.shape(area["geometry"]))
        shapely.prepare(outline)
        folder = work / area["properties"]["id"]
        folder.mkdir(parents=True, exist_ok=True)
        regions.append({**area["properties"], "outline": outline, "folder": folder})
    return regions


def main():
    parser = argparse.ArgumentParser(description="Build the offline regions of the app")
    parser.add_argument("network", help="regions that share roads, for example germany")
    parser.add_argument("--bivouac", type=Path, default=Path("bivouac"))
    parser.add_argument("--out", type=Path, default=Path("build/regions"))
    arguments = parser.parse_args()

    work = (arguments.out / "work" / arguments.network).resolve()
    regions = read_regions(arguments.network, work)
    box = tuple(shapely.total_bounds([region["outline"] for region in regions]))
    extract = work / "extract.osm.pbf"
    if not extract.exists():
        download(arguments.network, extract)

    build_places(box, extract, arguments.bivouac, work, regions)
    build_search(extract, (box[1] + box[3]) / 2, work, regions)
    build_roads(box, extract, work)
    maps, version = newest_maps(), f"{arguments.network}-{date.today():%Y%m%d}"
    for region in regions:
        build_map(maps, region, region["folder"] / "map.pmtiles")
        pack(region, version, work / "roads", arguments.out)


if __name__ == "__main__":
    main()
