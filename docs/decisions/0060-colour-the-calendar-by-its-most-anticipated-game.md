# ADR-0060: Colour the calendar by its most anticipated game

- **Status:** Accepted (owner decision, 2026-12-28)
- **Date:** 2026-12-28
- **Owner:** Ruben Hernandez
- **Scope:** The expectation colours of the release calendar, the Wishlist calendar and the former weekly home timeline
- **Related:** [ADR-0041](0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md),
  [ADR-0042](0042-manage-approved-product-settings-in-postgresql.md),
  [ADR-0057](0057-rank-every-general-view-by-one-stored-editorial-order.md)

## Context

The calendar coloured a day by the sum of its games' interest, and the home a week by the sum of its
days against seven times the thresholds. Three effects made that sum measure volume:

- **A game added at most 100 and red started at 150.** One game alone could never reach it.
- **Interest was scaled within the day.** The best of a day of unknown games scored almost as much
  as a blockbuster.
- **Every game added something.** Enough of them always reached red.

On a copy of the local catalogue, between October 2026 and March 2027, the correlation between a
day's total and its number of games was 0.93, and 82 of 162 days were red. A Friday with 133 games
and none widely anticipated was red; the day *Fable* launches was orange. No threshold separated both cases.

## Decision

**One expectation per game, on a fixed scale from 0 to 100.** It comes from the attention that
`ATT-010` already stores, so it depends neither on the day nor on a filter. `ATT-011` owns the
formula. A period list counts four fifths, because it only compares the games of its own dates.
Provider interest is multiplied by 1.25, because few games climb its logarithmic scale.

**The strongest game decides the day.** The approved levels start at 25, 45, 65 and 90; red is kept
for events. Three or more games on a day's strongest level raise it by one, only from yellow or
orange, so quantity counts only among anticipated games.

**Historical weekly home timeline.** A week took its strongest day's colour. The owner-selected
[Horizonte opening](../development/frontend-design.md#home) replaces those weekly aggregates
with individual games. Calendar expectation levels remain unchanged.

**The API serves the level.** `GET /release-calendar` and the Wishlist calendar return
`expectationLevel`, from 1 to 5. The browser adds nothing up and knows no threshold.

**The editorial weight disappears.** Since ADR-0057 it only mixed the daily total.

## Compatibility and migration

OpenAPI 7.0.0 is incompatible. It removes `totalHype`, `totalAttention` and `interestThresholds`
from the calendar, and `attention.editorial-weight`, `calendar.minimum-hypes` and the four
`calendar.*-interest-hypes` settings. The frontend is the only supported client and ships with the
backend.

The new `calendar.*-expectation` settings have new keys on purpose: an old override applied to a
daily total and would be misread as a score. Old rows are ignored, so every deployment starts from
the approved levels and the operator adjusts them again if needed. No database migration is needed.
`catalogue.attention_scale.editorial_weight` stays, unread, so the previous release can still run.

## Alternatives considered

- **Move the thresholds.** They only change how much volume reaches red.
- **Average the day's games.** A blockbuster among many small releases would lose its colour.
- **A steeper sum, such as a power mean.** It separates the cases, but the operator could not tell
  why a day has its colour.
- **A stricter scale for weeks.** A week could then be orange with a red day inside.

## Consequences

- Without an editorial list, only very high provider interest reaches red.
- A single strong game now colours a day with few releases, and most days are grey or blue.
- A list or signal change reaches the colours after the background step, as in every other view.
- On calendars restricted to Spanish-developed games, a day keeps the expectation of the general
  catalogue; the order of its games still follows `ATT-009`.

## Evidence

The implemented query ran on 2026-12-28 over a disposable copy of the local catalogue, with its loaded
editorial lists and the default levels:

| Reading | Before | After |
|---|---|---|
| Red days, October 2026 to March 2027, of 162 | 82 | 9 |
| Red weeks, October 2026 to May 2027, of 34 | 13 | 11 |
| The 133-game Friday | Red | Blue |
| New Year's Eve, 19 games | Red | Grey |
| *Fable*, on a day of two games | Orange | Red |

One month of 3,239 releases took 7 ms and returned 31 rows, with one key lookup per release in range.
Production was not measured.

## Reconsider when

- Red stops marking the launches the owner considers events.
- Months without an editorial list look flat.
