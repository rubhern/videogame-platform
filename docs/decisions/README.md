# Architecture decision records

ADRs preserve the reason for significant, durable choices: context, decision,
alternatives, consequences and reconsideration triggers. They do not own current
operating procedures, exact dependency versions or implementation status; those
belong to the linked architecture/development sources and executable manifests.

Create an ADR only when reversing a choice would have meaningful architectural or
product consequences. Supersede accepted records rather than rewriting their
historical decision.

## Accepted

- [ADR-0062: Publish moderated player reviews](0062-publish-moderated-player-reviews.md) — Ratings owns reviews independent of ratings; prior approval for new authors and suspicious texts, anonymous reports, one operator queue.

- [ADR-0061: Measure monthly return across distinct weeks](0061-measure-monthly-return.md) — a temporary player-month marker and a restricted aggregate.

- [ADR-0060: Colour the calendar by its most anticipated game](0060-colour-the-calendar-by-its-most-anticipated-game.md) — a day takes the level of its strongest game and a week that of its strongest day; amends ADR-0041, ADR-0042 and ADR-0057.

- [ADR-0059: Count verified self-registrations by first verification week](0059-count-first-verified-signups.md) — a private Keycloak marker and an aggregate operator reading.

- [ADR-0058: Measure first-week rating activation with temporary weekly timestamps](0058-measure-first-week-activation.md) — a restricted aggregate across the product and identity boundaries.

- [ADR-0057: Rank every general view by one stored editorial order](0057-rank-every-general-view-by-one-stored-editorial-order.md) — the annual list leads, then the period list, then IGDB interest, in every general view; each launch release stores its attention, and amends ADR-0041 and ADR-0056.
- [ADR-0056: Store release attention on one catalogue-wide scale](0056-store-release-attention-on-one-catalogue-wide-scale.md) — Explorar catálogo orders by an interest computed ahead of the request from local data, on one scale for the whole catalogue, and reads the unfiltered catalogue from its own projection; changed signals mark their games and a bounded background step scores them again.
- [ADR-0053 — Publish revocable player profiles by alias](0053-publish-revocable-player-profiles-by-alias.md) — #593; Identity owns aliases and publication settings. Public collection reads expose opted-in fields and erasure retires published aliases.
- [ADR-0052: Roll back compatible production releases by an owner-triggered reverse handover](0052-roll-back-compatible-production-releases-by-owner-triggered-reverse-handover.md) — #488; a read-only assessment returns ALLOW, REFUSE or FORWARD_FIX_OR_RECOVER for the predecessor recorded in `ACTIVE.json`, and only an owner-authorized, application-only release with identical schema, realm, secrets and settings is handed back through a temporary candidate; never automatic after a release, never across a migration or realm change.
- [ADR-0051 — Keep one exclusive personal state per library entry](0051-keep-one-exclusive-personal-state-per-library-entry.md) — #591; Deseado, Pendiente, Jugando, Completado or Abandonado on the same game-level entry; leaving Deseado leaves the wishlist.
- [ADR-0049: Insert link-preview metadata into the served entry point](0049-insert-link-preview-metadata-into-the-served-entry-point.md) — #581; the Spring route serving the SPA replaces a marked head block with escaped, route-specific title, description, canonical URL and Open Graph/X card tags from one indexed local read, generic tags on every other and private route, 404 for unknown games, the page's IGDB cover as JPEG or a product-owned default image, `public, no-cache` with an ETag, and one metadata owner #537 reuses; #656 adds a high-priority preload of the first-paint image on game pages and on the plain home, TOPómetro and Lanzamientos.
- [ADR-0048: Project presented releases for the platform catalogue](0048-project-presented-releases-for-platform-catalogue.md) — #577; transactional per-platform release timelines and page-sort indexes for UC-019.
- [ADR-0047: Run self-service account deletion on the production VPS](0047-run-self-service-account-deletion-on-the-production-vps.md) — #543; a supervised VPS runner claims self-service requests through `docker exec` into the application's loopback-only management port, reuses the ADR-0044 cleanup custody, fence and ledger, pauses during upgrades and handovers, and is enabled forward only through one owner input.
- [ADR-0046: Keep sampled production traces in Tempo](0046-keep-sampled-production-traces-in-tempo.md) — #552; production traces 10% of requests through the Collector into one internal Tempo with 72 h retention, with route-template HTTP spans and parameterized JDBC spans that never carry URLs, search terms or bound values, linked to and from the Loki logs in the private Grafana.
- [ADR-0045: Offer Google and Microsoft sign-in through Keycloak brokering](0045-offer-google-and-microsoft-sign-in-through-keycloak-brokering.md) — #548; built-in Google and personal-Microsoft providers with minimum scopes, a reviewed first-broker-login flow that creates an account only for an unused email, links an existing one only after its password and asks a new provider account to accept the terms, trust in Google's email only, disabling never deleting, one Admin API actor for every environment and production credentials as owner files.
- [ADR-0044: Run the unverified-account cleanup unattended on the production VPS](0044-run-the-unverified-account-cleanup-unattended-on-the-production-vps.md) — #539; a daily VPS timer completes pending erasures and deletes accounts unverified for 30 days with a dedicated signing key, a dedicated archive key pair and no-delete S3 identities, repointed by every release and alerted when it fails or goes stale; accepts that a VPS compromise can read archived emails of deleted accounts; accepted, installed on the production host.
- [ADR-0043: Reduce planned downtime with online captures and an application handover](0043-reduce-planned-downtime-with-online-captures-and-an-application-handover.md) — #485; the fence keeps the edge answering with maintenance, captures copy the whole cluster online into an offline clone, deployments restore an online pair and fence only for the final pair, and compatible application-only releases hand over through a temporary candidate, keeping dependencies rebuilt from unchanged sources (#617).
- [ADR-0042: Manage approved product settings in PostgreSQL](0042-manage-approved-product-settings-in-postgresql.md) — #450; a closed, typed registry of operator-editable presentation, ranking and synchronization-window settings stored as audited PostgreSQL overrides behind a revision guard, read once per request without restart, with the classification of every other configuration as runtime, safety-gated or invariant; featured months forward no longer follow the acquisition horizon.
- [ADR-0041: Rank release attention by IGDB signals and an editorial list](0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md) — #458; release attention (`attention-v1`) is the mean of a log-scaled Hypes/Want to Play/Visits block, with derived products borrowing half of their parent and re-releases keeping half, and the 1–100 score of an operator-loaded editorial anticipation list obtained from a versioned language-model prompt; orders Destacados, Explorar (`hype`, labelled Interés), the calendar's day preview and Próximos destacados.
- [ADR-0034: Rank TOPómetro from Catalogue's score projections](0034-rank-topometro-from-catalogue-score-projections.md) — #386; TOPómetro ranks and shows each source's reading from Catalogue-owned tables in one PostgreSQL snapshot, and the ADR-0029 projection gains the unrounded community mean.
- [ADR-0032: Checkpoint historical synchronization by calendar month](0032-checkpoint-historical-synchronization-by-month.md) — #246.
- [ADR-0031: Count one community vote per rating across platform scores](0031-count-one-community-vote-per-rating-across-platforms.md) — #359; a rating's one contribution is its direct score or the mean of its scored platforms, platform readings are separate per-platform means, and stored contributions keep the community count as players.
- [ADR-0029: Project community scores into Catalogue for the release order](0029-project-community-scores-for-the-release-order.md) — #285; a Catalogue-owned projection of each rated game's community mean, replaced by Ratings through a Catalogue contract inside every rating write, so the release explorer orders by community score in PostgreSQL before pagination.
- [ADR-0028: Authorize catalogue operators with a BFF client role](0028-authorize-catalogue-operators-with-a-bff-client-role.md) — #247; a `catalogue-operator` client role in the validated ID token grants catalogue administration reads, the bounded synchronization request (#248) and stopping or abandoning a run (#342).
- [ADR-0021: Collect private-dev logs with Alloy and Loki](0021-collect-private-dev-logs-with-alloy-and-loki.md) — #159; host acceptance remains separate.
- [ADR-0050 — Store private game wishes in the catalogue](0050-store-private-game-wishes-in-the-catalogue.md) — #590, game-level library entry owned by Catalogue.
- [ADR-0054 — Publish social posts through Buffer's free plan](0054-publish-social-posts-through-buffer-free.md) — #692; approved posts are scheduled through Buffer's connector (three channels, no monthly cap), Metricool keeps analytics and fallback publishing; no credential in agent context. Amended 2026-12-26: each department schedules the pieces it produces.

- [ADR-0040: Aggregate production application logs in Loki](0040-aggregate-production-application-logs-in-loki.md) — production application logs travel over OTLP through the existing Collector into one private Loki, queried in production Grafana; no published port, Docker access or Alloy; six-day disposable history.
- [ADR-0039: Let private-dev promotion install its own revision](0039-let-private-dev-promotion-install-its-own-revision.md) — private-dev promotion moves the host checkout to the dispatched main commit and reconciles changed services; removes the runtime-contract gate and acknowledgement of ADR-0023.
- [ADR-0038: Measure product use with consent-gated Google Analytics 4](0038-measure-product-use-with-consent-gated-ga4.md) — #507; GA4 only after an opt-in notice (Consent Mode basic), measurement ID from runtime configuration through `UC-022`, route templates and a closed event dictionary only; accepted 2026-11-11; amended 2026-12-06 (#650) with an allowlisted UTM campaign on the entry page view.
- [ADR-0037: Align local and private dev with production configuration](0037-align-local-and-private-dev-with-production.md) — product release `1.0.0`; local and private `dev` share production's product-facing configuration except infrastructure, a weekly-only synchronization, production-only backups and lifecycle/verification.
- [ADR-0036: Use protected Actions for private-production recovery](0036-use-protected-actions-for-production-recovery.md) — #467; explicit owner approval for an environment-protected recovery-key copy on ephemeral GitHub runners; original WSL copy retained.

- [ADR-0035: Separate private-production administration ingress](0035-separate-private-production-admin-ingress.md) — #464; Caddy behind two owner-only Serve routes, fixed-edge loopback bridges and an operator-controlled master frontend attribute; owner-accepted 2026-11-08; installed on the VPS and reboot-verified, browser-session check pending.

- [ADR-0001: Reference IGDB cover images without copying binaries](0001-reference-igdb-cover-images.md)
- [ADR-0002: Use a modular monolith and relational data boundary](0002-use-a-modular-monolith-and-relational-data-boundary.md)
- [ADR-0003: Use a same-origin BFF and HTTP/JSON API](0003-use-a-same-origin-bff-and-http-json-api.md)
- [ADR-0004: Synchronize and serve local catalogue data](0004-synchronize-and-serve-local-catalogue-data.md)
- [ADR-0006: Use PostgreSQL and versioned forward migrations](0006-use-postgresql-and-versioned-forward-migrations.md)
- [ADR-0007: Use Keycloak as the initial identity provider](0007-use-keycloak-as-the-initial-identity-provider.md)
- [ADR-0008: Use GitHub Actions and GHCR for initial delivery](0008-use-github-actions-and-ghcr-for-initial-delivery.md)
- [ADR-0009: Use OpenTelemetry-compatible instrumentation](0009-use-opentelemetry-compatible-instrumentation.md)
- [ADR-0010: Use Java 25, Spring Boot 4 and Spring Modulith](0010-use-java-25-spring-boot-4-and-spring-modulith.md)
- [ADR-0011: Use Flyway and persistence adapters with PostgreSQL](0011-use-postgresql-and-flyway-for-application-persistence.md)
- [ADR-0012: Use React, TypeScript and Vite for the web frontend](0012-use-react-typescript-and-vite-for-the-web-frontend.md)
- [ADR-0013: Use model-backed and purpose-specific architecture diagrams](0013-use-model-backed-and-purpose-specific-architecture-diagrams.md)
- [ADR-0014: Generate backend HTTP contracts from OpenAPI](0014-generate-backend-http-contracts-from-openapi.md)
- [ADR-0015: Query published release pages with a bounded PostgreSQL read model](0015-query-published-release-pages-with-postgresql.md)
- [ADR-0016: Search the bounded catalogue with PostgreSQL text search](0016-search-the-bounded-catalogue-with-postgresql-text-search.md)
- [ADR-0017: Synchronize relevant catalogue Games and Releases automatically](0017-discover-catalogue-members-automatically-from-igdb.md)
- [ADR-0018: Maintain a Ratings-owned rebuildable game-listing projection](0018-project-personal-ratings-listing-in-ratings.md)
- [ADR-0019: Host private dev on an owner-managed Linux host](0019-host-private-dev-on-an-owner-managed-linux-host.md)
- [ADR-0020: Acquire platform and region taxonomy from accepted releases](0020-acquire-platform-and-region-taxonomy-from-releases.md)
- [ADR-0021: Rank monthly featured releases by locally stored IGDB Hypes](0021-rank-monthly-featured-releases-by-local-igdb-hypes.md)

- [ADR-0022: Localize catalogue content during acquisition](0022-localize-catalogue-content-during-acquisition.md) — private-dev optional activation superseded by ADR-0024.

- [ADR-0023: Automate owner-approved private-dev application promotion](0023-automate-owner-approved-private-dev-application-promotion.md) — runtime-contract gate and acknowledgement superseded by ADR-0039.
- [ADR-0024: Maintain catalogue localization in the private-dev runtime](0024-maintain-catalogue-localization-in-the-private-dev-runtime.md) — separate localizer rollout before promotion superseded by ADR-0039.
- [ADR-0025: Host public production on a deferred single VPS](0025-host-public-production-on-a-deferred-single-vps.md) — #252; single VPS, Docker Compose and static Caddy edge accepted 2026-10-19; Lite 2/former budget input partially superseded by ADR-0033, other rationale/gates preserved; no purchase/exposure authorization.

- [ADR-0026: Defer ARM64 runtime support](0026-defer-arm64-runtime-support.md) — amends ADR-0008/ADR-0019; AMD64-only with a pre-deployment restoration gate.
- [ADR-0027: Revoke and end BFF sessions in the application](0027-revoke-and-end-bff-sessions-in-the-application.md) — #274; direct session invalidation, eight-hour absolute lifetime and OIDC logout; implemented in #274 phase 2 increment 2.
- [ADR-0030: Limit public-edge requests with a Caddy module](0030-limit-public-edge-requests-with-a-caddy-module.md) — #275; one commit-pinned module on the accepted Caddy edge, per-source and aggregate limits keyed on the TCP peer; owner-approved 2026-10-21, implemented locally, real-host evidence in #276.

- [ADR-0033: Select Lite 3 and immutable off-host production storage](0033-select-lite-3-and-immutable-offhost-storage.md) — #276, owner-approved direction 2026-10-25; direct encrypted S3/Compliance uploads to OVHcloud 1-AZ Gravelines, Lenovo optional; contracting/spending and real-host gates unresolved.

## Proposed

- [ADR-0055: Classify Spanish-developed games from studio countries and editorial evidence](0055-classify-spanish-developed-games-from-studio-countries-and-editorial-evidence.md) — #614; provider country per company, operator corrections and per-game exceptions kept apart, a trigger-maintained projection that every public view filters by, and an annual editorial list that orders the section; awaiting owner review.

## Superseded

- [ADR-0005: Host private dev on OCI Always Free](0005-host-private-dev-on-oci-always-free.md) — OCI Always Free A1 abandoned and torn down; superseded by ADR-0019.
