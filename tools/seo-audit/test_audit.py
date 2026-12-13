"""Unit tests for the SEO audit collector. No test reaches a real network."""

from __future__ import annotations

import datetime as dt
import io
import json
import sys
import unittest
from contextlib import redirect_stderr
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import audit  # noqa: E402
from collect import Response  # noqa: E402

ORIGIN = "https://gameometro.com"
SITE = "sc-domain:gameometro.com"
TODAY = dt.date(2026, 12, 17)
GAMES = [f"{ORIGIN}/games/{index:04d}/game-{index}" for index in range(10)]


def xml(tag: str, urls: list[str]) -> str:
    entries = "".join(f"<{tag}><loc>{url}</loc></{tag}>" for url in urls)
    return f"<?xml version='1.0'?><root>{entries}</root>"


def page_html(path: str, title: str, description: str = "Una ficha", robots: str | None = None) -> str:
    robots_meta = f'<meta name="robots" content="{robots}" />' if robots else ""
    return (
        f'<html lang="es"><head><title>{title}</title>'
        f'<meta name="description" content="{description}" />{robots_meta}'
        f'<link rel="canonical" href="{ORIGIN}{path}" />'
        f'<meta property="og:image" content="https://images.example/cover.jpg" /></head></html>'
    )


class FakeTransport:
    """Answers by exact URL for public pages and by marker for Google APIs."""

    def __init__(self, pages: dict[str, str] | None = None, search: dict | None = None, inspect=None):
        self.pages = pages or {}
        self.search_rows = search or {}
        self.inspect = inspect
        self.calls: list[tuple[str, str, dict | None]] = []

    def __call__(self, method, url, headers, body, timeout):
        payload = json.loads(body) if body else None
        self.calls.append((method, url, payload))
        if "searchAnalytics/query" in url:
            key = ",".join(payload["dimensions"]) + "@" + payload["startDate"]
            return Response(200, {}, json.dumps({"rows": self.search_rows.get(key, [])}).encode())
        if "urlInspection" in url:
            status, result = self.inspect(payload["inspectionUrl"])
            return Response(status, {}, json.dumps(result).encode())
        if url in self.pages:
            return Response(200, {}, self.pages[url].encode())
        return Response(404, {}, b"")


def site_pages() -> dict[str, str]:
    pages = {
        f"{ORIGIN}/sitemap.xml": xml("sitemap", [f"{ORIGIN}/sitemaps/pages.xml", f"{ORIGIN}/sitemaps/games/a.xml"]),
        f"{ORIGIN}/sitemaps/pages.xml": xml("url", [f"{ORIGIN}/", f"{ORIGIN}/lanzamientos"]),
        f"{ORIGIN}/sitemaps/games/a.xml": xml("url", GAMES),
        f"{ORIGIN}/": page_html("/", "Gameómetro"),
        f"{ORIGIN}/lanzamientos": page_html("/lanzamientos", "Lanzamientos · Gameómetro"),
    }
    for url in GAMES:
        path = url.removeprefix(ORIGIN)
        pages[url] = page_html(path, "Juego · Gameómetro", "Igual")
    return pages


class SamplePositionsTest(unittest.TestCase):
    def test_positions_are_distinct_bounded_and_stable(self):
        first = audit.sample_positions("2026-12", "/sitemaps/games/a.xml", 10_000)
        self.assertEqual(first, audit.sample_positions("2026-12", "/sitemaps/games/a.xml", 10_000))
        self.assertEqual(len(first), audit.SAMPLE_PER_PARTITION)
        self.assertTrue(all(0 <= position < 10_000 for position in first))

    def test_another_month_audits_other_pages(self):
        self.assertNotEqual(
            audit.sample_positions("2026-12", "/sitemaps/games/a.xml", 10_000),
            audit.sample_positions("2027-01", "/sitemaps/games/a.xml", 10_000),
        )

    def test_small_and_empty_partitions(self):
        self.assertEqual(audit.sample_positions("2026-12", "p", 2), [0, 1])
        self.assertEqual(audit.sample_positions("2026-12", "p", 0), [])


class SitemapTest(unittest.TestCase):
    def test_counts_groups_and_samples_every_static_page_and_some_games(self):
        result = audit.sitemap(audit.Client(FakeTransport(site_pages())), ORIGIN, "2026-12")
        self.assertEqual(result["urls_total"], 12)
        self.assertEqual(result["urls_by_group"]["game"], 10)
        self.assertEqual(result["sample"][:2], ["/", "/lanzamientos"])
        self.assertEqual(len(result["sample"]), 2 + audit.SAMPLE_PER_PARTITION)

    def test_missing_index_is_an_error(self):
        with self.assertRaises(ValueError):
            audit.sitemap(audit.Client(FakeTransport({})), ORIGIN, "2026-12")


class PagesTest(unittest.TestCase):
    def test_reads_head_and_flags_duplicates(self):
        pages = site_pages()
        result = audit.pages(audit.Client(FakeTransport(pages)), ORIGIN, ["/", "/games/0000/game-0", "/games/0001/game-1"])
        home = result["pages"][0]
        self.assertEqual(home["title"], "Gameómetro")
        self.assertTrue(home["canonical_is_self"])
        self.assertTrue(home["og_image"])
        self.assertEqual(home["lang"], "es")
        self.assertFalse(home["json_ld_in_html"])
        self.assertEqual(result["duplicate_titles"], [["/games/0000/game-0", "/games/0001/game-1"]])
        self.assertEqual(result["duplicate_descriptions"], [["/games/0000/game-0", "/games/0001/game-1"]])

    def test_noindex_and_missing_page(self):
        pages = {f"{ORIGIN}/x": page_html("/y", "X", robots="noindex")}
        client = audit.Client(FakeTransport(pages))
        hidden = audit.page_check(client, ORIGIN, "/x")
        self.assertEqual(hidden["robots_meta"], "noindex")
        self.assertFalse(hidden["canonical_is_self"])
        missing = audit.page_check(client, ORIGIN, "/gone")
        self.assertEqual((missing["status"], missing["title"]), (404, None))


class SearchTest(unittest.TestCase):
    def test_striking_distance_and_private_paths(self):
        window = audit.settled_window(TODAY)
        start = window.start.isoformat()
        rows = {
            f"query@{start}": [
                {"keys": ["lanzamientos switch 2"], "clicks": 1, "impressions": 40, "position": 11.0},
                {"keys": ["gameometro"], "clicks": 9, "impressions": 20, "position": 1.0},
                {"keys": ["juegos 2027"], "clicks": 0, "impressions": 30, "position": 25.0},
            ],
            f"page@{start}": [
                {"keys": [f"{ORIGIN}/games/1/a"], "clicks": 1, "impressions": 10, "position": 9.0},
                {"keys": [f"{ORIGIN}/u/someone"], "clicks": 0, "impressions": 50, "position": 3.0},
            ],
        }
        result = audit.search(audit.Client(FakeTransport(search=rows), "token"), SITE, window)
        self.assertEqual([row["query"] for row in result["striking_distance_queries"]], ["lanzamientos switch 2"])
        self.assertEqual([row["page"] for row in result["top_pages_by_impressions"]], ["/games/1/a"])
        self.assertEqual(result["pages_with_impressions"]["current"], {"game": 1, "public_profile": 1})

    def test_window_is_settled_and_previous_is_adjacent(self):
        window = audit.settled_window(TODAY)
        self.assertEqual(window.end, dt.date(2026, 12, 14))
        self.assertEqual((window.end - window.start).days, audit.WINDOW_DAYS - 1)
        self.assertEqual(window.previous.end, window.start - dt.timedelta(days=1))


class InspectionTest(unittest.TestCase):
    def test_internal_referrers_rich_results_and_summary(self):
        def inspect(url):
            return 200, {
                "inspectionResult": {
                    "indexStatusResult": {
                        "verdict": "PASS",
                        "coverageState": "Submitted and indexed",
                        "googleCanonical": url,
                        "userCanonical": url,
                        "referringUrls": [f"{ORIGIN}/lanzamientos", "https://example.org/list"],
                        "sitemap": [f"{ORIGIN}/sitemaps/games/a.xml"],
                    },
                    "richResultsResult": {
                        "verdict": "PARTIAL",
                        "detectedItems": [
                            {"richResultType": "Breadcrumbs", "items": [{"issues": [{"issueMessage": "Missing field"}]}]}
                        ],
                    },
                }
            }

        result = audit.inspection(audit.Client(FakeTransport(inspect=inspect), "token"), SITE, ORIGIN, ["/games/1/a"], 80)
        first = result["inspections"][0]
        self.assertEqual((first["referring_urls"], first["referring_internal"]), (2, 1))
        self.assertTrue(first["in_sitemap"])
        self.assertEqual(first["rich_result_types"], ["Breadcrumbs"])
        self.assertEqual(first["rich_result_issues"], ["Missing field"])
        self.assertEqual(result["coverage_by_group"], {"game": {"Submitted and indexed": 1}})

    def test_submitted_state_counts_as_in_sitemap_without_the_list(self):
        def inspect(url):
            return 200, {"inspectionResult": {"indexStatusResult": {"coverageState": "Submitted and indexed"}}}

        result = audit.inspection(audit.Client(FakeTransport(inspect=inspect), "token"), SITE, ORIGIN, ["/"], 80)
        self.assertTrue(result["inspections"][0]["in_sitemap"])

    def test_limit_and_total_failure(self):
        transport = FakeTransport(inspect=lambda url: (403, {"error": {"message": "denied"}}))
        with self.assertRaises(ValueError):
            audit.inspection(audit.Client(transport, "token"), SITE, ORIGIN, ["/a", "/b", "/c"], 2)
        self.assertEqual(sum(1 for call in transport.calls if "urlInspection" in call[1]), 2)


class AuditTest(unittest.TestCase):
    def settings(self) -> audit.Settings:
        return audit.Settings(None, SITE, ORIGIN, Path("/tmp/unused"), "2026-12", audit.settled_window(TODAY), 80)

    def test_without_token_google_sections_are_skipped(self):
        report = audit.audit(self.settings(), FakeTransport(site_pages()), None, dt.datetime(2026, 12, 17))
        sections = report["sections"]
        self.assertEqual(sections["sitemap"]["status"], "ok")
        self.assertEqual(sections["pages"]["status"], "ok")
        self.assertEqual(sections["search"]["status"], "skipped")
        self.assertEqual(sections["inspection"]["status"], "skipped")
        self.assertEqual(report["month"], "2026-12")


class SettingsTest(unittest.TestCase):
    def test_defaults_and_validation(self):
        settings = audit.parse_settings([], {}, TODAY)
        self.assertEqual((settings.month, settings.max_inspections), ("2026-12", audit.MAX_INSPECTIONS))
        with self.assertRaises(audit.ConfigError):
            audit.parse_settings(["--month", "2026-13"], {}, TODAY)
        with self.assertRaises(audit.ConfigError):
            audit.parse_settings(["--max-inspections", "500"], {}, TODAY)

    def test_refuses_a_report_dir_inside_the_repository(self):
        inside = str(Path(__file__).resolve().parents[2] / "tmp-report")
        with redirect_stderr(io.StringIO()) as stderr:
            self.assertEqual(audit.main(["--report-dir", inside]), 2)
        self.assertIn("outside the repository", stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
