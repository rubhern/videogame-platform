# Backend Postman assets

Executable Postman examples for the implemented product and Actuator APIs plus a
non-secret local environment. A separate IGDB collection supports provider exploration
and hypothetical future needs; see the [IGDB quick guide](igdb-exploration.md).
The product collections document implemented behaviour; the
reviewed [`openapi.yaml`](../../docs/architecture/api/openapi.yaml) remains the
product contract, and backend integration tests remain authoritative for PostgreSQL
behaviour, W3C propagation, and negative sensitive-data assertions. Whenever a
backend API changes, update its tracked requests and assertions in the same change.

## Files

| Collection | Covers |
|---|---|
| `catalogue-releases` | Release exploration over the current week or an inclusive range, the highlights calendar's per-day game counts of a month from the current one on and navigation to the full day in the explorer, at most one presented release per platform, the exact-day default after today and approximate-date opt-in, date, attention (`hype`), community-score and external player score orders, filters, public headers, weak-validator conditional reads, strict query parameters including the retired `view`, range and order validation, pagination, stable validation errors |
| `featured-releases` | Automatic featured releases for a week, month or the current year: the current Madrid month by default and a requested period inside the navigation bounds, a bounded selection with separate period and annual editorial rules, one presented release per platform, an explicit platform restriction applied before ranking and its unknown-platform rejection, no exposed popularity value, a featured release of the month that never presents its cover, public headers, weak-validator conditional reads, malformed-month and strict-query rejection. Annual upcoming highlights assert the June rollover in Madrid, the distinct fifteen-game bound and the eligible date and stage values. |
| `catalogue-search` | Canonical-title and approved-alias matching, diacritic-insensitive prefix matching, ambiguous and zero-result outcomes, deterministic pagination, separate work-level scores with revalidating public headers, conditional reads |
| `game-of-the-year` | GOTY (UC-029): the newest edition by default with at most ten years and one winner first, valid with no edition loaded, and the unknown-year and unknown-parameter rejections |
| `game-rankings` | TOPómetro (UC-018): the IGDB players ranking by default and the Gameómetro community ranking, one source at a time; consecutive positions across pages, unique games, non-rising displayed scores, source-specific readings and attribution, revalidating public headers and a conditional read, a platform scope (`platformIds`) ranked by each source's global score with each place's platform release, and the unsupported-source, unsupported-platform, pagination and unknown-parameter rejections |
| `home-rankings` | Weekly vote and opted-in visit rankings, positive counts, deterministic ties and ten-entry bound. Anonymous synthetic visit and retry on a disposable local database. |
| `platform-games` | Explorar catálogo (UC-019): a featured platform's games without a query, latest first with unknown dates last, each game once and only from the requested scope, a platform family scope, games already out and still to come, a year range with title order, an in-scope search without a local match, revalidating public headers and a conditional read, a global upcoming page and the unknown-platform, reversed-year, unknown-genre, unsupported-order, tokenless-search and unknown-parameter rejections |
| `spanish-games` | Videojuegos españoles (UC-030): the `spanishOnly` scope over the catalogue, year and month highlights, upcoming highlights, releases, release calendar and both rankings, each unique, bounded and without the evidence behind it, the origin a game page states, and the malformed-scope rejection. Valid with no Spanish game classified |
| `upcoming-highlights` | Próximos destacados (UC-020): a featured platform's most anticipated games still to come within the operator's Madrid horizon (six calendar months by default), at most ten with consecutive positions, each game once and only from the requested scope, without an exposed attention value, scheduled releases at day, month or quarter precision, a platform family scope, revalidating public headers and a conditional read, a global ranking and suggested genre read, and the unknown-platform and unknown-parameter rejections |
| `game-details` | Public details, release evidence listed platform by platform with each presented record first, empty statistics without per-platform readings, the optional separate IGDB player score, conditional requests, missing games, strict query rejection |
| `game-reviews` | Written reviews (UC-032, UC-033): the public page without account data, report and pagination rejections; with a disposable account, a review that waits for approval, its conditional edit and deletion; with the operator role, the three moderation views, the held terms and safe refusals |
| `feedback` | Anonymous SMTP acceptance and safe validation/cross-origin rejection. Run acceptance only against the disposable Mailpit-backed packaged stack. |
| `personal-ratings` | Authenticated read, conditional create/update/delete, strong ETag reuse from the private collection, scoped search and ordering, the optional separate IGDB player score, duplicate/stale-write and CSRF rejection; rating by platform (#359): a played platform kept by a value-only update, platform scores as one vote with per-platform community readings, and the rejected general value over platform scores and unreleased platform; private personal statistics with arithmetic/bounds/empty assertions, recorded-platform readings (#363) and client-owner rejection |
| `wishlist` | Private saved-game batches and pagination, idempotent add/remove, drag-and-drop ordering, CSRF rejection, wishlist-scoped discovery and private in-app launch notices. |
| `library` | Mis juegos (UC-026): idempotent game states, the bounded state read, a state-filtered page with counts for every state, idempotent removal, and the CSRF, unknown-property, unknown-filter and not-yet-released (`GAME_NOT_RELEASED`) rejections, and completing rated games without a state. |
| `public-profiles` | A synthetic account claims an alias, checks that publication needs a section, opts into paginated ratings and wishes, chooses, shares and removes an avatar, checks public HTML and field boundaries, and withdraws sharing. Run only with a disposable account. |
| `profile` | Private account details, full versioned JSON export, owner-selector/CSRF refusals and explicitly gated disposable account deletion/status; real-account deletion is never enabled by default. Wishlist notification preferences and anonymous withdrawal are exercised with a disposable account. |
| `platform-preferences` | The public selectable platforms with their validator, then, with a signed-in session, the user's own never-stored preferred platforms: read, whole-set replacement with de-duplication, rejection of an unknown platform, a client-supplied owner and a missing CSRF token without any change, and the clearing empty set; it ends with the account configured and no platform |
| `catalogue-administration` | Operator-only synchronization status with bounded recent runs, durable coverage of a year as consecutive periods, never-stored responses, stable range and query rejections, and the bounded synchronization request with its CSRF and interval rejections; its last synchronization request asks for a one-day run, which is `SYNCHRONIZATION_DISABLED` without provider credentials; run stop and abandonment with their CSRF rejection and stable not-found answers, naming a run history never holds so no real run is touched; editorial attention (#458): the period prompt and lists, the annual prompt and lists by year, general and Spanish (ATT-009), sample previews that store nothing, and the CSRF, invalid-file, wrong-section, invalid-assignment and unknown-list refusals, never loading or deleting a real list; Game of the Year (#615): the prompt and loaded editions, a sample preview that stores nothing, and the CSRF, invalid-file, invalid-assignment and unknown-year refusals, never loading or deleting an edition; product settings (#450): the closed registry with ranges, origins, acquisition coverage and recent changes, and the CSRF, stale-revision, unknown-key, out-of-range and cross-setting refusals, never changing a real setting; Spanish origin (UC-031): the overview, studios by country evidence, one studio with its games and the decided games, and the CSRF, invalid-evidence, unknown-studio and unknown-game refusals, naming synthetic identifiers so no real evidence changes; needs an operator session |
| `session` | Anonymous session state, anonymous rejection of catalogue administration, CSRF-protected logout rejection and the inert logout-completion route; successful OIDC login and Keycloak logout are covered by the real-browser identity gate instead |
| `web-analytics` | The public, non-personal analytics configuration (UC-022): a GA4 measurement ID or, as in local and private `dev`, an empty object; public cacheable headers and no cookie |
| `actuator` | Discovery, health groups, build info, metrics, the `cataloguesync` operator command asserting the credential-free `SYNCHRONIZATION_DISABLED` outcome, and `sessionrevocation` with a synthetic `UserId` that has no session plus its malformed-identifier rejection |
| `igdb-exploration` | Development-only IGDB queries; uses `igdb.postman_environment.json`, private provider credentials and the [quick guide](igdb-exploration.md), independently of the backend and its local environment |

`local.postman_environment.json` holds the product `baseUrl` (`http://localhost:8080`)
and loopback-only `managementBaseUrl` (`http://localhost:8081`). To target another
instance change those values while keeping the management address on its private
boundary. Never add tokens, passwords, cookies, client secrets, or machine-specific
values to these tracked files.

## Import and run

1. Start the backend with the deterministic seed on a fresh disposable database
   (the seed locations must be present when Flyway first migrates it; do not reset an
   existing database unless its data is disposable):

   ```bash
   bash scripts/local-dependencies.sh up
   set -a
   source backend/.env
   set +a
   SPRING_PROFILES_ACTIVE=oidc \
   APPLICATION_FLYWAY_ENABLED=true \
   SPRING_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/dev-seed \
   ./mvnw -pl backend spring-boot:run
   ```

2. Import the environment and the collections, select the
   **VideoGame Platform - Local** environment, and run the catalogue, featured-releases,
   game-of-the-year, game-rankings, platform-games, spanish-games, upcoming-highlights, game-details, web-analytics, actuator, and (while signed out) session collections.

## Authenticated personal-rating run

The BFF is a confidential OIDC client: `/auth/login/keycloak` is browser navigation,
not a JSON credential endpoint, and Postman's OAuth helper is intentionally unused
because it would make Postman a token-holding client outside the approved boundary.
Never add a `POST /login`, passwords, tokens or session cookies to a tracked file.

1. Enable cookie synchronization between the browser and Postman with Postman
   Interceptor (**Tools → Cookies → Sync Cookies → Interceptor**, domain
   `http://localhost`); see Postman's
   [cookie-sync instructions](https://learning.postman.com/docs/use/capturing-request-data/syncing-cookies/).
2. In that browser open `http://localhost:8080/auth/login/keycloak` and sign in with
   the local test account generated in the ignored root `.env`, or register a local
   account on the Keycloak page.
3. Confirm Postman's cookie manager holds `vgp_session` for `localhost`. Without
   Interceptor, copy that one opaque cookie from the browser's developer tools
   ([manual cookie management](https://learning.postman.com/docs/use/send-requests/response-data/cookies/)).
4. Run **Personal Ratings** as a collection in its defined order. Its first request
   calls `GET /api/v1/session`, requires `authenticated: true`, stores `csrfToken` and
   clears old ETag variables; a missing session fails with an actionable message.
5. The remaining requests create, read, reject a duplicate create, update, rate by
   platform, reject a general value over platform scores and an unreleased platform,
   reject a stale update, prove CSRF rejection and delete the rating, leaving the seed
   game ready for another run. The platform requests use the seeded PlayStation 5,
   Windows PC and Xbox Series identifiers of that game's catalogue. If an earlier run stopped after creation, read and delete
   the rating with its current `ETag` before expecting the create step to return `201`.

## Authenticated platform-preferences run

Its first request, **Selectable platforms**, needs no session and stores the first
platform for the rest of the run. Then follow steps 1–3 of the personal-rating procedure
above and run **Platform Preferences** in its defined order: it bootstraps the session and
CSRF token, replaces the account's preferred platforms, proves each rejection changed
nothing and ends by clearing them. The account then counts as having made its first-run
choice, so the welcome is no longer offered to it.

## Authenticated wishlist run

Use a disposable local account with an empty wishlist and the demonstration catalogue.
Follow steps 1–3 of the personal-rating procedure to obtain its BFF cookie. Run
**Private Wishlist** in order. It saves two seeded games, checks the saved order and filtered
discovery, then removes both games. The profile collection checks the export includes the
wishlist and the library.

Run **Private Game Library** with the same kind of account and an empty library. It moves one
seeded game through Jugando and Completado, checks the filtered page and counts, then removes it.
It also checks that a seeded game announced for 2027 refuses every state but Deseado.
It then marks the account's rated games without a state as Completado, so use an account whose
ratings may take that state.

## Authenticated catalogue-administration run

Follow the personal-rating procedure above with an account that holds the BFF client's
`catalogue-operator` role, granted before that sign-in: authorities are fixed when a
session signs in. The [private-dev runbook](../../deploy/private-dev/README.md#catalogue-operator-role)
owns how the role is configured and granted. Run **Catalogue Administration** in its
defined order; its first request stops the run with an actionable message unless the
session reports the `catalogue_administration` capability.

Historical synchronization examples in `catalogue-administration` read durable status and
exercise missing-target refusal without changing any real target. The small-range start
requires the explicit collection variable `enableHistoricalStart=true`; selected-target
stop/resume additionally require `enableHistoricalControl=true` and the opaque
`historicalBackfillId`. Ordinary collection execution leaves these commands skipped.
The cancellation example requires a separately entered `historicalCancelBackfillId`
for the exact disposable target in the acceptance exercise.
Use them only after owner authorization for an acceptance exercise; never substitute the
complete historical range. The [runbook](../../docs/development/operations-runbook.md#historical-synchronization)
owns recovery and acceptance procedure.

The translation examples read coverage and execution separately. Command examples
assert CSRF protection and stale-execution refusal using a synthetic execution ID.
Use [Traducciones](../../docs/development/operations-runbook.md#translation-administration-acceptance)
for a separately authorized execution.
