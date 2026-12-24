#!/usr/bin/env python3
"""Collect one week of Gameómetro visibility data into a local JSON file.

Read-only. Sources: Google Search Console, Google Analytics 4 (Data API), PageSpeed
Insights and anonymous requests to the public site. The output stays outside the
repository; the `visibility-report` skill interprets it. Standard library only.

Authentication: the operator's gcloud user session mints a short-lived token for a
read-only service account through the IAM Credentials API, limited to the
`webmasters.readonly` and `analytics.readonly` scopes. No key file is used.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

SCHEMA = 1
SCOPES = (
    "https://www.googleapis.com/auth/webmasters.readonly",
    "https://www.googleapis.com/auth/analytics.readonly",
)
DEFAULT_SITE = "sc-domain:gameometro.com"
DEFAULT_ORIGIN = "https://gameometro.com"
DEFAULT_REPORT_DIR = Path.home() / ".local/share/gameometro/visibility-report"
FIXED_PATHS = ("/", "/lanzamientos", "/topometro", "/plataformas")
LEGAL_PATHS = ("/condiciones", "/aviso-legal", "/privacidad", "/cookies")
PAGESPEED_PATHS = ("/", "/lanzamientos", "/topometro")
GAME_SAMPLE = 3
TOP_QUERIES = 50
TOP_PAGES = 25
SEARCH_PAGE_ROWS = 25_000  # one Search Analytics request; the output flags truncation
GA4_PAGE_ROWS = 10_000
SOURCE_ROWS = 25
EVENT_ROWS = 100
SEARCH_DATA_DELAY_DAYS = 3  # Search Console figures settle after about two to three days

GROUP_PREFIXES = (
    ("/games/", "game"),
    ("/plataformas/", "platform"),
    ("/lanzamientos", "releases"),
    ("/topometro", "topometro"),
    ("/u/", "public_profile"),
    ("/search", "search"),
    ("/administracion", "admin"),
    ("/mis-", "personal"),
    ("/mi-perfil", "personal"),
    ("/bienvenida", "personal"),
)
GROUP_EXACT = {
    "/": "home",
    "/plataformas": "platforms_index",
    "/sobre-gameometro": "info",
    "/contacto": "info",
    "/privacidad": "info",
    "/condiciones": "info",
    "/aviso-legal": "info",
    "/cookies": "info",
}
# Groups whose individual paths never leave the aggregate (aliases, personal routes).
AGGREGATE_ONLY_GROUPS = {"public_profile", "personal", "admin", "search"}


class ConfigError(Exception):
    """A missing tool, setting or permission that stops the whole run."""


class HttpError(Exception):
    def __init__(self, status: int, message: str):
        super().__init__(f"HTTP {status}: {message}")
        self.status = status


@dataclass(frozen=True)
class Response:
    status: int
    headers: dict[str, str]
    body: bytes

    def json(self) -> dict:
        return json.loads(self.body.decode("utf-8") or "{}")

    def text(self) -> str:
        return self.body.decode("utf-8", errors="replace")


Transport = Callable[[str, str, dict[str, str], bytes | None, float], Response]


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):  # noqa: D401 - urllib hook
        return None


_OPENER = urllib.request.build_opener(_NoRedirect)


def urllib_transport(method: str, url: str, headers: dict[str, str], body: bytes | None, timeout: float) -> Response:
    """Real network transport. Redirects are returned, never followed."""
    request = urllib.request.Request(url, data=body, method=method, headers=headers)
    try:
        with _OPENER.open(request, timeout=timeout) as response:
            return Response(response.status, {k.lower(): v for k, v in response.headers.items()}, response.read())
    except urllib.error.HTTPError as error:
        return Response(error.code, {k.lower(): v for k, v in (error.headers or {}).items()}, error.read() or b"")


def _error_message(response: Response) -> str:
    try:
        payload = response.json()
    except (ValueError, UnicodeDecodeError):
        return response.text()[:200]
    error = payload.get("error")
    if isinstance(error, dict):
        return str(error.get("message") or error.get("status") or error)[:300]
    return str(error or payload)[:300]


class Client:
    def __init__(self, transport: Transport, token: str | None = None):
        self._transport = transport
        self._token = token

    def call(self, method: str, url: str, *, payload: dict | None = None, auth: bool = True, timeout: float = 60.0) -> dict:
        headers = {"Accept": "application/json"}
        body = None
        if payload is not None:
            headers["Content-Type"] = "application/json"
            body = json.dumps(payload).encode("utf-8")
        if auth:
            if not self._token:
                raise ConfigError("no access token: run with a service account")
            headers["Authorization"] = f"Bearer {self._token}"
        response = self._transport(method, url, headers, body, timeout)
        if response.status >= 400:
            raise HttpError(response.status, _error_message(response))
        return response.json()

    def fetch(self, url: str, timeout: float = 20.0) -> Response:
        return self._transport("GET", url, {"User-Agent": "gameometro-visibility-report"}, None, timeout)


# ---------------------------------------------------------------------------
# Authentication


def mint_token(
    service_account: str, transport: Transport, run: Callable = subprocess.run, scopes: tuple[str, ...] = SCOPES
) -> str:
    """Return a 15-minute token for the service account, limited to `scopes`. Never logged."""
    if shutil.which("gcloud") is None and run is subprocess.run:
        raise ConfigError("gcloud CLI not found: install it and run `gcloud auth login`")
    result = run(["gcloud", "auth", "print-access-token"], capture_output=True, text=True, check=False)
    user_token = (result.stdout or "").strip()
    if result.returncode != 0 or not user_token:
        raise ConfigError("no gcloud user session: run `gcloud auth login`")
    url = (
        "https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts/"
        f"{urllib.parse.quote(service_account)}:generateAccessToken"
    )
    try:
        payload = Client(transport, user_token).call("POST", url, payload={"scope": list(scopes), "lifetime": "900s"})
    except HttpError as error:
        raise ConfigError(
            f"cannot impersonate {service_account} ({error}). Check the account name, that the IAM "
            "Credentials API is enabled and that your user has roles/iam.serviceAccountTokenCreator on it"
        ) from None
    token = payload.get("accessToken")
    if not token:
        raise ConfigError("the IAM Credentials API returned no access token")
    return token


# ---------------------------------------------------------------------------
# Time window


@dataclass(frozen=True)
class Week:
    start: dt.date
    end: dt.date

    @property
    def label(self) -> str:
        year, week, _ = self.start.isocalendar()
        return f"{year}-W{week:02d}"

    @property
    def previous(self) -> "Week":
        return Week(self.start - dt.timedelta(days=7), self.end - dt.timedelta(days=7))

    def as_dict(self) -> dict:
        return {"label": self.label, "start": self.start.isoformat(), "end": self.end.isoformat()}


def parse_week(label: str) -> Week:
    match = re.fullmatch(r"(\d{4})-W(\d{2})", label)
    if not match:
        raise ConfigError(f"week must look like 2026-W48, not {label!r}")
    start = dt.date.fromisocalendar(int(match[1]), int(match[2]), 1)
    return Week(start, start + dt.timedelta(days=6))


def latest_complete_week(today: dt.date) -> Week:
    """The latest Monday–Sunday week whose Sunday is old enough for settled Search data."""
    settled = today - dt.timedelta(days=SEARCH_DATA_DELAY_DAYS)
    end = settled - dt.timedelta(days=(settled.isoweekday() % 7))
    return Week(end - dt.timedelta(days=6), end)


# ---------------------------------------------------------------------------
# Shared helpers


def path_of(url_or_path: str) -> str:
    path = urllib.parse.urlsplit(url_or_path).path or "/"
    return path if path == "/" else path.rstrip("/")


def group_of(url_or_path: str) -> str:
    path = path_of(url_or_path)
    if path in GROUP_EXACT:
        return GROUP_EXACT[path]
    for prefix, group in GROUP_PREFIXES:
        if path.startswith(prefix):
            return group
    return "other"


def _ratio(numerator: float, denominator: float) -> float | None:
    return round(numerator / denominator, 4) if denominator else None


def _require_one_success(results: list[dict], what: str) -> list[dict]:
    """A section whose every request failed is an error, not an empty success."""
    if results and all("error" in result for result in results):
        raise ValueError(f"every {what} request failed; first: {results[0]['error']}")
    return results


def _section(name: str, function: Callable[[], dict]) -> dict:
    try:
        return {"status": "ok", "data": function()}
    except ConfigError as error:
        return {"status": "skipped", "reason": str(error)}
    except (HttpError, OSError, ValueError, KeyError) as error:
        return {"status": "error", "error": f"{type(error).__name__}: {error}"}


# ---------------------------------------------------------------------------
# Search Console


def _search_rows(
    client: Client, site: str, week: Week, dimensions: list[str], limit: int, *, query_pattern: str | None = None
) -> list[dict]:
    url = f"https://searchconsole.googleapis.com/webmasters/v3/sites/{urllib.parse.quote(site, safe='')}/searchAnalytics/query"
    payload = {
        "startDate": week.start.isoformat(),
        "endDate": week.end.isoformat(),
        "dimensions": dimensions,
        "rowLimit": limit,
        "dataState": "final",
    }
    if query_pattern:
        payload["dimensionFilterGroups"] = [
            {"filters": [{"dimension": "query", "operator": "includingRegex", "expression": query_pattern}]}
        ]
    return client.call("POST", url, payload=payload).get("rows", [])


def _brand_queries(client: Client, site: str, week: Week) -> dict:
    # Search Console can omit low-volume queries. Keep missing values distinct from zero clicks.
    rows = _search_rows(client, site, week, ["query"], 2, query_pattern="^game[oó]metro$")
    reported = {row["keys"][0]: _totals([row]) for row in rows}
    return {name: reported.get(name) for name in ("gameometro", "gameómetro")}


def _totals(rows: list[dict]) -> dict:
    clicks = sum(row.get("clicks", 0) for row in rows)
    impressions = sum(row.get("impressions", 0) for row in rows)
    weighted = sum(row.get("position", 0) * row.get("impressions", 0) for row in rows)
    return {
        "clicks": clicks,
        "impressions": impressions,
        "ctr": _ratio(clicks, impressions),
        "position": round(weighted / impressions, 2) if impressions else None,
    }


def _by_group(rows: list[dict]) -> dict:
    groups: dict[str, list[dict]] = {}
    for row in rows:
        groups.setdefault(group_of(row["keys"][0]), []).append(row)
    return {name: _totals(members) for name, members in sorted(groups.items())}


def search_console(client: Client, site: str, week: Week) -> dict:
    current_total = _search_rows(client, site, week, [], 1)
    previous_total = _search_rows(client, site, week.previous, [], 1)
    current_pages = _search_rows(client, site, week, ["page"], SEARCH_PAGE_ROWS)
    previous_pages = _search_rows(client, site, week.previous, ["page"], SEARCH_PAGE_ROWS)
    queries = _search_rows(client, site, week, ["query"], TOP_QUERIES)
    by_path: dict[str, list[dict]] = {}
    for row in current_pages:
        if group_of(row["keys"][0]) not in AGGREGATE_ONLY_GROUPS:
            by_path.setdefault(path_of(row["keys"][0]), []).append(row)
    listable = [{"page": path, **_totals(rows)} for path, rows in by_path.items()]
    listable.sort(key=lambda row: (-row["clicks"], -row["impressions"], row["page"]))
    return {
        "totals": {"current": _totals(current_total), "previous": _totals(previous_total)},
        "by_group": {"current": _by_group(current_pages), "previous": _by_group(previous_pages)},
        "pages_truncated": len(current_pages) >= SEARCH_PAGE_ROWS or len(previous_pages) >= SEARCH_PAGE_ROWS,
        "brand_queries": {
            "current": _brand_queries(client, site, week),
            "previous": _brand_queries(client, site, week.previous),
        },
        "top_queries": [
            {"query": row["keys"][0], **_totals([row])} for row in queries
        ],
        "top_pages": listable[:TOP_PAGES],
    }


def sitemaps(client: Client, site: str) -> dict:
    url = f"https://searchconsole.googleapis.com/webmasters/v3/sites/{urllib.parse.quote(site, safe='')}/sitemaps"
    entries = []
    for entry in client.call("GET", url).get("sitemap", []):
        entries.append(
            {
                "path": entry.get("path"),
                "last_submitted": entry.get("lastSubmitted"),
                "last_downloaded": entry.get("lastDownloaded"),
                "is_pending": entry.get("isPending"),
                "errors": int(entry.get("errors", 0)),
                "warnings": int(entry.get("warnings", 0)),
                "submitted": sum(int(content.get("submitted", 0)) for content in entry.get("contents", [])),
            }
        )
    return {"sitemaps": entries}


def url_inspection(client: Client, site: str, urls: list[str]) -> dict:
    endpoint = "https://searchconsole.googleapis.com/v1/urlInspection/index:inspect"
    results = []
    for url in urls:
        try:
            status = client.call("POST", endpoint, payload={"inspectionUrl": url, "siteUrl": site})
        except HttpError as error:
            results.append({"page": path_of(url), "error": str(error)})
            continue
        index = status.get("inspectionResult", {}).get("indexStatusResult", {})
        results.append(
            {
                "page": path_of(url),
                "verdict": index.get("verdict"),
                "coverage_state": index.get("coverageState"),
                "indexing_state": index.get("indexingState"),
                "page_fetch_state": index.get("pageFetchState"),
                "robots_txt_state": index.get("robotsTxtState"),
                "last_crawl_time": index.get("lastCrawlTime"),
                "crawled_as": index.get("crawledAs"),
                "google_canonical": path_of(index["googleCanonical"]) if index.get("googleCanonical") else None,
                "user_canonical": path_of(index["userCanonical"]) if index.get("userCanonical") else None,
            }
        )
    return {"inspections": _require_one_success(results, "URL inspection")}


# ---------------------------------------------------------------------------
# Google Analytics 4


def _ga4_report(client: Client, property_id: str, week: Week, dimensions: list[str], metrics: list[str], limit: int) -> list[dict]:
    url = f"https://analyticsdata.googleapis.com/v1beta/properties/{property_id}:runReport"
    payload = {
        "dateRanges": [
            {"startDate": week.start.isoformat(), "endDate": week.end.isoformat(), "name": "current"},
            {"startDate": week.previous.start.isoformat(), "endDate": week.previous.end.isoformat(), "name": "previous"},
        ],
        # Two named ranges make the API add a `dateRange` column on its own.
        "dimensions": [{"name": name} for name in dimensions],
        "metrics": [{"name": name} for name in metrics],
        "limit": limit,
        "keepEmptyRows": False,
    }
    response = client.call("POST", url, payload=payload)
    names = [header["name"] for header in response.get("dimensionHeaders", [])]
    metric_names = [header["name"] for header in response.get("metricHeaders", [])]
    rows = []
    for row in response.get("rows", []):
        values = dict(zip(names, (cell.get("value") for cell in row.get("dimensionValues", []))))
        values.update(
            zip(metric_names, (float(cell.get("value", 0)) for cell in row.get("metricValues", [])))
        )
        rows.append(values)
    return rows


def _split_ranges(rows: list[dict], key: Callable[[dict], str], metrics: list[str]) -> dict:
    result: dict[str, dict[str, dict[str, float]]] = {"current": {}, "previous": {}}
    for row in rows:
        bucket = result.setdefault(row.get("dateRange", "current"), {}).setdefault(key(row), dict.fromkeys(metrics, 0.0))
        for metric in metrics:
            bucket[metric] += row.get(metric, 0.0)
    return {period: dict(sorted(groups.items())) for period, groups in result.items()}


def ga4(client: Client, property_id: str | None, week: Week) -> dict:
    if not property_id:
        raise ConfigError("VISIBILITY_GA4_PROPERTY is not set")
    if not property_id.isdigit():
        raise ConfigError("VISIBILITY_GA4_PROPERTY must be the numeric GA4 property ID")
    total_metrics = ["sessions", "totalUsers", "newUsers", "engagedSessions", "screenPageViews"]
    totals = _ga4_report(client, property_id, week, [], total_metrics, 10)
    channels = _ga4_report(client, property_id, week, ["sessionDefaultChannelGroup"], ["sessions"], 100)
    sources = _ga4_report(client, property_id, week, ["sessionSource", "sessionMedium"], ["sessions"], 500)
    pages = _ga4_report(client, property_id, week, ["pagePath"], ["screenPageViews"], GA4_PAGE_ROWS)
    events = _ga4_report(client, property_id, week, ["eventName"], ["eventCount"], EVENT_ROWS * 2)
    current_sources = [row for row in sources if row.get("dateRange") == "current"]
    current_sources.sort(key=lambda row: (-row["sessions"], row["sessionSource"], row["sessionMedium"]))
    return {
        "totals": _split_ranges(totals, lambda row: "all", total_metrics),
        "channels": _split_ranges(channels, lambda row: row["sessionDefaultChannelGroup"], ["sessions"]),
        "top_sources": [
            {"source": row["sessionSource"], "medium": row["sessionMedium"], "sessions": row["sessions"]}
            for row in current_sources[:SOURCE_ROWS]
        ],
        "page_groups": _split_ranges(pages, lambda row: group_of(row["pagePath"]), ["screenPageViews"]),
        "pages_truncated": len(pages) >= GA4_PAGE_ROWS,
        "events": _split_ranges(events, lambda row: row["eventName"], ["eventCount"]),
        "note": "Consent-gated: counts cover only visitors who accepted analytics.",
    }


# ---------------------------------------------------------------------------
# PageSpeed Insights


def _field(experience: dict | None) -> dict | None:
    if not experience or not experience.get("metrics"):
        return None
    metrics = experience["metrics"]

    def metric(name: str) -> dict | None:
        value = metrics.get(name)
        return {"p75": value.get("percentile"), "category": value.get("category")} if value else None

    return {
        "overall": experience.get("overall_category"),
        "origin_fallback": bool(experience.get("origin_fallback")),
        "lcp_ms": metric("LARGEST_CONTENTFUL_PAINT_MS"),
        "cls_x100": metric("CUMULATIVE_LAYOUT_SHIFT_SCORE"),
        "inp_ms": metric("INTERACTION_TO_NEXT_PAINT"),
    }


def pagespeed(client: Client, origin: str, paths: list[str], api_key: str | None) -> dict:
    results = []
    for path in paths:
        for strategy in ("mobile", "desktop"):
            query = {"url": origin + path, "strategy": strategy, "category": "performance"}
            if api_key:
                query["key"] = api_key
            url = "https://pagespeedonline.googleapis.com/pagespeedonline/v5/runPagespeed?" + urllib.parse.urlencode(query)
            try:
                payload = client.call("GET", url, auth=False, timeout=180.0)
            except HttpError as error:
                results.append({"page": path, "strategy": strategy, "error": str(error)})
                continue
            lighthouse = payload.get("lighthouseResult", {})
            audits = lighthouse.get("audits", {})
            score = lighthouse.get("categories", {}).get("performance", {}).get("score")
            results.append(
                {
                    "page": path,
                    "strategy": strategy,
                    "lab": {
                        "performance_score": round(score * 100) if score is not None else None,
                        "lcp_ms": audits.get("largest-contentful-paint", {}).get("numericValue"),
                        "cls": audits.get("cumulative-layout-shift", {}).get("numericValue"),
                        "tbt_ms": audits.get("total-blocking-time", {}).get("numericValue"),
                    },
                    "field": _field(payload.get("loadingExperience")),
                    "origin_field": _field(payload.get("originLoadingExperience")),
                }
            )
    return {"results": _require_one_success(results, "PageSpeed"), "api_key_used": bool(api_key)}


# ---------------------------------------------------------------------------
# Public site checks

_CANONICAL = re.compile(r'<link[^>]+rel="canonical"[^>]+href="([^"]+)"', re.IGNORECASE)
_ROBOTS_META = re.compile(r'<meta[^>]+name="robots"[^>]+content="([^"]+)"', re.IGNORECASE)
_LOC = re.compile(r"<loc>([^<]+)</loc>")


def _host_check(client: Client, url: str) -> dict:
    try:
        response = client.fetch(url, timeout=10.0)
    except OSError as error:
        return {"url": url, "reachable": False, "error": type(error).__name__}
    robots = _ROBOTS_META.search(response.text()) if response.status == 200 else None
    return {
        "url": url,
        "reachable": True,
        "status": response.status,
        "location": response.headers.get("location"),
        "robots_meta": robots.group(1) if robots else None,
    }


def edge(client: Client, origin: str, sample_paths: list[str]) -> dict:
    robots = client.fetch(origin + "/robots.txt")
    robots_text = robots.text() if robots.status == 200 else ""
    index = client.fetch(origin + "/sitemap.xml")
    children = _LOC.findall(index.text()) if index.status == 200 else []
    pages = []
    for path in sample_paths:
        response = client.fetch(origin + path)
        html = response.text() if response.status == 200 else ""
        canonical = _CANONICAL.search(html)
        robots_meta = _ROBOTS_META.search(html)
        pages.append(
            {
                "page": path,
                "status": response.status,
                "canonical": path_of(canonical.group(1)) if canonical else None,
                "robots_meta": robots_meta.group(1) if robots_meta else None,
            }
        )
    host = urllib.parse.urlsplit(origin).hostname or ""
    return {
        "robots_txt": {
            "status": robots.status,
            "sitemap_lines": [line.split(":", 1)[1].strip() for line in robots_text.splitlines() if line.lower().startswith("sitemap:")],
            "disallow": [line.split(":", 1)[1].strip() for line in robots_text.splitlines() if line.lower().startswith("disallow:")],
        },
        "sitemap_index": {"status": index.status, "children": len(children)},
        "pages": pages,
        "hosts": [
            _host_check(client, f"http://{host}/"),
            _host_check(client, f"http://www.{host}/"),
            _host_check(client, f"https://www.{host}/"),
        ],
    }


def sample_game_paths(client: Client, origin: str, search: dict) -> list[str]:
    """Top game pages by impressions; fall back to the first sitemap partition."""
    pages = [row["page"] for row in search.get("data", {}).get("top_pages", []) if group_of(row["page"]) == "game"]
    if pages:
        return pages[:GAME_SAMPLE]
    index = client.fetch(origin + "/sitemap.xml")
    children = [loc for loc in _LOC.findall(index.text()) if "/sitemaps/games/" in loc] if index.status == 200 else []
    if not children:
        return []
    partition = client.fetch(children[0])
    return [path_of(loc) for loc in _LOC.findall(partition.text())[:GAME_SAMPLE]] if partition.status == 200 else []


# ---------------------------------------------------------------------------
# Orchestration


@dataclass(frozen=True)
class Settings:
    service_account: str | None
    ga4_property: str | None
    pagespeed_key: str | None
    site: str
    origin: str
    report_dir: Path
    week: Week
    skip_pagespeed: bool


def collect(settings: Settings, transport: Transport, token: str | None, now: dt.datetime) -> dict:
    authed = Client(transport, token)
    public = Client(transport)
    week = settings.week

    def requires_token() -> None:
        if not token:
            raise ConfigError("VISIBILITY_SERVICE_ACCOUNT is not set")

    def run_search() -> dict:
        requires_token()
        return search_console(authed, settings.site, week)

    search = _section("search_console", run_search)
    games = sample_game_paths(public, settings.origin, search)
    sample = list(FIXED_PATHS) + games

    def run_sitemaps() -> dict:
        requires_token()
        return sitemaps(authed, settings.site)

    def run_inspection() -> dict:
        requires_token()
        urls = [settings.origin + path for path in (*sample, *LEGAL_PATHS)]
        return url_inspection(authed, settings.site, urls)

    def run_ga4() -> dict:
        requires_token()
        return ga4(authed, settings.ga4_property, week)

    def run_pagespeed() -> dict:
        if settings.skip_pagespeed:
            raise ConfigError("skipped with --skip-pagespeed")
        return pagespeed(public, settings.origin, list(PAGESPEED_PATHS) + games[:1], settings.pagespeed_key)

    return {
        "schema": SCHEMA,
        "generated_at": now.isoformat(timespec="seconds"),
        "site": settings.site,
        "origin": settings.origin,
        "week": week.as_dict(),
        "previous_week": week.previous.as_dict(),
        "sections": {
            "search_console": search,
            "sitemaps": _section("sitemaps", run_sitemaps),
            "url_inspection": _section("url_inspection", run_inspection),
            "ga4": _section("ga4", run_ga4),
            "pagespeed": _section("pagespeed", run_pagespeed),
            "edge": _section("edge", lambda: edge(public, settings.origin, sample)),
        },
    }


def parse_settings(argv: list[str], environ: dict[str, str], today: dt.date) -> Settings:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--week", help="ISO week to collect, for example 2026-W48 (default: latest settled week)")
    parser.add_argument("--report-dir", help=f"output directory (default: {DEFAULT_REPORT_DIR})")
    parser.add_argument("--skip-pagespeed", action="store_true", help="skip the slow PageSpeed Insights calls")
    arguments = parser.parse_args(argv)
    report_dir = arguments.report_dir or environ.get("VISIBILITY_REPORT_DIR") or str(DEFAULT_REPORT_DIR)
    return Settings(
        service_account=environ.get("VISIBILITY_SERVICE_ACCOUNT") or None,
        ga4_property=environ.get("VISIBILITY_GA4_PROPERTY") or None,
        pagespeed_key=environ.get("PAGESPEED_API_KEY") or None,
        site=environ.get("VISIBILITY_SITE") or DEFAULT_SITE,
        origin=(environ.get("VISIBILITY_ORIGIN") or DEFAULT_ORIGIN).rstrip("/"),
        report_dir=Path(report_dir).expanduser(),
        week=parse_week(arguments.week) if arguments.week else latest_complete_week(today),
        skip_pagespeed=arguments.skip_pagespeed,
    )


def main(argv: list[str] | None = None) -> int:
    now = dt.datetime.now(dt.timezone.utc)
    try:
        settings = parse_settings(sys.argv[1:] if argv is None else argv, dict(os.environ), now.date())
        if settings.report_dir.resolve().is_relative_to(Path(__file__).resolve().parents[2]):
            raise ConfigError("the report directory must be outside the repository: its figures are private")
        token = mint_token(settings.service_account, urllib_transport) if settings.service_account else None
    except ConfigError as error:
        print(f"visibility-report: {error}", file=sys.stderr)
        return 2
    report = collect(settings, urllib_transport, token, now)
    settings.report_dir.mkdir(parents=True, exist_ok=True)
    target = settings.report_dir / f"{settings.week.label}.json"
    target.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    failed = {name: section for name, section in report["sections"].items() if section["status"] != "ok"}
    for name, section in report["sections"].items():
        detail = section.get("error") or section.get("reason") or ""
        print(f"{name:15} {section['status']:8} {detail}")
    print(f"written {target}")
    return 1 if any(section["status"] == "error" for section in failed.values()) else 0


if __name__ == "__main__":
    sys.exit(main())
