# Learning MVP solution architecture

- **Status:** Approved
- **Owner:** Ruben Hernandez
- **Release mode:** Private, non-commercial `dev`

This document owns the current structural architecture. The
[domain model](domain/mvp-domain-model.md), [use cases](application/mvp-use-cases.md),
[OpenAPI](api/openapi.yaml), [platform design](deployment/mvp-platform-and-delivery.md),
and [ADRs](../decisions/README.md) own their more specific contracts.

The accepted MVP established this baseline, which also supports post-MVP evolution.
The [Product Brief](../product/product-brief.md) owns current product direction.
The proposed public topology in the
[platform design](deployment/mvp-platform-and-delivery.md#public-production-target)
retains these structure/dependency boundaries; it is not an implemented environment.

## Architectural position

```text
Browser
  -> same-origin static frontend + BFF/API + modular monolith
      -> application PostgreSQL

Scheduled inbound adapter (opt-in) / Operator (exceptional management-port command)
  -> single catalogue synchronization use case
      -> IGDB adapter -> normalize/validate -> import or update
          -> atomic current Game state, featured evidence, external player score
             + catalogue revision in PostgreSQL
              -> public reads, including the weekly and monthly featured releases (ADR-0021)

External boundaries:
  private catalogue translation helper (acquisition/backfill only; ADR-0022/ADR-0024)
  Keycloak (authentication)
  IGDB API (bounded synchronization only)
  IGDB image CDN (approved direct cover delivery)
  telemetry backends (optional export)
```

The first deployment is deliberately one application and one relational consistency
boundary. This meets the journey and solo-operability needs without microservices,
broker, distributed cache, search engine, multiple databases, service mesh, or
Kubernetes.

Discovery delivery (#255 phase 2, implemented; awaiting review) composes the public
Catalogue external-score batch and Ratings community-summary batch for only the
selected Game IDs. Each adapter executes one PostgreSQL query; filtering, ranking
and pagination remain in their existing Catalogue read paths. Catalogue never
reads Ratings persistence, and no user request calls the provider. Game-detail
delivery (#279 phase 3, implemented; awaiting review) reuses the same Catalogue
external-score read for its one Game beside the existing Ratings context, and catalogue
search delivery (#279 phase 4, implemented; awaiting review) reuses the discovery
composition for its returned page. `Mis puntuaciones` delivery (#279, implemented; awaiting
review) adds the same external-score read for its user-scoped page beside the Ratings-owned
summary it already returns. TOPómetro (#386, implemented; awaiting review) needs no such
composition: it is one Catalogue read that ranks and shows each source's reading from
Catalogue-owned tables, the community score being the projection Ratings maintains
([ADR-0034](../decisions/0034-rank-topometro-from-catalogue-score-projections.md)). Wire shapes
remain owned by [OpenAPI](api/openapi.yaml); presentation remains owned by the
[frontend guide](../development/frontend-design.md).

## Context and trust

- Browser input, filters, identifiers, redirects, headers, and rating values are
  untrusted.
- Keycloak authenticates; the BFF validates the protocol and maps validated
  `issuer + subject` to product `UserId`. Product authorization stays in the backend.
  Accepted (#247, [ADR-0028](../decisions/0028-authorize-catalogue-operators-with-a-bff-client-role.md);
  implemented): the only role the BFF reads is the
  `catalogue-operator` client role from its validated ID token, mapped at sign-in to the
  operator authority that catalogue administration requires.
  Accepted (#548, [ADR-0045](../decisions/0045-offer-google-and-microsoft-sign-in-through-keycloak-brokering.md);
  implemented): Keycloak may broker Google and Microsoft sign-in. A
  brokered person is still a Keycloak user, so the subject, the BFF and `UserId` are unchanged;
  Keycloak links a provider to an existing account only after that account's password.
- IGDB data is untrusted input and must be normalized and validated before
  publication. It is the catalogue's acquisition source, never its serving source, and
  provider identities never become product identity.
- PostgreSQL stores the current product state served to users. IGDB/telemetry outages
  do not make local reads depend on a live fallback.
- Approved covers are constrained direct CDN references under ADR-0001; no provider
  token or image binary enters the browser API or product storage.

## Modules and ownership

| Module/boundary | Owns |
|---|---|
| Catalogue and Releases | Bounded catalogue, games, aliases, covers, commercial releases, taxonomies, provenance/freshness, local reads, provider synchronization, and each user's preferred platforms over its taxonomy (#295) |
| Ratings | Personal rating lifecycle, eligibility, ownership, aggregate policy, `Mis puntuaciones`, personal statistics, and written reviews with their moderation (#541) |
| Identity | BFF session and external OIDC integration; not product credentials or authorization |
| API | Same-origin HTTP delivery and mapping; no business policy |
| Feedback | Anonymous message submission and the outbound receiving-channel port |
| Platform | Runtime composition, configuration, health, correlation, metrics, and tracing |

Post-MVP (#383, implemented for review), API delivery calls the Feedback application
contract. The Feedback module owns validation and synchronous acceptance and keeps
SMTP behind its outbound port. It depends on no other business module. See
[UC-022](application/mvp-use-cases.md#visitor-feedback-uc-022-post-mvp-383).
The Ratings review notice reuses that channel's configuration and mail sender, not the module.

Ratings evaluates release eligibility from a narrow Catalogue application context.
It never reads Catalogue tables or provider types. Catalogue does not depend on
Ratings. Technical boundaries are not bounded contexts merely because they have a
module.

`Mis puntuaciones` (`UC-008`) reads a Ratings-owned, rebuildable game-listing
projection that is refreshed synchronously, inside the writing transaction, from
Catalogue application contracts; any future alias or listing writer must publish the
same `GameListingChanged` notification in its transaction.
[ADR-0018](../decisions/0018-project-personal-ratings-listing-in-ratings.md) owns
the design, its backfill, locking, and read bounds. Post-MVP (#254),
[Tus estadísticas (UC-015)](application/mvp-use-cases.md#personal-rating-statistics-uc-015-post-mvp-254)
reuses this projection for fixed-size PostgreSQL aggregates in Ratings, preserving the
same module boundary and transactional read isolation.

Post-MVP (#285, implemented; awaiting owner review), the release explorer orders games by
community score in PostgreSQL before pagination over a Catalogue-owned projection of each
rated game's mean and rating count. Ratings, which already depends on Catalogue, replaces a
game's row through a Catalogue application contract inside every rating write, under a
per-game lock, and backfills missing rows at startup; Catalogue still never reads Ratings
tables and does not depend on Ratings. Any future rating writer must replace the projection
in its transaction.
[ADR-0029](../decisions/0029-project-community-scores-for-the-release-order.md) owns the
design, its consistency and its reconsideration triggers.

Post-MVP (#359, implemented; awaiting owner review), a rating may name the platforms its user
played on. Ratings validates a newly named platform against the game's release platforms
from the same Catalogue game-details contract it reads for eligibility, and keeps its own
platform rows and labels, so reads, the platform readings and owner deletion never call
Catalogue. Each rating row stores its one contribution for every aggregate.
[ADR-0031](../decisions/0031-count-one-community-vote-per-rating-across-platforms.md) owns the
one-vote rule, the storage and the rejected alternatives.

Post-MVP (#295, implemented; awaiting owner review), Catalogue also stores each user's
preferred platforms, keyed by the BFF-derived `UserId` and constrained to its own platform
taxonomy, behind a `preferences` application contract that API delivery calls with the
session's user. No new module or store exists for them: the preferences are a discovery
input over Catalogue's own taxonomy, not a profile. Public release reads never read them;
the browser resolves them into explicit public filters, so shared caches never vary by
session.

## Hexagonal dependency rules

```text
inbound adapter -> application -> domain
outbound adapter -> application port -> external technology
```

1. Domain has no Spring, HTTP, persistence, identity, provider, generated OpenAPI, or
   telemetry dependencies.
2. Application coordinates use cases and owns meaningful ports; it remains free of
   generated transport/persistence/provider types.
3. Adapters translate at boundaries and depend inward. They do not instantiate
   application services or depend on `application.internal`.
4. The owning module's `configuration` package is the Spring composition root. It may
   know internal implementations and adapters because wiring is its sole purpose.
5. Cross-module collaboration uses explicit application contracts, never another
   module's repository/table.
6. Persistence records, provider DTOs, and HTTP models stay in their adapters.
7. Time-dependent product rules receive an application-owned clock and explicit
   `Europe/Madrid` evaluation date; the client and host default zone are not trusted.
8. Spring Modulith and ArchUnit tests protect dependency and module ownership.

Tactical DDD is selective: use value objects/entities/policies where behaviour or
invariants justify them; use query-specific read models for reads that do not need
aggregate rehydration. Logical commands, queries, and in-process domain events do not
imply physical CQRS, messaging, or event sourcing.

## Data and consistency

- PostgreSQL is physically shared but tables/schemas have logical module owners.
- Database constraints protect durable uniqueness and referential/concurrency
  invariants.
- Persistent filtering, ordering, aggregation, counting, and pagination remain in
  PostgreSQL with deterministic unique final ordering. Request memory is bounded by
  page or aggregate bound; a synchronization date interval is not truncated to a Game count.
- Rating create/update/delete exposes coherent personal and aggregate state; failure
  preserves the previous valid state.
- Synchronization validates before publishing, imports accepted provider works with
  their identity and reference together, publishes a cover only once it validates, and
  preserves each Game's last valid state on failure. Successful Games commit independently;
  one failed Game does not stop later valid Games in the interval (ADR-0017).
- Public reads can use cache validators; session/personal data is never publicly
  cacheable. The application remains correct without process-local state, except for
  BFF sessions, whose registry and revocation fence share the single replica's
  in-memory session store (ADR-0027).

## Identity and API boundary

The BFF is a confidential OAuth client using Authorization Code, PKCE, and OIDC. It
keeps tokens server-side and gives the browser an opaque HttpOnly session cookie.
State changes require CSRF proof; redirects are allowlisted; return context is short
lived and replay-safe. A rating started on a TOPómetro, the Spanish one included, or on GOTY returns there after sign-in only when
its path is one of the BFF's closed set of such paths, revalidated before the redirect;
otherwise it returns to the game page (#574). Public catalogue and personal resources remain separate.
Sessions are registered per derived `UserId`, bounded by the ordinary/remembered
policy in ADR-0027 (the remembered amendment is prepared, not deployed),
revocable by a private management operation that personal writes
cannot outrun, and ended in Keycloak too on logout
([ADR-0027](../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md),
[platform design](deployment/mvp-platform-and-delivery.md#account-revocation-and-the-management-interface)).

Catalogue administration (#247) is a product-port surface under `/api/v1/admin`, answered
only for the operator authority. API delivery reaches its reads through Catalogue's
`acquisition` application contract, which reads run and coverage evidence, and its one
command (#248, implemented; awaiting owner review) through the `administration` contract,
which validates a bounded interval, takes the single database run ownership and answers
with the accepted run before any provider work. Neither contract can reach synchronization
internals or the provider (`ProviderBoundaryTest`). The owned run executes on one
background worker of the accepting instance, through the ordinary synchronization; an
inbound adapter owns that thread and its trigger telemetry, and the run's progress is read
back through the status read. The same contract stops or abandons one identified run
(#342, implemented; awaiting owner review) through the durable run row alone, never through
the worker's thread: a stop is recorded for the worker to read at its next safe point,
and an abandonment fences a run whose heartbeat is older than the abandonment period, so
it works for any trigger on any instance. The management command, repair and localization commands
stay on the private management interface.

The product API is contract-first HTTP/JSON. OpenAPI generates frontend types and
backend Spring interfaces/transport models; manual delivery adapters map to
application models. API Management is deferred until multiple external consumers,
independently routed services, centralized policy/quotas, a developer portal, or a
bounded experiment justifies it.

### Search-engine indexing

Post-MVP (#537, implemented; awaiting review): API delivery serves
`robots.txt` and a sitemap index outside the product API, as crawler protocol documents.
They are not browser contract, so OpenAPI does not describe them. Only a deployment
configured with a public indexing origin is indexable, and that is public production
alone. Every other deployment disallows every path and serves no sitemap. Game URLs come
from Catalogue's `details` contract in bounded keyset partitions of the current
publication, never from the provider. Platform URLs are the pages of the platforms that
Plataformas offers and the catalogue holds games for (#695). Robots directives steer crawlers. Personal and
administration routes stay protected by the session and the operator role, never by
robots. Per-route titles, descriptions, canonical links, `noindex` and 404s come from the
entry-point metadata of
[ADR-0049](../decisions/0049-insert-link-preview-metadata-into-the-served-entry-point.md).
The game page adds its JSON-LD in the browser, and the screen shown when a page's code does
not load adds its own `noindex`, since the server already answered 200. No rendering stack is
added. The [discoverability audit](../research/search-engine-discoverability.md) records the route
inventory, the canonical game URL, the scaling evidence and the rendering evaluation.

## Quality and failure behaviour

- Health distinguishes liveness/readiness; provider/telemetry outages do not break
  local catalogue readiness.
- Logs, metrics, and traces use stable outcomes and bounded dimensions; secrets,
  personal data, raw inputs, and identifiers are excluded from metric labels.
- Tests cover domain/application rules, module direction, PostgreSQL constraints and
  queries, OpenAPI delivery, identity/CSRF/session behaviour, provider normalization,
  packaged browser journeys, and relevant failure guarantees.
- A provider failure serves the last valid local snapshot; no snapshot returns
  `CATALOGUE_NOT_READY`. Cover failure uses fallback. Failed migration/deployment does
  not activate an incompatible application.

Post-MVP (#235, architecture approved; implementation awaiting review): Catalogue
localization is acquisition enrichment under [ADR-0022](../decisions/0022-localize-catalogue-content-during-acquisition.md).
Its application-owned translation port has a private runtime adapter. No catalogue
read, API delivery or readiness path depends on the helper. PostgreSQL remains the
only serving and concurrency authority.

Post-MVP (#155, implemented; private-dev exercise pending): the Catalogue scheduled
inbound adapter derives two independently configurable moving windows using the trusted
application clock and calls the same `UC-009` contract as the management adapter.
Scheduling stays outside domain/application reconciliation. One dedicated Spring scheduler
thread serializes scheduled work; PostgreSQL run ownership/fencing remains the concurrency
authority across scheduled, manual and repair triggers. See
[ADR-0017](../decisions/0017-discover-catalogue-members-automatically-from-igdb.md) for
reconciliation and the [runbook](../development/operations-runbook.md#catalogue-synchronization)
for operational policy and acceptance.

## Evolution rule

Add material technology only when a product use case, measured reliability/scale
limit, valuable independent ownership/deployment boundary, or bounded learning
experiment justifies its cost. Optimize queries/indexes and HTTP/local behaviour
before distributed infrastructure. A new service/store/protocol requires explicit
ownership, consistency, migration, failure, operability, and rollback evidence.

Revisit the modular monolith, page pagination, identity provider, local catalogue,
or hosting only when their documented ADR triggers occur. Directional possibilities
such as messaging, services, specialized stores, advanced analytics, or orchestration
are not an implementation roadmap.

## Historical acquisition orchestration

Post-MVP #246, implemented pending owner review and private-dev acceptance, adds one
Catalogue-owned historical target over UC-009. Application orchestration calls the existing
synchronization contract; API delivery maps the generated contract and the administration
frontend polls only local durable evidence. There is no second provider integration.

PostgreSQL holds the explicit target, current run correlation, completed-month checkpoint,
processing counters and activity. Its state survives ordinary run-history pruning. A fixed
session advisory lock excludes concurrent historical orchestrators, releases on process
death, and holds no transaction across provider work. A new execution token fences old
orchestration writes on resume, while UC-009 retains its existing per-run write fencing.
Two bounded, dedicated ownership sessions (historical and scheduled) do not borrow the
application transaction pool. One in-process thread executes months sequentially; it is
not a separate worker service. Reads return one row and coverage is aggregated in SQL.

The existing single Spring scheduler thread records due windows in two PostgreSQL slots,
one per near-term/upcoming policy, rather than blocking in an admission wait. Repeated due
events coalesce into the latest window for that policy, retaining its original place; there
is no occurrence backlog or generic job queue. A busy UC-009 leaves both slots pending.
Historical work checks pending intent and yields at month boundaries. The same scheduler
thread drains at most two admissions per tick under a fixed session reservation, retaining
priority until that drain finishes. The ordinary UC-009 ownership/fencing remains the only
provider execution authority.

Pending policy intent survives process death and shutdown interruption. A restarted, enabled
scheduler drains recorded intent without waiting for another cron; it does not reconstruct
cron occurrences missed during downtime. A changed window has a new token, so completing an
older scheduled run cannot delete newer intent. An ambiguous interrupted scheduled window
may replay through ordinary idempotence. Disabling a policy cancels only its pending slot;
globally disabled scheduling cancels both slots at startup. Historical processing continues
automatically after scheduled completion only while its explicit activation is still alive;
a stop or process restart never activates it. No extra executor or parallel provider worker
is introduced.
History never auto-resumes at startup. The
[historical use case](application/mvp-use-cases.md#historical-catalogue-synchronization-uc-017-post-mvp-246)
owns lifecycle guarantees and the [runbook](../development/operations-runbook.md#historical-synchronization)
owns operator recovery. [ADR-0032](../decisions/0032-checkpoint-historical-synchronization-by-month.md)
records the proposal's tradeoffs for owner review.


## Prepared private profile and account lifecycle (#272)

Pending owner review and runtime qualification. API delivery composes private session
identity with Ratings-owned bounded export reads and Catalogue-owned preferences through
their public application contracts. Export preparation uses one repeatable-read snapshot
and fixed row/byte/time budgets; the file is delivered only after complete preparation.
Identity owns the durable deletion admission/access fence, executor heartbeat and bounded
leases. A single protected administrative runner automatically polls an authenticated private
management operation and invokes the existing #274 engine. Production requires verified independent
evidence; the owner-approved explicit private-dev profile/realm uses the same steps and PostgreSQL
retry state without external evidence or backup/replay guarantees. Admission ends the requesting
session and the UI returns directly to anonymous home; background verification continues. This integration is implemented; default activation remains off until configuration
and qualification. Local/CI exercise it with disposable resources and synthetic accounts.
The application establishes no SSH connection; no credentials, deletion SQL or legal keys cross into domain/application code.
The [use case](application/mvp-use-cases.md#private-account-lifecycle-uc-021-post-mvp-272),
[prepared revocation amendment](../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md#prepared-amendment-self-service-deletion-272)
and [runbook](../development/operations-runbook.md#self-service-account-deletion) own
behavior, decision review and operational qualification. Production remains gated.

## Public player profiles (#593)

Identity owns the alias, the preset avatar (#620) and the publication settings
independently of the login identifier. The API and SPA metadata delivery use the same visibility read.
API delivery requests bounded pages through existing Ratings and Catalogue
application interfaces. Account-deletion admission and protected replay cover
alias assignments and avatars. See [ADR-0053](../decisions/0053-publish-revocable-player-profiles-by-alias.md).
