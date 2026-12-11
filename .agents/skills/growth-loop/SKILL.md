---
name: growth-loop
description: Run Gameómetro's weekly growth loop as the strategist. Reads the week's visibility data, the private experiment log and the ChatGPT department's weekly summary; records the week's figures, closes experiments whose review date has passed, proposes at most three new ones, and writes a private strategist report. Use when the owner or the weekly scheduled task asks for the growth loop or the strategist report. Do not use to publish, contact anyone, spend, or change the product.
---

# Growth loop

Close the week: what each experiment achieved, what to stop, and at most three new
experiments. The [growth system design](../../../docs/marketing/growth-system.md#weekly-loop)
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
   none, say so in the report and continue with the Claude department's data.
4. **Week's figures.** Prepare the `weeks` row for the ISO week:
   - visits: GA4 sessions from the visibility data, noting the consent bias;
   - sign-ups: only a figure the owner supplied from the *Gameómetro · Growth*
     dashboard, marked as an estimate; otherwise leave it empty with a note;
   - activation: `sin medir` until a measurement exists.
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
7. **Write the log.** Write the changes to `<report dir>/<week>-growth-changes.json`,
   run `apply --dry-run`, check the plan matches what you intend, then run `apply`.
8. **Report.** Write `<report dir>/<week>-estratega.md` in Spanish using the outline
   below, then run `python3 tools/growth-loop/growth_log.py report <week>` to copy it
   to *Informes del estratega*. If that fails, report its message. Give the owner the
   path and a five-line summary.

## Report outline

```text
# Informe del estratega <week> (<start>–<end>)
Fuentes: visibility report, log, ChatGPT summary (each: read / missing and why)
1. Cifras de la semana: visits, sign-ups, activation (or why not measured)
2. Experimentos revisados: ID → metric vs range → result → decision
3. Experimentos en curso: ID → next review date
4. Propuestas (máx. 3): hypothesis → metric and range → owner action → cost
5. Límites: consent bias, small numbers, missing sources
```

## Documentation portal

When this skill adds or changes documentation, apply the mandatory
[portal inclusion rule](../../../docs/README.md#portal-inclusion) before handoff.
The canonical rule owns source inclusion, reader navigation and focused validation.
