import sqlite3
import tempfile
import unittest
import zipfile
from datetime import date, datetime, timezone
from pathlib import Path
from unittest.mock import patch

from busowi_data.__main__ import BuildContext, check_coverage, safe_name
from busowi_data.gtfs_io import read_header, read_rows, service_dates
from busowi_data.merge import SourceFeed, merge_feeds, version_from_filename
from busowi_data.package import PackageSummary, build_package
from busowi_data.sources import age_in_days, newest_file_per_version, official_zip_urls, with_retries
from busowi_data.validate import summarize_report

from tests.fixtures import official_feed, write_feed, calendar


class TemporaryDirectoryTestCase(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.directory = Path(self.temporary.name)

    def tearDown(self):
        self.temporary.cleanup()

    def two_versions(self) -> list[SourceFeed]:
        first = official_feed(self.directory / "a.zip", "1", "20261211", "20261213", [500, 501])
        second = official_feed(self.directory / "b.zip", "2", "20261213", "20261214", [900, 901])
        return [SourceFeed(101, second), SourceFeed(100, first)]


class ServiceDatesTest(TemporaryDirectoryTestCase):
    def test_calendar_weekdays_and_exceptions(self):
        feed = write_feed(self.directory / "f.zip", {
            "calendar.txt": calendar("S", "1000000", "20261207", "20261221"),
            "calendar_dates.txt": "service_id,date,exception_type\nS,20261214,2\nS,20261215,1\n",
        })
        with zipfile.ZipFile(feed) as archive:
            self.assertEqual(
                service_dates(archive)["S"],
                {date(2026, 12, 7), date(2026, 12, 15), date(2026, 12, 21)},
            )


class MergeTest(TemporaryDirectoryTestCase):
    def merged(self):
        output = self.directory / "merged.zip"
        return merge_feeds(self.two_versions(), output), zipfile.ZipFile(output)

    def test_version_from_filename(self):
        self.assertEqual(version_from_filename("schedule_ZTM_2026.12.11_12165_0407.zip"), 12165)
        with self.assertRaises(ValueError):
            version_from_filename("gzm.zip")

    def test_newer_version_wins_overlapping_date(self):
        summary, archive = self.merged()
        with archive:
            dates = {(row["service_id"], row["date"]) for row in read_rows(archive, "calendar_dates.txt")}
        self.assertEqual(dates, {
            ("100:1", "20261211"), ("100:1", "20261212"),
            ("101:2", "20261213"), ("101:2", "20261214"),
        })
        self.assertEqual((summary.first_date, summary.last_date), (date(2026, 12, 11), date(2026, 12, 14)))
        self.assertEqual(summary.feed_version, "official-20261211-100-101")

    def test_ids_are_prefixed_and_shared_tables_deduplicated(self):
        summary, archive = self.merged()
        with archive:
            trip_ids = [row["trip_id"] for row in read_rows(archive, "trips.txt")]
            stop_trip_ids = {row["trip_id"] for row in read_rows(archive, "stop_times.txt")}
            stops = list(read_rows(archive, "stops.txt"))
            shapes = list(read_rows(archive, "shapes.txt"))
            blocks = {row["block_id"] for row in read_rows(archive, "trips.txt")}
        self.assertEqual(trip_ids, ["100:1_500", "100:1_501", "101:2_900", "101:2_901"])
        self.assertEqual(stop_trip_ids, set(trip_ids))
        self.assertEqual(len(stops), 3)
        self.assertEqual(len(shapes), 2)
        self.assertEqual(blocks, {"100:B1", "101:B1"})
        self.assertEqual(summary.stop_times, 12)

    def test_values_are_cleaned(self):
        _, archive = self.merged()
        with archive:
            self.assertNotIn("shape_dist_traveled", read_header(archive, "stop_times.txt"))
            self.assertNotIn("stop_url", read_header(archive, "stops.txt"))
            route = next(read_rows(archive, "routes.txt"))
        self.assertEqual(route["route_url"], "https://example.org/r1")

    def test_fully_superseded_version_is_reported(self):
        old = official_feed(self.directory / "old.zip", "1", "20261213", "20261213", [1])
        new = official_feed(self.directory / "new.zip", "1", "20261213", "20261213", [2])
        output = self.directory / "merged.zip"
        summary = merge_feeds([SourceFeed(5, old), SourceFeed(6, new)], output)
        self.assertEqual(summary.dropped_versions, [5])
        with zipfile.ZipFile(output) as archive:
            self.assertEqual([row["trip_id"] for row in read_rows(archive, "trips.txt")], ["6:1_2"])

    def test_no_feeds_is_an_error(self):
        with self.assertRaises(ValueError):
            merge_feeds([], self.directory / "merged.zip")


class PackageTest(TemporaryDirectoryTestCase):
    def build(self) -> tuple[PackageSummary, sqlite3.Connection]:
        merged = self.directory / "merged.zip"
        merge_feeds(self.two_versions(), merged)
        output = self.directory / "package.sqlite"
        summary = build_package(merged, output, {"feed_version": "test"}, realtime_from=date(2026, 12, 11))
        return summary, sqlite3.connect(output)

    def test_identical_trips_across_versions_are_merged(self):
        summary, database = self.build()
        with database:
            calendars = database.execute(
                "select t.start_time, group_concat(cd.date) from trips t "
                "join calendar_dates cd on cd.calendar = t.calendar group by t.id order by t.start_time"
            ).fetchall()
        self.assertEqual(summary.trips_in_feed, 4)
        self.assertEqual(summary.trips, 2)
        self.assertEqual(summary.patterns, 1)
        self.assertEqual(
            [(start, sorted(dates.split(","))) for start, dates in calendars],
            [(8 * 3600, ["20261211", "20261212", "20261213", "20261214"]),
             (9 * 3600, ["20261211", "20261212", "20261213", "20261214"])],
        )

    def test_pattern_offsets_and_flags(self):
        _, database = self.build()
        with database:
            rows = database.execute(
                "select s.gtfs_id, ps.departure_offset, ps.pickup_type, ps.drop_off_type "
                "from pattern_stops ps join stops s on s.id = ps.stop order by ps.seq"
            ).fetchall()
        self.assertEqual(rows, [("10", 0, 0, 1), ("20", 300, 0, 0), ("30", 720, 1, 0)])

    def test_realtime_ids_follow_the_version_of_each_date(self):
        _, database = self.build()
        with database:
            rows = database.execute(
                "select r.date, r.realtime_trip_id, t.start_time from trip_realtime r "
                "join trips t on t.id = r.trip order by r.date, t.start_time"
            ).fetchall()
        self.assertEqual(rows, [
            (20261211, "1_500", 28800), (20261211, "1_501", 32400),
            (20261212, "1_500", 28800), (20261212, "1_501", 32400),
            (20261213, "2_900", 28800), (20261213, "2_901", 32400),
        ])

    def test_meta_records_coverage(self):
        _, database = self.build()
        with database:
            meta = dict(database.execute("select key, value from meta"))
        self.assertEqual(meta["first_date"], "20261211")
        self.assertEqual(meta["last_date"], "20261214")
        self.assertEqual(meta["feed_version"], "test")
        self.assertEqual(meta["schema_version"], "1")

    def test_ungrouped_stop_times_are_rejected(self):
        feed = official_feed(self.directory / "f.zip", "1", "20261211", "20261211", [1, 2])
        with zipfile.ZipFile(feed) as archive:
            files = {name: archive.read(name).decode() for name in archive.namelist()}
        header, *lines = files["stop_times.txt"].strip().split("\n")
        files["stop_times.txt"] = "\n".join([header, lines[0], lines[3], *lines[1:3], *lines[4:]]) + "\n"
        broken = write_feed(self.directory / "broken.zip", files)
        with self.assertRaises(ValueError):
            build_package(broken, self.directory / "p.sqlite", {}, realtime_from=date(2026, 12, 11))


class AppSchemaTest(unittest.TestCase):
    def test_android_test_schema_matches_package_schema(self):
        from busowi_data.package import INDEXES, SCHEMA
        schema_file = Path(__file__).resolve().parents[2] / "android/core/src/test/resources/schema-v1.sql"
        self.assertEqual(schema_file.read_text(encoding="utf-8"), SCHEMA.strip() + "\n" + INDEXES.strip() + "\n")


class CoverageTest(unittest.TestCase):
    def summary(self, first: date, last: date) -> PackageSummary:
        return PackageSummary(first, last, 1, 0, 1, 1, 1, 1, 1, 0)

    def test_today_outside_coverage_fails(self):
        context = BuildContext(Path("."), Path("v.jar"), date(2026, 12, 20))
        with self.assertRaises(ValueError):
            check_coverage(context, self.summary(date(2026, 12, 1), date(2026, 12, 19)))

    def test_short_coverage_raises_alert(self):
        context = BuildContext(Path("."), Path("v.jar"), date(2026, 12, 17))
        check_coverage(context, self.summary(date(2026, 12, 1), date(2026, 12, 19)))
        self.assertEqual(len(context.alerts), 1)

    def test_long_coverage_is_quiet(self):
        context = BuildContext(Path("."), Path("v.jar"), date(2026, 12, 2))
        check_coverage(context, self.summary(date(2026, 12, 1), date(2026, 12, 31)))
        self.assertEqual(context.alerts, [])


class SmallHelpersTest(unittest.TestCase):
    def test_official_zip_urls(self):
        package = {"success": True, "result": {"resources": [
            {"url": "https://x/a.pdf"}, {"url": "https://x/schedule_1_0001.zip"},
        ]}}
        self.assertEqual(official_zip_urls(package), ["https://x/schedule_1_0001.zip"])
        with self.assertRaises(ValueError):
            official_zip_urls({"success": True, "result": {"resources": []}})

    def test_newest_file_of_each_version_is_used(self):
        urls = [
            "https://x/r1/schedule_ztm_2026.12.23_12373_0538.zip",
            "https://x/r2/schedule_ztm_2026.12.23_12361_0005.zip",
            "https://x/r3/schedule_ztm_2026.12.23_12373_0014.zip",
            "https://x/r4/schedule_ZTM_2026.12.22_12361_2350.zip",
        ]
        self.assertEqual(sorted(newest_file_per_version(urls)), [urls[0], urls[1]])

    def test_short_outages_are_retried_for_several_minutes(self):
        outcomes = [TimeoutError()] * 4 + ["feed"]

        def fetch():
            outcome = outcomes.pop(0)
            if isinstance(outcome, Exception):
                raise outcome
            return outcome

        with patch("busowi_data.sources.time.sleep") as sleep:
            self.assertEqual(with_retries(fetch), "feed")
        self.assertEqual([call.args[0] for call in sleep.call_args_list], [15, 30, 60, 120])

    def test_age_in_days(self):
        now = datetime(2026, 12, 11, 12, tzinfo=timezone.utc)
        self.assertAlmostEqual(age_in_days(datetime(2026, 12, 8, 12, tzinfo=timezone.utc), now), 3.0)
        self.assertIsNone(age_in_days(None, now))

    def test_summarize_report(self):
        result = summarize_report({"notices": [
            {"code": "a", "severity": "ERROR", "totalNotices": 2},
            {"code": "b", "severity": "WARNING", "totalNotices": 5},
            {"code": "c", "severity": "INFO", "totalNotices": 9},
        ]})
        self.assertEqual(result.errors, {"a": 2})
        self.assertEqual(result.warnings, {"b": 5})
        self.assertFalse(result.passed)

    def test_safe_name(self):
        self.assertEqual(safe_name("mirror-2026.12.08 x/y"), "mirror-2026.12.08-x-y")


if __name__ == "__main__":
    unittest.main()
