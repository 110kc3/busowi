import argparse
import dataclasses
import gzip
import hashlib
import json
import os
import re
import shutil
import sys
import zipfile
from dataclasses import dataclass, field
from datetime import date, datetime, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

from .gtfs_io import format_date, read_rows
from .merge import merge_feeds
from .package import SCHEMA_VERSION, PackageSummary, build_package
from .sources import age_in_days, download_mirror, download_official
from .validate import ValidationFailed, ValidationResult, run_validator

MAX_MIRROR_AGE_DAYS = 2
MIN_REMAINING_DAYS = 5
ATTRIBUTION = (
    "Timetable data: Zarząd Transportu Metropolitalnego (ZTM), CC BY 4.0. "
    "Unofficial app, not affiliated with ZTM."
)


@dataclass
class BuildContext:
    work: Path
    validator: Path
    today: date
    alerts: list[str] = field(default_factory=list)


@dataclass(frozen=True)
class ValidatedFeed:
    path: Path
    source: str
    feed_version: str
    validation: ValidationResult


def safe_name(value: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]+", "-", value).strip("-")


def validated(context: BuildContext, feed: Path, label: str) -> ValidationResult:
    result = run_validator(context.validator, feed, context.work / "validation" / label)
    if not result.passed:
        raise ValidationFailed(result)
    return result


def official_feed(context: BuildContext) -> ValidatedFeed:
    sources = download_official(context.work / "official")
    merged = context.work / "official-merged.zip"
    summary = merge_feeds(sources, merged)
    if summary.dropped_versions:
        context.alerts.append(f"Official feeds fully superseded by newer versions: {summary.dropped_versions}")
    return ValidatedFeed(merged, "official", summary.feed_version, validated(context, merged, "official"))


def mirror_feed_version(feed: Path) -> str:
    with zipfile.ZipFile(feed) as archive:
        info = next(read_rows(archive, "feed_info.txt"), {})
    return f"mirror-{info.get('feed_version') or 'unknown'}"


def mirror_feed(context: BuildContext) -> ValidatedFeed:
    downloaded = download_mirror(context.work / "mirror")
    age = age_in_days(downloaded.last_modified)
    if age is None or age > MAX_MIRROR_AGE_DAYS:
        described = "unknown" if age is None else f"{age:.1f} days"
        context.alerts.append(f"Mirror feed is stale: last modified {described} ago.")
    return ValidatedFeed(
        downloaded.path, "mirror", mirror_feed_version(downloaded.path),
        validated(context, downloaded.path, "mirror"),
    )


def choose_feed(context: BuildContext, source: str) -> ValidatedFeed:
    if source == "mirror":
        return mirror_feed(context)
    try:
        return official_feed(context)
    except Exception as error:
        if source == "official":
            raise
        context.alerts.append(f"Official feed failed, used the mkuran.pl mirror instead: {error}")
        return mirror_feed(context)


def check_coverage(context: BuildContext, summary: PackageSummary) -> None:
    if not summary.first_date <= context.today <= summary.last_date:
        raise ValueError(
            f"package covers {summary.first_date}..{summary.last_date}, which excludes {context.today}"
        )
    remaining = (summary.last_date - context.today).days
    if remaining < MIN_REMAINING_DAYS:
        context.alerts.append(f"Package covers only {remaining} more days (until {summary.last_date}).")


def gzip_file(source: Path, destination: Path) -> None:
    with source.open("rb") as raw, gzip.GzipFile(destination, "wb", compresslevel=9, mtime=0) as packed:
        shutil.copyfileobj(raw, packed)


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as file:
        for chunk in iter(lambda: file.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def json_ready(value):
    if isinstance(value, date):
        return format_date(value)
    raise TypeError(f"cannot serialise {type(value)}")


def build(context: BuildContext, source: str, output: Path) -> dict:
    feed = choose_feed(context, source)
    built_at = datetime.now(timezone.utc).replace(microsecond=0).isoformat()
    database = context.work / "package.sqlite"
    summary = build_package(feed.path, database, {
        "feed_version": feed.feed_version,
        "source": feed.source,
        "built_at": built_at,
        "attribution": ATTRIBUTION,
    }, realtime_from=context.today)
    check_coverage(context, summary)
    if summary.stops_outside_region:
        context.alerts.append(f"{summary.stops_outside_region} stops have coordinates outside the GZM region.")
    output.mkdir(parents=True, exist_ok=True)
    package_name = f"busowi-data-{safe_name(feed.feed_version)}.sqlite.gz"
    gzip_file(database, output / package_name)
    manifest = {
        "schema_version": SCHEMA_VERSION,
        "feed_version": feed.feed_version,
        "source": feed.source,
        "built_at": built_at,
        "first_date": summary.first_date,
        "last_date": summary.last_date,
        "package": {
            "file": package_name,
            "bytes": (output / package_name).stat().st_size,
            "uncompressed_bytes": database.stat().st_size,
            "sha256": sha256_of(output / package_name),
        },
        "counts": {
            key: value
            for key, value in dataclasses.asdict(summary).items()
            if key not in ("first_date", "last_date")
        },
        "validation": dataclasses.asdict(feed.validation),
        "alerts": context.alerts,
        "attribution": ATTRIBUTION,
    }
    (output / "manifest.json").write_text(
        json.dumps(manifest, default=json_ready, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    return manifest


def alert_markdown(alerts: list[str]) -> str:
    return "".join(f"- {alert}\n" for alert in alerts)


def write_step_summary(manifest: dict) -> None:
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if not summary_path:
        return
    with open(summary_path, "a", encoding="utf-8") as summary:
        summary.write(f"## Data package {manifest['feed_version']}\n\n")
        summary.write(f"- Source: {manifest['source']}\n")
        summary.write(f"- Dates: {manifest['first_date']} to {manifest['last_date']}\n")
        summary.write(f"- Package: {manifest['package']['file']} ({manifest['package']['bytes']} bytes)\n")
        summary.write(f"- Trips: {manifest['counts']['trips']} (feed: {manifest['counts']['trips_in_feed']})\n")
        if manifest["alerts"]:
            summary.write("\n### Alerts\n\n" + alert_markdown(manifest["alerts"]))


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(prog="busowi_data", description="Build the busowi offline data package.")
    parser.add_argument("--work", type=Path, default=Path("work"))
    parser.add_argument("--output", type=Path, default=None)
    parser.add_argument("--validator", type=Path, required=True)
    parser.add_argument("--source", choices=["auto", "official", "mirror"], default="auto")
    parser.add_argument("--today", type=date.fromisoformat, default=None)
    return parser.parse_args(argv)


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    args.work.mkdir(parents=True, exist_ok=True)
    output = args.output or args.work / "out"
    context = BuildContext(args.work, args.validator, args.today or datetime.now(ZoneInfo("Europe/Warsaw")).date())
    manifest = build(context, args.source, output)
    (output / "alerts.md").write_text(alert_markdown(context.alerts), encoding="utf-8")
    write_step_summary(manifest)
    print(json.dumps({key: manifest[key] for key in ("feed_version", "source", "alerts")}, default=json_ready))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
