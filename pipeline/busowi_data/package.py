import sqlite3
import zipfile
from collections.abc import Iterator
from dataclasses import dataclass
from datetime import date, timedelta
from pathlib import Path

from .gtfs_io import format_date, parse_time, read_rows, service_dates

SCHEMA_VERSION = 1

REGION_BOUNDS = (49.9, 18.2, 50.8, 19.7)
REALTIME_DAYS = 3

SCHEMA = """
create table meta(key text primary key, value text not null) without rowid;
create table stops(
    id integer primary key,
    gtfs_id text not null unique,
    name text not null,
    code text not null,
    lat real not null,
    lon real not null
);
create table routes(
    id integer primary key,
    gtfs_id text not null unique,
    short_name text not null,
    long_name text not null,
    type integer not null,
    color text not null,
    text_color text not null
);
create table patterns(id integer primary key, stop_count integer not null);
create table pattern_stops(
    pattern integer not null,
    seq integer not null,
    stop integer not null,
    arrival_offset integer not null,
    departure_offset integer not null,
    pickup_type integer not null,
    drop_off_type integer not null,
    primary key(pattern, seq)
) without rowid;
create table calendars(id integer primary key, day_count integer not null);
create table calendar_dates(
    calendar integer not null,
    date integer not null,
    primary key(calendar, date)
) without rowid;
create table trips(
    id integer primary key,
    pattern integer not null,
    route integer not null,
    calendar integer not null,
    headsign text not null,
    short_name text not null,
    direction integer not null,
    wheelchair integer not null,
    start_time integer not null
);
create table trip_realtime(
    date integer not null,
    realtime_trip_id text not null,
    trip integer not null,
    primary key(date, realtime_trip_id)
) without rowid;
"""

INDEXES = """
create index pattern_stops_by_stop on pattern_stops(stop, pattern);
create index trips_by_pattern on trips(pattern, start_time);
create index calendar_dates_by_date on calendar_dates(date, calendar);
create index trip_realtime_by_trip on trip_realtime(trip, date);
"""


@dataclass(frozen=True)
class StopTime:
    sequence: int
    stop_id: str
    arrival: int
    departure: int
    pickup_type: int
    drop_off_type: int


@dataclass(frozen=True)
class PackageSummary:
    first_date: date
    last_date: date
    stops: int
    stops_outside_region: int
    routes: int
    patterns: int
    trips_in_feed: int
    trips: int
    calendars: int
    realtime_ids: int


def int_or_zero(value: str | None) -> int:
    value = (value or "").strip()
    return int(value) if value else 0


def realtime_trip_id(trip_id: str) -> str:
    return trip_id.split(":", 1)[-1]


def inside_region(lat: float, lon: float) -> bool:
    south, west, north, east = REGION_BOUNDS
    return south <= lat <= north and west <= lon <= east


def trips_with_stop_times(archive: zipfile.ZipFile) -> Iterator[tuple[str, list[StopTime]]]:
    finished: set[str] = set()
    current_trip: str | None = None
    current: list[StopTime] = []
    for row in read_rows(archive, "stop_times.txt"):
        trip_id = row["trip_id"]
        if trip_id != current_trip:
            if current_trip is not None:
                finished.add(current_trip)
                yield current_trip, current
            if trip_id in finished:
                raise ValueError(f"stop_times.txt is not grouped by trip: {trip_id}")
            current_trip, current = trip_id, []
        departure = row["departure_time"] or row["arrival_time"]
        arrival = row["arrival_time"] or row["departure_time"]
        current.append(StopTime(
            sequence=int(row["stop_sequence"]),
            stop_id=row["stop_id"],
            arrival=parse_time(arrival),
            departure=parse_time(departure),
            pickup_type=int_or_zero(row.get("pickup_type")),
            drop_off_type=int_or_zero(row.get("drop_off_type")),
        ))
    if current_trip is not None:
        yield current_trip, current


class PackageBuilder:
    def __init__(self, database: sqlite3.Connection, realtime_dates: set[date]):
        self.database = database
        self.realtime_dates = realtime_dates
        self.realtime_ids: dict[tuple, list[tuple[date, str]]] = {}
        self.stop_ids: dict[str, int] = {}
        self.route_ids: dict[str, int] = {}
        self.patterns: dict[tuple, int] = {}
        self.trip_dates: dict[tuple, set[date]] = {}
        self.trips_in_feed = 0
        self.stops_outside_region = 0

    def load_stops(self, archive: zipfile.ZipFile) -> None:
        for row in read_rows(archive, "stops.txt"):
            stop_id = len(self.stop_ids)
            lat, lon = float(row["stop_lat"]), float(row["stop_lon"])
            if not inside_region(lat, lon):
                self.stops_outside_region += 1
            self.stop_ids[row["stop_id"]] = stop_id
            self.database.execute(
                "insert into stops values(?,?,?,?,?,?)",
                (stop_id, row["stop_id"], row["stop_name"], row.get("stop_code") or "", lat, lon),
            )

    def load_routes(self, archive: zipfile.ZipFile) -> None:
        for row in read_rows(archive, "routes.txt"):
            route_id = len(self.route_ids)
            self.route_ids[row["route_id"]] = route_id
            self.database.execute(
                "insert into routes values(?,?,?,?,?,?,?)",
                (
                    route_id,
                    row["route_id"],
                    row.get("route_short_name") or "",
                    row.get("route_long_name") or "",
                    int_or_zero(row.get("route_type")),
                    (row.get("route_color") or "").upper(),
                    (row.get("route_text_color") or "").upper(),
                ),
            )

    def pattern_for(self, stop_times: list[StopTime]) -> tuple[int, int]:
        ordered = sorted(stop_times, key=lambda stop_time: stop_time.sequence)
        start = ordered[0].departure
        key = tuple(
            (
                stop_time.sequence,
                self.stop_ids[stop_time.stop_id],
                stop_time.arrival - start,
                stop_time.departure - start,
                stop_time.pickup_type,
                stop_time.drop_off_type,
            )
            for stop_time in ordered
        )
        pattern_id = self.patterns.get(key)
        if pattern_id is None:
            pattern_id = len(self.patterns)
            self.patterns[key] = pattern_id
            self.database.execute("insert into patterns values(?,?)", (pattern_id, len(key)))
            self.database.executemany(
                "insert into pattern_stops values(?,?,?,?,?,?,?)",
                [(pattern_id, *entry) for entry in key],
            )
        return pattern_id, start

    def load_trips(self, archive: zipfile.ZipFile) -> None:
        services = service_dates(archive)
        trips = {row["trip_id"]: row for row in read_rows(archive, "trips.txt")}
        for trip_id, stop_times in trips_with_stop_times(archive):
            trip = trips.get(trip_id)
            if trip is None:
                raise ValueError(f"stop_times.txt references unknown trip {trip_id}")
            days = services.get(trip["service_id"], set())
            if not days:
                continue
            self.trips_in_feed += 1
            pattern_id, start = self.pattern_for(stop_times)
            key = (
                pattern_id,
                self.route_ids[trip["route_id"]],
                trip.get("trip_headsign") or "",
                trip.get("trip_short_name") or "",
                int_or_zero(trip.get("direction_id")),
                int_or_zero(trip.get("wheelchair_accessible")),
                start,
            )
            self.trip_dates.setdefault(key, set()).update(days)
            for day in days & self.realtime_dates:
                self.realtime_ids.setdefault(key, []).append((day, realtime_trip_id(trip_id)))

    def write_trips(self) -> int:
        calendars: dict[frozenset[date], int] = {}
        for trip_id, (key, days) in enumerate(sorted(self.trip_dates.items())):
            frozen = frozenset(days)
            calendar_id = calendars.get(frozen)
            if calendar_id is None:
                calendar_id = len(calendars)
                calendars[frozen] = calendar_id
                self.database.execute("insert into calendars values(?,?)", (calendar_id, len(frozen)))
                self.database.executemany(
                    "insert into calendar_dates values(?,?)",
                    [(calendar_id, int(format_date(day))) for day in frozen],
                )
            pattern_id, route_id, headsign, short_name, direction, wheelchair, start = key
            self.database.execute(
                "insert into trips values(?,?,?,?,?,?,?,?,?)",
                (trip_id, pattern_id, route_id, calendar_id, headsign, short_name,
                 direction, wheelchair, start),
            )
            self.database.executemany(
                "insert into trip_realtime values(?,?,?)",
                [(int(format_date(day)), realtime_id, trip_id)
                 for day, realtime_id in self.realtime_ids.get(key, [])],
            )
        return len(calendars)


def write_meta(database: sqlite3.Connection, meta: dict[str, str]) -> None:
    database.executemany("insert into meta values(?,?)", sorted(meta.items()))


def realtime_window(start: date) -> set[date]:
    return {start + timedelta(days=offset) for offset in range(REALTIME_DAYS)}


def build_package(feed: Path, output: Path, meta: dict[str, str], realtime_from: date) -> PackageSummary:
    output.unlink(missing_ok=True)
    database = sqlite3.connect(output)
    try:
        database.executescript("pragma journal_mode=off; pragma synchronous=off; pragma page_size=4096;")
        database.executescript(SCHEMA)
        builder = PackageBuilder(database, realtime_window(realtime_from))
        with zipfile.ZipFile(feed) as archive:
            builder.load_stops(archive)
            builder.load_routes(archive)
            builder.load_trips(archive)
        if not builder.trip_dates:
            raise ValueError("feed has no active trips")
        calendar_count = builder.write_trips()
        all_days = sorted({day for days in builder.trip_dates.values() for day in days})
        summary = PackageSummary(
            first_date=all_days[0],
            last_date=all_days[-1],
            stops=len(builder.stop_ids),
            stops_outside_region=builder.stops_outside_region,
            routes=len(builder.route_ids),
            patterns=len(builder.patterns),
            trips_in_feed=builder.trips_in_feed,
            trips=len(builder.trip_dates),
            calendars=calendar_count,
            realtime_ids=sum(len(ids) for ids in builder.realtime_ids.values()),
        )
        write_meta(database, {
            **meta,
            "schema_version": str(SCHEMA_VERSION),
            "first_date": format_date(summary.first_date),
            "last_date": format_date(summary.last_date),
            "timezone": "Europe/Warsaw",
        })
        database.executescript(INDEXES)
        database.commit()
        database.execute("vacuum")
    finally:
        database.close()
    return summary
