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

## Phase 1: Daily data pipeline

- GitHub Action, daily: fetch → merge → validate → build compact SQLite → publish
  to GitHub Releases.
- Primary source: the official CKAN dataset, resolved through the CKAN API
  (`package_show`), not by scraping HTML. ZTM publishes several partial feeds per
  day, each covering a few service dates, so the pipeline merges them itself.
- Fallback: the mkuran.pl merged mirror, with an alert when it is used or stale.
- Fail the build on validator errors rather than shipping bad timetables.
- Build an offline Silesia map from OpenStreetMap once, as a PMTiles file.
- Gate: a week of green daily builds.

## Phase 2: Offline MVP (Android)

- Kotlin, Jetpack Compose, SQLite (Room), MapLibre.
- Stop and line timetables, favourites, offline map, trip planner.
- Routing: Connection Scan Algorithm on the phone. Walking transfers from nearby
  stops (the feed has no transfers.txt).
- New data packages are swapped in atomically; the previous one stays as a fallback.
- APKs are built in GitHub Actions: the development machine is an arm64 Raspberry
  Pi, where the Android build tools are not officially supported.
- Gate: departures match ZTM in spot checks; the planner is fast on a cheap phone.

## Phase 3: Live data and widget

- Delays from the GTFS-RT trip-updates feed; "scheduled only" badge when offline.
- Home-screen widget with the next departures.
- Google Play closed testing (required for personal developer accounts).

## Phase 4: Release and extras

- Google Play (one-time US$25), F-Droid and direct APK.
- Later: live vehicles on the map, service alerts, maybe iOS.

## Legal

- No BusNavi name, logo, icons or code; no ZTM branding.
- Credit ZTM data (CC BY 4.0) and OpenStreetMap contributors in the app.
- State in the app that it is unofficial.
- License: GPL-3.0.

## Risks

- Official resource URLs change daily: resolve them through the CKAN API.
- Merged mirror can go stale (it was 3 days old on 2026-12-11): check its age.
- Live feed changes or goes down: the app falls back to scheduled times.
