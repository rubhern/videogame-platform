# Learning MVP application use cases

- **Status:** Approved
- **Owner:** Ruben Hernandez
- **Scope:** Application operations and guarantees; not HTTP, screens, SQL, or framework classes

## Catalogue

| ID       | Operation                           | Actor                 | Required behaviour                                                                                                                                                                                   |
|----------|-------------------------------------|-----------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `UC-001` | Explore the releases of a date range | Visitor             | Post-MVP (#285): application derives the evaluation date and validates an inclusive range of at most 92 days or exactly one calendar year, or derives the current Monday-to-Sunday week; PostgreSQL classifies each release against the evaluation date from its effective date (not from a persisted status), then groups the matching releases by game so a result is one game presenting at most one of its range-and-filter-matching releases per platform, and counts, orders by date, Hype or community score, and pages games; cancelled is always excluded and delayed once its day has come; days after today show exact-day releases unless the visitor opts into approximate dates; TBA never belongs to a range; empty/fallback are valid states |
| `UC-002` | Search bounded catalogue            | Visitor               | Normalize the query once; PostgreSQL matches canonical titles/approved aliases, ranks, counts, uniquely orders and pages; zero/multiple matches are valid; never call provider                       |
| `UC-003` | View game details                   | Visitor/optional user | Return coherent game/releases/eligibility/aggregate; personal rating is a separate authenticated resource; unavailable aggregate/fallback may degrade a valid page                                   |
| `UC-009` | Synchronize catalogue from provider | Operator / scheduler  | Synchronize every provider Game in a caller-supplied inclusive release-date interval in one call; page internally; reconcile stable Game and Release references; commit valid Games independently |
| `UC-010` | Browse weekly, monthly or current-year featured releases | Visitor          | Application derives evaluation date, the current ISO week, calendar month or calendar year (or validates a selected period inside the navigation bounds); PostgreSQL selects the qualifying releases inside the period, ranks their games by the local popularity signal with a unique tie-breaker, limits the ranking to six and presents at most one release per platform; unranked, empty, stale and fallback are valid states; never call provider |
| `UC-011` | Inspect catalogue acquisition state | Catalogue operator    | Post-MVP (#247): read the run in flight, at most twenty finished retained runs with their outcome and counters, and durable coverage of an inclusive release-date range as bounded consecutive periods; local evidence only, never a provider call or a synchronization start; only a session holding the operator authority |
| `UC-012` | Request bounded catalogue synchronization | Catalogue operator | Post-MVP (#248): validate an inclusive release-date interval of at most 184 days between 1950 and 2099, take the single run ownership that every trigger shares and answer with the accepted run before any provider work; the ordinary `UC-009` run continues in the background and is followed through `UC-011`; a run in flight or missing provider access starts nothing; only a session holding the operator authority, with CSRF proof |
| `UC-013` | Stop or abandon a catalogue synchronization run | Catalogue operator | Post-MVP (#342): for one run named by its identifier, whatever triggered it, record a stop request its worker honours at its next safe point (before its next provider page or Game), or abandon and fence it only while its heartbeat is older than the abandonment period; committed Games stay, a stopped or abandoned run never records coverage, nothing is retried and schedules do not change; a finished, unknown or still-alive run changes nothing; only a session holding the operator authority, with CSRF proof |
| `UC-016` | Count a month’s games releasing per day | Visitor | Post-MVP: counts every game with an eligible exact-day release from the Madrid evaluation date, with the same filters as UC-001. Returns at most 31 days and the aggregate Hype used for each day’s expectation band. |
| `UC-018` | Rank released games by player ratings (TOPómetro) | Visitor | Post-MVP (#386): application derives the evaluation date in `Europe/Madrid`; for exactly one source — IGDB players (default) or the Gameómetro community — PostgreSQL selects the games holding a usable score from it on at least the source's minimum sample — an operator setting (`UC-024`), by default 50 IGDB ratings and one community rating (`RNK-001`–`RNK-004`) — and a release that proves rating eligibility, orders them by the unrounded mean descending, the count descending and `GameId` ascending, counts and pages them, and returns each game's place and the reading that placed it; post-MVP (#387), an optional platform scope of product platform IDs (one platform or one family) admits only games whose eligible release lies on the scope (`RNK-005`) before that order, count and page, keeps each game's global reading and presents its scope release; an unknown scope platform is rejected; empty is a valid state; never varies on the session or preferred platforms and never calls a provider |
| `UC-019` | Explore the local games of all or selected platforms (Explorar catálogo) | Visitor | Post-MVP (#389): application validates a platform scope of product platform IDs (all by default, one platform or one family, never an invented platform entity), an optional title search normalized under `UC-002`, an optional released or upcoming state, an inclusive known-year range and genres, and derives the evaluation date in `Europe/Madrid`; PostgreSQL keeps one presented release per game on the scope (`PCAT-001`–`PCAT-003`), filters, computes the contextual genre and year facets, counts games and orders them by presented date, title or one score with a unique `gameId` tie-breaker before paging; empty is a valid state; never varies on the session or preferred platforms and never calls a provider |
| `UC-020` | Rank the most anticipated upcoming games (Próximos destacados) | Visitor | Post-MVP (#388): application validates optional genres and a platform scope of product platform IDs as `UC-019` does and derives the evaluation date and the horizon of the operator's calendar months (`UC-024`, six by default) in `Europe/Madrid`; PostgreSQL selects the scope's qualifying releases inside the horizon (`UPC-001`), keeps the distinct games still new to the scope (`UPC-002`), ranks them by release attention descending and `gameId` ascending, limits the ranking to ten and presents one qualifying release per game (`UPC-003`); unranked and empty are valid states; never varies on the session or preferred platforms and never calls a provider |
| `UC-023` | Load an editorial anticipation list | Catalogue operator | Post-MVP (#458): read the versioned prompt for a language model, preview its answer against the catalogue (IGDB slug, else an exact title one game carries), assign or exclude entries, and load the list of one range of at most 92 days, replacing the same range and refusing an overlap; the list scores up to 50 games from 1 to 100 for release attention (`ATT-004`) |
| `UC-025` | Read weekly home rankings and record opted-in detail visits | Visitor | Post-MVP (#584): read up to ten games per ranking in a rolling 168-hour window, ordered by activity and game ID. Ratings counts active player–game ratings by creation, unaffected by edits. Gameómetro counts successful game-detail arrivals after separate consent, deduplicates event retries and purges visit records after eight days. Public reads do not use session state or providers. |
| `UC-024` | Manage product settings | Catalogue operator | Post-MVP (#450): read every registered product setting with its effective value, default, range and origin, how the presentation windows compare with the configured acquisition horizon and the recent audited changes; apply a set of changes prepared from the current settings revision all or nothing, refusing unknown keys, values outside their range or kind, broken cross-setting rules and a superseded revision; effective from the next public read, never a provider call; only a session holding the operator authority |
| `UC-026` | Record a game's personal state (Mis juegos) | Signed-in player | Post-MVP (#591): set, change or clear one exclusive state per owned game (Deseado, Pendiente, Jugando, Completado, Abandonado); read the states of a bounded set of games and a page of the library, optionally one state, most recently changed first by game ID, with counts per state computed in PostgreSQL; see [the rules](#personal-game-states-uc-026-post-mvp-591) |
| `UC-029` | Read the Game of the Year and load its editions | Visitor; catalogue operator | Post-MVP (#615): read one edition of The Game Awards' Game of the Year, the newest by default, among the ten latest loaded, with its winner first and each catalogued nominee's scores and rating eligibility; the operator previews a file of up to 20 yearly editions against the catalogue, corrects matches and loads it, replacing only the years it names; see [the rules](#game-of-the-year-uc-029-post-mvp-615) |
| `UC-030` | Discover Spanish-developed games (Videojuegos españoles) | Visitor | Post-MVP (#614): the featured, upcoming, release, catalogue and ranking reads of `UC-001`, `UC-010`, `UC-016`, `UC-018`, `UC-019` and `UC-020` restricted to the games classified as Spanish-developed (`ORI-001`–`ORI-004`) before ranking, counting and paging; the game page states a Spanish origin; never a provider call |
| `UC-031` | Review and correct the evidence of Spanish origin | Catalogue operator | Post-MVP (#614): read how much country evidence exists, find studios by name or evidence with the provider's country, the correction and the effective country kept apart, and read a studio's developed games; set, change or remove a studio's country and a game's inclusion or exclusion with a justification and an optional https source; every change reclassifies the affected games in its transaction |
| `UC-032` | Write and read game reviews | Visitor; signed-in player | Post-MVP (#541): read a game's public reviews, newest first and paged in PostgreSQL; write, change and delete one's own single review per game, with its moderation state; see [the rules](#written-reviews-uc-032-and-uc-033-post-mvp-541) |
| `UC-033` | Report and moderate reviews | Visitor; catalogue operator | Post-MVP (#541): report a public review without an account; the operator reads the reviews that wait, approves, rejects, hides or restores them, dismisses their reports and keeps the held terms; see [the rules](#written-reviews-uc-032-and-uc-033-post-mvp-541) |
| `UC-022` | Send feedback | Visitor | Post-MVP (#383): send one categorized message and optional reply address to the configured receiving channel |
| `UC-017` | Orchestrate historical catalogue synchronization | Catalogue operator | Post-MVP (#246): explicitly start, stop, resume and inspect one durable target through sequential calendar-month UC-009 runs; preserve completed months, separate data-quality completion from operational failures and yield to scheduled updates; see [historical guarantees](#historical-catalogue-synchronization-uc-017-post-mvp-246) |

`UC-001` results are grouped by game before pagination: a game appears once and carries,
of the releases matching the requested range and active filters, only the presented
release of each platform (see below), so differing platforms stay visible with the
region, date and date precision of each presented release.
Releases follow one ascending date order: the last day of the effective period (the day
itself for an exact date), then an exact day before a month, quarter or year ending the
same day, then the unique `releaseId`. A game is positioned by its first presented
release under that order, then its case-insensitive canonical title and `gameId`, and
its releases keep the same order. Post-MVP (#285), the visitor may instead order games
by attention (sort `hype`, labelled **Interés**), highest first; by the Gameómetro community mean at the one decimal shown,
highest first and then by more ratings; or by the stored external player score (currently
IGDB players) at the one decimal of its /10 presentation, highest first and then by more
of that source's ratings. A game without the chosen signal, including one whose last check
found no external score, follows every game with one and is never treated as zero, and ties continue with the date order and
`gameId`. Attention is the stored release attention of the game's launches in the range
(`ATT-001` to `ATT-006`, `ATT-010`,
[ADR-0057](../../decisions/0057-rank-every-general-view-by-one-stored-editorial-order.md)),
the order `UC-010` ranks with, and its value is never exposed; the external player score is Catalogue's own stored evidence
(#255), read without any provider call. The community mean comes from a Catalogue-owned projection that
Ratings maintains through a Catalogue application contract inside each rating write
([ADR-0029](../../decisions/0029-project-community-scores-for-the-release-order.md)), so
Catalogue never reads Ratings tables and PostgreSQL orders before it pages. Counting
and pagination are over games, so `totalItems` counts games. The releases grouped under
one game are explicitly bounded, so request memory is `O(pageSize x releaseGroupLimit)`
plus bounded taxonomy; persistent filtering/counting/ordering/pagination/grouping never
occurs over a complete Java snapshot. A request may also ask for each listed game's featured
image and optional title logo, chosen as `UC-010` chooses them (`FEAT-003`, `FEAT-004`) with the
page's first game as the lead; they come from one keyed read of the page's games and never change
its selection or order.

Post-MVP (#255 phase 2, implemented; awaiting owner review): discovery enriches only
its already selected Game IDs (at most one page, or six featured Games) with two
bounded application batches. Catalogue supplies its phase-1 current external player
scores; Ratings supplies its own community summaries. API delivery composes them,
without Catalogue depending on Ratings or reading its tables. A missing external
pair is absent; an unavailable community read remains unknown, distinct from zero
ratings. Work-level scores never change release selection, featured ranking or
rating-write eligibility, and change the order and pagination only when a visitor
explicitly orders the release explorer by community or external player score (#285). Discovery reads call no provider. Validators cover the
complete represented scores and their observation times; stored responses must
revalidate before reuse, and rating commands invalidate the frontend's discovery
queries. HTTP caching never expires a persisted score. Presentation follows the
[quality policy](../../product/product-brief.md#trustworthy-quality-and-community-direction).

Post-MVP (#212, implemented): current legitimate releases remain distinct. Real provider
data often holds several for one game and platform, such as regional releases, early or
advance access beside a later date, or a still-returned approximate estimate beside an
exact day. Synchronization removes obsolete provider references before presentation. A
context presents one of them per platform (`REL-013`), chosen in PostgreSQL by one
precedence: a release neither cancelled nor delayed, then a Full Release, then one not pending review, then
verified evidence, then the most precise date, then Worldwide before a specific region
before an unconfirmed region, then the context's own date order, and finally a stable
region order and the unique `releaseId`. Discovery applies it to the matching releases with
the earliest date first, so a region filter presents that region's own release, while facets and `totalItems` still come from
every matching release. The game page applies it with the earliest date first to each
platform and to each platform and region: it lists the presented release of every platform
and region together (#233), and any further records of a combination stay whole behind one
disclosure. Presentation never deletes, merges or
rewrites a release and never changes rating eligibility, which still evaluates every
current release.

Post-MVP (#285, implemented; awaiting owner review), one explorer replaces the recent and
upcoming windows and their fixed 1, 2 or 4 week horizons. The visitor names an inclusive
range of calendar days, past, future, around today or a single day, of at most 92 days
or exactly one calendar year from 1 January through 31 December;
without one the application evaluates the current Monday-to-Sunday week in
`Europe/Madrid`. Only calendar arithmetic validates a range: one bound without the other,
an end before the start or a longer range is rejected rather than read. The trusted
evaluation date splits the range. Up to and including it, a release belongs when it has
happened: an exact day inside the range, or a month, quarter or year period that has
ended and overlaps the range, neither cancelled nor delayed. After it, a release belongs
when it is expected on an exact day inside the range and is not cancelled, so a delayed
release with a future day stays relevant. A shared range is therefore a fixed interval
whose classification follows the evaluation date, and the response states the evaluated
range. Changing the range, order or filters resets the page, and the URL carries every
choice.

The exact-day filter applies across the entire range before grouping and paging, including
when approximate dates are requested. The home uses it for upcoming releases and recent
arrivals. Its annual preview shows up to three games with an exact day from the annual selection.

Approximate dates (#214, adjusted by #285): the days from the evaluation date on show
only exact days by default. With **Incluir fechas aproximadas**, offered only while the
range reaches beyond today, a month, quarter or year period that has not ended joins when
it overlaps that part of the range, each at its own precision; it changes nothing for a
range that ends earlier. No release receives an invented day, and a release with an
unknown (TBA) date has no period, so it never belongs to a range. PostgreSQL applies the
choice before facets, count, ordering and pagination, so `availableFilters` and
`totalItems` describe it. Precision is the only rule: no platform lifecycle applies.

Platform and region filters are multi-select facets: values within one dimension combine
with `OR` and the two dimensions combine with `AND`. No value selected for a dimension
means it is unfiltered (`Todas`), which is distinct from selecting the concrete
`Worldwide` region. `availableFilters` is contextual and faceted, computed in PostgreSQL:
platform options reflect the current range and the active region selection (never
narrowed by the active platform set), region options reflect the current range and the
active platform selection (never narrowed by the active region set), and a currently
selected valid value always stays representable. A future or historical platform or
region therefore does not appear in an unrelated range merely because it exists.
The wire shape of these parameters and the response lives in
[`openapi.yaml`](../api/openapi.yaml).

Post-MVP, UC-016 provides **Calendario de lanzamientos**, a second view of **Lanzamientos**.
It reads one month at a time from the current month through the shared forward bound of UC-010.
The application evaluates today in Europe/Madrid. From that date onward, each day counts every
game with an eligible exact-day release under UC-001 and the same platform and region filters.
Multiple releases of a game on the same day count once. Approximate dates keep their original
precision. The calendar's day count matches the explorer's total for the same day and filters.

Each day carries the expectation level of `ATT-011`, which its most anticipated game decides. Only
full and unknown-stage releases have an expectation (ATT-007); other games still count. PostgreSQL
reads the stored attention of the releases in range by key and applies the operator's thresholds.
The month response contains at most 31 aggregate rows.
The dedicated calendar starts counting at the evaluation date. Full-month reads remain
available inside the featured period bounds of UC-010. The [home timeline](../../development/frontend-design.md#home)
now uses one bounded UC-001 page with featured media in attention order. It reads no calendar
aggregates and changes the lead within the same page. A separate UC-001 page for recent
arrivals requests only covers and standard game data. At most thirteen ranked candidates
allow six cards after excluding up to seven games already shown in the upcoming selection.
The browser arranges the two small previews by release date after selection.

The chosen day's games use bounded UC-001 pages ordered by attention (ATT-005). The calendar
offers all pages and a link to the explorer on the same day with the same filters.

Post-MVP (#151, implemented; #329, implemented and awaiting owner review): `UC-010` is
the featured view of release discovery, **Destacados** (#385), alongside **Explorar** (#285)
and **Calendario** (#250) in the **Lanzamientos** group of **Menú**. It
represents one ISO week from Monday to Sunday, a calendar month or the current calendar year
in `Europe/Madrid`. The URL carries the selection. The year (#624) covers January through
December, rolls over at Madrid midnight on 1 January and has no adjacent years. It includes
past launches and eligible ports subject to `ATT-008`. **Más esperados** (#611) covers upcoming launches in the annual edition. The frontend opens on the
current month (owner decision, 2026-12-23), as does a request naming no period. Navigation is bounded by the application, never by the client, with the
operator's settings (`UC-024`): by default weeks reach 16 weeks before and after the current
week, and months reach 10 calendar months back, across years, and 5 forward. Months forward
are no longer clipped to the acquisition horizon (ADR-0042); the administration panel warns
when they reach beyond it, and coverage stays the operational evidence ADR-0017 owns. A period outside the bounds is rejected as an invalid
filter, and the response names the adjacent periods still inside them. Destacados shares eligibility with the
release explorer for the same period and platforms with exact dates required
(`FEAT-001`, `FEAT-002`). A port, a remake,
an edition and a new platform release therefore take part, whatever the game's first release, and a
game may feature again in a later period for another platform's release. Since #458 only a launch
enters (`ATT-007`): a release of full or unknown stage in the period; early access, advance access,
betas and alphas never feature, so a game's advance access and its launch a few days later never
both lead a week. Only release attention is
added (`ATT-006`). Only releases with an exact day enter the selection or appear on its cards.
A delayed release still qualifies while its day is in the future.
Post-MVP (#295), a request may name explicit platforms: only a qualifying release on one of them makes
its game a candidate and is presented, before ranking and limiting, so a restricted selection is
the ranking of the restricted candidates and never a filtered copy of the unrestricted six.
Current-year selection follows `ATT-008`. Weeks and months follow the general order
(`ATT-005`): games of the annual list first, then those of the period list, then the others by local
provider interest. Ties follow release date, title and unique `gameId`. A candidate without a signal is not
ranked and nothing is invented for it; it remains a normal catalogue and discovery
result. The first ranked game is the period's featured release (*Lanzamiento de la
semana*, *Lanzamiento del mes* or *Lanzamiento de [año]*), whatever kind of release it is, and up to five more follow; fewer are shown rather than filling slots. Each presents,
of its qualifying releases in the period, at most one per platform under the shared
presented-release precedence, in the explorer's order. The selection states why it
holds what it holds: ranked, popularity unavailable (qualifying releases without any
signal) or no qualifying releases. A ranked selection carries the freshness of its
oldest signal under the catalogue freshness policy; a stale ranking is still the last
valid local one. Any other period is ranked with the same current local signals, because
no popularity history is kept, so consecutive periods may legitimately repeat games. Interest measures anticipation and stays private. Work is
bounded by the period's releases and request memory by the six ranked games and their
bounded release groups; each candidate probes its signal by key, so the popularity table is never scanned. Each ranked game presents
its stored context-selected landscape image and optional secondary-card logo
(`FEAT-003`, `FEAT-004`); the hero always renders the canonical title as product-owned text.
Without a suitable stored image a card shows its cover whole, and without a provider cover the
product-owned landscape fallback; the hero goes straight to that designed fallback and never
presents a cover, so no frame ever stretches or crops a portrait cover.

**Destacados indie (#613, implemented for owner review).** An independent read uses the same
period shown in Destacados and its explicit platform scope. [FEAT-005](../domain/mvp-domain-model.md#canonical-invariant-register)
defines the Indie classification and when to apply it. PostgreSQL uses the indexed release-window
read and probes genre membership by game and genre key before computing attention. The first game receives its own lead image and summary. The screen presents the lead and up to three other games with card media. An empty or unavailable Indie read affects only its own section. The annual
highlights and annual player ranking also support this genre restriction before their
respective cutoffs (`ATT-008` and `RNK-006`).

**Annual highlights (#611, post-MVP).** A separate public read ranks up to fifteen
distinct games for the full calendar year selected in Madrid under
[annual editorial attention](../../decisions/0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md#annual-editorial-attention)
and `ATT-008`. It accepts known day, month, quarter and
year precision when the complete period falls inside the target year. Full or unknown-stage
upcoming launches qualify. A previous commercial launch on any platform excludes the game.
Every read uses the latest published release evidence. An exact due day removes the game as
it begins in Madrid. Approximate windows remain until their last day has passed unless a
commercial launch has already been recorded. Cancelled, delayed,
review-required and pre-launch releases are excluded from both the ranking and the presented
releases. The read uses the current publication across all platforms, keeps the same bound on
presented releases per game, and returns fewer than fifteen when the local evidence is sparse.
The year can extend past the regular acquisition horizon. Coverage comes from the current
publication, and the operator can use the existing bounded synchronization for later dates.

`UC-009` acquires Hypes, the first-release date and edition evidence with the existing
Game request. The adapter normalizes the count and UTC calendar date and replaces the
provider parent identity with a boolean. The application combines that boolean with
its existing import allowlist into product eligibility. Inside each Game transaction,
a valid answer replaces complete featured evidence, including absent Hypes or first
release; a mapping failure or failed Game keeps the last valid state. No Visits lookup
or provider calculation timestamp remains. Current-release repair also receives this
evidence with the Game. Hero and card media are selected independently under `FEAT-003`:
artworks and screenshots arrive with the Game, logos use a bounded page lookup, and missing or
invalid media keep the last valid selection. Featured evidence and media do not advance
the catalogue revision. Explicit repair has no logo lookup. Since #458 each provider page also reads
its Games' Want to Play and Visits shares and, for a derived product, its parent's Hypes, Want to Play
and Visits in one bounded lookup; a failed lookup keeps every last valid signal and never fails a
Game, and explicit repair does not refresh them.
[ADR-0021](../../decisions/0021-rank-monthly-featured-releases-by-local-igdb-hypes.md)
records the decision.

Post-MVP (#386, implemented; awaiting owner review), `UC-018` is TOPómetro. It reads only
Catalogue-owned state: the stored IGDB player score and the community score projection that
Ratings maintains inside every rating write, which also carries the unrounded mean
([ADR-0034](../../decisions/0034-rank-topometro-from-catalogue-score-projections.md)). A game is
ranked while one current release proves global rating eligibility under the
[rating policies](../domain/mvp-domain-model.md#rating-policies), so every ranked game can be
rated; release stage does not participate, as in that policy. Positions are consecutive across
pages of one source, so the first three are the podium; ties never share a place. Scores change
independently of the catalogue, so a game can move between two page reads, and a client keeps
its first occurrence. The ranked source's reading is the same value its order used, rounded for
display only.

Post-MVP (#387, #625, implemented for owner review), visitors can select one platform
within **TOPómetro** (`UC-018`). The scope joins the existing
eligibility test rather than forming a second ranking: a game takes part only while an eligible
release lies on a scope platform (`RNK-005`), so a game released elsewhere years before is not
ranked on a newer platform until it has effectively come out there, and the order, count and
pages are those of the scoped candidates, never a filtered copy of the global sequence. The
reading is the game's global reading from the source; no per-platform score or mean is ranked
or shown. Each place adds its presented scope release, chosen among the game's eligible scope
releases by the `REL-013` precedence and read for the returned page only. Historical platform-only evidence before #626 (2026-10-27,
opt-in `GameRankingScalabilityIT`, 100,000 games): a scoped first page reads in about 2–7 ms on a
platform holding every game and about 80 ms for IGDB players on one holding one game in a
hundred, whose page walks further down the rank index; scoped counts take 2–122 ms, as the global
count does. The sparse page grows with the scored games ranked above the platform's twentieth,
so a per-publication projection of ranked games per platform is the remedy when a measured
platform scope exceeds the page budget.

Implemented for owner review (#625), the visitor selects one genre from the bounded public
platform and genre directory. PostgreSQL applies `RNK-007` to both the page and the count.
The historical ranking keeps pagination. An explicit year or the current-year shortcut selects
the annual top ten. The server rejects conflicting filters and years outside `RNK-006`.
An explicit preferred scope sends the selected platform identifiers through the public filter.
The first scoped page also returns the years with dated, released games in that scope.
For each of the ten years PostgreSQL probes the indexed platform presentation for the first
match, using the current Madrid day even when ranking an earlier year. This directory is
independent of scores and genre, so a valid year can still have an empty ranking.

Post-MVP (#612, implemented; awaiting owner review), the annual scope applies
[`RNK-006`](../domain/mvp-domain-model.md#canonical-invariant-register) against the current
publication and the locally synchronized original-work evidence. A subsequent synchronization
records the new eligibility signal for existing works. Until it does, a work whose signal has
yet to be observed counts as original when it is an eligible product without a parent product's
attention signals, so the year is not emptied of every work observed before the signal existed;
an observed signal always wins. PostgreSQL takes the first ten positions
after filtering and ordering. The response describes only these positions. For each source,
`UC-018` reads the general or Indie annual minimum from `UC-024` according to the requested
list, independently of the global and platform TOPómetro. The upgrade preserves the previous
annual minimum on both lists. Operators can then change or reset either one independently.
The server returns the evaluated year even for an empty result.

Post-MVP (#574, implemented; awaiting owner review), each `UC-018` page also states the source's
minimum number of ratings it applied under `RNK-007`, so a client shows
the actual entry rule (#538) rather than a remembered default. The ranking itself stays public and
never varies on the session. A signed-in player's own ratings of the page's games are a separate
`UC-008` read restricted to those games, and a vote cast from the list is the ordinary
`UC-005`/`UC-006`/`UC-007` command with its usual validation and conditional precondition. A
vote by platform reads the one game's releases through `UC-003` when the player asks for it,
never for every listed game. A visitor's vote started on the list resumes there after sign-in
through the same single-use rating selection the game page uses.

Post-MVP (#389, implemented; awaiting owner review), `UC-019` is **Explorar catálogo**, the
catalogue destination of Plataformas. Since #626, the global continuation from Próximos
destacados applies the same presentation precedence and filters across all platforms. A game belongs to a scope while one of its current
releases on a scope platform is not cancelled; the release that presents it follows `PCAT-002`, so
a game that is out is always shown by a release that is out, and its status is the effective status
of that release, never a stored one. The optional search reuses the `UC-002` normalization and
text-search vectors as a filter inside the scope and never reorders. Genres and the known years are
contextual facets: each leaves out its own dimension and keeps a selected genre representable.
Scores are composed by API delivery for the returned page only, as on discovery pages. The
score orders use Catalogue's score projections
([ADR-0029](../../decisions/0029-project-community-scores-for-the-release-order.md)).
The platform explorer defaults to the stored release attention of each game's presented release
(`ATT-010`), on one scale for the whole catalogue
([ADR-0056](../../decisions/0056-store-release-attention-on-one-catalogue-wide-scale.md)).
Post-MVP (#577, implemented; awaiting owner review), PostgreSQL reads the presented releases from
the [platform catalogue projection](../../decisions/0048-project-presented-releases-for-platform-catalogue.md).
A family chooses its winner across the member platforms before applying visitor filters, and the
whole catalogue has a projection of its own. The
page, exact total and contextual facets share a repeatable-read snapshot. Only the returned
page loads game and release display data.

Post-MVP (#388, #626, implemented for owner review), `UC-020` is **Próximos destacados**.
A global read excludes a game already out on any platform. A platform read checks occurrence
only there. Optional product genres match any selected code within that scope before the limit.
The suggested genres ignore the genre filter. PostgreSQL counts distinct eligible games with
attention for each genre before limiting the games and returns up to five genres by count,
breaking ties by code. This is a discovery heuristic. A valid genre outside this list still works.
Indie denotes the catalogue label, without certifying studio independence.
It ranks attention, never quality: release attention over the horizon (`ATT-001` to `ATT-006`), the
order `UC-010` ranks with, whose value is never exposed; a game launched in an earlier month is a
re-release (`ATT-003`), so a game released years ago on
another platform qualifies while it is still to come on this one. The horizon runs from the
evaluation date to the day before the same day that many calendar months later, or to the last day
of that month when the day does not exist in it, and the visitor never chooses it. Its length is
the operator's setting (`UC-024`, six months by default, from 1 to 24); the ten-game limit is
fixed with the page layout. A horizon beyond the configured acquisition shows months nothing
synchronizes automatically, which the administration panel states. Candidates none of
which has attention yield `popularity_unavailable`, a horizon without candidates
`no_qualifying_releases`; nothing fills a missing place. One statement, in one repeatable-read
snapshot, selects the horizon's releases through the shared period index, probes each candidate's
scope releases and attention evidence by key, ranks and limits, presents the ten releases and states whether any
candidate exists. Card genres are then read for the ten games only, so request memory is `O(limit)`.
The work grows with the releases inside the horizon across every platform, never with the
catalogue's history. Historical platform-only evidence before #626 (2026-10-27, a copy of the real local catalogue: 21,839 games, 40,681
releases): about 4,900 releases fall inside the horizon, Windows PC ranks among 727 qualifying
releases in about 7 ms warm and PlayStation 5 and Nintendo Switch 2 in about 2–3 ms. A partial index
of qualifying releases per platform is the remedy when a measured horizon makes the read exceed its
budget.

`UC-002` normalizes the query and the searchable catalogue text with one rule, so
matching is case- and diacritic-insensitive without ever rewriting a display title.
Only an approved alias is searchable. Ordering ends in unique `gameId` after match
rank and normalized canonical title; a game matched through several aliases stays one
result and separate games matching one query stay separate. Release context per result
is explicitly bounded, so request memory is `O(pageSize x releaseContextLimit)`.
Post-MVP (#187, implemented): each result also carries a compact release summary that
PostgreSQL aggregates from the game's complete stored release set, only for the returned
page, so it adds `O(pageSize)` memory and never changes matching, ranking, counting or
paging.

Post-MVP (#156, implemented): the header search offers typeahead suggestions through
the same `UC-002` read, with no separate endpoint or matching rule. From 2 trimmed
code points and 250 ms after the latest keystroke, it requests the first page of five;
a superseded request is cancelled and can never render. Each suggestion projects only
the returned cover, title and explaining alias, plus the platforms and years of the
#187 compact release summary, never the bounded release context: up to three platform
icons, the exact `+N` of further distinct platforms, and one known year, an inclusive
range, or `Por confirmar`. Choosing one opens the game;
`Enter` without an active suggestion keeps the existing full search. The threshold
gates suggestions only and does not change what an explicit search accepts.

Post-MVP (#188, implemented): the full results page projects each result the same way:
cover, title, explaining alias, and the platforms and year of the #187 compact release
summary, never the bounded release context. Matching, ranking, page size and pagination
are unchanged; the game page keeps the complete release context.

Post-MVP (#279 phase 4, implemented; awaiting owner review): `UC-002` also returns the work-level
scores of only the returned page's Games, through the same two bounded application batches
that discovery composes (#255): Catalogue's current external player scores and Ratings' own
community summaries, one PostgreSQL query each and none for an empty page. API delivery
composes them after matching, ranking, counting and paging, which they never change. Missing
pairs, unavailable statistics and a failed external read keep the discovery semantics, and
the search calls no provider. Its validator covers the scores and a stored page revalidates
before reuse; rating commands also invalidate the frontend's search results. Typeahead
suggestions receive the same response but never present the scores.

`UC-009` reconciles all relevant new and known Games in the requested date interval through one operation.
Post-MVP (#245, implemented; awaiting owner review): a run that read every provider page
of its interval and committed at least one Game records the whole interval as durable
coverage, with its failed Game count, together with its completion. An interrupted run
covers nothing. A separate bounded
application read reports covered and never-covered periods without calling the provider;
[ADR-0017](../../decisions/0017-discover-catalogue-members-automatically-from-igdb.md#coverage-and-freshness)
owns the semantics.
Post-MVP (#155, implemented; private-dev exercise pending): manual and scheduled inbound
adapters supply that same request. Recurrence and moving-window policy stay in the
scheduled adapter, outside application reconciliation and domain rules; the
[solution architecture](../mvp-solution-architecture.md) owns its placement. A busy
provider returns `SKIPPED / SYNCHRONIZATION_ALREADY_RUNNING` without provider work;
no credentials returns `SKIPPED / SYNCHRONIZATION_DISABLED` without persistence work.
[ADR-0017](../../decisions/0017-discover-catalogue-members-automatically-from-igdb.md)
owns Game selection, import policy, stable Release identity and per-Game atomicity. Since #456 a
port or an expanded game is imported as a Game of its own, like a main game, so it can be
rated and ranked separately from its parent; identical titles keep distinct slugs.
It also acquires the platform and region taxonomy that accepted releases use, resolving
each provider entity through a typed external reference and creating the product entity
when the reference is unknown, per
[ADR-0020](../../decisions/0020-acquire-platform-and-region-taxonomy-from-releases.md);
provider identifiers never become product identity and names are never used to merge.
A complete valid Game aggregate creates/updates returned typed Release references and
removes absent provider-owned references in the same Game transaction. Curated, official,
unreferenced and other-provider evidence is preserved. Failed/incomplete/invalid reads or
writes preserve that Game's entire last valid state; a partial run preserves other successful
Games. Removal is a content change and advances the existing catalogue revision; public
reads and rating eligibility use only current remaining Releases. Provider DTOs and transport details remain in the adapter;
no public request invokes it.

`UC-003` reads complete game evidence from one local publication. Its
[read port](../../../backend/src/main/java/com/videogameplatform/catalogue/application/details/port/GameDetailsReadPort.java)
owns the operational aliases/releases bounds; exceeding them fails the read rather
than evaluating a partial context. It returns every release, platform by platform in
presented-release order. Catalogue supplies the application-derived Madrid
date and release context; Ratings evaluates eligibility and reads its own aggregate.
No rating contribution returns an empty aggregate; an isolated statistics failure
returns an explicit unavailable aggregate while preserving the game page. Personal
rating reads and writes are outside this public operation. Post-MVP (#359), the available
aggregate also carries each scored platform's reading, from the same read-only snapshot,
and each release names its platform by the taxonomy's `PlatformId`, as every other
catalogue read does.

Post-MVP (Horizonte, implemented for owner review), `UC-003` uses the two landscape
selections retained under [ADR-0001](../../decisions/0001-reference-igdb-cover-images.md)
in the same snapshot. Prefer alternative artwork, then a screenshot, then main artwork.
The card slot supplies the alternative when it differs from the hero. Either slot can
supply a screenshot, with the card first when both do. Exclude unsuitable images, the
cover identity and duplicate references. This metadata rule cannot distinguish different
references with similar compositions. The public validator covers both renditions and
credits for each selection. No provider lookup is needed.

Post-MVP (#279 phase 3, implemented; awaiting owner review): `UC-003` also returns the
Game's current external player score, read for its one Game ID through the same Catalogue
application batch that discovery uses (#255). API delivery composes it beside the
Ratings-owned aggregate, so neither module reads the other. A missing or invalid pair is
absent, never zero; it never blends with the aggregate or affects eligibility. A failed score
read is a Catalogue read failure, as on discovery, never an invented absence. The public
validator covers the score, and the read calls no provider.

Post-MVP (#233, data phase and game-page redesign implemented): `UC-009`
acquires each Game's summary, developer and publisher credits, genres and game modes with
the existing Game request, and `UC-003` serves them from PostgreSQL only. The adapter
keeps only the developer and publisher roles of the provider's company credits, so a
company holding both appears in both lists and other credited roles never cross the port.
Companies, genres and game modes resolve through typed external references to product
identity, created on first sight; a company name follows the latest valid answer, while
genre and game-mode labels follow the source/localization ownership below. A valid
answer replaces the provider-owned summary and every credit, genre and game-mode link in
the Game transaction, including clearing what the provider no longer states, and a content
change advances the catalogue revision. An incoherent answer keeps the Game's last valid
details while the rest of the Game still synchronizes; a failed Game keeps everything.
A product editorial summary or a summary from another source is never replaced. Without a
summary the read returns the product's editorial notice that none exists yet, and empty
lists for missing credits, genres or modes; nothing is invented. The read bounds each list
and fails rather than truncating.

Post-MVP (#255 phase 1, acquisition and storage implemented; awaiting review): `UC-009` acquires the IGDB player score (`rating`) and its rating
count with the existing Game request, under `XSC-001`–`XSC-004`. Critic and combined
scores are never requested. The adapter declares the 0–100 scale and maps no pair or zero
ratings to a stated absence; a partial pair, an out-of-range mean or a non-integer count is
an invalid answer counted as `player_score_invalid`. The application records the score
with the work's attribution page and the provider's Game-record update time, or keeps the
last valid score when the answer is invalid or the score cannot be attributed. Inside each
Game transaction a valid answer upserts one current row per Game, source and kind: an
unchanged re-check advances only the check time, an earlier or replayed check never moves
it backwards, and a failed Game rolls the score back with everything else. Explicit repair
refreshes it with each Game. The score does not advance the catalogue revision: discovery validators include
its current state independently of that revision. Existing Games gain a score only when a scheduled window, a manual
interval or an explicit repair reconciles them again; there is no backfill, score expiry or
rating-count threshold.

Post-MVP (#235, architecture approved; implementation awaiting review): after each valid
Game commits, acquisition localizes its English summary and unknown genres/game modes.
Known typed references receive curated Spanish labels immediately. Source wording is
kept separately, and a rename never overwrites curation. Unchanged normalized content
reuses the durable translation; changed source requests a new derivation, with failure
preserving the last valid Spanish content and the new source. A summary absent from a
valid answer retains the existing explicit no-summary behavior. Editorial and other-source
summaries stay outside enrichment ownership. `UC-003` serves Spanish when available,
marks it as product-derived, and retains source language/provenance; missing translation
serves the source, while stale last-valid content has explicit status. No read calls inference.

Post-MVP (#448, implemented locally; live acceptance pending), catalogue operators can
inspect coverage and control one translation execution through the same-origin
administration boundary. The latest execution has a durable checkpoint and counters.
Start is explicit, stop acknowledges the current batch, and resume after an
interruption keeps the saved cursor. Isolated failures do not block later targets.
A retry after a completed pass with failures skips current or curated
content. The progress estimate counts eligible targets visited, including skips,
while coverage reads the current catalogue evidence independently. New or changed
sources behind the cursor may require another pass.

Both operator entry points use the same bounded keyset scan and source reservations.
The private management command retains its failed-batch cursor. The browser never
uses that command. [ADR-0022](../../decisions/0022-localize-catalogue-content-during-acquisition.md)
owns runtime and source concurrency. The
[runbook](../../development/operations-runbook.md#translation-administration-acceptance)
owns the operator procedure.

## Preferred platforms

| ID       | Operation                           | Actor               | Required behaviour                                                                                                                            |
|----------|-------------------------------------|---------------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `UC-014` | Choose and manage preferred platforms | Authenticated user / visitor | Post-MVP (#295): any visitor reads the selectable platforms, the local taxonomy entries that a current release uses; the authenticated user reads and atomically replaces their own set of at most 50, keyed by the server-derived `UserId`, where every value names a taxonomy platform and an empty set clears it; the first saved choice, empty included, records that a choice was made; never a provider call, a Keycloak attribute or a public read that varies on the session |

Post-MVP (#295, implemented; awaiting owner review): preferred platforms are an explicit,
user-chosen discovery filter, never a recommendation, an inference from ratings or an
ownership inventory. Catalogue owns them beside the taxonomy they reference, so a
preference can only name a platform the catalogue holds and Catalogue still never reads
Ratings or identity tables. A replacement takes the user's choice row first, so concurrent
replacements of one user's set serialize and the last one wins whole; an invalid set
changes nothing. The selectable list probes each taxonomy platform once against the
current publication's releases, so its work follows the bounded taxonomy, and it fails
rather than truncating beyond 500 platforms.

The browser resolves the preferences into the explicit platform filter of the public
`UC-001`, `UC-010` and `UC-016` reads, so those reads stay publicly cacheable and identical for
every session. They apply by default on Destacados, Explorar lanzamientos and the release
calendar; one document-wide switch in **Mi cuenta** turns them off for those screens without
changing the saved set, and a manual platform selection in the explorer or the calendar sets
them aside rather than intersecting with them.
The frontend offers only the platforms it presents with an owner-provided mark (owner
decision); the API keeps the whole selectable taxonomy. `UC-002`, `UC-003` and `UC-008` never apply preferences. A signed-in user who has
not chosen yet is offered the choice once per document on the way into release discovery,
after authentication; saving or skipping records the choice, and rating and personal
returns are never interrupted.

## Web analytics

| ID       | Operation                           | Actor               | Required behaviour                                                                                                                            |
|----------|-------------------------------------|---------------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `UC-022` | Read the deployment's analytics configuration | Visitor | Post-MVP (#507): return the public GA4 measurement ID from deployment configuration, or nothing when the deployment measures nothing; identical for every visitor and session, publicly cacheable, never a visitor's consent, a database read or a provider call |

Post-MVP (#507, owner-approved 2026-11-11): the browser alone owns the visitor's
analytics choice. It asks only when the deployment configures an ID, loads Google Analytics only
after acceptance and reports route templates and a closed event dictionary;
[ADR-0038](../../decisions/0038-measure-product-use-with-consent-gated-ga4.md) owns the decision
and the [data-protection record](../../development/data-protection.md) the processing.

## Identity and ratings

| ID       | Operation                           | Actor               | Required behaviour                                                                                                                            |
|----------|-------------------------------------|---------------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `UC-004` | Authenticate and resume rating      | Visitor             | Store short-lived tamper-resistant context; derive user from principal; atomically consume/replay-protect; return to allowlisted game context |
| `UC-005` | Create rating                       | Authenticated user  | Validate every score 1–10, one score source and any named platforms against the game's releases, and current eligibility; prevent duplicate; update personal/aggregate coherently |
| `UC-006` | Update rating                       | Authenticated owner | Scope by principal + game; validate scores/score source/platforms/eligibility/concurrency; keep saved platforms unless the command replaces them; preserve previous state on failure |
| `UC-007` | Delete rating                       | Authenticated owner | Scope by principal + game; delete the rating with its platforms regardless of current eligibility; update aggregate coherently                |
| `UC-008` | View/search/sort `Mis puntuaciones` | Authenticated user  | Scope by user before search/sort/count/page; default updated-descending; score order by unrounded contribution; unique `gameId` tie-breaker; bounded projected genres, each paged rating's platforms and mean/count for the paged games; isolated aggregate failure preserves personal context |
| `UC-015` | Inspect personal rating statistics | Authenticated user | Post-MVP (#254, owner-requested implementation; awaiting review): derive fixed-size statistics only from the principal’s current active ratings, in one local PostgreSQL snapshot; no inferred playing behaviour, recommendations or provider request |

The client never supplies a trusted user/evaluation date. Scoped absence returns
`RATING_NOT_FOUND` without revealing another user's state.

Post-MVP (#359, [ADR-0031](../../decisions/0031-count-one-community-vote-per-rating-across-platforms.md)):
a rating may also name the platforms its user played on, each with an optional score.
A command's direct value is required exactly when no resulting platform carries a score,
and must be absent when one does; `RATING_SCORE_SOURCE_INVALID` rejects a command that
leaves no score source or two of them, so a direct value never silently replaces platform
scores and removing the last platform score needs a direct value in the same command. A
command that names platforms replaces the whole set (an empty set clears it); one that
names none keeps the saved set, which is what every earlier client sends. A repeated
platform or more than 50 are `RATING_PLATFORMS_INVALID`; a newly named platform that is not
one of the game's current release platforms, read through Catalogue's game-details
contract, is `PLATFORM_NOT_SUPPORTED`, while a platform already on the rating stays valid.
Validation of scores and the platform set precedes any read; precondition, eligibility
and platform support follow, and any failure changes nothing. The write stores the rating,
its platform rows and their Ratings-owned labels in one transaction under the per-game lock,
and the response carries the rating's mode, direct value, exposed contribution and
platforms with the recomputed aggregate. Platform choices are never inferred from preferred
platforms (#295), devices or releases.

Post-MVP (#518, implemented and awaiting owner review), a visitor may draft played platforms
and their scores before authenticating. Confirming stores the bounded selection in the existing
short-lived server-side rating context and starts the `UC-004` sign-in flow. After sign-in, the
game page consumes the selection once for the authenticated principal and game. When an eligible
game has no personal rating, the page tries a conditional create with the recovered platforms.
When a personal rating exists, the page opens a draft with its saved platforms and the recovered
selection for explicit review before any conditional update. A recovered general pick remains
subject to the existing rule that it cannot replace platform scores. Authentication cancellation,
invalid, expired or replayed context, and rejected commands leave personal and aggregate ratings
intact.

Post-MVP (#574, implemented; awaiting owner review): `UC-008` also accepts a restriction to at
most 100 named Games, applied in PostgreSQL after user scoping and before search, count and paging.
It lets a list of games, such as a TOPómetro page, read the player's own ratings of exactly the
Games it shows in one request. The read probes the `(user, game)` primary key, so its work is
bounded by the page rather than by the player's collection. An identifier the user has not rated,
or one that names no Game, matches nothing. The response is the same private page.

Post-MVP (#279, `Mis puntuaciones`, implemented; awaiting owner review): `UC-008` also returns
each paged Game's current external player score. After the user-scoped search, sort, count
and page, API delivery reads it for only that page's Game IDs through the same Catalogue
application batch as discovery (#255): one PostgreSQL query, none for an empty page. Ratings
keeps its own community summary. A missing pair is absent, never zero, and a failed external
read keeps the discovery semantics. Neither changes the personal rating, its order or the
page, and the read calls no provider.

Post-MVP (#162, implemented): `UC-004` also supports general account entry from the
anonymous header directly through BFF/OIDC to the Spanish-first Gameómetro Keycloak
theme. `Crear cuenta` adds Keycloak's supported `prompt=create` to the same
authorization request, with server-generated PKCE, state and nonce. Keycloak owns all
credential, registration and recovery forms. `/login` is only a server redirect for
compatibility and never renders a product page. General entry stores one bounded, short-lived local
product destination in the existing session and consumes it once after authentication.
Only known discovery, search, game and personal-rating paths and their navigation query
keys are allowed; authentication/server paths, external destinations, encoded path
tricks and control characters fall back to the landing page. Direct entry without
context also returns to the landing page. Starting general entry replaces an older
rating intent, and starting a rating intent replaces general return context. Failed
general authentication consumes the context and returns to its safe product destination
without automatically restarting authentication; a rating failure keeps its game
outcome and never executes a command. Authenticated account navigation exposes only
existing personal ratings, preferred platforms (`UC-014`, #295) and session logout. Post-MVP (#274,
[ADR-0027](../../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md)):
logout ends the application session and then that browser's Keycloak session through
standard OIDC, so the next sign-in on the device asks for credentials again; other
devices and users keep their sessions. Keycloak returns only to the realm's exact
post-logout URI, so logout always lands on the landing page instead of preserving the
previous public page. Prepared in #374: opt-in remembered sign-in and renewal follow
[ADR-0027](../../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md).
Logout appears only with authenticated account actions. If the BFF expires before
that logout click is processed, provider confirmation completes the requested logout;
anonymous entry offers sign-in and registration. A session revoked
by the owner or beyond its applicable lifetime acts as anonymous from its next request,
and a personal command that
would start after revocation is refused with `AUTHENTICATION_REQUIRED`.

### Personal rating statistics (UC-015, post-MVP #254)

Implemented; awaiting owner review. **Tus estadísticas** describes the authenticated
user's current surviving ratings and, post-MVP (#363), the platforms recorded on them;
never community/external scores, ownership or playing time.
Each game contributes once to the total, arithmetic mean and ten integer distribution
buckets, with its one contribution (#359): the direct score, or the unrounded mean of its
scored platforms, placed in the bucket of that contribution rounded half up. Means round
half up to one decimal; the empty mean is null. The UI applies
the existing score temperatures, groups adjacent bucket pairs and warns that one to
four games are a small sample, without inferring a personality or preference.

Genres use the Ratings-owned rebuildable Catalogue projection from
[ADR-0018](../../decisions/0018-project-personal-ratings-listing-in-ratings.md).
Each game contributes once to every assigned genre; genre totals overlap. Missing
genres are counted explicitly. Return up to six genres by count descending then genre
ID ascending, and up to six by unrounded mean descending, count descending then genre
ID ascending, requiring at least three games for the latter. Always show sample sizes.
The highest and lowest values each name one game, the smallest game ID in a tie, and
the exact tied-game count; equal extremes are explicitly described as such. They compare
unrounded contributions and expose the value half up to one decimal.

Activity returns exactly twelve zero-filled calendar months, ending in the API's
evaluated month in `Europe/Madrid`, plus the number of older ratings. It counts current
ratings by original creation month: edits do not move them and deletes remove them.
It is neither a play/completion log nor historical score evolution. The evaluation
date is application-owned.

Platforms (#363) read only the played platforms the user recorded on current ratings
under [ADR-0031](../../decisions/0031-count-one-community-vote-per-rating-across-platforms.md);
nothing is inferred from Catalogue releases, preferred platforms (#295) or devices. A
platform's played count is the distinct rated games recorded on it, so a game on two
platforms counts on both and platform counts overlap; the games recorded on two or more
platforms are counted. Its scored count is the games given an explicit score on that
platform and its mean averages only those integer scores, half up to one decimal, null
without any; a platform played without a score, a direct score and the game's
contribution never reach it. Ratings without any recorded platform stay valid and are
counted. Return up to six platforms by played count descending, scored count descending,
case-insensitive name then platform ID ascending, plus the number of further platforms.

Post-MVP (#398, implemented; awaiting owner review): the same read also returns five
exhaustive association counts for PS5, Switch 2, Xbox Series X|S, PC Windows and Otras,
independent of that top-six limit. Each saved game–platform selection contributes one,
with or without a platform score; two other platforms on a game contribute two to Otras.
The denominator is all recorded associations, never distinct games. Missing selections
contribute to no category and their game count stays separate. Product platform identity
selects the four featured groups; every other explicitly recorded identity belongs to Otras.
No associations means five zero counts, not an invented full slice.

PostgreSQL scopes by principal before aggregation, ordering and limits in one read-only
repeatable-read snapshot. Java receives ten buckets, two lists of at most six genres,
at most two games, twelve months, at most six platforms and one five-count aggregate: constant memory as the
user's collection grows. Database work grows with that user's ratings, their
at-most-fifty projected genre links and at-most-fifty platforms per game, with indexed
user/game access; no process-local correctness state.
The browser keeps this personal response only in session-bound document memory,
clears it on session changes and re-reads after rating mutations. HTTP responses are
`no-store`. The wire contract owns response shapes and errors.

## Common result and failure rules

- Product identifiers are internal; provider types/IDs do not escape their adapter.
- Date precision, provenance, verification, and review remain explicit. Catalogue
  synchronization freshness is internal operational evidence, never a player-facing state.
- Personal and aggregate ratings remain separate.
- Empty, no-rating, stale-but-usable, fallback-cover, ineligible, and unavailable
  aggregate states are not generic technical errors.
- Stable codes drive clients; localized copy is delivery-owned. Technical responses
  expose correlation, never secrets, raw provider payloads, SQL, or stack traces.

| Category               | Principal codes / guarantees                                                                                                                                                                                                          |
|------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Validation             | `COVERAGE_RANGE_INVALID`, `SEARCH_QUERY_INVALID`, `FILTER_INVALID` (including a malformed or out-of-bounds featured week or month), `PLATFORM_NOT_SUPPORTED` (also an unknown preferred platform or a rating's newly named platform outside the game's releases), `REGION_NOT_SUPPORTED`, `SORT_INVALID`, `RATING_VALUE_INVALID`, `RATING_PLATFORMS_INVALID`, `RATING_SCORE_SOURCE_INVALID`; do not execute invalid work |
| Authentication/replay  | `AUTHENTICATION_REQUIRED/FAILED/CANCELLED`, `RETURN_CONTEXT_INVALID/EXPIRED/REPLAYED`; no duplicate logical command                                                                                                                   |
| Authorization          | `ACCESS_DENIED` for a signed-in session without the operation's authority; decided before validation or any read                                                                                                                       |
| Domain/conflict        | `GAME_NOT_FOUND`, `RATING_NOT_ELIGIBLE`, `RATING_ALREADY_EXISTS`, `RATING_NOT_FOUND`, `RATING_WRITE_CONFLICT`, `RELEASE_DATA_REVIEW_REQUIRED` and the `REVIEW_*` codes of `UC-032` and `UC-033`; preserve valid state                                                                   |
| Local reads            | `CATALOGUE_NOT_READY`, `CATALOGUE_READ_FAILED`, `RATING_STATISTICS_READ_FAILED`, `PERSONAL_RATINGS_READ_FAILED`; never request-path provider fallback or cross-user partial data                                                      |
| Writes                 | `RATING_WRITE_FAILED`, `SYNCHRONIZATION_WRITE_FAILED`; previous valid state remains                                                                                                                                                   |
| Provider normalization | `PROVIDER_AUTHENTICATION_FAILED/RATE_LIMITED/UNAVAILABLE/RESPONSE_INVALID/MAPPING_FAILED`, `EXTERNAL_REFERENCE_CONFLICT`, `RELEASE_DATA_INVALID`, `COVER_REFERENCE_INVALID`; isolate the affected Game and keep last valid local data |

Database constraints/transactions must enforce concurrent rating uniqueness, coherent
writes, and one game per provider reference. Synchronization expands catalogue
membership only through the import policy, and publishes a cover only after it
validates. Exact HTTP mapping is owned by OpenAPI and API conventions; the internal
synchronization command is an operator endpoint on the management port and is
deliberately outside the product contract. On the product port, `UC-011` reads its run
and coverage evidence, `UC-012` requests one bounded run and `UC-013` stops or abandons one
run, all only for the catalogue operator
([ADR-0028](../../decisions/0028-authorize-catalogue-operators-with-a-bff-client-role.md));
no command holds the browser open for provider work.
A failed, interrupted, stopped or abandoned run appears in that history without changing
coverage; an abandoned run has no counters rather than zero ones. A stop request is
evidence on the run, not a result: the run shows it while it is still in flight, and
keeps it whether it then stopped or finished first. Freshness stays a presentation
reading of the last complete scan, never a stored state, and the read is never shown to
players.

### Explicit current-release repair (UC-009, post-MVP #212)

Ordinary synchronization stores normalized release stage alongside lifecycle evidence.
Adding stage to otherwise unchanged evidence preserves accepted date verification;
conflicting verified updates are retained. Provider-only review is recomputed under the
[domain review rule](../domain/mvp-domain-model.md#boundaries-and-concepts), including clearing
stale requirements when current evidence is unambiguous. Unknown incoming stage cannot erase a
known stage. Provider vocabulary remains in the anti-corruption adapter. Stage eligibility
policy is unchanged.

Operator repair replays bounded date windows through ordinary synchronization, then visits
all known typed Game references in bounded, deterministic Game-ID keyset batches. It includes
Games with known stages and those whose releases no longer occur in date windows. Each Game
is completely fetched and follows the identical normal reconciliation path: create new
references, reconcile returned references and remove absent provider-owned current Releases
atomically. It neither discovers unknown Games through reference repair nor guesses which
record is stale from dates/tuples. Source ownership and completeness rules are those of
[ADR-0017](../../decisions/0017-discover-catalogue-members-automatically-from-igdb.md).

Dry-run validates the same persistence constraints in a rolled-back Game transaction with
no listing event, serving-state, revision or run-history change. Apply uses the same database
run ownership and fencing as synchronization. A failed Game retains its complete state;
other Games can commit independently. A partial/failed/skipped batch retains its checkpoint
cursor, so safe retries replay successes idempotently. A completed checkpoint performs only
summaries; a fresh checkpoint rechecks later provider changes. This is explicit operator
maintenance on private management, not a product-facing endpoint or historical ledger.

### Historical catalogue synchronization (UC-017, post-MVP #246)

Owner-requested extension, implemented subject to review and private-dev acceptance. The
catalogue operator explicitly starts one historical target and chooses whether already-covered
months are skipped or re-run. A skip trusts only coverage scanned under the current import policy
(#456), so a month covered before the policy widened is processed either way. Deterministic calendar-month chunks clip the first and last
month to the requested dates. Only UC-009 acquires provider data, with all supported Games
and platforms and unchanged per-Game reconciliation. Completed months, including empty ones,
are durable checkpoints independent of run-history retention. Known data-quality failures and
a few isolated failures of unknown cause never hold a month that was read whole; an interrupted
or failed month is repeated automatically, and progression pauses for explicit resume only when
it keeps failing ([ADR-0032](../../decisions/0032-checkpoint-historical-synchronization-by-month.md)).

Stop affects only this target and its linked run. Committed Games survive; a partial month
replays idempotently after explicit resume. Startup never starts or resumes historical work.
Explicit cancellation permanently removes the target and its checkpoint after the worker
releases ownership and any linked run closes. This releases the slot for a new target.
Committed Games, scan coverage and ordinary run records retain their existing lifecycles.
Scheduled synchronization takes priority at month boundaries. A due regular window is deferred
rather than lost, with one coalesced pending request per existing policy. Both pending policies
run before the next historical chunk; history then continues automatically only while still
activated. Deferred periodic intent survives restart, independently of historical activation
and stop. Inspection reads constant-size
local progress, including completed/skipped/remaining months, current counters, timings and
stable failure reasons. Month completion is acquisition evidence, never a guarantee that all
Games were imported without errors. The existing coverage view remains canonical. Commands
require the authenticated catalogue-operator authority, same-origin BFF and CSRF proof.


### Private account lifecycle (UC-021, post-MVP #272)

Owner-requested implementation, pending review and acceptance. **Mi perfil** exposes
only the authenticated account's available session-validated email, personal
navigation and Keycloak-owned security. Missing fields are unknown. No public profile,
credential editor or new statistics model is introduced.

Export captures the current profile projection, every retained personal rating with
its game context, direct and per-platform scores and timestamps, and preferred-platform
choice including its save time, and wishlist game IDs, available titles, save times and list positions.
A consistent local snapshot is read through module-owned
contracts in bounded cursor batches. A bounded complete JSON document is prepared before
successful delivery; exceeding the byte/time budget fails explicitly, never truncates.
Credentials, tokens, raw provider data and other accounts are excluded.

Deletion requires explicit confirmation, CSRF and a validated OIDC `auth_time` within
five minutes, without an `iat` fallback. A missing or future time requires reauthentication.
A durable principal-derived intent blocks new authenticated access before execution;
existing personal writes settle under the session-revocation fence. Admission is idempotent
per identity. An opaque, short-lived, HttpOnly receipt allows only status reads after
session invalidation. Acceptance ends the requesting BFF session and immediately returns the
browser to anonymous home; no waiting screen or automatic completion notice is shown.
Acceptance is pending, never a claim of completed deletion.

The existing erasure engine remains authoritative. Independent ledger/archive obligations apply
to production; the owner-approved private-dev policy reuses its idempotent steps without external
ledger/archive/backup prerequisites, preserving PostgreSQL recovery and access blocking;
see the [operational sequence](../../development/operations-runbook.md#self-service-account-deletion).
A protected polling executor retries the same leased intent after interruption. It marks completion
only after verified absence and, in production, independent durable engine evidence. Failure remains blocked
and recoverable, never automatically re-enables an account. The owner reviews the prepared
[ADR-0027 amendment](../../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md#prepared-amendment-self-service-deletion-272)
before rollout.


### Private wishlist (UC-025, post-MVP #590)

The signed-in player saves or removes one local game from a private list. Only the
BFF principal supplies ownership. Repeated saves keep the original time, and a
repeated removal succeeds. Every currently published game can be saved, including
an unreleased game or a game without a date. When an existing wish loses its
published game context, it remains removable and appears without a game link.

The player can move any saved game before or after another game in the same list.
The account holds one order across pages. New wishes join the end, and a catalogue
date change leaves the order intact. Each reorder changes only the moved entry.
The saved order is part of the personal export.

The list shows the earliest upcoming release per game, or the latest ended release
if there is no upcoming one. Cancelled and delayed releases are excluded. A known
period remains upcoming through its last day in Europe/Madrid. The presentation
keeps day, month, quarter, year or unknown precision. A bounded page returns the total.
The explorer and calendar can scope their contextual filters and results to the
same list. The calendar's daily count and matching game page use the same scope.
PostgreSQL applies the owner scope, counts and orders before returning any page.
Self-service export and verified deletion follow [UC-021](#private-account-lifecycle-uc-021-post-mvp-272).

The wishlist is the set of library entries in the Deseado state
([UC-026](#personal-game-states-uc-026-post-mvp-591)). Saving a game in another state
makes it a wish at the end of the list, and removing a wish leaves a game in another
state unchanged.

### In-app wishlist release notifications (UC-028, post-MVP #592)

The owner approved an in-app first increment on 2026-11-26. A signed-in player
sees recent unread launches for games still in Deseado. A launch counts when
its exact day has arrived in Europe/Madrid, it is a full release or has no
stated stage, and it is neither cancelled nor delayed. The player must have
wished the game before the start of that day. All platform and region releases
of the same game on the same day produce one notice.

The inbox shows the next five unread notices from today and the previous six
calendar days, newest first, with game ID as the last tie-breaker. Reading a
notice also clears older notices for that game. The BFF principal supplies
ownership and PostgreSQL keeps only the latest acknowledged launch day per
library entry. Repeating a read never changes the result or exposes another
account's data. The account export includes the reading state and verified
account erasure removes it with the library. Catalogue reads use local state.

**Email channel (owner decision).** From **Mi perfil → Notificaciones**, a signed-in player can
choose to receive launch-day emails at the verified address of their account.
The preference starts off and is independent of both web read state and account
emails. Record when consent was given and which wording was shown. The player
can withdraw from **Mi perfil** or directly from a message. The email link
unsubscribes only the subscription that issued it. Account export includes the
preference and its consent record. Verified erasure removes both.

After the overnight catalogue refresh window, one daily email groups eligible
launches for each participating player. It uses today's exact release date in
Europe/Madrid and the same release and wishlist eligibility as the web channel.
The date of launch and wish membership come from the published local catalogue.
Platform and region duplicates collapse to one game. The message links to each
game displayed and to Mis deseados when further launches exceed its bounded
display. No email backfills an earlier launch day.

A bounded background job claims a player and day before sending. A durable daily
budget reserves shared relay capacity for account mail. An exhausted budget
defers remaining candidates within the launch day. A send with uncertain SMTP
acceptance stays claimed, so a restart or timeout cannot trigger a duplicate.
During an active relay operation a concurrent withdrawal waits for that
operation to finish. Date-change alerts remain a separate increment.

### Personal game states (UC-026, post-MVP #591)

The signed-in player gives a game one of five exclusive states: Deseado, Pendiente,
Jugando, Completado or Abandonado. Only the BFF principal supplies ownership, and one
database constraint keeps one entry per player and game. Repeating the current state
changes nothing, including its change time; concurrent changes for one player are
serialized. Deseado follows the wishlist: a new wish needs a game in the current
publication. Every other state needs a game in the current publication with a release
whose effective status is released on the trusted Europe/Madrid date: an exact day
reached, a month, quarter or year ended, or an unknown date with released evidence,
never a cancelled or delayed one. Otherwise the command is refused with
`GAME_NOT_RELEASED` and nothing changes. The check runs under the player's lock, in the
same transaction as the write. A state already held stays if the release is later
delayed. An entry can always be removed, even after its game leaves the publication, and
clearing the state removes it whatever the state was.

Leaving Deseado drops the game's wishlist position and save time; returning to it joins
the end of the list ([ADR-0051](../../decisions/0051-keep-one-exclusive-personal-state-per-library-entry.md)).
A state never changes a rating, community score, ranking or attention, and a rating
never changes a state.

**Mis juegos** reads a bounded page of the library, optionally one state, ordered by the
last change descending with the game ID as the final tie-breaker, with the count of every
state independent of the filter; each row says whether its game has come out, by the
same rule, so the page offers only Deseado otherwise. A batch read returns the state of at most 100 games for
the selectors shown beside games. PostgreSQL filters, counts, orders and pages.

The page also counts the player's rated games that hold no state and could take one, and
offers to mark them Completado. Only the player's confirmation runs it, one batch of at
most 1000 games in game ID order per command, under the player's lock; a game with any
state, Deseado included, is never changed, and no rating changes. The count and the batch
come from Catalogue's projection of rated games, which Ratings keeps in the same
transaction as each rating
([ADR-0051](../../decisions/0051-keep-one-exclusive-personal-state-per-library-entry.md)). The
export lists every entry's game, state and change time, and verified deletion removes
them with the wishlist ([UC-021](#private-account-lifecycle-uc-021-post-mvp-272)).

### Editorial anticipation lists (UC-023, post-MVP #458)

Post-MVP (#458, implemented; awaiting owner review), the catalogue operator corrects what provider
signals cannot see. Under **Interés editorial** in the administration panel the operator chooses a
range, copies the versioned prompt (`editorial-anticipation@4`) into a language model with web
access, and uploads the JSON file the prompt asks it to deliver, or pastes its answer. Files of an
earlier prompt version with the same schema still load. The period prompt asks for up to
30 games on one list and calls for specialist indie sources alongside general coverage, without
genre quotas. The upload schema still accepts existing lists of up to 50 entries. The application owns the prompt and the file schema
together; a change to either is a new prompt version. The application also writes into the period prompt the
games and scores of the general annual lists loaded for the current and the next year, and asks the
model not to score an unlisted game above a listed one.

A preview reads the file as the model returned it: a surrounding Markdown fence and members the
schema does not name are tolerated, and any invalid member is refused with its JSON Pointer. Each
entry is matched to a catalogued game by the IGDB page slug the catalogue keeps for attribution,
else by a title that exactly one catalogued game carries after search normalization. Each entry
states its match and warnings: unmatched, ambiguous title, no release in the range, a release date
that differs from every exact catalogue day in the range, a game named twice, or a game outside the
annual list scored above one in it. That last one never blocks the load, because the annual list leads anyway. The preview also
names the list it would replace and any other list it overlaps. Nothing is stored.

Loading repeats the validation and matching, then applies the operator's assignments by rank: a
catalogued game replaces the match, and an empty assignment leaves the entry out. Entries without a
game are left out, and a game named twice keeps its highest score. Loading for exactly the same
range replaces that list in one transaction. A range overlapping another list is refused, with a
database exclusion constraint as the guarantee. The list's scores reach the general order (`ATT-005`)
shortly after, when the background step stores them (`ATT-010`).
Deleting a list returns its ranges to provider signals alone. All work is bounded by one file's
50 entries and keyed lookups, and no provider or model is called by the application.
For a selected calendar year (next year by default), the annual prompt
(`editorial-annual-anticipation@4`) covers up to 25 games including Indie research.
It asks for confirmed launches in past years, released and forthcoming games this year,
and anticipated launches in future years. Preview and load use the file's year. A
commercial launch before that year excludes a game. Future years require an upcoming
launch. A file with no eligible games is rejected without replacing the stored list.

A year may have a second list, of Spanish-developed games (#614), which orders only the views of
`UC-030` (`ATT-009`). It has its own prompt (`editorial-spanish-anticipation@2`), which scores up to
25 games against one another, and defaults to the current year. The application writes into that prompt
the Spanish-developed games of the year's general annual list with their scores, and asks the model to
include them and keep their order. The preview warns when the file scores a game above one that the
general list puts ahead of it, and names the listed Spanish games the file leaves out. Neither blocks
the load: the Spanish list decides the order of its own section. A file always covers a full calendar
year, and a file requested with the prompt of the other section is refused, so neither list can
replace the other. An entry whose game is not classified as Spanish is kept with a warning and counts
from the moment it is classified (`UC-031`).
[ADR-0041](../../decisions/0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md)
records the lists and
[ADR-0057](../../decisions/0057-rank-every-general-view-by-one-stored-editorial-order.md) the order they give.

### Game of the Year (UC-029, post-MVP #615)

Post-MVP (#615, implemented; awaiting owner review), **GOTY** shows the winner and nominees of The
Game Awards' Game of the Year, one edition at a time. The invariants are `GOTY-001`–`GOTY-005` in
the [domain model](../domain/mvp-domain-model.md).

A public read returns the ten latest loaded years, newest first, and one edition: the requested
year or, without one, the newest. A year outside those ten is not found. With no editions loaded
the years are empty and no edition is returned, which is a valid state. The edition states whether
its nominees are pending, its winner is pending or it is awarded. The winner comes first and the
nominees follow in the order of the loaded file. A catalogued nominee carries its internal `GameId`, landscape image, both
separate player scores and its rating eligibility. A nominee without a catalogued game keeps its
recorded title. The read is bounded to one edition of at most ten games, never varies on the session
and never calls The Game Awards or another provider.

The operator prepares a file with the versioned prompt (`game-of-the-year@1`) or by hand. One file
holds one or more years. Each year names its official page on thegameawards.com and up to ten
games. A year without games awaits its nominees and a year without a winner awaits the ceremony.
The preview matches each game by its IGDB page slug, else by an exact title that only one catalogued
game carries, states its warnings and stores nothing. The operator may choose another game or leave
a nominee without one. Loading repeats the validation, applies those choices and replaces each
named year whole, in one transaction. Other years are untouched. Deleting an edition removes it
from the section. No award is inferred from scores, attention or dates.

### Spanish-developed games (UC-030 and UC-031, post-MVP #614)

Post-MVP (#614, implemented; awaiting owner review), **Videojuegos españoles** is a permanent
public section with five views. Each one is an existing read with one more restriction, so its
ordering, dates, thresholds and limits are those of the read it reuses:

| View | Reads | Particularities |
|---|---|---|
| Destacados | `UC-010` | The current year by default, or a month. Every qualifying Spanish game can rank, in the order below |
| Próximos | `UC-020` | All platforms or one, and one genre |
| Lanzamientos | `UC-001` | A month or a whole calendar year |
| Catálogo | `UC-019` | Title search, platform, genre and the orders of the platform catalogue. Its interest is computed on each read, never the stored one (`ATT-010`) |
| TOPómetro | `UC-018` | The general ranking or one launch year. It applies the Spanish minimum of each source (`RNK-007`, `UC-024`) |

The views ordered by interest (Destacados, Próximos, and Lanzamientos and Catálogo when that order is
chosen) follow `ATT-009`: first the games of the year's Spanish list by its score, then the rest by
provider interest. Without a Spanish list, the scores of the year's general annual list are used.

Platform and genre filters combine with the restriction before facets, counts, order and limits. The
restriction probes one projection by game key, so each read keeps its bounded page. A scope with few
or no games is a valid result and is never filled with other games. An unknown origin
(`ORI-004`) leaves a game out of the section and is not stated on its page.

Operators review the evidence under **Interés editorial › Videojuegos españoles**. The overview counts
the classified games, the developer studios with and without a country, those never read from the
provider, and the decisions in force. The studio search is paged and puts
first the studios whose games gather the most Hypes, then those with more developed games, name and identity. A studio shows the provider's country, the
correction and the effective country separately, and its developed games with the evidence that
decided each one. Writing locks the catalogue publication, stores the decision, reclassifies the affected
games and renews the catalogue revision in one transaction, so public validators change with the
result. Repeating a decision is idempotent, and removing one that does not exist changes nothing.

After an ordinary or historical run has read its whole interval, acquisition reads the countries of
companies never read or read more than 30 days ago: at most 500 companies per request
and 100 requests per run, oldest first. The stored time of the last answer is the only cursor. A
failed request ends that step, keeps every stored country and leaves the rest for the next run; it
never fails the run's games. No game or company causes a request of its own.
[ADR-0055](../../decisions/0055-classify-spanish-developed-games-from-studio-countries-and-editorial-evidence.md)
records the decision, and the [runbook](../../development/operations-runbook.md#spanish-games) owns the
operator procedure.

### Product settings (UC-024, post-MVP #450)

Post-MVP (#450, implemented; awaiting owner review), the catalogue operator changes the approved
presentation, ranking and synchronization-window values under **Configuración** in the
administration panel, without a restart or a deployment. **TOPómetro** (#625) holds ranking
values and **Ajustes** holds the others. `ProductSetting` owns the base settings and ranges.
One optional `rankingScope` reads the two overrides for a known platform or genre. An operator
can save or clear either or both for a single scope in one revision. A separate command edits
the base settings. The audit uses the historical source minimum as the reference value when
an override is absent. The ranking selects its applicable base by list.
[ADR-0042](../../decisions/0042-manage-approved-product-settings-in-postgresql.md)
records the decision and classifies every other configuration, which stays external.

The read returns every setting with its effective value, default, inclusive range, kind and
origin: the approved default, the deployment's configured window, an operator's value, or a stored
value no longer valid that the default replaces. It also compares the featured, calendar and
Próximos destacados windows with the configured acquisition horizon, the widest future window of
the scheduled policies the deployment registers, and lists at most 30 recent changes. Nothing is
read from the provider.

An update names the settings revision it was prepared from and applies all its changes or none.
A change names a registered setting once and either a value inside its kind and range or no value,
which restores the default. The resulting settings keep at least one positive provider attention
weight and strictly ascending calendar expectation thresholds. A superseded revision is refused without
change; a row lock serializes concurrent updates. Each accepted change is audited with the
revision, the previous and new effective values, the time and the session's derived `UserId`.

Every affected public read (`UC-001`'s attention order, `UC-010`, `UC-016`, `UC-018`, `UC-020`)
and each scheduled synchronization reads one snapshot of the settings when it starts, so a change
applies from the next operation everywhere. The exception is the interest order outside `UC-030`: it
is stored (`ATT-010`), and a background step scores the catalogue again after a signal weight or share
changes. The calendar's thresholds apply at once to that stored value (`ATT-011`). A missing or
invalid stored value never fails a read.
The work is one primary-key read of a registry-bounded table per operation.

### Visitor feedback (UC-022, post-MVP #383)

A visitor can send a suggestion, problem report, game-data correction or other
comment without an account. The optional address is for a reply. The operation
does not infer identity, capture diagnostics, store a copy or queue a retry. It
validates before handing one plain-text message to the configured channel, and
confirms only when that channel accepts it. Acceptance can precede final mailbox
delivery. A failed or indeterminate send leaves the browser draft available for
an explicit retry, which may duplicate a message already accepted by the relay.

See the [HTTP contract](../api/openapi.yaml) and
[feedback processing record](../../development/data-protection.md#record-of-processing-activities).

### Public player profile (UC-027, post-MVP #593)

The current BFF principal can choose an alias and save visibility settings from
**Mi perfil**. A missing assignment means private with every section off. Settings
writes need a valid session, same-origin CSRF and the current revision if an
assignment exists. An unavailable, reserved, malformed or too-recent alias change
fails without updating the profile. A stale revision requires a fresh read.
Publishing requires at least one shared section. Saving as private clears both
sections. The published page is available from **Mi perfil**.

A visitor opening `/u/{alias}` receives the public alias and the sections explicitly
enabled. Ratings show one game score, including the contribution when it comes from
scored platforms. Deseados shows saved games in the player's order. Both sections
page in PostgreSQL and the game ID breaks ties. Ratings can be ordered by last
rating update, score in either direction, first known commercial release date
descending, or the catalogue's stored IGDB Visits share descending. Missing dates and visit
signals sort last. The public statistics read aggregates only the currently
shared sections: ratings contribute their count, mean, extremes and distribution,
and wishes contribute their count. Hiding a section makes it unavailable
from the next read. Making the profile private withdraws the page and every section.
An unknown, private or retired alias and an unavailable section return 404. Export
and erasure cover the assignment and settings described in the
[data-protection record](../../development/data-protection.md#record-of-processing-activities).

Post-MVP (#620), the current principal can choose, replace or remove an avatar from
**Mi perfil**, with or without an alias. It is one of Gameómetro's own illustrations on
one of its backgrounds, never an uploaded image or an address. Choosing one shares
nothing: **Mostrar mi avatar** is saved with the visibility settings, needs a published
profile and an avatar, and does not count as a section. Replacing a shared avatar keeps
it shared. Removing it, or making the profile private, also clears the switch. The
avatar survives an alias change, and visitors receive it only while it is shared.

Post-MVP (#619), the player can turn the published profile into an image from
**Mi perfil**. The browser builds it only from the public reads above, and only
with the blocks the player chooses among the sections currently shared. Before a
file is produced, the browser reads the public profile again. A private profile, or
one that stopped sharing a chosen section, produces no image. Gameómetro neither
receives nor stores the image, and no new HTTP operation exists for it.

See the [HTTP contract](../api/openapi.yaml) and
[ADR-0053](../../decisions/0053-publish-revocable-player-profiles-by-alias.md).

### Written reviews (UC-032 and UC-033, post-MVP #541)

**Writing.** A review is plain text of 50 to 2,000 characters after trimming, with line
breaks kept. Creating one needs a session, an alias and a game that is
[eligible for rating](../domain/mvp-domain-model.md#rating-policies). Its author can edit
or delete it even if the game stops being eligible. A user writes at most five new reviews
per Madrid day, and deleting one does not return its place. Creating names the absence of a
review and changing names the version read, so a concurrent change is refused instead of
overwritten. Ratings and reviews never create, change or delete each other.

**Publication.** The first two reviews of an author wait for approval. Afterwards a text
publishes at once unless it carries a link, an email address, a phone number or a held
term, or its review is hidden. Changing only the spoiler warning or whether the score is shown needs no
approval. While an edit waits or is refused, the last approved text stays public.
Approvals count once per review. A rejection or a hiding returns the author to prior
approval, and restoring a review does not undo that.

**Reading.** The public list carries the alias, the text, the spoiler warning, the
publication and edit times, and the author's current score only when the author shows it. It links to the profile only
if that profile is public. Order is publication time descending, then review ID. An
unknown game reads as an empty page. Only the author sees a waiting, refused or hidden
review, with the operator's reason and note.

**Reports.** A visitor chooses a reason and may add up to 500 characters. A report never
hides a review nor changes its version. Beyond 20 open reports on one review, further ones are
accepted and not stored. The public edge limits reports per source and in total.

**Moderation.** The queue lists what waits, oldest first, with both texts, the reasons for
waiting and the open reports. A decision names the version read. Rejecting and hiding need a
reason, which the author reads. The decision log names no user and copies no review text.
Held terms match whole words regardless of case and accents, and apply to later texts.

**Notices.** When something starts to wait, one email goes to the feedback inbox; what
arrives within the next hour is grouped into the following one. It names the games and links to the queue, never
the text. A failed send is retried and never affects the review.

See the [HTTP contract](../api/openapi.yaml),
[ADR-0062](../../decisions/0062-publish-moderated-player-reviews.md) and the
[data-protection record](../../development/data-protection.md#record-of-processing-activities)
for retention, export and erasure.
