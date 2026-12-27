# ADR-0056: Store release attention on one catalogue-wide scale

- **Status:** Accepted (owner decision, 2026-12-26)
- **Date:** 2026-12-25
- **Owner:** Ruben Hernandez
- **Scope:** The interest order and the read cost of Explorar catálogo (`UC-019`)
- **Related:** [ADR-0041](0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md),
  [ADR-0042](0042-manage-approved-product-settings-in-postgresql.md),
  [ADR-0048](0048-project-presented-releases-for-platform-catalogue.md),
  [ADR-0055](0055-classify-spanish-developed-games-from-studio-countries-and-editorial-evidence.md)

## Amendment 2026-12-26

[ADR-0057](0057-rank-every-general-view-by-one-stored-editorial-order.md) stores the attention of every
launch release, not only the presented one, and the views of a date range read it too. The statements
below that those views compute their attention on each request, or apply a weight from the next read, no
longer hold for general reads.

## Context

On 2026-12-25 production answered 503 to Explorar catálogo without a platform, in any order, and to
Windows PC by interest, its default order. Each request reached the five-second read limit. The
catalogue held about 170,000 games and PC about 137,000.

The page was bounded but its order was not. Release attention compares each game with the strongest
candidate of the filtered scope, so every request read the signals of every candidate before it
knew the first page. Without a platform, every request also compared the platform winners of the
whole catalogue. The genre facet unpacked the genres of every game. ADR-0041 named this limit as a
reason to reconsider, and the owner intends to import games released before 2017.

## Decision

Store the attention of each presented release and keep it on one scale for the whole catalogue
(`ATT-010`). The strongest signals and the operator's weights that scale uses live in one row with a
revision. The formula of ADR-0041 does not change. Every view of a date range still computes its
attention on each request, among the candidates of that range.

The catalogue of Spanish-developed games (#614) does not use the stored attention. It has its own
order (`ATT-009`), scored on each request because it only concerns a few hundred games. Their
editorial lists never count in the stored attention.

Add a projection of the release that presents each game across all platforms, beside the one per
platform of ADR-0048. Both are written by the same function in the same transaction.

Writers and scoring are separate:

- A change to a title, date, genre or score still refreshes the game's presentations in the
  writer's transaction, because pages show those facts.
- A changed signal or editorial entry only marks its games. A background step scores them again in
  small batches and skips a game another writer holds.
- A changed weight, or a strongest signal that moves more than 5% on the log scale, opens a new
  revision. The same step then scores the whole catalogue again. The signals are compared once
  after each synchronization.

The step keeps no state of its own. It can stop at any point and run in several instances at once.
It reads local data only and never calls the provider.

An unfiltered page is a prefix of its order's index. With a filter that prefix could hold almost the
whole scope before it fills a page, because the most anticipated games of an early year come after
every later one. A request with any filter therefore resolves its games first, on one covering index
that holds the filters and the keys of every order, and costs about what its exact total costs. A
search, a group of platforms and the games still to come answer their facets from that same pass.
The table is read only for the games of the page. The validity bounds are also stored as plain
dates, because every count compares them.

## Alternatives considered

- **Raise the read limit or cache pages.** The first visitor of each filter would still wait, the
  cost would grow with every import, and the database would stay busy for all visitors.
- **Keep the filtered scale and limit the candidates.** No bound on the candidates is known before
  they are scored.
- **Score the catalogue again in one transaction.** The order would change at once, but the
  transaction would hold every game while players rate and synchronizations write.
- **An approximate total.** The contract promises an exact one, and an index count is fast enough at
  the size measured below.

## Consequences

- A filter no longer changes a game's interest, except the restriction to Spanish-developed games,
  which has its own. Two games can swap places compared with the previous
  order when a filter excluded the strongest game of the catalogue.
- The order follows a new signal or editorial list within seconds. After a weight change it mixes
  both weights until the step finishes. The other views still apply a weight from the next read.
- The formula lives in two places: the ranged SQL and the migration function. An integration test
  compares them over every signal and exclusion.
- The projections take more storage, and a visible change writes both.
- A scope of several platforms still compares their winners on each read, and a broad search still
  reads every match. Both grow with their games. The interface requests one platform at a time, so
  only direct API use reaches the first.
- The migration rebuilds the platform projection and fences its sources while it runs. Earlier
  application versions can read and write the resulting schema, but `ADR-0052` does not hand a
  release back across a migration.

## Evidence

Point-in-time measurements on PostgreSQL 18.4 limited to one CPU and 768 MB, as in production, over
a read-only copy of the owner's local catalogue (148,051 games) and the same data enlarged seven
times with new identities (1,036,357 games). Times are milliseconds of the whole statement once the
cache is warm, without parallel workers.

| Request | Previous, 148,051 games | New, 148,051 games | New, 1,036,357 games |
|---|---|---|---|
| Whole catalogue by interest | 3,207 | 9 | 46 |
| Whole catalogue by title | 1,522 | 9 | 49 |
| PC by interest | 1,843 | 10 | 44 |
| PC by interest, page 2,000 | 2,009 | 19 | 65 |
| PC, one genre and two years | 391 | 17 | 94 |
| PlayStation 5 by interest | 160 | 3 | 10 |
| PlayStation 4 and 5 together | 403 | 47 | 380 |
| Windows, Mac and Linux together | 2,577 | 527 | 5,052 |
| Search matching 12% of the catalogue | 1,746 | 147 | 1,482 |

The first run after a restart took up to 1.6 seconds at 148,051 games, and up to 5.3 seconds at
1,036,357. The migration took 30 seconds and 300 seconds, with six CPUs. The two projections take
1.1 GB for 148,051 games, where the previous one took 517 MB. Refreshing one game takes about 9 ms
instead of 2 ms, and a batch of 100 games was scored again in 0.2 to 0.3 seconds.

Sixty requests in the other orders, over five scopes with and without filters, returned the same
games, totals, years and genres as the previous query. By interest, the first 100 games of the whole
catalogue were identical, and the first 24 of PC, PlayStation 5 and two groups of platforms were the
same games. Deeper pages and filtered scopes reordered as described above: among released games, 15
to 17 of the first 24 stayed in the first 24 for PC and the whole catalogue.

Production was not measured with this change. It was several times slower than this environment for
the previous query, so the times above are not a forecast.

## Reconsider when

- A production trace shows counts, a broad search or a scope of several platforms approaching the
  read limit.
- Scoring again takes long enough for operators to notice mixed results.
- Another view needs attention across years.
