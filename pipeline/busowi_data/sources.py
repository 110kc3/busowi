import json
import shutil
import time
import urllib.request
from dataclasses import dataclass
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path

from .merge import SourceFeed, version_from_filename

CKAN_PACKAGE_URL = (
    "https://otwartedane.metropoliagzm.pl/api/3/action/package_show"
    "?id=rozklady-jazdy-i-lokalizacja-przystankow-gtfs-wersja-rozszerzona"
)
MIRROR_URL = "https://mkuran.pl/gtfs/gzm.zip"
USER_AGENT = "busowi-data/1 (+https://github.com/110kc3/busowi)"
ATTEMPTS = 5
FIRST_RETRY_DELAY_SECONDS = 15
TIMEOUT_SECONDS = 120


@dataclass(frozen=True)
class Download:
    path: Path
    last_modified: datetime | None


def open_url(url: str):
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    return urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS)


def with_retries(action):
    for attempt in range(1, ATTEMPTS + 1):
        try:
            return action()
        except OSError:
            if attempt == ATTEMPTS:
                raise
            time.sleep(FIRST_RETRY_DELAY_SECONDS * 2 ** (attempt - 1))


def fetch_json(url: str) -> dict:
    def fetch() -> dict:
        with open_url(url) as response:
            return json.load(response)
    return with_retries(fetch)


def download(url: str, destination: Path) -> Download:
    def fetch() -> Download:
        with open_url(url) as response, destination.open("wb") as file:
            shutil.copyfileobj(response, file)
            header = response.headers.get("Last-Modified")
        return Download(destination, parsedate_to_datetime(header) if header else None)
    return with_retries(fetch)


def official_zip_urls(package: dict) -> list[str]:
    if not package.get("success"):
        raise ValueError("CKAN package_show did not succeed")
    urls = [
        resource["url"]
        for resource in package["result"]["resources"]
        if resource.get("url", "").lower().endswith(".zip")
    ]
    if not urls:
        raise ValueError("official dataset lists no zip files")
    return urls


def file_name(url: str) -> str:
    return url.rsplit("/", 1)[-1]


def newest_file_per_version(urls: list[str]) -> list[str]:
    newest: dict[int, str] = {}
    for url in sorted(urls, key=lambda url: file_name(url).lower()):
        newest[version_from_filename(file_name(url))] = url
    return list(newest.values())


def download_official(directory: Path) -> list[SourceFeed]:
    directory.mkdir(parents=True, exist_ok=True)
    feeds = []
    for url in newest_file_per_version(official_zip_urls(fetch_json(CKAN_PACKAGE_URL))):
        name = file_name(url)
        download(url, directory / name)
        feeds.append(SourceFeed(version_from_filename(name), directory / name))
    return feeds


def download_mirror(directory: Path) -> Download:
    directory.mkdir(parents=True, exist_ok=True)
    return download(MIRROR_URL, directory / "gzm.zip")


def age_in_days(moment: datetime | None, now: datetime | None = None) -> float | None:
    if moment is None:
        return None
    now = now or datetime.now(timezone.utc)
    return (now - moment).total_seconds() / 86400
