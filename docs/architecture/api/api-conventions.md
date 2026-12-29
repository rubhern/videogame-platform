# Learning MVP API conventions

- **Status:** Approved
- **Owner:** Ruben Hernandez
- **Contract:** [OpenAPI 3.1.2](openapi.yaml)

OpenAPI is authoritative for operations, schemas, parameters, examples, security,
headers, and status responses. This document retains only cross-operation policy not
usefully expressed once in the contract.

## Boundary and naming

- Same-origin HTTPS outside loopback; HTTP/JSON under `/api/v1`.
- Success JSON uses `application/json`; errors use RFC 9457
  `application/problem+json`.
- Paths use lowercase plural nouns/kebab-case; JSON/query names `lowerCamelCase`;
  enums `lower_snake_case`; stable codes `UPPER_SNAKE_CASE`.
- Product IDs are opaque strings. Slugs are navigation, not identity. The browser
  never supplies rating owner identity.
- Public catalogue/game and personal/session resources remain separate so shared
  caches never vary by personal state. Post-MVP (#295), a client applies the user's
  preferred platforms only as an explicit public filter it sends itself.
- Unknown query parameters and command properties are rejected, not ignored.

## HTTP semantics

- `GET` is safe, reads normalized local state, and never calls IGDB.
- Collections use one-based `page` (default 1) and `pageSize` (default 20, max 100),
  with `items` plus `number`, `size`, `totalItems`, `totalPages`.
- Authorization/filter/search/sort precede count/page. Every order ends in a unique
  identifier (`releaseId` for release rows; `gameId` for one-row-per-game results).
- Page/offset remains approved until measured deep-offset/count cost justifies a
  compatibility decision for keyset/cursor semantics.
- The evaluation date uses application time in `Europe/Madrid` and is never a client
  input. Release exploration (#285) takes an explicit inclusive range of calendar days,
  bounded to 92 days or exactly one calendar year, or no range for the current Monday-to-Sunday week, and whether
  approximate dates join its days from the evaluation date on. Featured releases default to the
  current calendar month; a client may select the current ISO week (`granularity=week`),
  another ISO week (`YYYY-Www`) or another calendar month (`YYYY-MM`) inside the navigation
  bounds the API states. The current-year read always uses the complete Madrid calendar
  year. Neither read accepts the evaluation date. Day/month/quarter/year/unknown
  remain a closed representation.
- Catalogue search is trimmed, non-blank, bounded to 100 Unicode code points,
  case/diacritic-insensitive, all-token, non-fuzzy, and searches only canonical title
  plus approved aliases. A token matches a word prefix, never an infix. A query whose
  normalized form holds no token is `SEARCH_QUERY_INVALID`, not an empty result.
- Search results rank canonical-title matches before alias-only matches, and exact
  before prefix before plain all-token, then order by normalized canonical title and
  finally by the unique `gameId`. `matchedAlias` appears only when an approved alias
  justified the match. Release context in a search result is explicitly bounded per
  game and is never the game's complete release set. The separate `releaseSummary`
  aggregates every stored release of the game: at most three distinct platforms, the
  exact distinct-platform count, and the earliest and latest known years, never invented
  from an unknown date.

- The catalogue (#389, #626) accepts an optional scope of product platform IDs. Omission
  means all platforms. A family travels as the IDs it groups. Its optional `q` follows the catalogue search rules as a
  filter inside the scope, never as a ranking, and an absent `q` browses the whole scope.
- A platform's TOPómetro (#387) names the same kind of scope through the ranking's optional
  `platformIds`; without it the ranking is global. The scope narrows the candidates before
  ranking and paging and never changes the scale, the source or the reading.
- Upcoming highlights (#388, #626) accept the same optional platform scope and genre filter
  as the catalogue. The server owns the evaluation date, rolling horizon, order and limit.

Personal rating `PUT` uses `If-None-Match: *` to create and strong `If-Match` to
update. `DELETE` requires strong `If-Match`. Missing/contradictory preconditions
return `428`; stale/existing state returns `412`. Successful commands return coherent
personal and aggregate state. The browser reads current state before retrying an
ambiguous command; no public idempotency key is required for this same-origin MVP.

## Errors

Problem Details contains stable `type`, developer-facing `title`, actual `status`,
safe `detail`, opaque `instance`, stable `code`, `category`, and a `correlationId`
equal to `X-Correlation-ID`. Validation may add code/pointer violations. Clients
parse codes, never messages. No stack trace, SQL, provider payload, token, claim, or
credential is exposed.

Use HTTP semantics consistently: parse errors `400`; unauthenticated `401`; forbidden
`403`; scoped absence `404`; method/representation/media errors `405/406/415`;
conflict/precondition `409/412/428`; semantic validation/business rejection `422`;
unexpected internal failure `500`; unavailable/not-ready local catalogue `503`.
OpenAPI owns the exact code-to-status mapping.

Every operation declares `429`, owned by the public-production edge's per-source
request limits; the application never produces it, and runtimes without that edge,
such as local and private-dev, never return it. The edge also answers `503` for an
exhausted aggregate budget or maintenance, with the same Problem Details and
`Retry-After`; the [platform design](../deployment/mvp-platform-and-delivery.md#public-edge-request-limits)
owns the limits. The bounded,
process-local IGDB synchronization limiter is provider-facing and never becomes a
browser response. Any further abuse limit must identify its owner and update the
operation contract and executable HTTP evidence together.

## Session, CSRF, and privacy

The BFF is the confidential OAuth/OIDC client. Tokens stay server-side; identity maps
from validated `issuer + subject`. HTTPS environments use an opaque `Secure`,
`HttpOnly`, `SameSite=Lax`, host-only session cookie. Plain loopback HTTP may use the
documented non-`Secure` local cookie only.

`GET /session` reveals only authentication state and, when authenticated, opaque
session-bound CSRF material. Session-authorized state changes require `X-CSRF-Token` and
same-origin browser metadata. The anonymous feedback and review-report commands use no
session authority, accept JSON only, and reject cross-origin browser metadata. CORS is
disabled by default. API fetches return `401`
rather than redirecting, including the first request after a session is revoked or
reaches its absolute lifetime. Login navigation and callback destinations are
allowlisted. Logout is a CSRF-protected command followed by top-level navigation to a
BFF route that redirects through the identity provider's end-session endpoint; the ID
token appears only in that redirect, as the standard `id_token_hint`, never in an API
response. Session/personal/command responses use `Cache-Control: no-store`.

Operations under `/admin` require a server-derived authority as well as a session: an
anonymous request is `401`, a signed-in session without the authority is `403
ACCESS_DENIED`, and both precede validation. `GET /session` may name the session's
capabilities for navigation only; the server authorizes every request. Administration
responses are `no-store` and never carry provider payloads, credentials, provider names or
internal topology. An administration command is an authenticated state change with the same
CSRF and same-origin requirements; an anonymous one is `401` before CSRF is judged. Work that
outlives a request, such as a synchronization, answers `202` with the accepted identity once
it is owned, and the client follows it through the existing status read with bounded
refetching rather than holding the request open; a conflicting run is `409`. A command on
existing work names it by identifier in the path and never acts on whatever happens to be
current: an identifier the server does not hold is `404`, work that already finished or
whose state forbids the command is `409` with a code naming why, and a repeated request
either answers the same recorded state or is that `409`. Accepting a request to end work
(`202`) never claims that the work ended.

## Caching, observability, and compatibility

Public reads may use explicit `Cache-Control`, `ETag`, and `If-None-Match`; validators
represent the actual response, not merely a catalogue version. Every response has
`X-Correlation-ID`; W3C trace context may propagate. Logs/metrics use route templates
and bounded outcomes, never raw paths, IDs, input, or secrets.

Within `v1`, additive optional response fields/endpoints/parameters with safe defaults
are compatible. Removing/renaming/changing type, requiredness, nullability, enum,
identity, auth, error, or pagination semantics is breaking and requires an explicit
version/migration decision. Deprecation records replacement, measurement, removal
condition, and rollback.

OpenAPI `3.1.2` remains the authoring line until validators and generators support a
later specification. Generated code is disposable; the reviewed YAML remains the
contract. Follow the [OpenAPI workflow](../../development/openapi.md).
