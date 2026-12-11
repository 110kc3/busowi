# busowi

A free, ad-free, offline public-transport app for the GZM metropolis (Silesia).
It is unofficial and not affiliated with ZTM or BusNavi.

- Plan and phases: [docs/plan.md](docs/plan.md). The canonical queue is the
  first unfinished phase there.
- Data facts: [docs/phase0-findings.md](docs/phase0-findings.md).
- Data pipeline and package format: [docs/data-pipeline.md](docs/data-pipeline.md).
  Tests: `cd pipeline && python3 -m unittest discover -q -s tests -t .`
- Android app: [docs/android.md](docs/android.md). Core tests:
  `cd android && ./gradlew :core:test -Pbusowi.coreOnly=true`
- License: GPL-3.0. Data: ZTM (CC BY 4.0), map © OpenStreetMap contributors.

## Invariants

- Never use BusNavi or ZTM names, logos, icons or code in the app or its store listing.
- Resolve official feed URLs through the CKAN API. Keep mkuran.pl as a fallback only.
- Fail the data build on GTFS validator errors.
- Android builds run in GitHub Actions. The development host is arm64 Linux
  without an Android SDK.
- No code comments. Put explanations in Markdown.

## Phase 0 scripts

    python3 -I tools/phase0/measure_package.py <unzipped-gtfs-dir> out.sqlite
    python3 -I tools/phase0/check_realtime.py tripUpdates.bin mirror/trips.txt official/trips.txt

`check_realtime.py` needs `gtfs-realtime-bindings` in a virtualenv.
