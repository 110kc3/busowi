# Data pipeline

The `data` workflow (`.github/workflows/data.yml`) runs daily at 04:30 UTC, after
ZTM has published the day's feeds. You can also start it by hand and choose the
source: `auto`, `official` or `mirror`.

```
CKAN API → download all official zips → merge → GTFS validator → SQLite package → gzip
   │ any failure (download, merge, validator errors)
   └→ mkuran.pl mirror → GTFS validator → SQLite package → gzip
→ coverage check → publish to the data-latest release → open or update an alert issue
```

Run it locally from `pipeline/`. It needs Java 17+ and the validator jar:

    python3 -m busowi_data --work ../work --validator /path/to/gtfs-validator-cli.jar [--source auto|official|mirror] [--today YYYY-MM-DD]
    python3 -m unittest discover -q -s tests -t .

The full build takes about 3 minutes on a Raspberry Pi 5.

## Sources

- **Official:** CKAN `package_show` for
  `rozklady-jazdy-i-lokalizacja-przystankow-gtfs-wersja-rozszerzona`. Every `.zip`
  resource is downloaded. File names end in `_<version>_<HHMM>.zip`. ZTM publishes
  about 11 partial feeds per day, each covering a few service dates, about 3 weeks
  in total. ZTM sometimes publishes one version twice in a day (12373 and 12374 on
  23 December 2026). Only the newest file of each version is used, because two files
  with one version give duplicate trip ids. A failed download is tried 5 times, with
  waits of 15, 30, 60 and 120 seconds.
- **Fallback:** `https://mkuran.pl/gtfs/gzm.zip`, an already-merged feed. If it is
  more than 2 days old (going by `Last-Modified`), an alert is raised.

## Merge rules (`merge.py`)

1. Each date belongs to the highest version that covers it. Older versions lose
   that date.
2. Service, trip and block ids get a `<version>:` prefix, matching the mirror's format.
3. Only `calendar_dates.txt` is written, with one row per active date.
4. Stops, routes, agency and shapes are merged; the lowest version wins on
   conflicts, because it covers the nearest dates. On 2026-12-11, stops and shapes
   matched across versions, and 43 route descriptions differed.
5. Cleaning: surrounding whitespace is stripped from every value, including a
   trailing NBSP in a route URL that the validator rejected.
   `stop_times.shape_dist_traveled` is dropped: it is rounded to 0.1 km and caused
   29k `decreasing_or_equal_stop_time_distance` errors, and shapes carry no
   distances anyway. `stops.stop_url` is dropped: the package does not use it, and
   one bad address (`…/przystanek//`) failed the build of 16 December 2026.
6. `*_ext.txt` and `fare_attributes.txt` are not carried over.

Any validator `ERROR` fails the source. Warnings are recorded in the manifest.

## Package format (`package.py`, schema version 1)

A SQLite file, published gzipped. All times are seconds after midnight of the
service day (they can exceed 24 h). All dates are integers `YYYYMMDD`. Time zone:
`Europe/Warsaw`.

| Table | Purpose |
| --- | --- |
| `meta` | `schema_version`, `feed_version`, `source`, `built_at`, `first_date`, `last_date`, `timezone`, `attribution` |
| `stops` | `id`, `gtfs_id`, `name`, `code`, `lat`, `lon` |
| `routes` | `id`, `gtfs_id`, `short_name`, `long_name`, `type`, `color`, `text_color` |
| `patterns`, `pattern_stops` | A pattern is a stop sequence plus time offsets from the first departure, and pickup/drop-off types. `seq` is the original GTFS `stop_sequence`, which GTFS-RT uses |
| `trips` | `pattern`, `route`, `calendar`, `headsign`, `short_name`, `direction`, `wheelchair`, `start_time` |
| `calendars`, `calendar_dates` | The set of dates each trip runs on |
| `trip_realtime` | `(date, realtime_trip_id) → trip` for the first 3 days |

A trip's departure at a stop is `trips.start_time + pattern_stops.departure_offset`.

Trips that are identical in every version are stored once, with all their dates.
That turns 256k feed trips into 44k package trips. Trip ids change between
versions, while GTFS-RT uses the id from that day's version, for example
`1_7458008`. `trip_realtime` therefore maps each date's original ids. On
2026-12-11, 968 of 968 live trip updates matched exactly.

Size on 2026-12-11: 11.1 MB of SQLite, 3.5 MB gzipped.

## Publishing

Rolling release `data-latest` (not marked as latest):

- `manifest.json`: the current package's file name, size, sha256, dates, counts,
  validator summary and alerts.
- `busowi-data-<feed_version>.sqlite.gz`: the two newest packages are kept.

The app reads
`https://github.com/110kc3/busowi/releases/download/data-latest/manifest.json`,
then downloads the named file and checks its sha256.

## Alerts

`alerts.md` collects non-fatal problems: mirror fallback used, stale mirror, fewer
than 5 days of coverage left, superseded versions, stops outside the region. A
failed run raises an alert too. Alerts are posted to one open issue labelled
`data-alert`: a new issue is created only when none is open.

## Offline map (`map.yml`)

Run it by hand. It extracts the newest Protomaps daily build for the GZM bounding
box (default `18.35,49.95,19.6,50.65`, up to zoom 15) and publishes
`silesia-<date>.pmtiles` and `map-manifest.json` to the `map-silesia` release.
The data is © OpenStreetMap contributors (ODbL). Styles, fonts and sprites for
MapLibre are bundled in Phase 2.
