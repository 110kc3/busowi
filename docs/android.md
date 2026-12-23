# Android app

Project root: `android/` (Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00).

| Module | Contents | Built where |
| --- | --- | --- |
| `core` | Plain Kotlin/JVM: package reader, stop search, GTFS-RT parser, live-delay rules, trip planner, package installer | Anywhere, including the arm64 Pi |
| `app` | Android UI (Jetpack Compose), MapLibre map, Glance widget, Android SQLite adapter, polling, favourites | GitHub Actions (`.github/workflows/android.yml`); the debug APK is uploaded as an artifact |

    cd android
    ./gradlew :core:test -Pbusowi.coreOnly=true
    BUSOWI_PACKAGE=/path/package.sqlite BUSOWI_REALTIME=/path/tripUpdates.bin ./gradlew :core:test -Pbusowi.coreOnly=true

`busowi.coreOnly` leaves the Android module out, so the core can be built on a
machine without an Android SDK. The Pi has only a Java runtime, so `core` targets
JVM 17 bytecode without a Gradle toolchain. The optional variables run
`RealPackageTest` against a real data package and a saved trip-updates file.
`BUSOWI_OLDER_PACKAGE` adds a comparison of trip keys with an older package.

## Data package

- At startup the app opens the installed package, then checks `data-latest/manifest.json`
  at most every 6 hours, or when you tap the update button on the About screen.
- The download is checked against its sha256, unpacked, opened as a test, and
  only then made current through an atomic pointer file (`current.txt`). The
  previous package is kept (`previous.txt`). The installed file name holds the
  feed version and the start of the sha256, so a rebuild of the same feed is also
  installed. The daily rebuild matters: it holds the live trip ids for only 3 days. If the current one won't open, the
  app falls back to the previous one.
- A manifest with a newer `schema_version` than the app supports is not
  installed; the About screen asks for an app update instead.
- The package is read with plain Android SQLite rather than Room. It is a
  prebuilt, read-only file with an external schema, and Room's schema hash checks
  don't fit that. Query arguments are bound with their real types (a
  `CursorFactory`), because arithmetic comparisons in SQLite would misbehave with
  string arguments.

## Screens

- **Stops**: search by stop name or line number (up to 100 stops plus matching
  lines), nearby stops from the phone's location, favourites and the last 8
  stops opened. Every stop row shows the lines that serve it (`StopLines`).
- **Stop board**: live departures with big countdowns. "Earlier" adds an hour of
  past departures (greyed once gone), "Later" adds 3 hours, and the clock chip
  jumps to any date and time. The board keeps at most 1000 rows before and 1000
  rows after the chosen time (`departureWindow`). When rows are left out, a
  message replaces the "Earlier" or "Later" button. Rows are identified by trip,
  service date and stop sequence, because a loop trip can call twice at one
  platform. Line chips filter the board. Toolbar: show the stop
  on the in-app map, pin it to the widget, open it in another maps app (`geo:`
  intent), favourite.
- **Trip**: every stop of one trip with scheduled and expected times. Passed
  stops are greyed and the next stop is marked. Opens the line or the trip on
  the map.
- **Lines**: badge grid grouped into trams, trolleybuses, metrolines (M), buses,
  night lines and others. A line shows its route variants (patterns with
  identical stops are merged) as a timeline, a swap-direction button, and per
  stop a full-day timetable grouped by service-day hour with a date picker. Trips
  after midnight come last, under the date of the next day.
- **Map**: MapLibre with all stops (from zoom 12.5) and live vehicles from
  `vehiclePositions`, polled every 15 s while the map is visible. Tapping a
  vehicle opens its trip, tapping a stop opens its board. "My location" centres
  the map on the phone. A trip can be drawn as a line through its stops.
- **Planner**: from and to with a swap button, "depart at" or "arrive by", date
  and time, earlier or later connections. Each card shows the line sequence,
  duration, changes and live status per ride; tapping a ride opens the trip.
- **About**: timetable version and update, offline map download, widget stop,
  sources and licences.
- **Widget** (Glance): the next 6 departures with live delays for the stop
  pinned from a board, or the first favourite. It refreshes every 30 minutes,
  on its refresh button, and when the pinned stop changes. Tapping it opens
  that stop's board.

Navigation is a small saveable back stack (`Navigator`). The system back button
pops it, and switching tabs clears it. Planner results live in `PlannerState`,
so they survive opening a trip.

The integer ids of trips, routes and stops change in each data package. Screens
(`Screen` in `core`) therefore hold stable keys: the GTFS route and stop ids, and
a `TripKey` (route, trip number, start time and headsign) plus the service date.
After a timetable update, or when Android restores the app, the key is looked up
in the current package. When no trip or more than one trip fits, the screen says
that the trip is not in the current timetable. Screens that an older app version
saved with integer ids are dropped. Between the packages of 21 and 22 December
2026, all 322,734 shared trip dates kept the same key and the same stops.

### Look

- Fixed brand colour scheme (green `#0B6E4F`) in light and dark, Material 3
  icons, adaptive launcher icon with a monochrome layer.
- Line badge colours are the app's own: the feed's `route_color` values are
  mostly black badges with random text colours. Trams red, trolleybuses teal,
  metrolines orange, night lines navy, replacement (Z) amber, letter lines
  slate, other buses blue.

### Map tiles

- Online (default): OpenFreeMap `positron` style, no API key.
- Offline: About → "Download offline map" fetches `map-silesia` from the GitHub
  release (about 137 MB, sha256 checked) into app storage. The app then uses
  `assets/map/offline-style.json`, a small hand-written style for the Protomaps
  v4 tile schema, with `pmtiles://file://…`. Label glyphs for Latin, Polish and
  punctuation ranges of Noto Sans Regular are bundled in `assets/fonts`.

### Screenshots

`ScreenshotTest` (Robolectric + Roborazzi) renders every screen except the map
with the latest real package. CI downloads the package from `data-latest`, runs
`:app:recordRoborazziDebug` and uploads `busowi-screenshots`. Locally the test
is skipped unless `BUSOWI_PACKAGE` is set and an Android SDK is available.

A compile error or a failed test in this step makes the run red. The step runs
last, after the debug APK is uploaded, so the APK of a red run is still
available. The screenshots made before the failure and the test reports
(`core-test-reports`) are uploaded too. There is no emulator: Robolectric runs
on the JVM. The package download is a separate step, so a red
"Fetch the latest timetable package" step means a download problem and a red
"Render screenshots" step normally means a real failure. A Maven download error
can also stop that step; its log then names the dependency, and a rerun is enough.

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
  - A skipped stop counts as passed only when the scheduled time plus the delay of the
    previous stops is over. It is never the next stop, and a skip alone does not mean
    that the vehicle has left.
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

- Connection Scan Algorithm over the service day's connections, including
  previous-day trips running after midnight that started at or after 20:00.
- Depart-at searches from 18:00 also load the trips of the next service day that
  start before 08:00, so night and first morning trips are found before midnight.
- The scan keeps one label per number of rides (up to 5), so a search returns
  the fastest journey plus faster-to-board alternatives with fewer changes that
  arrive at most 30 minutes later. Journeys that another option beats on
  departure, arrival and changes are dropped (`paretoFilter`).
- Arrive-by: a reverse scan finds the latest departure that still reaches the
  target by the deadline. Forward searches then list every useful departure in
  the last 10 minutes before it, and widen to 20, 40 and 60 minutes until there
  are four options. The four latest are shown. A walk-only journey is timed to
  end at the deadline.
- For deadlines before 08:00 the table also holds the previous day's connections
  from 18:00, so a journey can start before midnight. A journey that starts
  before 18:00 on the previous day is not offered. The previous day is aligned by
  its real start, so daylight saving changes do not shift night trips.
- Walking transfers go to stops within 400 m, at 1.2 m/s with a 1.25 detour
  factor. Changing vehicles needs 60 s.
- Four options per search. "Later" searches from just after the last result.
  "Earlier" (`planEarlier`) collects every useful departure in the 30 minutes before
  the first result, widens to 60 and 90 minutes until there are three, and shows the
  latest three.
- Measured on the Pi 5 with the 2026-12-11 package: 569k connections load in
  about 1.0 s, and a Gliwice → Sosnowiec query takes about 70 ms.
- Measured on the Pi 5 with the 2026-12-22 package (six stop pairs, deadlines
  00:30, 09:00 and 17:00): arrive-by takes 5 to 155 ms and depart-at 1 to 60 ms.
  The table with the previous evening has 643k connections instead of 554k and
  loads in about 1.7 s. A phone has not been measured.
- With the next morning included, the first evening search takes about 1.2 s on the
  Pi 5 and later searches 20 to 40 ms (2026-12-22 package).
- `ArriveByTest` compares arrive-by with an exhaustive search on 400 random
  networks. `RealPackageTest` compares it with a scan of every departure in the
  real package.

## Not yet built

- Service alerts: the GZM GTFS-RT server has no alerts feed (`serviceAlerts`
  and `alerts` return 404 on 2026-12-11).
- Release signing and store listing (Phase 3/4).
- Street shapes for trip lines (the package has no `shapes.txt`; trips are
  drawn stop to stop).
