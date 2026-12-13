# SEO audit collector

`audit.py` gathers the data for Gameómetro's monthly SEO audit into a local JSON file.
The `seo-monthly-audit` agent skill (`.agents/skills/seo-monthly-audit/`) turns that
file into a private report with at most five proposals. The
[growth system design](../../docs/marketing/growth-system.md) owns the SEO role and its
cadence, and the
[search-engine discoverability research](../../docs/research/search-engine-discoverability.md)
owns the route inventory and sitemap design the audit checks against.

The collector only reads. It uses the Python standard library and reuses the
[visibility collector](../visibility-report/README.md)'s service account, token and
page grouping.

| Section | Source | Content |
|---|---|---|
| `sitemap` | Anonymous requests | Every sitemap partition with its status and URL count by page group, and the month's sample: every static page plus a few URLs per game partition, chosen from the month so each month audits other pages |
| `pages` | Anonymous requests | For each sampled page: status, redirect, canonical and whether it points to itself, robots meta, title, description and their lengths, `og:image`, `lang`, JSON-LD in the served HTML; duplicate titles and descriptions within the sample |
| `search` | Search Console API | The last settled 28 days and the 28 before: totals, pages with impressions by group, queries in positions 8–20, and the listable pages with most impressions |
| `inspection` | Search Console URL Inspection API | For up to 80 sampled pages: index verdict and coverage, fetch state, last crawl, Google and declared canonicals, referring URLs (internal and total), sitemap membership and rich-result types and issues; coverage by group |

Public profile, personal, search and administration paths never appear individually,
as in the visibility collector.

## Prerequisites

The visibility collector's one-time setup. The service account needs only its
**Restricted** Search Console access.

## Settings

| Variable | Required | Meaning |
|---|---|---|
| `VISIBILITY_SERVICE_ACCOUNT` | For `search` and `inspection` | The visibility collector's service account email |
| `VISIBILITY_SITE` | No | Search Console property, default `sc-domain:gameometro.com` |
| `VISIBILITY_ORIGIN` | No | Public origin, default `https://gameometro.com` |
| `VISIBILITY_REPORT_DIR` | No | Output directory, default `~/.local/share/gameometro/visibility-report`; must be outside the repository |

## Run

```bash
python3 tools/seo-audit/audit.py
```

The output is `<report dir>/<YYYY-MM>-seo.json`, labelled with the current month. Use
`--month 2026-12` to relabel a run and reseed its sample, and `--max-inspections` to
inspect fewer pages. The run prints one status line per section. A section without
settings is `skipped`. A failed section is `error` and the exit status is 1. A missing
gcloud session stops the run with exit status 2.

The strategist's cron runs the skill once a month, before the weekly loop; see the
[growth loop tool](../growth-loop/README.md#unattended-weekly-run).

## Tests

```bash
python3 -m unittest discover -s tools/seo-audit -p 'test_*.py'
```

The tests use recorded response shapes and never reach the network.
