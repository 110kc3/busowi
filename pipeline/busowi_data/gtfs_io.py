import csv
import io
import zipfile
from collections.abc import Iterable, Iterator
from datetime import date, timedelta


def has_table(feed: zipfile.ZipFile, name: str) -> bool:
    return name in feed.namelist()


def read_header(feed: zipfile.ZipFile, name: str) -> list[str]:
    if not has_table(feed, name):
        return []
    with feed.open(name) as raw:
        reader = csv.reader(io.TextIOWrapper(raw, "utf-8-sig", newline=""))
        return next(reader, [])


def read_rows(feed: zipfile.ZipFile, name: str) -> Iterator[dict[str, str]]:
    if not has_table(feed, name):
        return
    with feed.open(name) as raw:
        yield from csv.DictReader(io.TextIOWrapper(raw, "utf-8-sig", newline=""))


def write_table(
    feed: zipfile.ZipFile,
    name: str,
    columns: list[str],
    rows: Iterable[dict[str, str]],
) -> int:
    count = 0
    with feed.open(name, "w", force_zip64=True) as raw:
        text = io.TextIOWrapper(raw, "utf-8", newline="")
        writer = csv.DictWriter(text, fieldnames=columns, extrasaction="ignore", lineterminator="\n")
        writer.writeheader()
        for row in rows:
            writer.writerow(row)
            count += 1
        text.flush()
        text.detach()
    return count


def parse_date(value: str) -> date:
    return date(int(value[0:4]), int(value[4:6]), int(value[6:8]))


def format_date(value: date) -> str:
    return value.strftime("%Y%m%d")


def parse_time(value: str) -> int:
    hours, minutes, seconds = value.strip().split(":")
    return int(hours) * 3600 + int(minutes) * 60 + int(seconds)


WEEKDAY_COLUMNS = ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")


def service_dates(feed: zipfile.ZipFile) -> dict[str, set[date]]:
    services: dict[str, set[date]] = {}
    for row in read_rows(feed, "calendar.txt"):
        active = services.setdefault(row["service_id"], set())
        day = parse_date(row["start_date"])
        end = parse_date(row["end_date"])
        while day <= end:
            if row[WEEKDAY_COLUMNS[day.weekday()]].strip() == "1":
                active.add(day)
            day += timedelta(days=1)
    for row in read_rows(feed, "calendar_dates.txt"):
        active = services.setdefault(row["service_id"], set())
        day = parse_date(row["date"])
        if row["exception_type"].strip() == "1":
            active.add(day)
        else:
            active.discard(day)
    return services
