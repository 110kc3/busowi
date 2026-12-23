import re
import zipfile
from collections.abc import Iterator
from dataclasses import dataclass, field
from datetime import date
from pathlib import Path

from .gtfs_io import format_date, read_header, read_rows, service_dates, write_table

VERSION_PATTERN = re.compile(r"_(\d+)_\d{4}\.zip$", re.IGNORECASE)

ATTRIBUTION_COLUMNS = [
    "attribution_id",
    "organization_name",
    "is_producer",
    "is_operator",
    "is_authority",
    "is_data_source",
    "attribution_url",
]

DROPPED_COLUMNS = {"stop_times.txt": {"shape_dist_traveled"}, "stops.txt": {"stop_url"}}

OFFICIAL_DATASET_URL = (
    "https://otwartedane.metropoliagzm.pl/dataset/"
    "rozklady-jazdy-i-lokalizacja-przystankow-gtfs-wersja-rozszerzona"
)


@dataclass(frozen=True)
class SourceFeed:
    version: int
    path: Path


@dataclass
class MergeSummary:
    versions: list[int]
    first_date: date
    last_date: date
    trips: int
    stop_times: int
    dropped_versions: list[int] = field(default_factory=list)

    @property
    def feed_version(self) -> str:
        return f"official-{format_date(self.first_date)}-{min(self.versions)}-{max(self.versions)}"


def version_from_filename(name: str) -> int:
    match = VERSION_PATTERN.search(name)
    if not match:
        raise ValueError(f"cannot read feed version from {name}")
    return int(match.group(1))


def prefixed(version: int, value: str) -> str:
    return f"{version}:{value}" if value else value


def winning_versions(dates_by_version: dict[int, set[date]]) -> dict[date, int]:
    winners: dict[date, int] = {}
    for version in sorted(dates_by_version):
        for day in dates_by_version[version]:
            winners[day] = version
    return winners


def kept_service_dates(feeds: list[SourceFeed]) -> dict[int, dict[str, set[date]]]:
    services_by_version: dict[int, dict[str, set[date]]] = {}
    for feed in feeds:
        with zipfile.ZipFile(feed.path) as archive:
            services_by_version[feed.version] = service_dates(archive)
    dates_by_version = {
        version: set().union(*services.values()) if services else set()
        for version, services in services_by_version.items()
    }
    winners = winning_versions(dates_by_version)
    return {
        version: {
            service_id: {day for day in days if winners[day] == version}
            for service_id, days in services.items()
        }
        for version, services in services_by_version.items()
    }


def union_columns(feeds: list[SourceFeed], table: str) -> list[str]:
    columns: list[str] = []
    dropped = DROPPED_COLUMNS.get(table, set())
    for feed in feeds:
        with zipfile.ZipFile(feed.path) as archive:
            for column in read_header(archive, table):
                if column not in columns and column not in dropped:
                    columns.append(column)
    return columns


def cleaned(rows: Iterator[dict[str, str]]) -> Iterator[dict[str, str]]:
    for row in rows:
        yield {key: value.strip() if isinstance(value, str) else value for key, value in row.items()}


def write_merged_table(
    merged: zipfile.ZipFile, feeds: list[SourceFeed], table: str, rows: Iterator[dict[str, str]]
) -> int:
    return write_table(merged, table, union_columns(feeds, table), cleaned(rows))


def first_wins_rows(feeds: list[SourceFeed], table: str, key: str) -> Iterator[dict[str, str]]:
    seen: set[str] = set()
    for feed in feeds:
        with zipfile.ZipFile(feed.path) as archive:
            for row in read_rows(archive, table):
                if row[key] not in seen:
                    seen.add(row[key])
                    yield row


def shape_rows(feeds: list[SourceFeed]) -> Iterator[dict[str, str]]:
    written: set[str] = set()
    for feed in feeds:
        new_in_feed: set[str] = set()
        with zipfile.ZipFile(feed.path) as archive:
            for row in read_rows(archive, "shapes.txt"):
                shape_id = row["shape_id"]
                if shape_id in written:
                    continue
                new_in_feed.add(shape_id)
                yield row
        written |= new_in_feed


def trip_rows(
    feeds: list[SourceFeed], kept: dict[int, dict[str, set[date]]], kept_trips: set[str]
) -> Iterator[dict[str, str]]:
    for feed in feeds:
        with zipfile.ZipFile(feed.path) as archive:
            for row in read_rows(archive, "trips.txt"):
                if not kept[feed.version].get(row["service_id"]):
                    continue
                trip_id = prefixed(feed.version, row["trip_id"])
                kept_trips.add(trip_id)
                yield {
                    **row,
                    "trip_id": trip_id,
                    "service_id": prefixed(feed.version, row["service_id"]),
                    "block_id": prefixed(feed.version, row.get("block_id", "")),
                }


def stop_time_rows(feeds: list[SourceFeed], kept_trips: set[str]) -> Iterator[dict[str, str]]:
    for feed in feeds:
        with zipfile.ZipFile(feed.path) as archive:
            for row in read_rows(archive, "stop_times.txt"):
                trip_id = prefixed(feed.version, row["trip_id"])
                if trip_id in kept_trips:
                    yield {**row, "trip_id": trip_id}


def calendar_date_rows(kept: dict[int, dict[str, set[date]]]) -> Iterator[dict[str, str]]:
    for version in sorted(kept):
        for service_id, days in sorted(kept[version].items()):
            for day in sorted(days):
                yield {
                    "service_id": prefixed(version, service_id),
                    "date": format_date(day),
                    "exception_type": "1",
                }


def attribution_rows() -> list[dict[str, str]]:
    return [
        {
            "attribution_id": "1",
            "organization_name": "Zarząd Transportu Metropolitalnego",
            "is_producer": "1",
            "is_operator": "1",
            "is_authority": "1",
            "is_data_source": "1",
            "attribution_url": OFFICIAL_DATASET_URL,
        }
    ]


def merge_feeds(feeds: list[SourceFeed], output: Path) -> MergeSummary:
    if not feeds:
        raise ValueError("no official feeds to merge")
    ordered = sorted(feeds, key=lambda feed: feed.version)
    kept = kept_service_dates(ordered)
    all_days = sorted({day for services in kept.values() for days in services.values() for day in days})
    if not all_days:
        raise ValueError("official feeds contain no service dates")
    dropped = [version for version, services in kept.items() if not any(services.values())]
    summary = MergeSummary(
        versions=[feed.version for feed in ordered],
        first_date=all_days[0],
        last_date=all_days[-1],
        trips=0,
        stop_times=0,
        dropped_versions=dropped,
    )
    kept_trips: set[str] = set()
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as merged:
        for table, key in (("agency.txt", "agency_id"), ("stops.txt", "stop_id"), ("routes.txt", "route_id")):
            write_merged_table(merged, ordered, table, first_wins_rows(ordered, table, key))
        write_merged_table(merged, ordered, "shapes.txt", shape_rows(ordered))
        summary.trips = write_merged_table(merged, ordered, "trips.txt", trip_rows(ordered, kept, kept_trips))
        summary.stop_times = write_merged_table(
            merged, ordered, "stop_times.txt", stop_time_rows(ordered, kept_trips)
        )
        write_table(merged, "calendar_dates.txt", ["service_id", "date", "exception_type"],
                    calendar_date_rows(kept))
        write_table(merged, "feed_info.txt",
                    ["feed_publisher_name", "feed_publisher_url", "feed_lang",
                     "feed_start_date", "feed_end_date", "feed_version", "feed_contact_url"],
                    [{
                        "feed_publisher_name": "busowi",
                        "feed_publisher_url": "https://github.com/110kc3/busowi",
                        "feed_lang": "pl",
                        "feed_start_date": format_date(summary.first_date),
                        "feed_end_date": format_date(summary.last_date),
                        "feed_version": summary.feed_version,
                        "feed_contact_url": "https://github.com/110kc3/busowi/issues",
                    }])
        write_table(merged, "attributions.txt", ATTRIBUTION_COLUMNS, attribution_rows())
    return summary
