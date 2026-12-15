# Growth log tool

`growth_log.py` reads and updates Gameómetro's private growth log, Google Sheets in the
Claude folder of the private marketing drive. The `growth-loop` agent skill
(`.agents/skills/growth-loop/`) runs it every week, and `run-weekly.sh` runs that skill
unattended from cron. The
[growth system design](../../docs/marketing/growth-system.md#weekly-loop) owns the
loop's purpose, the columns of each table and its schedule.

The tool uses the Python standard library and needs no package installation. It
reuses the [visibility collector](../visibility-report/README.md)'s service account
and token code.

| Table | Spreadsheet | Key column |
|---|---|---|
| `experiments` | *Registro de experimentos* | `ID` |
| `weeks` | *Cifras semanales* | `Semana ISO` |
| `reports` (optional) | *Informes del estratega* | `Semana ISO` |

Each table lives on the first sheet of its spreadsheet, with the header in row 1.
Rows are never deleted or reordered by the tool; do not sort the sheets by hand
either, because an update addresses the row it read moments before.

## Prerequisites

The visibility collector's one-time setup, plus:

1. Enable **Google Sheets API** in the same Google Cloud project.
2. Share the spreadsheets with the service account email as **Editor**. Share
   nothing else with it: it can only reach what is shared with it.

Each run mints a 15-minute token limited to the `spreadsheets` scope, through your
gcloud session as the collector does. No key file is created.

## Settings

| Variable | Meaning |
|---|---|
| `VISIBILITY_SERVICE_ACCOUNT` | The collector's service account email |
| `GROWTH_EXPERIMENT_LOG_SHEET` | Spreadsheet ID of *Registro de experimentos* (the part of its URL after `/d/`) |
| `GROWTH_WEEKLY_FIGURES_SHEET` | Spreadsheet ID of *Cifras semanales* |
| `GROWTH_REPORTS_SHEET` | Spreadsheet ID of *Informes del estratega*; needed only by `report` |
| `VISIBILITY_REPORT_DIR` | Optional local directory, shared with the collector; must be outside the repository |

Keep these values in your shell profile or password manager, not in the repository.

## Run

```bash
python3 tools/growth-loop/growth_log.py read
```

`read` writes the experiment log and the weekly figures to
`<report dir>/growth-log.json`. Each row carries its sheet row number as `_row`.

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

An unknown column, a missing or repeated key, a value above the 50,000 characters a
cell holds, or a table above 2,000 rows refuses the whole file before anything is
written. A configuration, permission or API error exits with status 2.

```bash
python3 tools/growth-loop/growth_log.py report [--dry-run] 2026-W48
```

`report` copies `<week>-estratega.md` and `<week>.md` from the report directory into
the week's row of *Informes del estratega*, so agents that cannot reach this
workstation, such as the [daily digest](../../docs/marketing/growth-system.md#daily-digest),
read them from Drive. The service account writes rows to a sheet the owner created
because it cannot own files in a personal drive. Running it again for an unchanged
week writes nothing.

## Unattended weekly run

`run-weekly.sh` is meant for cron in a dedicated, clean clone of the repository. Each
attempt pulls the clone and, when the month's SEO audit report is missing, runs the
`seo-monthly-audit` skill first ([SEO audit collector](../seo-audit/README.md)); a
failed audit is logged and retried by the next attempt without stopping the loop. It
then works out the latest settled week, runs the `growth-loop` skill through the
Claude Code CLI when the week's strategist report is missing, and runs `report`. It needs the CLI installed and signed in, and the settings above
at the top of `~/.bashrc`, before its non-interactive guard. Each attempt writes a log
to `~/.local/share/gameometro/growth-loop-logs/` (`GROWTH_LOOP_HOME` moves it).

```bash
0 9,21 * * 4,5 bash <clone>/tools/growth-loop/run-weekly.sh
```

The run allows only the read tools of the claude.ai Google Drive connector, so the
skill can find the ChatGPT department's weekly summary. The CLI must see that
connector: `claude mcp list` in the clone shows it as connected. Run `claude` once in
the clone and accept the trust dialog, or the CLI ignores the repository's
`.claude/settings.json`. Cron fires only while the machine is awake, and the four
attempts per week are the retries.

## Tests

```bash
python3 -m unittest discover -s tools/growth-loop -p 'test_*.py'
```

The tests use a fake Sheets API and never reach the network.
