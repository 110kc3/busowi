# Phase 0 findings (2026-12-11)

## Static timetable

| Source | Notes |
| --- | --- |
| Official CKAN dataset `rozklady-jazdy-i-lokalizacja-przystankow-gtfs-wersja-rozszerzona` | About 11 zips published per day (5–20 MB each). Each covers only a few service dates (for example `schedule_ZTM_2026.12.11_12165_0407.zip` covers only 2026-12-31). They need merging. Extended `*_ext.txt` files are included. |
| CKAN API | `https://otwartedane.metropoliagzm.pl/api/3/action/package_search?q=gtfs` lists the current resource URLs, so no HTML scraping is needed. |
| Mirror `https://mkuran.pl/gtfs/gzm.zip` | Already merged (service ids look like `12141:1`), 45 MB, calendar to 2027-01-07. **Last-Modified 2026-12-08: 3 days old.** |

The mirror feed contains 7,255 stops, 490 routes, 224,185 trips and 5.7 M
stop_times. It has no `calendar.txt` (only `calendar_dates.txt`) and no
`transfers.txt`.

### Validator (MobilityData gtfs-validator 9.0.1, mirror feed)

**0 errors.** Warnings: `missing_timepoint_value` (all rows), `fast_travel_*`
(about 6k), `non_ascii_or_non_printable_char` (903), `stop_too_far_from_shape`
(69), `duplicate_trips` (17), `feed_expiration_date7_days`. None of these blocks
the app.

### Package size

`tools/phase0/measure_package.py` builds a pattern-based SQLite file. Trips that
share stop sequences and relative times share one pattern, and shapes are
excluded.

- 224,185 trips → 6,641 patterns, 184k pattern-stop rows
- Only 35,918 trips stay unique when service ids are ignored. The merged feed
  repeats the timetable for each version, so deduplicating services will shrink
  it further.
- **SQLite: 14.1 MB, gzip: 3.2 MB.** Building it takes about 26 s on the Pi.

## Realtime (GTFS-RT)

The CKAN dataset `rozklady-jazdy-i-lokalizacja-przystankow-gtfs-rt` lists:

- `https://gtfsrt.transportgzm.pl:5443/gtfsrt/gzm/tripUpdates` (protobuf, about 1,000 entities, about 90 KB)
- `https://gtfsrt.transportgzm.pl:5443/gtfsrt/gzm/vehiclePositions`
- `https://gtfsrt.transportgzm.pl:5443/gtfsrt/gzm/all`

All endpoints responded, and the header timestamp was less than 30 s old. Trip
updates carry `arrival.delay` per `stop_sequence`.

**Trip id mapping:** RT ids look like `1_7458008`. The numeric part after the
first `_` matched 988 of 1,010 trips in the mirror's ids (`12141:1_7458008`). The
app should match on the numeric suffix.

Still open: compare live delays against real buses (owner field check).

## Consequences for Phase 1

1. Merge the official daily zips in the pipeline, keeping `version:service` ids.
   Use the mirror only as a fallback, and alert if it is more than 2 days old.
2. Keep the numeric trip id in the package so it can be joined to GTFS-RT.
3. Deduplicate services and patterns before publishing.
