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
create index pattern_stops_by_stop on pattern_stops(stop, pattern);
create index trips_by_pattern on trips(pattern, start_time);
create index calendar_dates_by_date on calendar_dates(date, calendar);
create index trip_realtime_by_trip on trip_realtime(trip, date);
