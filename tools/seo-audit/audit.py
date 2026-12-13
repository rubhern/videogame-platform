#!/usr/bin/env python3
"""Collect Gameómetro's monthly SEO audit data into a local JSON file.

Read-only. Sources: the public sitemap and pages, Search Console Search Analytics for
the last settled 28 days, and the URL Inspection API for a bounded, month-seeded sample
of sitemap URLs. The output stays outside the repository; the `seo-monthly-audit` skill
interprets it. Standard library only.

Authentication reuses the visibility collector's: the operator's gcloud session mints
a 15-minute token for the same read-only service account, limited to the
`webmasters.readonly` scope. No key file is used.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import sys
import urllib.parse
from dataclasses import dataclass
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "visibility-report"))

from collect import (  # noqa: E402
    AGGREGATE_ONLY_GROUPS,
    DEFAULT_ORIGIN,
    DEFAULT_REPORT_DIR,
    DEFAULT_SITE,
    SEARCH_DATA_DELAY_DAYS,
    Client,
    ConfigError,
    HttpError,
    Transport,
    _section,
    _totals,
    group_of,
    mint_token,
    path_of,
    urllib_transport,
)

SCHEMA = 1
SCOPES = ("https://www.googleapis.com/auth/webmasters.readonly",)
WINDOW_DAYS = 28
SAMPLE_PER_PARTITION = 3
MAX_INSPECTIONS = 80  # far below the URL Inspection quota of 2,000 a day per property
SEARCH_PAGE_ROWS = 25_000
SEARCH_QUERY_ROWS = 5_000
STRIKING_MIN_POSITION = 8.0
STRIKING_MAX_POSITION = 20.0
TOP_ROWS = 50
MAX_ISSUES = 10

_LOC = re.compile(r"<loc>([^<]+)</loc>")
_TITLE = re.compile(r"<title[^>]*>(.*?)</title>", re.IGNORECASE | re.DOTALL)
_CANONICAL = re.compile(r'<link[^>]+rel="canonical"[^>]+href="([^"]+)"', re.IGNORECASE)
_ROBOTS_META = re.compile(r'<meta[^>]+name="robots"[^>]+content="([^"]+)"', re.IGNORECASE)
_DESCRIPTION = re.compile(r'<meta[^>]+name="description"[^>]+content="([^"]*)"', re.IGNORECASE)
_OG_IMAGE = re.compile(r'<meta[^>]+property="og:image"[^>]+content="([^"]+)"', re.IGNORECASE)
_LANG = re.compile(r"<html[^>]*\blang=\"([^\"]+)\"", re.IGNORECASE)
_JSON_LD = re.compile(r'<script[^>]+type="application/ld\+json"', re.IGNORECASE)


@dataclass(frozen=True)
class Window:
    start: dt.date
    end: dt.date

    @property
    def previous(self) -> "Window":
        return Window(self.start - dt.timedelta(days=WINDOW_DAYS), self.end - dt.timedelta(days=WINDOW_DAYS))

    def as_dict(self) -> dict:
        return {"start": self.start.isoformat(), "end": self.end.isoformat()}


def settled_window(today: dt.date) -> Window:
    """The 28 days ending on the latest day with settled Search Console data."""
    end = today - dt.timedelta(days=SEARCH_DATA_DELAY_DAYS)
    return Window(end - dt.timedelta(days=WINDOW_DAYS - 1), end)


def parse_month(label: str) -> str:
    if not re.fullmatch(r"\d{4}-(0[1-9]|1[0-2])", label):
        raise ConfigError(f"month must look like 2026-12, not {label!r}")
    return label


# ---------------------------------------------------------------------------
# Sitemap and sample


def sample_positions(month: str, partition: str, size: int, count: int = SAMPLE_PER_PARTITION) -> list[int]:
    """Deterministic positions for a month and partition, so each month audits other pages."""
    if size <= 0:
        return []
    positions = set()
    attempt = 0
    while len(positions) < min(count, size) and attempt < count * 10:
        digest = hashlib.sha256(f"{month}:{partition}:{attempt}".encode()).hexdigest()
        positions.add(int(digest, 16) % size)
        attempt += 1
    return sorted(positions)


def sitemap(client: Client, origin: str, month: str) -> dict:
    index = client.fetch(origin + "/sitemap.xml")
    if index.status != 200:
        raise ValueError(f"sitemap index returned HTTP {index.status}")
    partitions = []
    sample: list[str] = []
    for child in _LOC.findall(index.text()):
        response = client.fetch(child, timeout=60.0)
        urls = _LOC.findall(response.text()) if response.status == 200 else []
        groups: dict[str, int] = {}
        for url in urls:
            groups[group_of(url)] = groups.get(group_of(url), 0) + 1
        partitions.append({"sitemap": path_of(child), "status": response.status, "urls": len(urls), "groups": groups})
        if child.endswith("/pages.xml"):
            sample.extend(urls)
        else:
            sample.extend(urls[position] for position in sample_positions(month, path_of(child), len(urls)))
    totals: dict[str, int] = {}
    for partition in partitions:
        for group, count in partition["groups"].items():
            totals[group] = totals.get(group, 0) + count
    return {
        "partitions": partitions,
        "urls_by_group": dict(sorted(totals.items())),
        "urls_total": sum(totals.values()),
        "sample": [path_of(url) for url in sample],
    }


# ---------------------------------------------------------------------------
# Public pages


def _first(pattern: re.Pattern, text: str) -> str | None:
    match = pattern.search(text)
    return match.group(1).strip() if match else None


def page_check(client: Client, origin: str, path: str) -> dict:
    response = client.fetch(origin + path)
    text = response.text() if response.status == 200 else ""
    title = _first(_TITLE, text)
    description = _first(_DESCRIPTION, text)
    canonical = _first(_CANONICAL, text)
    return {
        "page": path,
        "group": group_of(path),
        "status": response.status,
        "location": response.headers.get("location"),
        "canonical": path_of(canonical) if canonical else None,
        "canonical_is_self": (path_of(canonical) == path) if canonical else None,
        "robots_meta": _first(_ROBOTS_META, text),
        "title": title,
        "title_length": len(title) if title else 0,
        "description": description,
        "description_length": len(description) if description else 0,
        "og_image": bool(_first(_OG_IMAGE, text)),
        "lang": _first(_LANG, text),
        "json_ld_in_html": bool(_JSON_LD.search(text)),
    }


def pages(client: Client, origin: str, sample: list[str]) -> dict:
    checks = [page_check(client, origin, path) for path in sample]
    titles: dict[str, list[str]] = {}
    descriptions: dict[str, list[str]] = {}
    for check in checks:
        if check["title"]:
            titles.setdefault(check["title"], []).append(check["page"])
        if check["description"]:
            descriptions.setdefault(check["description"], []).append(check["page"])
    return {
        "pages": checks,
        "duplicate_titles": [paths for paths in titles.values() if len(paths) > 1],
        "duplicate_descriptions": [paths for paths in descriptions.values() if len(paths) > 1],
    }


# ---------------------------------------------------------------------------
# Search Console


def _site_url(site: str, suffix: str) -> str:
    return f"https://searchconsole.googleapis.com/webmasters/v3/sites/{urllib.parse.quote(site, safe='')}/{suffix}"


def _rows(client: Client, site: str, window: Window, dimensions: list[str], limit: int) -> list[dict]:
    payload = {
        "startDate": window.start.isoformat(),
        "endDate": window.end.isoformat(),
        "dimensions": dimensions,
        "rowLimit": limit,
        "dataState": "final",
    }
    return client.call("POST", _site_url(site, "searchAnalytics/query"), payload=payload).get("rows", [])


def _pages_by_group(rows: list[dict]) -> dict:
    groups: dict[str, int] = {}
    for row in rows:
        group = group_of(row["keys"][0])
        groups[group] = groups.get(group, 0) + 1
    return dict(sorted(groups.items()))


def search(client: Client, site: str, window: Window) -> dict:
    current_pages = _rows(client, site, window, ["page"], SEARCH_PAGE_ROWS)
    previous_pages = _rows(client, site, window.previous, ["page"], SEARCH_PAGE_ROWS)
    queries = _rows(client, site, window, ["query"], SEARCH_QUERY_ROWS)
    striking = [
        {"query": row["keys"][0], **_totals([row])}
        for row in queries
        if STRIKING_MIN_POSITION <= row.get("position", 0) <= STRIKING_MAX_POSITION
    ]
    striking.sort(key=lambda row: (-row["impressions"], row["query"]))
    listable = [
        {"page": path_of(row["keys"][0]), "group": group_of(row["keys"][0]), **_totals([row])}
        for row in current_pages
        if group_of(row["keys"][0]) not in AGGREGATE_ONLY_GROUPS
    ]
    listable.sort(key=lambda row: (-row["impressions"], row["page"]))
    return {
        "totals": {
            "current": _totals(_rows(client, site, window, [], 1)),
            "previous": _totals(_rows(client, site, window.previous, [], 1)),
        },
        "pages_with_impressions": {
            "current": _pages_by_group(current_pages),
            "previous": _pages_by_group(previous_pages),
        },
        "pages_truncated": len(current_pages) >= SEARCH_PAGE_ROWS or len(previous_pages) >= SEARCH_PAGE_ROWS,
        "striking_distance_queries": striking[:TOP_ROWS],
        "top_pages_by_impressions": listable[:TOP_ROWS],
    }


def _inspect(client: Client, site: str, origin: str, path: str) -> dict:
    endpoint = "https://searchconsole.googleapis.com/v1/urlInspection/index:inspect"
    try:
        result = client.call("POST", endpoint, payload={"inspectionUrl": origin + path, "siteUrl": site})
    except HttpError as error:
        return {"page": path, "error": str(error)}
    inspection = result.get("inspectionResult", {})
    index = inspection.get("indexStatusResult", {})
    rich = inspection.get("richResultsResult", {})
    host = urllib.parse.urlsplit(origin).hostname
    referring = index.get("referringUrls", [])
    issues = [
        issue.get("issueMessage")
        for item in rich.get("detectedItems", [])
        for entry in item.get("items", [])
        for issue in entry.get("issues", [])
    ]
    return {
        "page": path,
        "group": group_of(path),
        "verdict": index.get("verdict"),
        "coverage_state": index.get("coverageState"),
        "indexing_state": index.get("indexingState"),
        "page_fetch_state": index.get("pageFetchState"),
        "last_crawl_time": index.get("lastCrawlTime"),
        "google_canonical": path_of(index["googleCanonical"]) if index.get("googleCanonical") else None,
        "user_canonical": path_of(index["userCanonical"]) if index.get("userCanonical") else None,
        "referring_urls": len(referring),
        "referring_internal": sum(1 for url in referring if urllib.parse.urlsplit(url).hostname == host),
        # Google omits the sitemap list on many results; a "Submitted …" state also means it read the URL there.
        "in_sitemap": bool(index.get("sitemap")) or (index.get("coverageState") or "").startswith("Submitted"),
        "rich_results_verdict": rich.get("verdict"),
        "rich_result_types": sorted({item.get("richResultType") for item in rich.get("detectedItems", []) if item.get("richResultType")}),
        "rich_result_issues": issues[:MAX_ISSUES],
    }


def inspection(client: Client, site: str, origin: str, sample: list[str], limit: int) -> dict:
    results = [_inspect(client, site, origin, path) for path in sample[:limit]]
    if results and all("error" in result for result in results):
        raise ValueError(f"every URL inspection failed; first: {results[0]['error']}")
    summary: dict[str, dict[str, int]] = {}
    for result in results:
        if "error" in result:
            continue
        group = summary.setdefault(result["group"], {})
        state = result["coverage_state"] or "unknown"
        group[state] = group.get(state, 0) + 1
    return {
        "inspected": len(results),
        "sample_size": len(sample),
        "coverage_by_group": summary,
        "inspections": results,
    }


# ---------------------------------------------------------------------------
# Orchestration


@dataclass(frozen=True)
class Settings:
    service_account: str | None
    site: str
    origin: str
    report_dir: Path
    month: str
    window: Window
    max_inspections: int


def audit(settings: Settings, transport: Transport, token: str | None, now: dt.datetime) -> dict:
    authed = Client(transport, token)
    public = Client(transport)

    def requires_token() -> None:
        if not token:
            raise ConfigError("VISIBILITY_SERVICE_ACCOUNT is not set")

    site_map = _section("sitemap", lambda: sitemap(public, settings.origin, settings.month))
    sample = site_map.get("data", {}).get("sample", [])

    def run_search() -> dict:
        requires_token()
        return search(authed, settings.site, settings.window)

    def run_inspection() -> dict:
        requires_token()
        if not sample:
            raise ValueError("no sample: the sitemap section failed")
        return inspection(authed, settings.site, settings.origin, sample, settings.max_inspections)

    def run_pages() -> dict:
        if not sample:
            raise ValueError("no sample: the sitemap section failed")
        return pages(public, settings.origin, sample)

    return {
        "schema": SCHEMA,
        "generated_at": now.isoformat(timespec="seconds"),
        "month": settings.month,
        "site": settings.site,
        "origin": settings.origin,
        "window": settings.window.as_dict(),
        "previous_window": settings.window.previous.as_dict(),
        "sections": {
            "sitemap": site_map,
            "pages": _section("pages", run_pages),
            "search": _section("search", run_search),
            "inspection": _section("inspection", run_inspection),
        },
    }


def parse_settings(argv: list[str], environ: dict[str, str], today: dt.date) -> Settings:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--month", help="audit label and sample seed, for example 2026-12 (default: this month)")
    parser.add_argument("--report-dir", help=f"output directory (default: {DEFAULT_REPORT_DIR})")
    parser.add_argument("--max-inspections", type=int, default=MAX_INSPECTIONS, help="URL Inspection calls at most")
    arguments = parser.parse_args(argv)
    if not 0 <= arguments.max_inspections <= MAX_INSPECTIONS:
        raise ConfigError(f"--max-inspections must be between 0 and {MAX_INSPECTIONS}")
    report_dir = arguments.report_dir or environ.get("VISIBILITY_REPORT_DIR") or str(DEFAULT_REPORT_DIR)
    return Settings(
        service_account=environ.get("VISIBILITY_SERVICE_ACCOUNT") or None,
        site=environ.get("VISIBILITY_SITE") or DEFAULT_SITE,
        origin=(environ.get("VISIBILITY_ORIGIN") or DEFAULT_ORIGIN).rstrip("/"),
        report_dir=Path(report_dir).expanduser(),
        month=parse_month(arguments.month) if arguments.month else today.strftime("%Y-%m"),
        window=settled_window(today),
        max_inspections=arguments.max_inspections,
    )


def main(argv: list[str] | None = None) -> int:
    now = dt.datetime.now(dt.timezone.utc)
    try:
        settings = parse_settings(sys.argv[1:] if argv is None else argv, dict(os.environ), now.date())
        if settings.report_dir.resolve().is_relative_to(Path(__file__).resolve().parents[2]):
            raise ConfigError("the report directory must be outside the repository: its figures are private")
        token = mint_token(settings.service_account, urllib_transport, scopes=SCOPES) if settings.service_account else None
    except ConfigError as error:
        print(f"seo-audit: {error}", file=sys.stderr)
        return 2
    report = audit(settings, urllib_transport, token, now)
    settings.report_dir.mkdir(parents=True, exist_ok=True)
    target = settings.report_dir / f"{settings.month}-seo.json"
    target.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    for name, section in report["sections"].items():
        detail = section.get("error") or section.get("reason") or ""
        print(f"{name:11} {section['status']:8} {detail}")
    print(f"written {target}")
    return 1 if any(section["status"] == "error" for section in report["sections"].values()) else 0


if __name__ == "__main__":
    sys.exit(main())
