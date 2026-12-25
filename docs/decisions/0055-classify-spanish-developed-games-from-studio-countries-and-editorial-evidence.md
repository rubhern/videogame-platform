# ADR-0055 — Classify Spanish-developed games from studio countries and editorial evidence

- **Status:** Proposed
- **Date:** 2026-12-25
- **Owner:** Ruben Hernandez
- **Issue:** [#614](https://github.com/rubhern/videogame-platform/issues/614)

## Context

**Videojuegos españoles** needs to know which catalogued games were developed in Spain.
IGDB states a country per company and which companies developed a game. That evidence is
incomplete: on 2026-12-25 only 34 % of the companies credited in the local catalogue had
a country, and some countries were wrong
([coverage record](../research/spanish-games-coverage.md)). Credits also name studios that
only converted a game to another platform.

The rule has to hold for the whole catalogue, survive every synchronization and serve
public pages from PostgreSQL alone.

## Decision

The owner approved the hybrid classification and its precedence on 2026-12-23: the
operator's exception for the game, then the operator's country for each developer, then
the country IGDB reports, and otherwise an unknown origin. The rules are `ORI-001`–`ORI-005`
in the [domain model](../architecture/domain/mvp-domain-model.md#canonical-invariant-register).

- **Evidence stays apart.** The provider's country lives on `catalogue.company`. The
  operator's corrections and exceptions live in two tables that synchronization never
  writes. Removing a row restores the automatic result.
- **The result is a projection.** `catalogue.spanish_game` holds exactly the games
  classified as Spanish. One SQL function computes it and statement-level triggers on the
  four source tables call it for the affected games only, inside the writing transaction.
  Every writer locks the catalogue publication row first, so two writes cannot compute from
  each other's stale state.
- **The rule has one domain statement.** `SpanishOriginPolicy` explains a single game to
  the operator. An integration test keeps it equal to the SQL function.
- **Countries arrive with the ordinary synchronization.** After a run has read its whole
  interval, it asks IGDB for the companies whose country was never read or was read more
  than 30 days ago, 500 per request and at most 100 requests per run. The stored
  observation time is the only cursor, so an interrupted catch-up resumes in the next run.
  An answer without a country, or no answer, keeps the last valid one.
- **Views are the existing ones with a scope.** Releases, calendar, Destacados, Próximos
  destacados, catalogue and TOPómetro take one `spanishOnly` parameter. Their queries probe
  the projection by key before ranking, counting and paging. No ranking is duplicated.

## Editorial order of the section

Owner decision, 2026-12-25. The section has its own annual editorial list, and the views ordered
by interest follow `ATT-009`: listed games first by score, then the rest by provider interest.

The general formula did not work inside the scope. The general lists name few Spanish games, so
almost every candidate had no editorial score. With the operator's editorial weight at its
maximum, provider interest counted for nothing and those games tied, which left them in an
arbitrary order. The Spanish order therefore ignores that weight, and its lists only move games
up. They never exclude one.

- **One list per calendar year.** Few Spanish games launch in a month, and scores given for one
  month are not comparable with those of another. The general period lists are ignored for the
  same reason. A year without its own list uses the scores of its general annual list.
- **The same table and screens.** A flag marks the list in `catalogue.editorial_attention_list`,
  and the unique index allows one general and one Spanish list per year. General reads ignore the
  Spanish ones.
- **Scored on each request, also in the catalogue.** The general catalogue orders by a stored
  interest ([ADR-0056](0056-store-release-attention-on-one-catalogue-wide-scale.md)), which ignores
  the Spanish lists. The Spanish one scores its games after its filters, and its cost follows
  the number of classified games.
- **Two halves of one scale.** Listed games take the upper half of the 0–100 scale and the others
  the lower half. One expression orders both groups, and pagination keeps its total order.
- **Its own ranking minimums.** The Spanish TOPómetro has one base minimum per source for the
  general ranking and one for the annual ranking. They start at the general defaults.

## Alternatives

- **Compute the origin in each query.** Every candidate would need its credits, countries,
  corrections and exception. The projection turns that into one key probe and keeps the
  rule in one place.
- **Recompute the projection from application code after each write.** Synchronization,
  repair, corrections and exceptions would each have to remember it. A missed caller would
  leave wrong public results without an error.
- **Ask for the country with every game.** IGDB can expand it inside the game query, but
  companies repeat across games, and games outside the synchronized interval would never
  receive theirs.
- **A general country facet for every country.** No approved need exists. The stored
  evidence is general, and only the projection and the parameter are specific to Spain.
- **Score Spanish games in the general annual list.** At most 25 games fit in it and it decides
  which games enter the general selection of the year, so adding Spanish games would displace others.
- **Lower the editorial weight.** It would change every general view to repair one section.
- **A tag on each game set by hand.** It would not scale to new releases, and one studio
  correction already covers all of a studio's games.

## Consequences

- Writes that change a developer credit, a country or an editorial decision do a little
  more work, proportional to the affected games. The most credited studio seen has 150 games.
- The rule exists in Java and in SQL. The equality test is what keeps that acceptable.
- The first synchronization after the upgrade reads the countries of the existing
  companies. With 40,646 companies it needs 82 requests and fits in one run.
- A previous application version ignores the new columns and tables, and its writes still
  maintain the projection through the triggers. It cannot tell the two annual lists of a year
  apart, so delete the Spanish lists before running it against the migrated database.

## Reconsider when

- another country or a studio directory is approved, which would call for a projection
  keyed by country;
- the corrections grow beyond what one operator can review;
- IGDB changes how it states company countries.
