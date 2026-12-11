# Android app

Project root: `android/` (Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00).

| Module | Contents | Built where |
| --- | --- | --- |
| `core` | Plain Kotlin/JVM: package reader, stop search, GTFS-RT parser, live-delay rules, trip planner, package installer | Anywhere, including the arm64 Pi |
| `app` | Android UI (Jetpack Compose), Android SQLite adapter, polling, favourites | GitHub Actions (`.github/workflows/android.yml`); the debug APK is uploaded as an artifact |

    cd android
    ./gradlew :core:test -Pbusowi.coreOnly=true
    BUSOWI_PACKAGE=/path/package.sqlite BUSOWI_REALTIME=/path/tripUpdates.bin ./gradlew :core:test -Pbusowi.coreOnly=true

`busowi.coreOnly` leaves the Android module out, so the core can be built on a
machine without an Android SDK. The Pi has only a Java runtime, so `core` targets
JVM 17 bytecode without a Gradle toolchain. The optional variables run
`RealPackageTest` against a real data package and a saved trip-updates file.

## Data package

- At startup the app opens the installed package, then checks `data-latest/manifest.json`
  at most every 6 hours, or when you tap the update button on the About screen.
- The download is checked against its sha256, unpacked, opened as a test, and
  only then made current through an atomic pointer file (`current.txt`). The
  previous package is kept (`previous.txt`). If the current one won't open, the
  app falls back to the previous one.
- A manifest with a newer `schema_version` than the app supports is not
  installed; the About screen asks for an app update instead.
- The package is read with plain Android SQLite rather than Room. It is a
  prebuilt, read-only file with an external schema, and Room's schema hash checks
  don't fit that. Query arguments are bound with their real types (a
  `CursorFactory`), because arithmetic comparisons in SQLite would misbehave with
  string arguments.

## Live delays

- `RealtimeClient` downloads `tripUpdates` (about 90 KB of protobuf). A small
  decoder written for this (`ProtoReader`) reads only the fields the app needs,
  so no protobuf code generation is required.
- While a stop board or the planner is visible and the app is in the
  foreground, the feed is polled every 20 s (and never more than once per 15 s).
  The clock ticks every 5 s, so countdowns and the "updated N s ago" banner move
  between polls.
- Departures are matched through `trip_realtime(date, realtime_trip_id)` for the
  trip's service day. That covers only the 3 days after the package was built,
  which daily package updates keep current.
- `DelayResolver` rules for a departure at stop sequence `k`:
  - The trip is canceled or deleted → **canceled**.
  - The update for exactly `k` says SKIPPED → **stop skipped**.
  - Otherwise the latest stop update at or before `k` sets the delay
    (departure delay first, then arrival delay). It is shown as **+N min**,
    **on time** or **early**.
  - If updates exist only for stops after `k`, the vehicle has already passed
    → removed from the board.
  - No update for the trip → **scheduled**.
- A snapshot older than 3 minutes is ignored. The banner then switches to
  "Scheduled times only".
- Scheduled departures are fetched starting 15 minutes in the past, so late buses
  stay on the board until their expected time has passed.

## Trip planner

- Connection Scan Algorithm over the service day's connections. That includes
  previous-day trips running after midnight that started at or after 20:00.
- Walking transfers go to stops within 400 m, at 1.2 m/s with a 1.25 detour
  factor. Changing vehicles needs 60 s.
- Three options: after each result the search repeats from just after the
  previous first departure. A later option with the same arrival replaces the
  earlier one.
- Measured on the Pi 5 with the 2026-12-11 package: 569k connections load in
  about 1.0 s, and a Gliwice → Sosnowiec query takes about 40 ms. Phone timings
  are still to be measured.
- Known limitation: the planner only optimizes arrival time, so it can suggest
  pointless one-stop changes. Fixing that needs a search that also minimizes
  transfers (multi-criteria).

## Not yet built

Offline map (MapLibre, with the `map-silesia` PMTiles plus style, fonts and
sprites), choosing a departure time in the planner, home-screen widget, and
release signing.
