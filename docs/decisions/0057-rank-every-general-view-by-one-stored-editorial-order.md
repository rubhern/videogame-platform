# ADR-0057: Rank every general view by one stored editorial order

- **Status:** Accepted (owner decision, 2026-12-26)
- **Date:** 2026-12-26
- **Owner:** Ruben Hernandez
- **Scope:** The interest order of Destacados, Explorar, the calendar's chosen day, Próximos destacados and Explorar catálogo
- **Related:** [ADR-0041](0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md),
  [ADR-0042](0042-manage-approved-product-settings-in-postgresql.md),
  [ADR-0055](0055-classify-spanish-developed-games-from-studio-countries-and-editorial-evidence.md),
  [ADR-0056](0056-store-release-attention-on-one-catalogue-wide-scale.md)

## Context

The general views answered "which game matters more" in three ways. Weekly and monthly Destacados
used the period list and ignored the annual one. The year used the annual list mixed with IGDB
interest. Explorar and Próximos destacados mixed one editorial score, annual or period, with
interest. The lists come from separate language-model answers, so their scores are not comparable. A
game missing from the year's 25 could lead March above one that is in them.

Each view of a date range also scored its candidates on every request. A full year took a quarter of
a second on a copy of the local catalogue, and production is several times slower.

## Decision

**One order for every general view, whatever its dates.** The games the annual list of their year
scores come first, by that score. The games the period list scores follow, by that one. The others
follow by IGDB interest, which also breaks ties inside both groups. The code enforces this order, so
it never depends on what a model answers.

**The full-year views keep only listed games.** Destacados of the year and Más esperados rank the
games of that year's list alone, and by IGDB interest when the year has no list.

**The attention of each launch release is stored** (`ATT-010`) by the background step of ADR-0056 on
its catalogue-wide scale. A date range looks its releases up by key and takes each game's strongest
one. Explorar catálogo reads the same value.

**A re-release is judged against its own month.** A release counts as one when another launch of the
game ended before the month it starts in. It gets no annual score and keeps the approved share of its
own signals. A launch staggered over platforms or regions within one month stays one launch.

**The period prompt receives the annual list.** The application adds the loaded annual games of the
current and the next year with their scores, and asks the model not to contradict them. The preview
warns when a period file scores an unlisted game above a listed one. The warning never blocks the
load, because the order already corrects the contradiction.

**The Spanish prompt receives it too.** It carries the Spanish-developed games of the year's general
annual list. The preview warns when the Spanish file reverses their order, places another game above
them or leaves one out. The application does not enforce that order: the Spanish list is made only
for its own section, so the operator decides.

**Two reads keep their own rule.** Views of Spanish-developed games follow `ATT-009`. The calendar's
daily total still mixes both blocks with the operator's editorial weight (`ATT-011`), because its
approved colour bands apply to that sum. The weight no longer changes any order.

## Alternatives considered

- **Keep the period list in charge of weeks and months.** The owner rejected it: a game left out of
  the year's most anticipated should not lead its month over one that is in the list.
- **Only instruct the model.** Its answers are not deterministic, and a list already loaded would
  still contradict the annual one.
- **Store two flags, annual and period.** A flag does not order by itself. Each request would still
  read the scores and compute the interest to sort inside each group.
- **A bigger editorial weight.** No weight below 100% guarantees that a listed game leads, and it
  cannot tell the annual list from the period one.

## Consequences

- Destacados, Explorar, the chosen day and Próximos destacados agree on the same games.
- A filter no longer changes a game's interest, and neither does the range, except through a
  re-release of another month.
- A loaded list, a new signal or a new weight reaches these views when the background step runs,
  usually within seconds, and not on the next read. After a weight change the views mix both weights
  until the step finishes, as ADR-0056 accepted for Explorar catálogo.
- An annual list that misses a game keeps it below every listed one in all views. The correction is
  to refresh the annual list.
- The formula of general reads lives only in the migration function. The ranged SQL keeps its own
  for Spanish-developed games and the calendar's totals.
- Every refresh of a game writes its attention rows too.

## Evidence

Median times in milliseconds of each complete read on PostgreSQL 18.4 limited to one CPU and 768 MB,
over a disposable copy of the owner's local catalogue (148,215 games, 280,442 releases) with a
synthetic annual list for 2026.

| Read | Before | After |
|---|---|---|
| Destacados, a week | 8 | 7 |
| Destacados, November 2026 | 28 | 12 |
| Destacados, the year | 258 | 5 |
| Destacados indie, the year | 195 | 7 |
| Más esperados | 39 | 5 |
| Próximos destacados | 76 | 70 |
| Explorar, November 2026 by interest | 37 | 21 |
| Explorar, the year by interest | 303 | 102 |
| Explorar, the year by interest, page 100 | 302 | 111 |
| Calendar month (unchanged query) | 12 | 12 |

The migration took about 25 seconds and stored 81,464 rows in 14 MB. Refreshing 100 games took 0.5
seconds. Production was not measured with this change.

## Reconsider when

- The annual lists often miss games that clearly matter.
- The delay after loading a list confuses the operator.
- The calendar's colours need to follow the same order as the views.
