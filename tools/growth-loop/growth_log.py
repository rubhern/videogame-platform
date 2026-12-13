#!/usr/bin/env python3
"""Read and update Gameómetro's private growth log in Google Sheets.

The log has two private spreadsheets, the experiment log and the weekly figures, and an
optional third, the reports sheet. Each one keeps its table on the first sheet, with a
header row. `read` writes the log's tables to a local JSON file for the `growth-loop`
skill; `apply` upserts the rows of a changes file by each table's key column; `report`
publishes a week's local reports to the reports sheet. Standard library only.

Authentication reuses the visibility collector's: the operator's gcloud session mints
a 15-minute token for the same service account, limited to the `spreadsheets` scope.
The service account reaches only the spreadsheets shared with it. No key file is used.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import string
import sys
import urllib.parse
from dataclasses import dataclass
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "visibility-report"))

from collect import DEFAULT_REPORT_DIR, Client, ConfigError, HttpError, Transport, mint_token, urllib_transport  # noqa: E402

SCHEMA = 1
SCOPES = ("https://www.googleapis.com/auth/spreadsheets",)
SHEETS_API = "https://sheets.googleapis.com/v4/spreadsheets"
MAX_ROWS = 2_000  # far above a weekly log's size; a larger table is a mistake, not growth
MAX_COLUMNS = 26
MAX_CELL_CHARACTERS = 50_000  # the Sheets limit for one cell


@dataclass(frozen=True)
class Table:
    name: str
    setting: str
    key: str
    required: bool = True


TABLES = (
    Table("experiments", "GROWTH_EXPERIMENT_LOG_SHEET", "ID"),
    Table("weeks", "GROWTH_WEEKLY_FIGURES_SHEET", "Semana ISO"),
    Table("reports", "GROWTH_REPORTS_SHEET", "Semana ISO", required=False),
)
REPORT_FILES = {
    "Informe del estratega": "{week}-estratega.md",
    "Informe de visibilidad": "{week}.md",
}
TABLE_RANGE = f"A1:{string.ascii_uppercase[MAX_COLUMNS - 1]}{MAX_ROWS + 1}"


def _column(index: int) -> str:
    return string.ascii_uppercase[index]


def _values_url(spreadsheet: str, cell_range: str, suffix: str = "") -> str:
    return f"{SHEETS_API}/{urllib.parse.quote(spreadsheet)}/values/{urllib.parse.quote(cell_range)}{suffix}"


def read_table(client: Client, spreadsheet: str, table: Table) -> tuple[list[str], list[dict]]:
    """Return the header and the rows of the first sheet as dictionaries keyed by header."""
    values = client.call("GET", _values_url(spreadsheet, TABLE_RANGE)).get("values", [])
    if not values or not any(cell.strip() for cell in values[0]):
        raise ConfigError(f"{table.name}: the first sheet has no header row")
    header = [cell.strip() for cell in values[0]]
    if table.key not in header:
        raise ConfigError(f"{table.name}: the header has no '{table.key}' column")
    if len(values) > MAX_ROWS:
        raise ConfigError(f"{table.name}: more than {MAX_ROWS} rows; archive old rows first")
    rows = []
    for number, cells in enumerate(values[1:], start=2):
        if not any(cell.strip() for cell in cells):
            continue
        row = {name: (cells[index] if index < len(cells) else "") for index, name in enumerate(header) if name}
        row["_row"] = number
        rows.append(row)
    return header, rows


def plan_changes(table: Table, header: list[str], rows: list[dict], changes: list[dict]) -> list[dict]:
    """Turn requested rows into updates of existing rows and appends of new ones."""
    by_key = {row[table.key]: row for row in rows if row.get(table.key)}
    appended = 0
    seen: set[str] = set()
    plan = []
    for change in changes:
        if not isinstance(change, dict):
            raise ConfigError(f"{table.name}: every change must be an object")
        unknown = sorted(set(change) - set(header))
        if unknown:
            raise ConfigError(f"{table.name}: unknown columns {unknown}")
        key = str(change.get(table.key, "")).strip()
        if not key:
            raise ConfigError(f"{table.name}: every change needs '{table.key}'")
        if key in seen:
            raise ConfigError(f"{table.name}: '{key}' appears twice in the changes")
        seen.add(key)
        values = {name: "" if value is None else str(value) for name, value in change.items()}
        too_long = sorted(name for name, value in values.items() if len(value) > MAX_CELL_CHARACTERS)
        if too_long:
            raise ConfigError(f"{table.name} {key}: {too_long} exceed {MAX_CELL_CHARACTERS} characters")
        existing = by_key.get(key)
        if existing:
            edits = {name: value for name, value in values.items() if existing.get(name, "") != value}
            if edits:
                plan.append({"action": "update", "key": key, "row": existing["_row"], "values": edits})
        else:
            appended += 1
            if len(rows) + appended > MAX_ROWS:
                raise ConfigError(f"{table.name}: the table would exceed {MAX_ROWS} rows")
            plan.append({"action": "append", "key": key, "row": None, "values": values})
    return plan


def apply_plan(client: Client, spreadsheet: str, header: list[str], plan: list[dict]) -> None:
    """Write only the touched cells, then append new rows after the table's last row.

    Updates address the rows read moments before; appends let the Sheets API find the
    end of the table, so a row another department added meanwhile is never overwritten.
    """
    updates = [
        {"range": f"{_column(header.index(name))}{step['row']}", "values": [[value]]}
        for step in plan
        if step["action"] == "update"
        for name, value in step["values"].items()
    ]
    if updates:
        url = f"{SHEETS_API}/{urllib.parse.quote(spreadsheet)}/values:batchUpdate"
        client.call("POST", url, payload={"valueInputOption": "RAW", "data": updates})
    appends = [[step["values"].get(name, "") for name in header] for step in plan if step["action"] == "append"]
    if appends:
        table_range = f"A1:{_column(len(header) - 1)}1"
        url = _values_url(spreadsheet, table_range, ":append?valueInputOption=RAW&insertDataOption=INSERT_ROWS")
        client.call("POST", url, payload={"values": appends})


@dataclass(frozen=True)
class Settings:
    command: str
    changes: Path | None
    week: str | None
    dry_run: bool
    service_account: str | None
    spreadsheets: dict[str, str]
    report_dir: Path


def parse_settings(argv: list[str], environ: dict[str, str]) -> Settings:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("read", help="write both tables to <report dir>/growth-log.json")
    apply = commands.add_parser("apply", help="upsert the rows of a changes file")
    apply.add_argument("changes", help='JSON file: {"experiments": [rows], "weeks": [rows]}')
    apply.add_argument("--dry-run", action="store_true", help="print the plan without writing")
    report = commands.add_parser("report", help="publish a week's local reports to the reports sheet")
    report.add_argument("week", help="ISO week, for example 2026-W48")
    report.add_argument("--dry-run", action="store_true", help="print the plan without writing")
    parser.add_argument("--report-dir", help=f"local directory (default: {DEFAULT_REPORT_DIR})")
    arguments = parser.parse_args(argv)
    report_dir = arguments.report_dir or environ.get("VISIBILITY_REPORT_DIR") or str(DEFAULT_REPORT_DIR)
    return Settings(
        command=arguments.command,
        changes=Path(arguments.changes).expanduser() if arguments.command == "apply" else None,
        week=getattr(arguments, "week", None),
        dry_run=getattr(arguments, "dry_run", False),
        service_account=environ.get("VISIBILITY_SERVICE_ACCOUNT") or None,
        spreadsheets={table.name: environ.get(table.setting, "") for table in TABLES},
        report_dir=Path(report_dir).expanduser(),
    )


def _require(settings: Settings) -> None:
    if not settings.service_account:
        raise ConfigError("VISIBILITY_SERVICE_ACCOUNT is not set")
    needed = [table for table in TABLES if table.required or (settings.command == "report" and table.name == "reports")]
    missing = [table.setting for table in needed if not settings.spreadsheets[table.name]]
    if missing:
        raise ConfigError(f"not set: {', '.join(missing)}")


def read(settings: Settings, client: Client, now: dt.datetime) -> dict:
    tables = {}
    for table in TABLES:
        if not table.required:
            continue
        header, rows = read_table(client, settings.spreadsheets[table.name], table)
        tables[table.name] = {"key": table.key, "columns": header, "rows": rows}
    return {"schema": SCHEMA, "read_at": now.isoformat(timespec="seconds"), "tables": tables}


def load_changes(path: Path) -> dict[str, list[dict]]:
    try:
        changes = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise ConfigError(f"cannot read the changes file: {error}") from None
    names = {table.name for table in TABLES}
    if not isinstance(changes, dict) or set(changes) - names:
        raise ConfigError(f"the changes file must be an object with only {sorted(names)}")
    return changes


def report_changes(settings: Settings) -> dict[str, list[dict]]:
    """Build the reports-table row for one week from the local report files."""
    if not re.fullmatch(r"\d{4}-W\d{2}", settings.week or ""):
        raise ConfigError(f"week must look like 2026-W48, not {settings.week!r}")
    row = {"Semana ISO": settings.week}
    for column, pattern in REPORT_FILES.items():
        path = settings.report_dir / pattern.format(week=settings.week)
        if not path.is_file():
            raise ConfigError(f"missing {path.name} in the report directory")
        row[column] = path.read_text(encoding="utf-8")
    return {"reports": [row]}


def apply(settings: Settings, client: Client, out=None, changes: dict | None = None) -> None:
    out = out or sys.stdout
    changes = load_changes(settings.changes) if changes is None else changes
    plans = []
    for table in TABLES:
        requested = changes.get(table.name) or []
        if not requested:
            continue
        spreadsheet = settings.spreadsheets[table.name]
        if not spreadsheet:
            raise ConfigError(f"{table.setting} is not set")
        header, rows = read_table(client, spreadsheet, table)
        plans.append((table, spreadsheet, header, plan_changes(table, header, rows, requested)))
    for table, spreadsheet, header, plan in plans:
        for step in plan:
            where = f"row {step['row']}" if step["row"] else "end of table"
            print(f"{table.name:12} {step['action']:7} {step['key']} -> {where}", file=out)
        if not plan:
            print(f"{table.name:12} unchanged", file=out)
        if not settings.dry_run:
            apply_plan(client, spreadsheet, header, plan)
    print("dry run: nothing written" if settings.dry_run else "applied", file=out)


def main(argv: list[str] | None = None, transport: Transport = urllib_transport) -> int:
    now = dt.datetime.now(dt.timezone.utc)
    try:
        settings = parse_settings(sys.argv[1:] if argv is None else argv, dict(os.environ))
        if settings.report_dir.resolve().is_relative_to(Path(__file__).resolve().parents[2]):
            raise ConfigError("the report directory must be outside the repository: the log is private")
        _require(settings)
        client = Client(transport, mint_token(settings.service_account, transport, scopes=SCOPES))
        if settings.command == "read":
            log = read(settings, client, now)
            settings.report_dir.mkdir(parents=True, exist_ok=True)
            target = settings.report_dir / "growth-log.json"
            target.write_text(json.dumps(log, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
            counts = ", ".join(f"{name} {len(table['rows'])} rows" for name, table in log["tables"].items())
            print(f"written {target} ({counts})")
        elif settings.command == "report":
            apply(settings, client, changes=report_changes(settings))
        else:
            apply(settings, client)
    except (ConfigError, HttpError) as error:
        print(f"growth-log: {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
