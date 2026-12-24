"""Unit tests for the visibility collector. No test reaches a real network."""

from __future__ import annotations

import datetime as dt
import io
import json
import subprocess
import sys
import unittest
import urllib.error
from contextlib import redirect_stderr
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import collect  # noqa: E402

WEEK = collect.parse_week("2026-W47")
ORIGIN = "https://gameometro.com"
GAME = "/games/9cf7206d-62af-448b-8c52-2ec4902fdd29/echo-9"


def json_response(payload: dict, status: int = 200) -> collect.Response:
    return collect.Response(status, {}, json.dumps(payload).encode())


def html(status: int = 200, body: str = "", headers: dict | None = None) -> collect.Response:
    return collect.Response(status, headers or {}, body.encode())


class FakeTransport:
    """Routes a request to the first handler whose marker occurs in the URL."""

    def __init__(self, routes: list[tuple[str, object]]):
        self.routes = routes
        self.calls: list[tuple[str, str, dict, dict | None]] = []

    def __call__(self, method, url, headers, body, timeout):
        payload = json.loads(body) if body else None
        self.calls.append((method, url, headers, payload))
        for marker, handler in self.routes:
            if marker in url:
                result = handler(url, payload) if callable(handler) else handler
                if isinstance(result, Exception):
                    raise result
                return result
        return html(404)


def search_handler(url, payload):
    dimensions = payload["dimensions"]
    previous = payload["startDate"] == WEEK.previous.start.isoformat()
    if previous:
        return json_response({})
    if dimensions == []:
        return json_response({"rows": [{"clicks": 11, "impressions": 27, "ctr": 0.41, "position": 22.3}]})
    if dimensions == ["page"]:
        return json_response(
            {
                "rows": [
                    {"keys": [ORIGIN + GAME], "clicks": 6, "impressions": 10, "position": 12.0},
                    {"keys": [ORIGIN + "/"], "clicks": 3, "impressions": 8, "position": 30.0},
                    {"keys": [ORIGIN + "/?utm_source=x"], "clicks": 1, "impressions": 4, "position": 30.0},
                    {"keys": [ORIGIN + "/u/some-alias"], "clicks": 1, "impressions": 5, "position": 20.0},
                ]
            }
        )
    return json_response({"rows": [{"keys": ["gameometro"], "clicks": 9, "impressions": 15, "position": 1.2}]})


def edge_routes() -> list[tuple[str, object]]:
    page = '<html><head><link rel="canonical" href="https://gameometro.com{path}" /></head></html>'
    return [
        ("gameometro.com/robots.txt", html(body="User-agent: *\nDisallow: /auth/\nSitemap: https://gameometro.com/sitemap.xml\n")),
        (
            "gameometro.com/sitemap.xml",
            html(body="<sitemapindex><sitemap><loc>https://gameometro.com/sitemaps/pages.xml</loc></sitemap>"
                 "<sitemap><loc>https://gameometro.com/sitemaps/games/0000.xml</loc></sitemap></sitemapindex>"),
        ),
        ("gameometro.com/sitemaps/games/", html(body=f"<urlset><url><loc>{ORIGIN}{GAME}</loc></url></urlset>")),
        ("http://gameometro.com/", urllib.error.URLError("refused")),
        ("http://www.gameometro.com/", html(body='<meta name="robots" content="none,noindex,nofollow">')),
        ("https://www.gameometro.com/", urllib.error.URLError("timeout")),
        ("https://gameometro.com/", lambda url, _: html(body=page.format(path=collect.path_of(url)))),
    ]


class WeekTest(unittest.TestCase):
    def test_latest_week_waits_for_settled_search_data(self):
        self.assertEqual(collect.latest_complete_week(dt.date(2026, 12, 1)).label, "2026-W47")
        self.assertEqual(collect.latest_complete_week(dt.date(2026, 12, 2)).label, "2026-W48")

    def test_week_label_round_trips_and_has_previous(self):
        self.assertEqual((WEEK.start, WEEK.end), (dt.date(2026, 11, 16), dt.date(2026, 11, 22)))
        self.assertEqual(WEEK.previous.label, "2026-W46")

    def test_invalid_week_is_a_configuration_error(self):
        with self.assertRaises(collect.ConfigError):
            collect.parse_week("2026-48")


class GroupTest(unittest.TestCase):
    def test_paths_map_to_bounded_groups(self):
        cases = {
            "https://gameometro.com/": "home",
            "/games/x/y": "game",
            "/plataformas": "platforms_index",
            "/plataformas/xbox/catalogo": "platform",
            "/lanzamientos/destacados": "releases",
            "/u/alias": "public_profile",
            "/mis-puntuaciones": "personal",
            "/privacidad": "info",
            "/unknown": "other",
        }
        for path, group in cases.items():
            with self.subTest(path=path):
                self.assertEqual(collect.group_of(path), group)


class SearchConsoleTest(unittest.TestCase):
    def test_totals_groups_and_listed_pages(self):
        client = collect.Client(FakeTransport([("searchAnalytics", search_handler)]), "token")
        data = collect.search_console(client, collect.DEFAULT_SITE, WEEK)
        self.assertEqual(data["totals"]["current"]["clicks"], 11)
        self.assertEqual(data["totals"]["previous"], {"clicks": 0, "impressions": 0, "ctr": None, "position": None})
        self.assertEqual(data["by_group"]["current"]["game"]["clicks"], 6)
        self.assertEqual(data["by_group"]["current"]["public_profile"]["impressions"], 5)
        self.assertEqual([row["page"] for row in data["top_pages"]], [GAME, "/"])
        self.assertEqual((data["top_pages"][1]["clicks"], data["top_pages"][1]["impressions"]), (4, 12))
        self.assertFalse(data["pages_truncated"])
        self.assertEqual(data["top_queries"][0]["query"], "gameometro")

    def test_brand_queries_are_separate_from_top_queries_and_missing_is_not_zero(self):
        def handler(url, payload):
            if "dimensionFilterGroups" not in payload:
                return search_handler(url, payload)
            self.assertEqual(payload["rowLimit"], 2)
            self.assertEqual(payload["dimensions"], ["query"])
            self.assertEqual(payload["dimensionFilterGroups"], [
                {"filters": [{"dimension": "query", "operator": "includingRegex", "expression": "^game[oó]metro$"}]}
            ])
            name = "gameómetro" if payload["startDate"] == WEEK.start.isoformat() else "gameometro"
            return json_response({"rows": [{"keys": [name], "clicks": 0, "impressions": 3, "position": 2.5}]})

        client = collect.Client(FakeTransport([("searchAnalytics", handler)]), "token")
        brand = collect.search_console(client, collect.DEFAULT_SITE, WEEK)["brand_queries"]
        self.assertIsNone(brand["current"]["gameometro"])
        self.assertEqual(brand["current"]["gameómetro"]["position"], 2.5)
        self.assertEqual(brand["previous"]["gameometro"]["clicks"], 0)
        self.assertIsNone(brand["previous"]["gameómetro"])

    def test_requests_final_data_for_the_week(self):
        transport = FakeTransport([("searchAnalytics", search_handler)])
        collect.search_console(collect.Client(transport, "token"), collect.DEFAULT_SITE, WEEK)
        payload = transport.calls[0][3]
        self.assertEqual((payload["startDate"], payload["endDate"], payload["dataState"]), ("2026-11-16", "2026-11-22", "final"))
        self.assertIn("sc-domain%3Agameometro.com", transport.calls[0][1])

    def test_inspection_reports_each_url_and_keeps_going_after_an_error(self):
        def inspect(url, payload):
            if payload["inspectionUrl"].endswith("/topometro"):
                return json_response({"error": {"message": "quota"}}, 429)
            return json_response(
                {"inspectionResult": {"indexStatusResult": {
                    "verdict": "PASS", "coverageState": "Submitted and indexed",
                    "googleCanonical": payload["inspectionUrl"], "userCanonical": payload["inspectionUrl"],
                }}}
            )

        client = collect.Client(FakeTransport([("urlInspection", inspect)]), "token")
        result = collect.url_inspection(client, collect.DEFAULT_SITE, [ORIGIN + "/", ORIGIN + "/topometro"])
        first, second = result["inspections"]
        self.assertEqual((first["verdict"], first["google_canonical"], first["user_canonical"]), ("PASS", "/", "/"))
        self.assertEqual(second["page"], "/topometro")
        self.assertIn("429", second["error"])

    def test_sitemaps_sum_submitted_contents(self):
        payload = {"sitemap": [{"path": ORIGIN + "/sitemap.xml", "errors": "0", "warnings": "1",
                                "contents": [{"type": "web", "submitted": "167008"}]}]}
        client = collect.Client(FakeTransport([("/sitemaps", json_response(payload))]), "token")
        entry = collect.sitemaps(client, collect.DEFAULT_SITE)["sitemaps"][0]
        self.assertEqual((entry["submitted"], entry["warnings"]), (167008, 1))


class Ga4Test(unittest.TestCase):
    @staticmethod
    def handler(url, payload):
        dimensions = [item["name"] for item in payload["dimensions"]]
        metrics = [item["name"] for item in payload["metrics"]]

        def row(period, values, numbers):
            return {"dimensionValues": [{"value": period}] + [{"value": value} for value in values],
                    "metricValues": [{"value": str(number)} for number in numbers]}

        samples = {
            (): [row("current", [], [10, 8, 5, 6, 30]), row("previous", [], [4, 4, 4, 2, 9])],
            ("sessionDefaultChannelGroup",): [row("current", ["Organic Search"], [7]), row("previous", ["Direct"], [4])],
            ("sessionSource", "sessionMedium"): [row("current", ["google", "organic"], [7]), row("current", ["instagram", "social"], [2])],
            ("pagePath",): [row("current", [GAME], [12]), row("current", ["/games/other"], [3]), row("current", ["/u/alias"], [1])],
            ("eventName",): [row("current", ["page_view"], [30]), row("previous", ["page_view"], [9])],
        }
        return json_response({
            "dimensionHeaders": [{"name": "dateRange"}] + [{"name": name} for name in dimensions],
            "metricHeaders": [{"name": name} for name in metrics],
            "rows": samples[tuple(dimensions)],
        })

    def test_reports_split_by_period_and_group_paths(self):
        transport = FakeTransport([("analyticsdata", self.handler)])
        data = collect.ga4(collect.Client(transport, "token"), "123456", WEEK)
        self.assertEqual(data["totals"]["current"]["all"]["sessions"], 10)
        self.assertEqual(data["totals"]["previous"]["all"]["engagedSessions"], 2)
        self.assertEqual(data["channels"]["previous"], {"Direct": {"sessions": 4}})
        self.assertEqual(data["top_sources"][0], {"source": "google", "medium": "organic", "sessions": 7})
        self.assertEqual(data["page_groups"]["current"]["game"]["screenPageViews"], 15)
        self.assertNotIn("/u/alias", json.dumps(data))
        self.assertEqual(data["events"]["current"]["page_view"]["eventCount"], 30)
        request = transport.calls[0][3]
        self.assertEqual([item["name"] for item in request["dateRanges"]], ["current", "previous"])
        self.assertNotIn("dateRange", [item["name"] for item in request["dimensions"]])

    def test_property_must_be_numeric(self):
        with self.assertRaises(collect.ConfigError):
            collect.ga4(collect.Client(FakeTransport([]), "token"), "G-J3Y4VJZ7BN", WEEK)


class PageSpeedTest(unittest.TestCase):
    def test_lab_and_field_metrics_per_page_and_strategy(self):
        payload = {
            "lighthouseResult": {
                "categories": {"performance": {"score": 0.87}},
                "audits": {"largest-contentful-paint": {"numericValue": 2100.5},
                           "cumulative-layout-shift": {"numericValue": 0.02},
                           "total-blocking-time": {"numericValue": 150}},
            },
            "loadingExperience": {"overall_category": "AVERAGE", "metrics": {
                "LARGEST_CONTENTFUL_PAINT_MS": {"percentile": 2600, "category": "AVERAGE"}}},
        }

        def handler(url, _):
            return json_response({"error": {"message": "lighthouse failed"}}, 500) if "desktop" in url else json_response(payload)

        transport = FakeTransport([("pagespeedonline", handler)])
        data = collect.pagespeed(collect.Client(transport), ORIGIN, ["/"], "secret-key")
        mobile, desktop = data["results"]
        self.assertEqual(mobile["lab"]["performance_score"], 87)
        self.assertEqual(mobile["field"]["lcp_ms"], {"p75": 2600, "category": "AVERAGE"})
        self.assertIsNone(mobile["field"]["inp_ms"])
        self.assertIsNone(mobile["origin_field"])
        self.assertIn("500", desktop["error"])
        self.assertTrue(data["api_key_used"])
        self.assertNotIn("Authorization", transport.calls[0][2])
        self.assertNotIn("secret-key", json.dumps(data))


    def test_a_section_where_every_request_fails_is_an_error(self):
        quota = json_response({"error": {"message": "Quota exceeded"}}, 429)
        client = collect.Client(FakeTransport([("pagespeedonline", quota)]))
        with self.assertRaisesRegex(ValueError, "every PageSpeed request failed.*Quota exceeded"):
            collect.pagespeed(client, ORIGIN, ["/"], None)


class EdgeTest(unittest.TestCase):
    def test_robots_sitemap_pages_and_hosts(self):
        data = collect.edge(collect.Client(FakeTransport(edge_routes())), ORIGIN, ["/", GAME])
        self.assertEqual(data["robots_txt"]["sitemap_lines"], ["https://gameometro.com/sitemap.xml"])
        self.assertEqual(data["robots_txt"]["disallow"], ["/auth/"])
        self.assertEqual(data["sitemap_index"], {"status": 200, "children": 2})
        self.assertEqual(data["pages"][1], {"page": GAME, "status": 200, "canonical": GAME, "robots_meta": None})
        apex, www_http, www_https = data["hosts"]
        self.assertFalse(apex["reachable"])
        self.assertEqual(www_http["robots_meta"], "none,noindex,nofollow")
        self.assertFalse(www_https["reachable"])

    def test_game_sample_falls_back_to_the_sitemap(self):
        client = collect.Client(FakeTransport(edge_routes()))
        self.assertEqual(collect.sample_game_paths(client, ORIGIN, {"status": "skipped"}), [GAME])


class CollectTest(unittest.TestCase):
    def settings(self, **changes) -> collect.Settings:
        values = dict(service_account=None, ga4_property=None, pagespeed_key=None, site=collect.DEFAULT_SITE,
                      origin=ORIGIN, report_dir=Path("/tmp/unused"), week=WEEK, skip_pagespeed=True)
        values.update(changes)
        return collect.Settings(**values)

    def test_without_credentials_only_public_sections_run(self):
        report = collect.collect(self.settings(), FakeTransport(edge_routes()), None, dt.datetime(2026, 12, 1, tzinfo=dt.timezone.utc))
        statuses = {name: section["status"] for name, section in report["sections"].items()}
        self.assertEqual(statuses, {"search_console": "skipped", "sitemaps": "skipped", "url_inspection": "skipped",
                                    "ga4": "skipped", "pagespeed": "skipped", "edge": "ok"})
        self.assertEqual(report["week"]["label"], "2026-W47")
        self.assertEqual(report["schema"], collect.SCHEMA)

    def test_legal_pages_are_inspected_even_when_absent_from_the_sitemap(self):
        inspection = json_response({"inspectionResult": {"indexStatusResult": {"indexingState": "BLOCKED_BY_META_TAG"}}})
        transport = FakeTransport([("urlInspection", inspection), *edge_routes()])
        report = collect.collect(self.settings(), transport, "token", dt.datetime(2026, 12, 1))
        pages = [body["inspectionUrl"] for _, url, _, body in transport.calls if "urlInspection" in url]
        for path in ("/condiciones", "/aviso-legal", "/privacidad", "/cookies"):
            self.assertEqual(pages.count(ORIGIN + path), 1)
        self.assertEqual(report["sections"]["url_inspection"]["status"], "ok")

    def test_an_api_failure_marks_only_its_section(self):
        routes = [("searchAnalytics", json_response({"error": {"message": "User does not have sufficient permission"}}, 403))]
        report = collect.collect(self.settings(), FakeTransport(routes + edge_routes()), "token", dt.datetime(2026, 12, 1))
        search = report["sections"]["search_console"]
        self.assertEqual(search["status"], "error")
        self.assertIn("sufficient permission", search["error"])
        self.assertEqual(report["sections"]["edge"]["status"], "ok")
        self.assertNotIn("Bearer", json.dumps(report))


class TokenTest(unittest.TestCase):
    @staticmethod
    def run_ok(*_, **__):
        return subprocess.CompletedProcess([], 0, stdout="user-token\n", stderr="")

    def test_mints_a_scoped_short_lived_token(self):
        transport = FakeTransport([("generateAccessToken", json_response({"accessToken": "sa-token"}))])
        token = collect.mint_token("reader@project.iam.gserviceaccount.com", transport, run=self.run_ok)
        self.assertEqual(token, "sa-token")
        method, url, headers, payload = transport.calls[0]
        self.assertEqual(headers["Authorization"], "Bearer user-token")
        self.assertEqual(payload, {"scope": list(collect.SCOPES), "lifetime": "900s"})

    def test_missing_gcloud_session_is_explained(self):
        def run_fail(*_, **__):
            return subprocess.CompletedProcess([], 1, stdout="", stderr="no account")

        with self.assertRaisesRegex(collect.ConfigError, "gcloud auth login"):
            collect.mint_token("reader@x", FakeTransport([]), run=run_fail)

    def test_refused_impersonation_names_the_missing_role_without_tokens(self):
        transport = FakeTransport([("generateAccessToken", json_response({"error": {"message": "Permission denied"}}, 403))])
        with self.assertRaises(collect.ConfigError) as raised:
            collect.mint_token("reader@x", transport, run=self.run_ok)
        self.assertIn("serviceAccountTokenCreator", str(raised.exception))
        self.assertNotIn("user-token", str(raised.exception))


class MainTest(unittest.TestCase):
    def test_refuses_a_report_directory_inside_the_repository(self):
        inside = str(Path(__file__).resolve().parent / "reports")
        stderr = io.StringIO()
        with redirect_stderr(stderr):
            code = collect.main(["--report-dir", inside, "--skip-pagespeed"])
        self.assertEqual(code, 2)
        self.assertIn("outside the repository", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
