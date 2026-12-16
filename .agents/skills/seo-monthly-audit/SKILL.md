---
name: seo-monthly-audit
description: Run Gameómetro's monthly SEO audit. Collects the sitemap, a month-seeded sample of public pages, 28 days of Search Console data and URL inspections with tools/seo-audit/audit.py, then writes a private Spanish report with at most five evidence-backed proposals for indexing, canonicals, titles, structured data, internal links and performance. Use when the owner or the scheduled runner asks for the SEO audit, or to turn an accepted audit proposal into an issue. Do not use to change the site, Search Console or the product.
---

# Monthly SEO audit

Find what keeps Gameómetro's pages out of search results, or from ranking, and turn
each finding into a short proposal the owner can accept. The
[growth system design](../../../docs/marketing/growth-system.md) owns the SEO role, its
autonomy level and the weekly quota of SEO fixes (D9). The
[search-engine discoverability research](../../../docs/research/search-engine-discoverability.md)
owns the route inventory, the sitemap and canonical design and the rendering reopening
triggers. This skill applies them; it never redefines them.

## Hard rules

- **Figures stay private.** The repository is public. Never commit the audit, or paste
  figures, queries or page lists into GitHub or a repository document. An accepted
  proposal becomes an issue that describes the evidence without traffic figures or
  queries.
- **Read only.** Never change the site, the product, Search Console or the sitemap from
  this skill. Fixes go through the delivery lifecycle as issues and pull requests.
- **No credentials in context.** Do not read `.env` files, gcloud credential stores or
  key files. The collector mints its own token; if it fails, report its message.
- **Evidence before interpretation.** Every finding cites a field of the audit JSON, the
  weekly visibility JSON, or a file in the repository, or is labelled a hypothesis.
- **The sample is a sample.** Inspections cover a few pages per sitemap partition.
  Report counts with the sample size ("2 of 51 sampled game pages"), never as a
  site-wide percentage.
- **At most five proposals.** Fewer is fine. Never pad.
- **Approved decisions stand.** A proposal that would change an approved decision, such
  as adding a rendering stack or changing the canonical game URL, says which decision it
  reopens and which trigger fired. Without a fired trigger, it is not proposed.

The external `seo-audit`, `schema` and `programmatic-seo` skills are advisory input for
the checks below. They never override this skill or the repository decisions.

## Workflow

1. **Collect** unless the owner supplies a file. The collector's
   [README](../../../tools/seo-audit/README.md) owns the settings and the command. It
   prints one status line per section. Report a `skipped` or `error` section as such;
   never guess around it.
2. **Load** `<report dir>/<YYYY-MM>-seo.json`, last month's audit if present, and the
   latest weekly visibility JSON (`<report dir>/<week>.json`) for PageSpeed, sitemap
   errors and the fixed URL-inspection sample. The Search Console *Pages* report
   (indexed versus not indexed, by reason) and the crawl stats have no API. Use the
   latest figures in the strategist reports (`<report dir>/<week>-estratega.md`,
   section 1), which come from the ChatGPT department's monthly reading, and say when
   they are missing.
3. **Check each area**, from the data and the repository:
   - **Indexing.** Coverage state per group in the inspected sample. Sitemap URLs per
     group against pages with impressions per group. Sitemap partitions that failed or
     changed size since last month.
   - **Canonicals.** Pages whose canonical is not themselves, and inspections whose
     Google-selected canonical differs from the declared one.
   - **Titles and descriptions.** Missing, very short or very long ones, and duplicates
     in the sample. For a pattern, find where the frontend or the served entry point
     builds that head, and name the file.
   - **Structured data.** The rich-results verdict, types and issues of the inspected
     pages. JSON-LD is added client-side by design, so its absence from the raw HTML is
     expected and is not a finding.
   - **Internal links.** Inspected pages whose only referrers are outside the site, or
     that Google knows only from the sitemap. Check the route inventory and the frontend
     links that should reach that kind of page.
   - **Performance.** The latest weekly PageSpeed results.
   - **Search opportunities.** Queries in striking distance (position 8–20) and pages
     with impressions but few clicks. Each names the page that should rank and what it
     lacks.
4. **Check the #537 rendering reopening triggers** in the research and mark each one
   fired, not fired or not enough data.
5. **Propose at most five changes.** Order them by expected effect per effort. Each one
   gives:
   - the evidence;
   - the expected effect and the indicator it should move (search impressions, clicks
     or indexed pages);
   - the change it needs (file, route or content) and its size (S, M or L);
   - whether it needs an owner decision.

   Mark the ones that fit the weekly plan's quota of one or two SEO fixes. The
   strategist picks them up from this report.
6. **Write** `<report dir>/<YYYY-MM>-seo.md` in Spanish, using the outline below. Give
   the owner the path and a five-line summary.
7. **When the owner accepts a proposal**, in a later interactive session, open one issue
   per accepted proposal. Follow the issue workflow in
   [work management](../../../docs/development/work-management.md). The issue states
   the problem, the evidence without figures, the private audit it comes from (month
   and proposal number), the change and the acceptance criteria. Never open an issue
   for a proposal the owner has not accepted.

## Report outline

```text
# Auditoría SEO <YYYY-MM> (datos de búsqueda: <start>–<end>)
Estado de la recogida: one line per section (ok / skipped / error and why)
1. Resumen: three to five lines, the most important finding first
2. Indexación: sample coverage by group, sitemap vs pages with impressions, changes since last month
3. Canónicas
4. Títulos y descripciones
5. Datos estructurados
6. Enlaces internos
7. Rendimiento
8. Oportunidades de búsqueda
9. Disparadores de #537: fired / not fired / not enough data
10. Propuestas (máx. 5): evidence → change → effect → size → owner decision? → fits the weekly quota?
11. Límites: sample size, data delay, what has no API, what was not collected
```

## Documentation portal

When this skill adds or changes documentation, apply the mandatory
[portal inclusion rule](../../../docs/README.md#portal-inclusion) before handoff.
The canonical rule owns source inclusion, reader navigation and focused validation.
