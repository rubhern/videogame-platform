"""Unit tests for the growth log tool. No test reaches a real network."""

from __future__ import annotations

import io
import json
import subprocess
import sys
import tempfile
import unittest
import unittest.mock
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import growth_log  # noqa: E402
from collect import Response  # noqa: E402

EXPERIMENTS = [
    ["ID", "Hipótesis", "Estado", "Resultado"],
    ["E1", "Un vídeo semanal trae visitas desde redes", "En curso", ""],
    [],
    ["E2", "Directorios gratuitos traen enlaces", "En curso", ""],
]
WEEKS = [["Semana ISO", "Visitas (sesiones GA4)"], ["2026-W49", "12"]]


def json_response(payload: dict, status: int = 200) -> Response:
    return Response(status, {}, json.dumps(payload).encode())


class FakeSheets:
    """Serves the two spreadsheets and records every write."""

    def __init__(self, tables: dict[str, list[list[str]]]):
        self.tables = tables
        self.writes: list[tuple[str, dict]] = []
        self.scopes: list[str] | None = None

    def __call__(self, method, url, headers, body, timeout):
        payload = json.loads(body) if body else None
        if "iamcredentials" in url:
            self.scopes = payload["scope"]
            return json_response({"accessToken": "service-token"})
        assert headers.get("Authorization") == "Bearer service-token"
        spreadsheet = url.split("/spreadsheets/")[1].split("/")[0]
        if method == "GET":
            return json_response({"values": self.tables[spreadsheet]})
        self.writes.append((url, payload))
        return json_response({})


def gcloud(*args, **kwargs):
    return subprocess.CompletedProcess(args, 0, stdout="user-token\n", stderr="")


ENVIRONMENT = {
    "VISIBILITY_SERVICE_ACCOUNT": "reader@example.iam.gserviceaccount.com",
    "GROWTH_EXPERIMENT_LOG_SHEET": "log-sheet",
    "GROWTH_WEEKLY_FIGURES_SHEET": "weeks-sheet",
}


class GrowthLogTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.sheets = FakeSheets({"log-sheet": EXPERIMENTS, "weeks-sheet": WEEKS})
        original = growth_log.mint_token

        def mint(service_account, transport, run=None, scopes=()):
            return original(service_account, transport, run=gcloud, scopes=scopes)

        growth_log.mint_token = mint
        self.addCleanup(setattr, growth_log, "mint_token", original)
        self.environment = dict(ENVIRONMENT, VISIBILITY_REPORT_DIR=self.directory.name)

    def run_main(self, *argv: str) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with unittest.mock.patch.dict("os.environ", self.environment, clear=True):
            with redirect_stdout(out), redirect_stderr(err):
                status = growth_log.main(list(argv), transport=self.sheets)
        return status, out.getvalue(), err.getvalue()

    def changes(self, payload: dict) -> str:
        path = Path(self.directory.name) / "changes.json"
        path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
        return str(path)

    def test_read_writes_both_tables_and_skips_blank_rows(self):
        status, out, _ = self.run_main("read")
        self.assertEqual(status, 0, out)
        log = json.loads((Path(self.directory.name) / "growth-log.json").read_text(encoding="utf-8"))
        experiments = log["tables"]["experiments"]
        self.assertEqual(experiments["key"], "ID")
        self.assertEqual([row["ID"] for row in experiments["rows"]], ["E1", "E2"])
        self.assertEqual(experiments["rows"][1]["_row"], 4)
        self.assertEqual(experiments["rows"][0]["Resultado"], "")
        self.assertEqual(log["tables"]["weeks"]["rows"][0]["Semana ISO"], "2026-W49")
        self.assertEqual(self.sheets.scopes, ["https://www.googleapis.com/auth/spreadsheets"])
        self.assertEqual(self.sheets.writes, [])

    def test_apply_updates_changed_cells_and_appends_new_rows(self):
        changes = self.changes(
            {
                "experiments": [
                    {"ID": "E1", "Estado": "Cerrado", "Resultado": "Sin efecto medible"},
                    {"ID": "E2", "Estado": "En curso"},
                    {"ID": "E3", "Hipótesis": "Una historia de datos consigue un enlace", "Estado": "Propuesto"},
                ],
                "weeks": [{"Semana ISO": "2026-W50", "Visitas (sesiones GA4)": 15}],
            }
        )
        status, out, err = self.run_main("apply", changes)
        self.assertEqual(status, 0, err)
        self.assertIn("experiments  update  E1 -> row 2", out)
        self.assertNotIn("E2", out)
        urls = [url for url, _ in self.sheets.writes]
        self.assertTrue(urls[0].endswith("/log-sheet/values:batchUpdate"))
        self.assertEqual(
            self.sheets.writes[0][1]["data"],
            [{"range": "C2", "values": [["Cerrado"]]}, {"range": "D2", "values": [["Sin efecto medible"]]}],
        )
        self.assertIn("/log-sheet/values/A1%3AD1:append?valueInputOption=RAW&insertDataOption=INSERT_ROWS", urls[1])
        self.assertEqual(
            self.sheets.writes[1][1]["values"],
            [["E3", "Una historia de datos consigue un enlace", "Propuesto", ""]],
        )
        self.assertEqual(self.sheets.writes[2][1]["values"], [["2026-W50", "15"]])

    def test_dry_run_writes_nothing(self):
        status, out, _ = self.run_main("apply", "--dry-run", self.changes({"weeks": [{"Semana ISO": "2026-W50"}]}))
        self.assertEqual(status, 0)
        self.assertIn("weeks        append  2026-W50 -> end of table", out)
        self.assertIn("dry run: nothing written", out)
        self.assertEqual(self.sheets.writes, [])

    def test_invalid_changes_are_refused_before_any_write(self):
        cases = [
            ({"experiments": [{"ID": "E9", "Coste": "5"}]}, "unknown columns ['Coste']"),
            ({"experiments": [{"Estado": "Propuesto"}]}, "every change needs 'ID'"),
            ({"experiments": [{"ID": "E9"}, {"ID": "E9"}]}, "'E9' appears twice"),
            ({"contacts": []}, "must be an object with only"),
            (
                {"experiments": [{"ID": "E1", "Estado": "Cerrado"}], "weeks": [{"Semana": "2026-W50"}]},
                "unknown columns ['Semana']",
            ),
        ]
        for payload, message in cases:
            with self.subTest(message=message):
                status, _, err = self.run_main("apply", self.changes(payload))
                self.assertEqual(status, 2)
                self.assertIn(message, err)
                self.assertEqual(self.sheets.writes, [])

    def test_missing_settings_and_missing_key_column_stop_the_run(self):
        del self.environment["GROWTH_WEEKLY_FIGURES_SHEET"]
        status, _, err = self.run_main("read")
        self.assertEqual(status, 2)
        self.assertIn("not set: GROWTH_WEEKLY_FIGURES_SHEET", err)

        self.environment["GROWTH_WEEKLY_FIGURES_SHEET"] = "weeks-sheet"
        self.sheets.tables["weeks-sheet"] = [["Semana", "Visitas"]]
        status, _, err = self.run_main("read")
        self.assertEqual(status, 2)
        self.assertIn("weeks: the header has no 'Semana ISO' column", err)

    def write_reports(self, week: str, strategist: str = "# Informe del estratega") -> None:
        directory = Path(self.directory.name)
        (directory / f"{week}-estratega.md").write_text(strategist, encoding="utf-8")
        (directory / f"{week}.md").write_text("# Visibilidad", encoding="utf-8")

    def test_report_publishes_both_reports_and_skips_an_unchanged_week(self):
        self.sheets.tables["reports-sheet"] = [
            ["Semana ISO", "Informe del estratega", "Informe de visibilidad"],
            ["2026-W47", "# Informe del estratega", "# Visibilidad"],
        ]
        self.environment["GROWTH_REPORTS_SHEET"] = "reports-sheet"
        self.write_reports("2026-W48")
        self.write_reports("2026-W47")

        status, out, err = self.run_main("report", "2026-W48")
        self.assertEqual(status, 0, err)
        self.assertIn("reports      append  2026-W48 -> end of table", out)
        self.assertEqual(self.sheets.writes[0][1]["values"], [["2026-W48", "# Informe del estratega", "# Visibilidad"]])

        status, out, _ = self.run_main("report", "2026-W47")
        self.assertEqual(status, 0)
        self.assertIn("reports      unchanged", out)
        self.assertEqual(len(self.sheets.writes), 1)

    def test_report_needs_its_sheet_both_files_and_a_cell_sized_report(self):
        self.write_reports("2026-W48")
        status, _, err = self.run_main("report", "2026-W48")
        self.assertEqual(status, 2)
        self.assertIn("not set: GROWTH_REPORTS_SHEET", err)

        self.environment["GROWTH_REPORTS_SHEET"] = "reports-sheet"
        self.sheets.tables["reports-sheet"] = [["Semana ISO", "Informe del estratega", "Informe de visibilidad"]]
        for week, message in [("2026-W49", "missing 2026-W49-estratega.md"), ("W49", "week must look like")]:
            with self.subTest(week=week):
                status, _, err = self.run_main("report", week)
                self.assertEqual(status, 2)
                self.assertIn(message, err)

        self.write_reports("2026-W48", strategist="x" * 50_001)
        status, _, err = self.run_main("report", "2026-W48")
        self.assertEqual(status, 2)
        self.assertIn("exceed 50000 characters", err)
        self.assertEqual(self.sheets.writes, [])

    def test_read_ignores_the_optional_reports_sheet(self):
        status, _, err = self.run_main("read")
        self.assertEqual(status, 0, err)
        log = json.loads((Path(self.directory.name) / "growth-log.json").read_text(encoding="utf-8"))
        self.assertEqual(sorted(log["tables"]), ["experiments", "weeks"])

    def test_report_directory_inside_the_repository_is_refused(self):
        self.environment["VISIBILITY_REPORT_DIR"] = str(Path(__file__).resolve().parent)
        status, _, err = self.run_main("read")
        self.assertEqual(status, 2)
        self.assertIn("outside the repository", err)


if __name__ == "__main__":
    unittest.main()
