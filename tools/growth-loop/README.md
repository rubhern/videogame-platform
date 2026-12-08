# Growth log tool

`growth_log.py` reads and updates Gameómetro's private growth log, two Google Sheets
in the Claude folder of the private marketing drive. The `growth-loop` agent skill
(`.agents/skills/growth-loop/`) runs it every week. The
[growth system design](../../docs/marketing/growth-system.md#weekly-loop) owns the
loop's purpose, the columns of each table and its schedule.

The tool uses the Python standard library and needs no package installation. It
reuses the [visibility collector](../visibility-report/README.md)'s service account
and token code.

| Table | Spreadsheet | Key column |
|---|---|---|
| `experiments` | *Registro de experimentos* | `ID` |
| `weeks` | *Cifras semanales* | `Semana ISO` |

Each table lives on the first sheet of its spreadsheet, with the header in row 1.
Rows are never deleted or reordered by the tool; do not sort the sheets by hand
either, because an update addresses the row it read moments before.

## Prerequisites

The visibility collector's one-time setup, plus:

1. Enable **Google Sheets API** in the same Google Cloud project.
2. Share both spreadsheets with the service account email as **Editor**. Share
   nothing else with it: it can only reach what is shared with it.

Each run mints a 15-minute token limited to the `spreadsheets` scope, through your
gcloud session as the collector does. No key file is created.

## Settings

| Variable | Meaning |
|---|---|
| `VISIBILITY_SERVICE_ACCOUNT` | The collector's service account email |
| `GROWTH_EXPERIMENT_LOG_SHEET` | Spreadsheet ID of *Registro de experimentos* (the part of its URL after `/d/`) |
| `GROWTH_WEEKLY_FIGURES_SHEET` | Spreadsheet ID of *Cifras semanales* |
| `VISIBILITY_REPORT_DIR` | Optional local directory, shared with the collector; must be outside the repository |

Keep these values in your shell profile or password manager, not in the repository.

## Run

```bash
python3 tools/growth-loop/growth_log.py read
```

`read` writes both tables to `<report dir>/growth-log.json`. Each row carries its
sheet row number as `_row`.

```bash
python3 tools/growth-loop/growth_log.py apply --dry-run <changes.json>
```

`apply` upserts rows by key column. A row whose key exists has only its changed cells
written; a new key is appended after the table's last row, so a row another
department added in the meantime is kept. `--dry-run` prints the plan and writes
nothing. The changes file holds one list per table:

```json
{
  "experiments": [{"ID": "E3", "Estado": "Cerrado", "Resultado": "..."}],
  "weeks": [{"Semana ISO": "2026-W50", "Visitas (sesiones GA4)": "..."}]
}
```

An unknown column, a missing or repeated key, or a table above 2,000 rows refuses
the whole file before anything is written. A configuration, permission or API error
exits with status 2.

## Tests

```bash
python3 -m unittest discover -s tools/growth-loop -p 'test_*.py'
```

The tests use a fake Sheets API and never reach the network.
