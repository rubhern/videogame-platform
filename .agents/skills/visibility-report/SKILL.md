---
name: visibility-report
description: Produce Gameómetro's weekly visibility report from the local JSON written by tools/visibility-report/collect.py (Search Console, GA4, PageSpeed Insights and public-site checks). Compares the week with the previous one, checks the #537 rendering reopening triggers and the growth indicators, and proposes at most three actions. Use when the owner asks for the weekly visibility, SEO or traffic report. Do not use to change tracking, the product or the site.
---

# Visibility report

Turn one week of collected data into a short, honest report for the owner. The
[growth and promotion area](../../../docs/marketing/README.md) owns the guardrails and
the [roadmap](../../../docs/marketing/roadmap.md#growth-expectations-and-review) owns the
indicators, review cadence and diagnosis order. This skill applies them; it never
redefines them.

## Hard rules

- **Figures stay private.** The repository is public. Never commit a report, paste
  figures, queries or page lists into GitHub, or copy them into repository documents.
  Only owner-approved proposals become issues, written without traffic figures.
- **Read only.** Never change GA4, Search Console, the site or the product from this
  skill.
- **No credentials in context.** Do not read `.env` files, gcloud credential stores or
  key files. The collector mints its own token; if it fails, report its message.
- **Evidence before interpretation.** Every statement cites a value from the JSON, or
  is labelled a hypothesis. Never invent a cause.
- **Small numbers.** Below about 100 sessions or 100 clicks per week, show absolute
  values and changes, not percentages, and say that a weekly change is noise until
  it persists.

## Workflow

1. **Collect** unless the owner supplies a file. The collector's
   [README](../../../tools/visibility-report/README.md) owns the settings and command.
   The run prints one status line per section; a `skipped` or `error` section is
   reported as such, never guessed around.
2. **Load** `<report dir>/<week>.json` and, if present, the previous week's file. The
   collector already carries previous-week values for Search Console and GA4; use the
   older file only for sections without them (sitemaps, inspections, PageSpeed, edge).
3. **Compare** the week with the previous one per section:
   - Search Console: clicks, impressions, CTR and position in total and by group;
     queries and pages that entered or left the top lists. Compare each spelling in
     `brand_queries` separately. A missing or null result means no reported data.
     Track the four legal pages by last crawl and indexing state. Their exclusion
     by `noindex` is expected and is not a rendering failure.
   - GA4: sessions and users, channel mix, social and campaign sources, page groups,
     dictionary events. Always state the consent bias.
   - Sitemaps and URL inspection: submitted count, errors, and any sampled page whose
     verdict, coverage or canonical changed, or whose `google_canonical` differs from
     `user_canonical`.
   - PageSpeed: lab score and LCP/CLS/TBT per page; field data only when present,
     noting `origin_fallback`.
   - Edge: robots and sitemap shape, sampled pages' status and canonical, and the
     `hosts` checks (for example, whether `www` still serves a parking page; see #654).
4. **Check the #537 reopening triggers** in the
   [rendering evaluation](../../../docs/research/search-engine-discoverability.md#rendering-evaluation-increment-4)
   and mark each one fired, not fired or not enough data. The URL-inspection sample and
   PageSpeed results are the evidence the collector provides. The Search Console
   *Pages* report (indexed versus not indexed by reason) has no API, so ask the owner
   for it when a trigger depends on it.
5. **Read the growth indicators** in the roadmap that this data covers (reach and
   visits). Say plainly that sign-up, activation and return are not in this data. If
   quarterly ranges exist (#651), flag any indicator below its lower bound and how
   many weeks in a row; three weeks starts the diagnosis order in the roadmap.
6. **Propose at most three actions.** Each names the evidence, the indicator it
   should move, its size and whether it needs an owner decision. Prefer the earliest
   funnel stage that explains the problem.
7. **Write** the report to `<report dir>/<week>.md`, in Spanish unless the owner asks
   otherwise, using the outline below. Give the owner the path and a five-line summary.
   In the weekly loop, the `growth-loop` skill reads this report next; it owns the
   experiment log, so this report's proposals do not go there directly.

## Report outline

```text
# Informe de visibilidad <week> (<start>–<end>)
Estado de la recogida: one line per section (ok / skipped / error and why)
1. Resumen: three to five lines, the most important change first
2. Búsqueda (Search Console): totals and groups vs previous week; notable queries/pages
3. Indexación: sitemap, sampled inspections, #537 triggers table
4. Visitas (GA4): totals, channels, sources, page groups, events; consent caveat
5. Rendimiento (PageSpeed): per page and strategy; field data if any
6. Sitio público: robots, sitemap, canonicals, hosts
7. Indicadores de crecimiento: covered indicators vs ranges, weeks below bound
8. Propuestas (máx. 3): evidence → action → indicator → size → owner decision?
9. Límites: data delay, consent bias, small numbers, what was not collected
```

## Documentation portal

When this skill adds or changes documentation, apply the mandatory
[portal inclusion rule](../../../docs/README.md#portal-inclusion) before handoff.
The canonical rule owns source inclusion, reader navigation and focused validation.
