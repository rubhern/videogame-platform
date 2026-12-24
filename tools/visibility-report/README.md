# Visibility report collector

`collect.py` gathers one week of Gameómetro visibility data into a local JSON file.
The `visibility-report` agent skill (`.agents/skills/visibility-report/`) turns that
file into the weekly report. The [growth and promotion area](../../docs/marketing/README.md)
owns the purpose, guardrails and review cadence.

The collector only reads. It uses the Python standard library and needs no package
installation.

| Section | Source | Content |
|---|---|---|
| `search_console` | Search Console API | Clicks, impressions, CTR and position for the week and the week before, in total and by page group; top queries and listable top pages, plus exact brand queries with and without the accent for both weeks (null when unreported) |
| `sitemaps` | Search Console API | Submitted sitemaps, their submitted URL count, errors and warnings |
| `url_inspection` | Search Console URL Inspection API | Index verdict, coverage, fetch state and canonicals for a fixed sample: `/`, `/lanzamientos`, `/topometro`, `/plataformas` and up to three game pages, plus the four legal pages to monitor their exclusion |
| `ga4` | Google Analytics Data API | Sessions, users, channels, top sources, page groups and events for both weeks |
| `pagespeed` | PageSpeed Insights API | Lab performance and, when available, field Core Web Vitals for the home, Lanzamientos, TOPómetro and one game page, on mobile and desktop |
| `edge` | Anonymous requests | `robots.txt`, the sitemap index, status and canonical of the sampled pages, and the `http` apex and `www` hosts |

Pages are reported by bounded group (`game`, `platform`, `releases` and so on). Public
profile, personal, search and administration paths never appear individually.

## Prerequisites

One-time owner setup in a dedicated Google Cloud project, separate from the project
that holds the production sign-in client:

1. Enable Search Console API, Google Analytics Data API, PageSpeed Insights API and
   IAM Service Account Credentials API.
2. Create a service account with no project roles. Grant your Google user
   `roles/iam.serviceAccountTokenCreator` on that service account only.
3. Add the service account to the Search Console property as a **Restricted** user,
   and to the GA4 property as a **Viewer**.
4. Create an API key restricted to PageSpeed Insights API. Without one, PageSpeed uses
   a shared anonymous quota that is often exhausted (HTTP 429).
5. Sign in locally with `gcloud auth login`.

No key file is created. Each run uses your gcloud session to mint a 15-minute token
for the service account, limited to `webmasters.readonly` and `analytics.readonly`.

## Settings

| Variable | Required | Meaning |
|---|---|---|
| `VISIBILITY_SERVICE_ACCOUNT` | For every Google section | Service account email |
| `VISIBILITY_GA4_PROPERTY` | For `ga4` | Numeric GA4 property ID, not the `G-` measurement ID |
| `PAGESPEED_API_KEY` | For a reliable `pagespeed` | PageSpeed Insights API key; never written to the output |
| `VISIBILITY_SITE` | No | Search Console property, default `sc-domain:gameometro.com` |
| `VISIBILITY_ORIGIN` | No | Public origin, default `https://gameometro.com` |
| `VISIBILITY_REPORT_DIR` | No | Output directory, default `~/.local/share/gameometro/visibility-report`; must be outside the repository |

Keep these values in your shell profile or password manager, not in the repository.

## Run

```bash
python3 tools/visibility-report/collect.py
```

By default it collects the latest Monday–Sunday week whose Sunday is at least three
days old, because Search Console figures take about that long to settle. Use
`--week 2026-W48` for a specific ISO week and `--skip-pagespeed` to leave out the
slowest section. The output is `<report dir>/<week>.json`.

The run prints one status line per section. A section without settings is `skipped`.
An API failure, or a section where every request failed, marks only that section as
`error`, and the exit status is 1. A missing gcloud session or refused impersonation
stops the run with exit status 2 and explains what is missing.

## Tests

```bash
python3 -m unittest discover -s tools/visibility-report -p 'test_*.py'
```

The tests use recorded response shapes and never reach the network.
