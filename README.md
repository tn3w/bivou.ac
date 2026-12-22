# bivou.ac

Offline navigation for Android, made for nights outside. Download a region once; the map,
places, routes and elevation then work without internet. No account, no ads, no tracking.

- **From A to B** by car, motorbike, bike or on foot, calculated on the phone with
  [Valhalla](https://github.com/valhalla/valhalla): fast, scenic, short or less climbing
- **Across borders:** downloaded regions work as one road network
- **Live navigation** with voice, arrival time and automatic rerouting, also with the screen
  off
- **Search** for towns, stations, streets, addresses and places without internet
- **Honest warnings** when a route needs a ferry or ends before the goal
- **Places** from the open [bivouac](https://github.com/tn3w/bivouac) database: camping,
  shelter, water, toilets, showers, food, power and more
- **Water** marked as drinkable, filter first or not drinkable
- **Shelter** by kind: open hut, staffed hut, lean-to, roof

A place on the map says nothing about whether you may sleep there. Early development.

## Build

```sh
./gradlew assembleDebug testDebugUnitTest
```

## Regions

A region is a ZIP with `map.pmtiles`, `places.geojson`, `search.db` and road tiles. Regions
of one network, such as the German states, are cut from the same road graph. The app joins
the tiles of all installed regions, so routes cross their borders.

The [regions workflow](.github/workflows/regions.yml) builds everything in
[`scripts/regions.geojson`](scripts/regions.geojson) once a week and updates the one release
[`regions`](https://github.com/tn3w/bivou.ac/releases/tag/regions) in place. The app reads
`regions.json` there.

To build a network yourself you need [`pmtiles`](https://github.com/protomaps/go-pmtiles)
and the bivouac database code:

```sh
git clone https://github.com/tn3w/bivouac
python -m venv .venv && . .venv/bin/activate
pip install -r scripts/requirements.txt -r bivouac/requirements.txt
python scripts/regions.py andorra
jq -s . build/regions/andorra.json > build/regions/regions.json
```

To test local regions, serve `build/regions` with a server that supports range requests and
build with `-PregionsUrl=http://127.0.0.1:8099`.

## Data and licences

The code is under the [MIT License](LICENSE). Map and road data © OpenStreetMap contributors,
[ODbL](https://www.openstreetmap.org/copyright), map tiles by
[Protomaps](https://protomaps.com). Places keep the licence of their
[source](https://github.com/tn3w/bivouac/releases/latest). Map rendering by
[MapLibre](https://maplibre.org) (BSD), routing by Valhalla and
[valhalla-mobile](https://github.com/Rallista/valhalla-mobile) (MIT), Noto Sans fonts under the
[OFL](app/src/main/assets/fonts/OFL.txt).
