"""The last good answer of each source, kept in a small file of this computer."""

import json
import os
from dataclasses import asdict
from datetime import date, datetime, timedelta
from decimal import Decimal
from functools import partial
from pathlib import Path

from logic import news

MAX_AGE = timedelta(minutes=15)
RETRY = timedelta(minutes=5)
_FEEDS = {
    "rent": (news.RENT_URL, news.parse_news),
    "official": (news.OFFICIAL_URL, news.parse_official),
    "euribor_news": (news.EURIBOR_NEWS_URL, news.parse_news),
    **{key: (url, partial(news.parse_publisher, source=name))
       for key, (name, url) in news.PUBLISHERS.items()},
    **{f"euribor{m}": (url, news.parse_euribor) for m, url in news.EURIBOR_URLS.items()},
}
KEYS = tuple(_FEEDS)
_ACCUMULATE = ("official", *news.PUBLISHERS)


def _default_path() -> Path:
    folder = os.environ.get("FLET_APP_STORAGE_DATA")
    return (Path(folder) if folder else Path.home() / ".bastion") / "news.json"


def _encode(key: str, value: list) -> list:
    if key.startswith("euribor") and key != "euribor_news":
        return [[month, str(rate)] for month, rate in value]
    return [{**asdict(h), "day": h.day.isoformat() if h.day else None} for h in value]


def _decode(key: str, rows: list) -> list:
    if key.startswith("euribor") and key != "euribor_news":
        return [(month, Decimal(rate)) for month, rate in rows]
    return [news.Headline(r["title"], r["source"],
                          date.fromisoformat(r["day"]) if r["day"] else None, r["link"],
                          news.safe_image(r.get("image", "")))
            for r in rows]


class Store:
    def __init__(self, path: Path | None = None, fetch=news.fetch):
        self.path = path or _default_path()
        self.fetch = fetch
        self.failed: set[str] = set()
        self._tried: dict[str, datetime] = {}
        self._kept: dict[str, tuple[datetime, list]] = {}
        try:
            for key, row in json.loads(self.path.read_text(encoding="utf-8")).items():
                if key in _FEEDS:
                    self._kept[key] = (datetime.fromisoformat(row["at"]),
                                       _decode(key, row["rows"]))
        except (OSError, ValueError, KeyError, TypeError, AttributeError, ArithmeticError):
            self._kept = {}

    def value(self, key: str) -> list:
        return self._kept.get(key, (None, []))[1]

    def fetched(self, key: str) -> datetime | None:
        return self._kept.get(key, (None, []))[0]

    def stale(self, key: str, now: datetime | None = None) -> bool:
        tried = self._tried.get(key)
        if key in self.failed and tried and (now or datetime.now()) - tried < RETRY:
            return False  # do not hammer a source that just failed
        at = self.fetched(key)
        return at is None or not timedelta(0) <= (now or datetime.now()) - at < MAX_AGE

    def refresh(self, key: str) -> None:
        """Blocking. On failure the last good value stays and ``failed`` says so."""
        url, parse = _FEEDS[key]
        self._tried[key] = datetime.now()
        try:
            value = parse(self.fetch(url))
        except Exception:  # any trouble outside: keep what we had
            self.failed.add(key)
            return
        if key in _ACCUMULATE:
            # These feeds only hold the latest items: keep the earlier finds too.
            value = news.newest(value + self.value(key))
        self.failed.discard(key)
        self._kept[key] = (datetime.now(), value)
        self._save()

    def refresh_stale(self) -> None:
        for key in KEYS:
            if self.stale(key):
                self.refresh(key)

    def _save(self) -> None:
        rows = {k: {"at": at.isoformat(), "rows": _encode(k, v)}
                for k, (at, v) in self._kept.items()}
        try:
            self.path.parent.mkdir(parents=True, exist_ok=True)
            partial = self.path.with_suffix(".tmp")
            partial.write_text(json.dumps(rows), encoding="utf-8")
            partial.replace(self.path)
        except OSError:
            pass  # still kept in memory
