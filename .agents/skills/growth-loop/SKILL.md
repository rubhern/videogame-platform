---
name: growth-loop
description: Run Gameómetro's weekly growth loop as the strategist. Reads the week's visibility data, the private experiment log and the ChatGPT department's weekly summary; records the week's figures, closes experiments whose review date has passed, proposes at most three new ones, measures the week's action plan against the quotas, plans the next week's actions, and writes a private strategist report. Use when the owner or the weekly scheduled task asks for the growth loop or the strategist report. Do not use to publish, contact anyone, spend, or change the product.
---

# Growth loop

Close the week: what each experiment achieved, what to stop, at most three new
experiments, whether the week's action plan met the quotas, and the plan for the next
week. The [growth system design](../../../docs/marketing/growth-system.md#weekly-loop)
owns the loop, the log's columns and states and the schedule. The
[guardrails](../../../docs/marketing/README.md#guardrails),
[brand voice](../../../docs/marketing/brand-voice.md) and
[roadmap](../../../docs/marketing/roadmap.md#growth-expectations-and-review) apply as
written; this skill never redefines them.

## Hard rules

- **Figures stay private.** The repository is public. Figures, the log's content and
  the report never go into GitHub or a repository document. Proposals that become
  issues are written without figures.
- **Read and propose.** The strategist writes only to the log, through
  `tools/growth-loop/growth_log.py`, and to the report. It never publishes, contacts,
  spends or changes the site. A proposal starts as `Propuesto`; only the owner moves
  it on.
- **No credentials in context.** Do not read `.env` files, gcloud credential stores or
  key files. The scripts mint their own tokens; if one fails, report its message.
- **Never delete or rewrite history.** Close an experiment with a result and a
  decision; never remove its row or change its hypothesis, metric or range after it
  started.
- **Honest attribution.** Every result cites a value from the data or is labelled a
  hypothesis. Never credit a session to one post, or activation to one channel,
  without evidence. Below about 100 sessions a week, compare absolute values and say a
  weekly change is noise until it persists.

## Workflow

0. **Run once per week.** Work out the latest settled ISO week the way the visibility
   collector does. If `<report dir>/<week>-estratega.md` already exists, say so and
   stop: a scheduled retry found the week already done.
1. **Visibility data.** Use `<report dir>/<week>.json` and `<week>.md` from the
   `visibility-report` skill. If the week's report is missing, run that skill first.
2. **Log.** Run `python3 tools/growth-loop/growth_log.py read` and load
   `<report dir>/growth-log.json`. Its [README](../../../tools/growth-loop/README.md)
   owns settings and errors. If it fails, stop and report the message: do not edit the
   sheets another way.
3. **ChatGPT department.** If the Google Drive connector is available, read that
   week's summary, the Doc `Resumen ChatGPT <week>` in the *Experimentos* folder
   ([convention](../../../docs/marketing/growth-system.md#weekly-loop)). If there is
   none, say so in the report and continue with the Claude department's data. The
   month's first summary also carries Search Console's *Pages* totals and crawl stats:
   copy them into section 1 of the report, so the SEO audit can read them.
4. **Week's figures.** Prepare the `weeks` row for the ISO week:
   - visits: GA4 sessions from the visibility data, noting the consent bias;
   - sign-ups: use the owner's [verified sign-up aggregate](../../../docs/development/observability.md#verified-sign-ups)
     for that verification week only. Otherwise leave it empty with a note;
   - activation: use only an owner-supplied [mature aggregate](../../../docs/development/observability.md#first-week-activation)
     for its creation week. Otherwise record `sin medir`.
   - monthly review only: use the owner-supplied [monthly return total](../../../docs/development/observability.md#monthly-return) for the closed month. Request it on days 1–6. Keep missing readings as `sin medir` outside weekly rows.
5. **Review experiments.** For each `En curso` experiment whose review date has
   passed, compare its metric with its expected range. Record the result and one
   decision: `mantener` with a new review date, `ampliar`, or `parar`. Set the state
   to `Cerrado` when the decision ends it. A `Propuesto` row the owner has not
   approved stays as it is.
6. **Propose at most three experiments.** Prefer the earliest funnel stage that
   explains the data and the next increments of the design. Each new `Propuesto` row
   gives a hypothesis, department, role, channel, metric, baseline, expected range,
   review date and the owner action it needs. A paid proposal states its cost, the free
   alternative and the expected impact per euro. Use the next free `E<n>` ID.
6a. **Measure the settled week's plan.** Read the action plan for `<week>` from the
   strategist report two runs back (`<report dir>/<week-2>-estratega.md`, or its copy
   in *Informes del estratega*). Mark each `P` item done, not done or *sin dato* from
   evidence only:
   - the `· ejecución` documents in *Experimentos/Partes*;
   - the *Registro de contactos*;
   - the ChatGPT summary.

   Then compare the totals with each D9 quota. With no plan for that week (the first
   runs), say so.
6b. **Plan the next ISO week.** Plan concrete items towards each D9 quota of the
   [owner decisions](../../../docs/marketing/growth-system.md#owner-decisions), using
   the running experiments, the data and what is ready in *Entregas*. For the SEO
   quota, take the proposals marked as fitting the weekly quota in the latest
   `<report dir>/<YYYY-MM>-seo.md` from the `seo-monthly-audit` skill. An SEO fix that
   needs a pull request is an item for the owner to accept, not a default.
   - Each item gives its ID (`P1`…), action, channel, quota line, who does it
     (Claude department, ChatGPT department or the owner) and the expected evidence.
   - Mark each item `por defecto` when D10 allows it, or `necesita sí` otherwise.
   - When a quota cannot be met within the guardrails and the brand voice, say why
     instead of padding it.
   - Draft no public text here; the daily digest drafts it when the item is due.
7. **Write the log.** Write the changes to `<report dir>/<week>-growth-changes.json`,
   run `apply --dry-run`, check its output matches what you intend, then run `apply`.
8. **Report.** Write `<report dir>/<week>-estratega.md` in Spanish using the outline
   below, then run `python3 tools/growth-loop/growth_log.py report <week>` to copy it
   to *Informes del estratega*. If that fails, report its message. Give the owner the
   path and a five-line summary.

## Report outline

```text
# Informe del estratega <week> (<start>–<end>)
Fuentes: visibility report, log, ChatGPT summary (each: read / missing and why)
1. Cifras de la semana: visits, sign-ups, activation (or why not measured); Search Console Pages totals and crawl stats when the summary carries them
2. Experimentos revisados: ID → metric vs range → result → decision
3. Experimentos en curso: ID → next review date
4. Propuestas (máx. 3): hypothesis → metric and range → owner action → cost
5. Plan de la semana <week>: P item → done / not done / sin dato → evidence; totals vs D9 quotas
6. Plan de la semana <next week>: P item → action → channel → quota → who → por defecto / necesita sí → evidence
7. Límites: consent bias, small numbers, missing sources
```

## Documentation portal

When this skill adds or changes documentation, apply the mandatory
[portal inclusion rule](../../../docs/README.md#portal-inclusion) before handoff.
The canonical rule owns source inclusion, reader navigation and focused validation.
