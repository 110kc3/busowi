# Plan: free offline transit app for GZM

An ad-free, unofficial alternative to the existing GZM journey planners. The phone
stores the full timetable and plans trips itself. A free GitHub Actions job rebuilds
the data package every day, so there is no server to run.

## Phase 0: Check the data (done, see [phase0-findings.md](phase0-findings.md))

- Download the GZM GTFS feed and run the MobilityData GTFS validator on it.
- Measure the size of the zip and of a compact SQLite version.
- Find the GTFS-RT URLs and check that they match the static feed.
- Gate: package size and live-data URLs confirmed. Field comparison against real
  buses is still open (owner task).

## Phase 1: Daily data pipeline (done 2026-12-23)

Details are in [data-pipeline.md](data-pipeline.md).

- [x] Daily GitHub Action: fetch → merge → validate → compact SQLite → publish to
  the `data-latest` release.
- [x] Official CKAN feeds are merged in the pipeline; the mkuran.pl mirror is the
  fallback, with alerts.
- [x] The build fails on validator errors; the known ZTM data defects are cleaned
  during the merge.
- [x] Manual `map` workflow: Silesia PMTiles extract from the Protomaps build.
- [x] Gate: a week of green daily builds (from 2026-12-12). All 12 scheduled runs from
  12 to 23 December were green and published a package. Five of them used the mirror
  (three source timeouts, two validator errors). Mirror builds count, because the
  mirror is the planned fallback. The causes in our code were repaired on 23 December
  (see Sources and Merge rules in [data-pipeline.md](data-pipeline.md)).

## Phase 2: Offline MVP (Android) (in progress)

Details are in [android.md](android.md). Owner decision 2026-12-11: the app shows
live delays that keep updating, pulled forward from Phase 3.

- [x] Kotlin core (tested on the Pi) and a Jetpack Compose app built in GitHub Actions.
- [x] Package download with checksum, atomic swap and fallback to the previous package.
- [x] Stop search (diacritics ignored), stop departure board, favourites.
- [x] Live delays on the board and in the planner, polled every 20 s, with a
  "scheduled only" banner when offline or stale.
- [x] Trip planner (CSA) with walking transfers between nearby stops.
- [x] First green Android CI build (`a65d650`) and an install test on the owner's
  phone (2026-12-11: timetable download works).
- [x] Owner feedback 2026-12-11, first parity batch with the common GZM apps:
  - stop board can go earlier and later, or jump to any date and time; past
    departures stay visible, greyed;
  - line filter on the board;
  - tapping a departure or a planner ride opens the whole trip with live
    progress (passed stops, next stop, expected times);
  - Lines tab: every line, both directions with a swap button, route variants,
    and a full-day timetable for each stop;
  - search shows up to 100 stops plus matching lines; mid-word matches count;
  - nearby stops from the phone's location;
  - open a stop in another maps app;
  - planner: swap from and to, choose date and time, earlier and later connections.
- [x] Owner request 2026-12-11 "finish the app, fix graphics" (commit `0f107d2`):
  new visual design (brand theme, icons, line colours, adaptive icon), live
  vehicle map with stops, trip and stop map views, online map with optional
  offline PMTiles download, home-screen widget, arrive-by planning, fewer
  pointless changes, recent stops and lines per stop. Screenshots of every
  screen are rendered in CI from the real package.
- [x] Bug check 2026-12-23: loop trips no longer give duplicate row keys on the board,
  arrive-by finds journeys that start before midnight and the latest journeys on
  busy routes, and large boards keep upcoming departures and say when rows are
  left out. Open: the Android build and an install test of this version.
- [x] Repairs 2026-12-23: depart-at searches in the evening find trips of the next
  service day, and open or restored screens keep their trip, line and stop after
  a timetable update. Open: the same Android build and install test.
- [x] Low repairs 2026-12-23: "Earlier" shows the journeys just before the first result,
  a rebuilt package with the same feed version is installed, a skipped stop no longer
  marks earlier stops as passed, and the line timetable puts the next night after the
  evening. Open: the same Android build and install test.
- [ ] Gate: departures match ZTM in spot checks; the planner is fast on a cheap phone.

## Phase 3: Live data and widget

- Delays, live vehicles and the widget: done in Phase 2.
- Release signing key (owner decision: where the key lives).
- Google Play closed testing (required for personal developer accounts).

## Phase 4: Release and extras

- Google Play (one-time US$25), F-Droid and direct APK.
- Later: service alerts if GZM publishes a feed, maybe iOS.

## Legal

- No BusNavi name, logo, icons or code; no ZTM branding.
- Credit ZTM data (CC BY 4.0) and OpenStreetMap contributors in the app.
- State in the app that it is unofficial.
- License: GPL-3.0.

## Risks

- Official resource URLs change daily: resolve them through the CKAN API.
- Merged mirror can go stale (it was 3 days old on 2026-12-11): check its age.
- Live feed changes or goes down: the app falls back to scheduled times.
