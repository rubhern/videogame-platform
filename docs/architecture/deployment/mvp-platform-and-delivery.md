# Learning MVP platform and delivery design

- **Status:** Approved
- **Owner:** Ruben Hernandez
- **Scope:** Implemented private-dev platform and gated public-production design

This document owns environment purpose, deployment topology, artefact/configuration/
secret policy, migration/backup/recovery policy, and technical delivery. The
[delivery lifecycle](../../development/delivery-lifecycle.md) owns human workflow,
gates, review, acceptance, and release. The
[private-dev README](../../../deploy/private-dev/README.md) owns operator commands
and host procedures, and the [operations runbook](../../development/operations-runbook.md)
records which procedures have been proven on the real host and their evidence
boundary.

The accepted MVP established this platform baseline. The
[Product Brief](../../product/product-brief.md#public-release-and-sustainability)
owns post-MVP public-release direction and its pending decisions.

## Environments and topology

| Environment  | Purpose                                                                        | Data/access                                     |
|--------------|--------------------------------------------------------------------------------|-------------------------------------------------|
| `local`      | Development and focused proofs on supported WSL2                               | Disposable/seeded; loopback only                |
| `test`       | Per-job automated evidence                                                     | Generated fixtures; CI only                     |
| `dev`        | Persistent private integration, HTTPS, identity, delivery, telemetry           | Non-sensitive learning data, no backup; owner tailnet only |
| `production` | Public since 2026-11-08 on the design below; owner-accepted 2026-11-08 ([#276 record](../../research/public-production-release-acceptance.md)) | Independent durable data and public product access only |

Local and `dev` run production's product-facing configuration except infrastructure, the
daily synchronization, backups and lifecycle/verification;
[ADR-0037](../../decisions/0037-align-local-and-private-dev-with-production.md) owns the
exceptions.

`dev` is one owner-managed private Linux host (`vgpdev`: Ubuntu Server 24.04 LTS,
`x86_64`, 8 GB RAM, SSD, Docker Engine and Compose) under
[ADR-0019](../../decisions/0019-host-private-dev-on-an-owner-managed-linux-host.md).
Owner administration uses key-based OpenSSH over Tailscale; Tailscale Serve is the
only HTTPS edge and admits only the owner. Owner-approved application promotion
additionally permits an ephemeral tagged Actions identity to reach only the host's
OpenSSH port through the tailnet, with a forced promotion command; it receives no
product, identity or management access. This boundary is accepted under
[ADR-0023](../../decisions/0023-automate-owner-approved-private-dev-application-promotion.md),
and [ADR-0039](../../decisions/0039-let-private-dev-promotion-install-its-own-revision.md)
lets promotion install its own revision; host configuration and acceptance remain separate. Tailscale does not replace Keycloak or
product authorization. No public application, identity, database, telemetry or SSH
ingress is allowed on private-dev; router port forwarding, Tailscale Funnel and public DNS remain
prohibited. Machine addressing and tailnet identifiers stay outside the repository.

The superseded OCI path was removed; Git history and
[#42](https://github.com/rubhern/videogame-platform/issues/42) retain it. No paid or
trial-only substitute is authorized for private-dev. The owner's gated production
direction and separate purchase/exposure controls are described
[below](#public-production-target). HA, staging, Kubernetes,
distributed components, automatic broad sync and paid managed services remain deferred.

Local development can opt into the same metrics services and provisioning with
independent credentials and volumes. Only local development publishes loopback OTLP
for a host/IDE backend; private-dev Collector and Prometheus remain internal. The
[local setup guide](../../development/local-setup.md#local-metrics-and-logs)
owns local startup and reset procedures.

## Private dev runtime boundary

The default stack starts PostgreSQL, Keycloak, the Mailpit mail sink and one internal OpenTelemetry
Collector, Prometheus, Grafana, Alloy, single-instance Loki and catalogue-localizer.
The application is profile-gated and receives only runtime database
credentials; the deployment profile adds a one-shot migration actor and a browser
smoke runner. Repository configuration never selects or deploys an application digest
by itself.

The required catalogue-localizer is an acquisition helper on the
existing internal data network, with a read-only immutable model mount and explicit
CPU/RAM/process limits. The application always receives its internal endpoint.
It publishes no port and owns no durable state. Product readiness and PostgreSQL-only
reads remain independent of translation health, but application deployment requires
the expected acquisition runtime to be present and healthy before migration/activation.
[ADR-0024](../../decisions/0024-maintain-catalogue-localization-in-the-private-dev-runtime.md)
supersedes the initial private-dev optionality in ADR-0022; the
[private-dev README](../../../deploy/private-dev/README.md#catalogue-localization-helper)
owns migration, activation and rollback commands. Workstation activation stays opt-in.

Mailpit captures Keycloak recovery mail and the packaged application's visitor
feedback in local and private-dev (#273, #383). Private-dev restricts its mail
network to those two senders and the sink. The web UI binds to IPv4 loopback for
the owner's tunnel. Messages stay in a temporary store bounded by count and age.
Mailpit is a synthetic verification channel; the feedback path can report delivery
unavailable while the rest of the application stays healthy. Production feedback
activation is separate from account mail and remains gated by the
[operator procedure](../../../deploy/public-production/README.md#feedback-receiving-channel).

Post-MVP (#274), private-dev may instead send its account mail through the approved
transactional provider's authenticated STARTTLS relay, selected explicitly on the
existing realm by an owner step and reverted the same way. Keycloak reaches the relay
over its existing outbound network; no service, port or route is added. Non-secret
relay inputs live in the protected runtime configuration and the SMTP credentials in
two optional protected secret files; Keycloak keeps the password in its database and
encrypted backups, as the production realm does. The relay cannot restrict
recipients, so the operating rule is that real mail goes only to owner-controlled
mailboxes. Production delivery evidence, sender reputation on the
public host and the production realm's own mail policy stay with the
[public release gates](../../development/delivery-lifecycle.md#public-production-gates).

PostgreSQL, Prometheus, Loki and the collector publish no host port.
Alloy accepts Docker syslog only on host IPv4 loopback UDP through a separate
ingress bridge, without joining the product edge network; its HTTP interface
is container-loopback only. Grafana binds only
to IPv4 loopback and is reached through the owner's SSH tunnel; it has no Tailscale
Serve route. The product and Keycloak HTTP
ports bind only to host IPv4 loopback, where Tailscale Serve terminates HTTPS on
separate tailnet-only ports. Keycloak management and application Actuator ports stay
container-internal. The application trusts forwarded scheme/port headers only from
the internal loopback peer (`SERVER_FORWARD_HEADERS_STRATEGY=NATIVE`, explained in
the Compose file) so the effective origin matches the external HTTPS origin that the
same-origin state-change check compares against; HSTS is enabled only for that
private HTTPS origin. The browser edge sends CSP with the approved IGDB cover CDN as
its sole external resource origin, framing and content-type sniffing disabled, and a
strict cross-origin referrer policy; CORS stays absent because the browser API is
same-origin. Executable and live validation treat IPv4 and IPv6 independently: host
acceptance requires separate non-tailnet evidence for the public IPv4 address and
every global IPv6 address.

The owner-approved documentation portal (#38) is an independent, optional static
service outside application promotion, migrations and readiness. Repository Markdown
remains authoritative; Astro Starlight, search indexes and diagram SVGs are derived
build output. A separate Compose project serves only that output, without product,
identity, data or telemetry network membership. Its upstream binds only to host IPv4
loopback; a dedicated owner-only Tailscale HTTPS endpoint preserves the existing
application/Keycloak endpoints and the separate Grafana ingress work (#296).
The [portal operator procedure](../../../deploy/private-dev/README.md#documentation-portal)
owns endpoint reservations, effective ACL/grants review, restart and isolated removal.
Configuration is prepared; real-host rollout and acceptance require explicit owner
approval. No public ingress, Funnel or recurring cost is authorized.

Real secrets are independent files below an owner-managed protected directory outside
Git. Compose grants each service only its required files; entrypoint wrappers read
them without putting values in Compose metadata or command arguments; the shared
role bootstrap reads role passwords inside psql, never as its arguments. Optional IGDB
files may remain empty to keep synchronization disabled. Replacing a file does not
rotate an already-created PostgreSQL role or imported Keycloak client: rotation must
update the owning service state and the file as one reviewed operation.

The database/role bootstrap and the parameterized Keycloak realm are shared
executable contracts with local development. Local Compose adds a synthetic-user
import that private dev does not mount; private dev instead provisions one marked,
non-personal deployment-smoke account through the private Admin API, never through
the shared realm import.

Post-MVP (#274), the persistent private-dev realm also applies the reviewed
[production identity policy](#production-realm-contract): email sign-in with an
email-only profile, mandatory acceptance of the terms of use, email verification, the
password, lockout, session and event policies. A reviewed Admin API step takes the
values from the production import, snapshots what it changes and can restore it; it
keeps the realm name, issuer, client and every account ID, so ratings stay attached.
Since product `1.0.0`
([ADR-0037](../../decisions/0037-align-local-and-private-dev-with-production.md)) the shared
import itself carries that policy, so new local, CI and private-dev realms start aligned, and
local startup applies the same step to an existing local realm. The
[private-dev procedure](../../../deploy/private-dev/README.md#identity-policy-and-real-account-mail)
owns its account effects, rollout and rollback.

Private-dev metrics follow application OTLP → the existing internal Collector →
Prometheus → Grafana. The Collector exposes a Prometheus-format handoff only on the
internal telemetry network; the application stays independent of Prometheus. The
Collector still emits basic batch counts, and traces have no retained backend.
Prometheus retains local operational history with the approved initial seven-day /
512 MiB TSDB retention threshold. WAL, head chunks and compaction need additional
free disk: this threshold is not a filesystem quota. Metrics history is disposable,
not part of the irreplaceable PostgreSQL backup set.

Grafana provisions its dashboards and metrics/read-model datasources from Git,
with anonymous access and self-registration disabled. Its admin password comes from the protected
secret directory; the persistent Grafana database retains that credential, so file
replacement alone does not rotate it. Prometheus data and Grafana state survive
container recreation through separate named volumes. Grafana also joins the internal
data network for dedicated read-only PostgreSQL views; the separate reader has no
base-table/write/identity access. [Observability](../../development/observability.md#private-dev-dashboards)
owns read-model semantics and limitations. No additional service or database is added. Compose and the configuration under `deploy/private-dev` own pinned images, CPU/memory/PID/log bounds, scrape/query
limits and provisioning. The two added containers are an approved, reversible
private-dev cost (#158), not approval for distributed monitoring. Measure idle and
representative use on the host; limits alone do not demonstrate capacity.

Post-MVP #159 adds application console → Docker syslog → Alloy → Loki → existing
Grafana. [ADR-0021](../../decisions/0021-collect-private-dev-logs-with-alloy-and-loki.md)
records the proposed collection/security decision for owner review. The dedicated
internal logs network includes only Alloy, Loki and Grafana; the application has no
Loki connection. Only application stdout/stderr is aggregated. No daemon socket,
container discovery, identity/database logs or host journal is granted.

Loki retains short-lived disposable diagnostic history with filesystem TSDB and
compactor retention; its WAL/index/chunks and persistent compactor markers share a
separate named volume. Compose and [Loki configuration](../../../deploy/private-dev/loki/config.yaml)
own the exact resource, ingestion/query and retention bounds. The initial operator
budget is **4 GiB for Loki**, with **at least 2 GiB free host disk** before rollout
and during use. These are stop/review thresholds, not enforced filesystem quotas.
The configured rate permits roughly 0.85 GiB of uncompressed input per day; burst,
WAL/index, compaction and asynchronous deletion add overhead and retention lag.
Do not infer a hard disk maximum from the retention period. If measured usage crosses
either threshold, stop only logging ingestion/storage, preserve product/database
state and review volume growth before resuming. Host disk quota isolation remains a
revisit trigger if manual checks cannot protect the shared filesystem.

Alloy has no durable spool: bounded retries and memory intentionally trade delivery
for application independence. UDP/queue overflow/restarts and oversized records can
lose logs; Docker dual caching is also best effort. Prior Docker history is not
backfilled. Compose owns the memory ceilings, including the required localizer;
host/daemon, disk cache and deployment actors need additional headroom.
Review headroom under representative load rather than treating ceilings as
capacity evidence. Logs are excluded from the irreplaceable PostgreSQL backup set.

Production application logs follow [ADR-0040](../../decisions/0040-aggregate-production-application-logs-in-loki.md)
instead: the application's OTLP log export → the existing Collector → one Loki on the internal
telemetry network → production Grafana. Nothing publishes a port, uses Docker access or
reads host logs. Bounded application and Collector queues drop records when Loki is away
or refusing load. Loki keeps six days, inside the seven-day routine-log limit, in its own named volume, which is disposable,
outside every backup and restore, and an optional service for upgrades. Its
[configuration](../../../deploy/public-production/observability/loki.yaml) owns ingestion,
stream, line and query bounds. The sustained rate permits roughly 1.7 GiB of uncompressed
input per day; plan **8 GiB of host disk for Loki** as a stop/review threshold, not a quota.

Production traces follow [ADR-0046](../../decisions/0046-keep-sampled-production-traces-in-tempo.md):
one request in ten is exported over OTLP → the same Collector → one Tempo on the internal
telemetry network → production Grafana, linked to and from the Loki logs. Tempo keeps 72 hours
in its own disposable named volume, outside every backup and restore, and is an optional
service for upgrades. Its [configuration](../../../deploy/public-production/observability/tempo.yaml)
owns ingestion, trace-size and query bounds; plan **4 GiB of host disk for Tempo** as a
stop/review threshold.

Telemetry, metrics/log/trace storage and Grafana are never application startup/readiness
or request dependencies. Private-dev trace storage (#230) and remote export remain deferred. Private-dev
[Grafana-visible alerts](../../development/observability.md#private-dev-alerts) use
the existing stack and deliver nothing: only production Grafana sends alerts to the
owner's Telegram, through the
[production procedure](../../../deploy/public-production/README.md#host-telemetry-and-alert-delivery)
(#550). The separable optional Keycloak growth scrape is owned by the
[private-dev procedure](../../../deploy/private-dev/README.md#separable-product-growth-rollout).
The single optimized private Keycloak image compiles native event-metrics support;
other consumers of the shared recipe retain its disabled build default.
Base configuration bounds collection to registration/verification and realm tags.
The growth overlay grants only the existing internal management scrape path. Base
operation keeps that endpoint isolated and retains the same identity policies.
No live delivery or public monitoring access is implied.
The [logs operator procedure](../../../deploy/private-dev/README.md#log-aggregation-and-exploration)
owns rollout, disk-pressure handling and recovery; the runbook distinguishes
repository configuration from host evidence.

## Artefact and delivery

The current supported runtime is `linux/amd64`. [ADR-0026](../../decisions/0026-defer-arm64-runtime-support.md)
defers ARM64 and owns the required restoration/verification gate before deploying
to an ARM64 host. Existing AMD64 deployment and rollback remain digest-based.

One immutable AMD64 OCI image contains the compiled frontend, BFF/API,
and modular monolith. It runs non-root, contains no environment configuration,
secrets, raw provider data, personal data, dev seed, or copied provider images, and
is identified by commit SHA and content digest rather than `latest`.

The application itself compresses and caches the frontend's static files, so every
environment behaves the same without edge configuration (ADR-0037). Only static text
types are compressed. HTML and JSON stay uncompressed, because they can carry
session-bound values. Files that Vite fingerprints live under `/assets/build/` and are
cached as immutable. The other `/assets/` files keep stable names and get a short
public lifetime. `FrontendAssetConfiguration` and `application.yaml` own the exact
policies.

GitHub Actions validates pull requests without provider or deployment secrets and
never publishes or deploys from them. Trusted `main` builds and scans the same
image, produces SBOM/provenance evidence, and publishes to GHCR. Application delivery
remains **Continuous Delivery**: the owner dispatches the promotion workflow on main.
That dispatch is the sole human deployment approval and selects GitHub's exact dispatch
SHA. The workflow derives its unique trusted-main push build, current attempt and
immutable digest from retained publication evidence, refusing missing, stale or
ambiguous relationships. It waits, within a bound, for that SHA's
[private-dev admission evidence](../../development/continuous-integration.md#environment-admission),
verifies main ancestry, and rechecks the same tuple before connecting. The host
verifies that both the installed checkout and running application still identify
the baseline used by selective admission. The dev
environment retains its secrets and main-only deployment policy, with no reviewer,
wait timer or custom approval gate and no administrator bypass. Actor and triggering
actor must both be the owner. A merge never triggers deployment.
The original host promotion is proven. Promotion with the selective evidence
policy requires separate real-host acceptance. The
[runbook](../../development/operations-runbook.md#deploying-an-immutable-digest)
owns its real-host evidence boundary. The
[delivery pipeline diagram](../diagrams/mermaid/delivery-pipeline.mmd) shows the flow.

Deployment runs under one non-blocking host lock: verify the supplied revision and
digest, run the selected image once as the migration actor, replace only the
application container with that digest, wait for candidate readiness, run the
deployment smoke against the candidate and the private HTTPS boundary, and record an
external JSON evidence file that holds no credentials or personal data.
Automation first moves the root-owned host checkout to the dispatched commit, after
checking that the commit is reachable from `origin/main`, and then invokes that commit's
deployment command. Deployment files therefore travel with the release, as they do in
public production. The restricted account has no Docker group, interactive shell,
forwarding or general sudo capability. The host makes no GitHub API calls; the existing
digest/tag/OCI checks bind the image to the source revision. Only a sanitized receipt
crosses SSH; deployment logs stay protected on the host. Retained publication evidence
may expire; successful old runs without that evidence cannot be promoted through Actions.

Before migrating, the deployment reconciles the persistent services with the installed
revision's Compose definition. It builds the locally built images from cache, and Compose
recreates only the services whose configuration or image changed. Unchanged PostgreSQL,
Keycloak, Mailpit, Grafana, Prometheus, Loki, Alloy, Collector and localizer containers keep
running. Overlays come only from persistent owner flags in the protected `runtime.env`. A
service that does not become healthy, including a localizer whose model is missing, fails
the promotion before migration. After the one-shot migration, only the application is
force-recreated. Protected secrets, runtime values and state that recreation does not
change, such as an existing Keycloak realm or database roles, keep their documented
procedures. The normal manual deployment remains available for recovery.

Migration failure leaves the previous application running. A readiness or smoke
failure records a failed deployment even if another or older process still answers.
The mechanism implements no automatic rollback; a failed private-dev deployment is
recovered by redeploying a schema-compatible image or a forward fix. Deployment success is
not product acceptance or a named release.

## PostgreSQL, migrations, and recovery

One server hosts separate application and Keycloak databases and roles; business
modules retain logical table ownership. The selected application image runs once as
the dedicated Flyway actor with the migration role and exits before application
replacement; the running application keeps Flyway disabled and only the runtime role.
Destructive changes use expand/contract and explicit recovery. An applied migration
is never reverted: application rollback is allowed only while the older image is
schema-compatible, otherwise the recovery is a forward fix.

Backups and every related process exist only in public production
([ADR-0037](../../decisions/0037-align-local-and-private-dev-with-production.md)); the
[public production target](#public-production-target) owns their policy. There,
irreplaceable state is the application and Keycloak databases (ratings, identity mapping,
product-owned curation), and catalogue provider data may be resynced, but personal,
identity and editorial state is never assumed disposable. Private `dev` keeps no backup:
losing its host loses its identity and rating data, and recovery is the host foundation
rebuild, the normal deployment and a catalogue resynchronization.

## Health, observability, privacy, and failure

Liveness reports process viability. Readiness proves local database and catalogue
store access only; IGDB, the cover CDN and telemetry outages never make the
application unready. Health never reveals topology or secrets. Telemetry uses bounded
labels, replaceable OpenTelemetry-compatible export, minimal retention, and no
personal data or credentials.

Catalogue synchronization has opt-in recurring inbound policies and an exceptional
internal management-port command, all calling `UC-009`; it is never a public request.
Scheduling and provider failures are excluded from readiness. Production runs the daily
near-term and the weekly upcoming policy; local and private `dev` run only the weekly policy
([ADR-0037](../../decisions/0037-align-local-and-private-dev-with-production.md)), and
executable Compose/runtime configuration owns the settings. The
[runbook](../../development/operations-runbook.md#catalogue-synchronization) owns
policy operation and the remaining evidence. PostgreSQL enforces one active run and
fences an abandoned worker before a successor can write; run history is retained in bounded quantity,
while durable interval coverage is kept apart from it and is never pruned with it.
[ADR-0017](../../decisions/0017-discover-catalogue-members-automatically-from-igdb.md)
owns the date interval, paging and partial-failure decisions.

| Failure                       | Required behaviour                                                                                           |
|-------------------------------|--------------------------------------------------------------------------------------------------------------|
| IGDB unavailable/rate-limited | Continue local reads; sync records failure; featured releases keep the last valid popularity signals and media |
| Image CDN unavailable         | Use product fallback (a featured card first tries the cover shown whole); keep game visible                  |
| No valid catalogue            | `CATALOGUE_NOT_READY`; no request-path provider call                                                         |
| Migration failure             | Do not activate new application                                                                              |
| Readiness/smoke failure       | Record deployment failure; recover by the assessed rollback or forward fix, never by reverting an applied migration |
| Backup failure (production)   | Report recoverability failure; do not claim release success                                                  |
| Host loss (production)        | Rebuild the foundation, restore durable state from an encrypted backup, then redeploy and repeat the smoke   |
| Host loss (private dev)       | Rebuild the foundation, redeploy, resynchronize the catalogue; identity and rating data is not recovered     |

Standard OCI images, PostgreSQL logical backups, OpenTelemetry and private ingress
preserve portability. Hosting reconsideration triggers belong to ADR-0019.

## Public production target

**Owner-approved direction (#276, 2026-10-25); public since 2026-11-08, see the [release record](../../research/public-production-release-acceptance.md):** netcup VPS Lite 3,
x86_64, advertised eight shared vCores / 16 GB RAM / 320 GB SSD, replaces Lite 2.
Indicative EUR 16.95/month including VAT and a two-month minimum term are planning
inputs; actual quote, terms, cancellation/renewal, availability and capacity are
unverified. Open, non-commercial, best-effort operation and the total recurring
budget are owned by the [Product Brief](../../product/product-brief.md#public-release-and-sustainability).
The accepted single-VPS design in [ADR-0025](../../decisions/0025-host-public-production-on-a-deferred-single-vps.md)
is amended by [ADR-0033](../../decisions/0033-select-lite-3-and-immutable-offhost-storage.md).
The [#276 research](../../research/public-production-backup-storage.md) owns the revised
cost estimate and spending-protection evidence; the [#252 investigation](../../research/public-production-topology.md)
remains historical. Purchase remains separately gated despite #275's accepted candidate.
Local/CI development continues with temporary private-dev.

**Accepted technical design (ADR-0025):** one Linux VPS, Docker Engine/Compose,
one application replica and one PostgreSQL server. **Runtime configuration prepared,
not deployed (#275):** [`deploy/public-production`](../../../deploy/public-production/README.md)
holds the Compose topology and the Caddy edge with its [request limits](#public-edge-request-limits); its README owns the secret inventory
and what remains unvalidated. The owner confirms a prepared host foundation, recorded
in the [operations runbook](../../development/operations-runbook.md#production-host-foundation).
The separately reviewed [private first-install adapter](../../../deploy/public-production/README.md#private-first-installation-and-validation)
failed before migration on its first private attempt; the
[host evidence](../../development/operations-runbook.md#failed-private-bootstrap)
owns the reported outcome and limits. No working Gameómetro runtime, backups,
production telemetry or public exposure is accepted. The following specifies the public target;
the private qualifier removes all published ports and disables unattended restart.
Configuration and its local tests are not
proof of a public host. The [disposable integration exercise](../../../deploy/public-production/README.md#disposable-integration-exercise)
runs the trusted-main runtime locally with synthetic state and canonical names; its
receipts keep the remaining validation boundary explicit.

| Component / boundary | Target responsibility and exposure |
|---|---|
| HTTPS edge | Caddy with static routing, persisted ACME state and no Docker socket. Public TCP 80 only for redirect/ACME, TCP 443 for product/identity HTTPS. HTTP/3/UDP 443 is unnecessary initially. Default-deny unknown hosts and routes |
| Application | Existing immutable image serves React and same-origin BFF/API on one product origin; upstream port container-internal. No browser tokens, new CORS API or public provider proxy |
| Keycloak | Independent production realm/client/database. Dedicated HTTPS identity origin with canonical issuer; only necessary product-realm OIDC/login/resource routes public. Block admin console/API, master realm, health and metrics at the edge; admin hostname alone is not an access control |
| PostgreSQL | Same supported PG family; separate application/identity databases and roles; runtime role without DDL, one-shot migration actor. No host/public database port |
| Acquisition | Existing bounded sync and required CPU localizer with immutable read-only model. Internal network only, no request-serving role; schedule explicitly budgeted. Healthy expected helper required for promotion, following the current lifecycle pattern |
| Telemetry | Reuse internal Collector → Prometheus → Grafana patterns; Grafana through [private administration](#private-production-administration) only. Application logs travel over OTLP through the same Collector into one internal Loki ([ADR-0040](../../decisions/0040-aggregate-production-application-logs-in-loki.md)); other services keep bounded Docker history. No Alloy, published log port or Docker access |
| Administration | Key-based owner SSH over existing eligible Tailscale; no public SSH listener. Database, Keycloak admin, Actuator/sync management, Docker and telemetry ports private. Protect provider/GitHub/tailnet administration with MFA |
| Recovery | Automated encrypted paired database backups uploaded directly to private OVHcloud Object Storage Standard, 1-AZ Gravelines, with Compliance retention, restricted credentials and independent verification; protected keys/configuration reconstruction and separate legal/ledger stores. Operational; real-host acceptance is recorded under #276; Lenovo is optional and expendable |

Use separate edge, data/acquisition and telemetry networks with only required
membership; the proxy never joins the database network. Network names alone are
not ACLs: limit published ports and access from every attached peer. The identity
server remains reachable from the BFF at its canonical issuer without bypassing TLS
validation. Keycloak proxy configuration must overwrite forwarded host/scheme/client
headers, trust only the proxy and restrict backend access; see
[Keycloak guidance](https://www.keycloak.org/server/reverseproxy). Trust the known
production proxy peer/network rather than copying the private-dev loopback trust.
Test spoofed Host/forwarded values and exact redirect/logout origins. Preserve CSRF,
principal ownership, secure cookies and production-only HSTS/CSP/referrer controls.
Account revocation and its management interface follow
[below](#account-revocation-and-the-management-interface).

The prepared configuration has two non-internal edge networks, one per upstream, that
exist only for the published ports and the egress the application (catalogue provider and configured feedback relay) and
Keycloak (mail relay) need, plus two internal data networks; the application and
Keycloak share no network, and only the proxy publishes ports. The proxy has a fixed
address on each edge network and each upstream trusts forwarded headers from that
address alone: Tomcat's native handling in the BFF, and Keycloak's trusted proxy
addresses. Caddy trusts no client, replaces `X-Forwarded-For`, `-Proto` and `-Host`,
and drops every other forwarding header. It refuses a `Host` that differs from the TLS
server name, closes unknown plain-HTTP hosts, routes only the product realm's OIDC,
login-action and theme-resource paths to Keycloak, refuses management paths on the
product origin, and serves HTTP/1.1 and HTTP/2 over TCP with its admin API disabled.
The BFF reaches the issuer through a network alias of the proxy, so back-channel calls
verify the public certificate. The
[contract test](../../../scripts/test-public-production-runtime.py) proves these with
local certificates and upstream stand-ins; telemetry networks arrive with telemetry.

[Caddy automatic HTTPS](https://caddyserver.com/docs/automatic-https) requires
correct DNS, reachable validation ports and persistent writable certificate state.
Prepare static routes/local certificate tests before purchase; public issuance and
renewal need real DNS/network evidence. Publish AAAA only after independent IPv6
qualification. Docker NAT/published ports and host firewall must both be assessed
on IPv4/IPv6; do not claim protection from an SSH/HTTP-only firewall screenshot.
Private administration must work before opening the edge; provider console is a
protected break-glass path.

### Private-production administration

**Installed on the production VPS on 2026-11-08 by owner go (#464); reboot verified;
browser-session acceptance pending, see the
[operator guide](../../../deploy/public-production/README.md#private-production-administration).** [ADR-0035](../../decisions/0035-separate-private-production-admin-ingress.md)
records the design and the owner's narrow master-realm exception. Two dedicated
owner-only Tailscale Serve HTTPS origins terminate TLS ahead of hardened host-loopback
bridges to Caddy's existing fixed application-edge address. Caddy resolves upstreams by
Docker service name and admits only the host gateway peer on these listeners; only these additional private HTTP listeners are used. Docker
publishes no new ports, and the existing product TCP 443 bridge is untouched.

The private adapter owns Grafana's HTTPS root/Secure cookies and Keycloak's separate
admin hostname. The reviewed upgrade aligns only `master.attributes.frontendUrl` with
that private hostname, preserving the product realm, canonical issuer, BFF and durable
application state. The public identity allowlist still denies administration and master
regardless of client forwarding headers. The private Keycloak ingress allows console,
resources, Admin REST and master login routes only; private routes close during recovery
or identity maintenance. Native application authentication remains required.

Owner-only means effective ACL/grant restriction, not simply tailnet membership. An
owner policy review plus positive owner and negative non-owner/deployment-identity tests
on both address families precede enabling the routes. No Funnel, public/LAN listeners or
new trust in client forwarding headers is permitted. The
[operator guide](../../../deploy/public-production/README.md#private-production-administration)
owns exact installation, temporary-route reconciliation, withdrawal and remaining host
acceptance. These sources do not authorize deploying or opening public production.

### Public domain and names

**Approved names, live in public production since 2026-11-08 (#276).** The owner
registered `gameometro.com` at OVHcloud, which is registrar and DNS provider. The apex and
`auth` point at the production host, and `www` is a `CNAME` to the apex (#654). The
Mailjet SPF, DKIM and DMARC (`p=none`) records sit on the sending subdomain. Every web name
is served by the production edge with its own ACME certificate; no other name is served.

| Use | Approved name | Status |
|---|---|---|
| Web application and same-origin BFF/API | `https://gameometro.com` | Live; plain HTTP redirects to HTTPS |
| Registrar-default `www` name | `https://www.gameometro.com` | Live as a permanent redirect to the apex that keeps path and query; it serves no content (#654) |
| Keycloak identity origin | `https://auth.gameometro.com` | Live; only allowlisted realm paths are routed |
| OIDC issuer | `https://auth.gameometro.com/realms/gameometro` | Live; fixed by this table ([contract](#canonical-issuer-contract)) |
| Transactional-email sending subdomain | `mail.gameometro.com` | Verified in Mailjet with SPF, DKIM and DMARC |
| Verification and recovery sender | `no-reply@mail.gameometro.com` | Used by production verification and recovery mail |
| Reply-To contact | `hola@gameometro.com` | The public privacy and rights contact published in the legal texts |

Private-dev keeps its own tailnet issuer and never uses these names for identity.
The [#274 research](../../research/public-release-rights-and-privacy.md#domain-and-sending-subdomain-2026-10-16)
records the pending operational checks;
[cost evidence](../../research/public-production-topology.md#cost-evidence-estimate-not-an-order)
holds the price.

### Account revocation and the management interface

Disabling or deleting an account must stop its new operations immediately, including
through an already-open BFF session; a maximum session lifetime only bounds exposure
and is not revocation. Revocation must reach every store that can authenticate the
account and verify its outcome, failing closed.
[ADR-0027](../../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md)
selects direct invalidation of BFF sessions. **Implemented in the application (#274)
and running in private-dev; no revocation procedure has been operated on a host:**

- Every OIDC sign-in registers its session in Spring Security's in-memory session
  registry. An authenticated session that is missing from it, or that exceeds the
  lifetime selected by [ADR-0027](../../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md),
  ends on its next request. The #374 remembered-policy amendment is prepared, not
  deployed; ordinary sessions retain their original authentication-time bound.
- The private `sessionrevocation` management operation expires every active session of
  one derived `UserId`, on every device, and answers only the count; a repeat answers
  zero. A revoked session reads as anonymous: personal APIs answer `401`, public reads
  continue, nothing is stored.
- Personal state changes run behind an in-process fence and recheck their session
  inside it, while revocation holds the fence exclusively. A successful answer
  therefore guarantees that no write by a revoked session is still running or can
  start, so deletion can follow at once instead of after a waiting period. Personal
  writes pause only while revocation waits, bounded by a 30-second settle limit; an
  unsettled answer or any failure requires an application restart, which discards
  every in-memory session. The [operations runbook](../../development/operations-runbook.md#personal-data-requests-and-account-revocation)
  owns the owner procedure.
- Logging out ends the application session and then, through standard OIDC
  RP-initiated logout with the session's ID token and the realm's exact post-logout
  URI, only that browser's Keycloak session. The token reaches the browser only in that
  redirect, never in an API response or JavaScript.
- These guarantees hold for one application replica with in-memory sessions; the ADR
  names what reopens the decision.

**#272 prepared amendment, pending owner review:** self-service adds an identity-owned
durable access fence and an authenticated private management claim/acknowledgement operation.
A protected administrative runner automatically invokes the existing #274 erasure steps.
The owner-approved private-dev policy uses PostgreSQL recovery without external ledger/archive
requirements; production retains independent evidence and runs the runner on the VPS with the
#539 custody ([ADR-0047](../../decisions/0047-run-self-service-account-deletion-on-the-production-vps.md)).
No SSH connection originates in the web application and no management port becomes browser-reachable.
The [ADR amendment](../../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md#prepared-amendment-self-service-deletion-272)
owns the changed revocation decision; the
[runbook](../../development/operations-runbook.md#self-service-account-deletion) owns
activation, independent-storage qualification, failure recovery and rollback. Local/CI use
synthetic adapters; private-dev activation requires its one-time protected runner setup. Automatic
runtime deletion refuses explicitly unless enabled with a protected credential and fresh executor readiness.

Management-interface requirements that #275 must preserve in the production runtime
(the prepared Compose binds it to loopback, publishes and routes nothing to it, and the
contract test enforces both):

- Bind the management server to container loopback, the application default
  (`MANAGEMENT_SERVER_ADDRESS=127.0.0.1`), never to all interfaces as local Compose and
  private-dev do; publish no port and route nothing to it at the edge. The owner
  reaches it with `docker compose exec` over private administration, and smoke or
  health checks use the same in-container path instead of a peer network.
- Keep the management port separate from the product port. The revocation operation
  exists only on a separate management server, so merging the ports removes it rather
  than exposing it, and the procedure falls back to a restart.
- Keep the rejection of browser-initiated state-changing management requests; add no
  proxy, tunnel or credential-free route to the management server.
- Supply the BFF's identity values as the [canonical issuer contract](#canonical-issuer-contract)
  requires; the application refuses to start otherwise.

Private-dev binds the management server to all container interfaces for its smoke
runner, so every peer on its edge and data networks, Keycloak, PostgreSQL, Grafana,
the localizer and the migration actor included, can invoke any management operation,
revocation as well as synchronization. Its owner-only tailnet and unpublished port
accept that for a private environment; changing it is a separate operational decision.

### Production realm contract

**Prepared, not deployed (#274 phase 2).** The production identity policy is the
[realm import](../../../deploy/public-production/keycloak/import/gameometro-realm.json)
in its own directory, independent of the shared local/private-dev realm; #274 owns its
content and [`validate-production-identity.sh`](../../../scripts/validate-production-identity.sh)
proves it with disposable Keycloak and Mailpit. The
[#274 research](../../research/public-release-rights-and-privacy.md#71-increment-1-production-realm-2026-10-15)
records the reviewed policy and its limits. #275 owns its runtime integration in
the production Compose and its Keycloak entrypoint, exercised only in the isolated
local harness:

- Mount only `deploy/public-production/keycloak/import/`, read-only, as Keycloak's
  import directory; never add the shared realm or the local user import to it.
- Supply every `${…}` input the import names, plus the theme's `APPLICATION_PUBLIC_ORIGIN`
  (`https://` and the same public host), from protected production files, and refuse to
  start when one is empty: startup import keeps an unresolved placeholder literally.
- Use the themed image built from the shared Dockerfile at a pinned identity; set the
  canonical HTTPS hostname, proxy trust and TLS; keep `info` logging, the HTTP access
  log off and realm event storage and logging listeners disabled. The only approved
  custom image-level event listener is the realm-scoped
  [verified sign-up listener](../../decisions/0059-count-first-verified-signups.md).
- Startup import applies only when the realm is absent. A later policy change needs a
  reviewed apply step against the live realm, never a re-import over accounts.

**Password policy (#473, owner-approved 2026-11-11; prepared in source, not deployed):**
8 to 128 characters, never the email or containing it, no composition rules, and common
or breached passwords refused through Keycloak's native `passwordBlacklist` policy. Both
realm imports carry the same value. The denylist is the NCSC top-100k breached passwords,
from SecLists (MIT) at a pinned commit, reduced to the lowercase entries the length
policy would accept. [`build-password-denylist.py`](../../../scripts/build-password-denylist.py)
owns its source, digest and regeneration. The shared Keycloak image ships it in
Keycloak's default denylist folder, because every runtime is read-only. The image must
therefore be deployed with or before the policy that names it. Keycloak 26.7.5 refuses
to start at all while a realm names a missing list (verified with the stock image).
Before returning to an image without the list, restore the realm's snapshotted policy
through the running Keycloak, or restore the paired identity database. Private-dev and local
realms receive the policy through the snapshotted identity alignment. Production
receives it only through the private upgrade's reviewed realm delta: the session actor
applies exactly the approved value with its snapshot and restore, and the upgrade then
verifies it. Lowering the minimum leaves existing passwords valid; the policy applies at
the next password choice. Both password screens state the minimum, and the theme words
the denylist refusal.

**Remember Me prepared in source (#374), not deployed:** the same native opt-in
flow, mapper and BFF policy serve local, private-dev and prepared production.
[ADR-0027](../../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md)
owns the approved ordinary and remembered bounds and the signed mode distinction.
Both imports now prepare that policy, including aligning the local ordinary SSO
maximum from ten to eight hours. Startup import still ignores existing realms;
private-dev needs a reviewed image/application rollout and snapshotted identity
alignment. Its live policy has not changed.
The [research](../../research/browser-session-lifetime.md#7-374-mode-distinction-design-gate)
records why a narrow provider was approved rather than a browser flag or a built-in
note mapper. [Local setup](../../development/local-setup.md#remember-me-verification)
and the [private-dev rehearsal](../../../deploy/private-dev/README.md#remember-me-rehearsal)
own manual validation and rollout boundaries.

#### Canonical issuer contract

**Implemented and proven with synthetic origins (#274 phase 2), and exercised locally
with canonical names and a disposable trusted CA (#275 increment 3); the production values
are `https://auth.gameometro.com/realms/gameometro` and the application origin
`https://gameometro.com` ([public names](#public-domain-and-names)), not yet
configured on a public host.** The approved realm name fixes the issuer path `/realms/gameometro`. The
full issuer, `https://` plus the identity host plus that path, must be fixed before the
first real account is created and must then stay stable: every rating is keyed by a
`UserId` derived from it, so a changed issuer detaches all ratings from their accounts.
One spelling exists for it: lower-case DNS name, implicit port 443, no trailing slash.

| Consumer | Value derived from the canonical issuer and application origin | Enforced by |
|---|---|---|
| Keycloak | `KC_HOSTNAME` is the full identity origin (`https://` plus host), so discovery, token `iss`, form actions and email links never follow a request's `Host` or forwarded headers, even with proxy headers trusted; the realm import receives the application host for the exact callback and post-logout address | Identity gate and the contract check |
| BFF | `OIDC_ISSUER_URI`; the authorization, token, JWKS, userinfo and end-session URIs are exactly the issuer plus Keycloak's `/protocol/openid-connect/` paths, reached with verified TLS; `APPLICATION_OIDC_REDIRECT_URI` and `APPLICATION_OIDC_POST_LOGOUT_REDIRECT_URI` explicit on a separate application origin (`/login/oauth2/code/keycloak` and `/`); session cookie `__Host-` prefixed and `Secure` | `PublicIdentityContract` stops the application at startup whenever the issuer names the production realm and any value deviates; local and private-dev realms are unaffected |
| Running pair | Discovery publishes exactly the BFF's issuer and endpoints, also under spoofed `Host`/forwarded headers; the realm accepts only the exact callback and post-logout address; the BFF's sign-in redirect keeps them under spoofed headers | [`check-oidc-issuer-contract.py`](../../../scripts/check-oidc-issuer-contract.py): read-only, account-free; the identity gate and disposable runtime exercise run it; the real host repeats it with the public certificate before the first account |

The BFF and Keycloak sit on distinct hosts of one registrable domain, so they are the
same site: `SameSite=Lax` does not separate them, and the BFF's CSRF token, `Origin` and
Fetch-Metadata checks are what refuse a state change sent from the identity origin. The
observed cookies are recorded in the
[#274 research](../../research/public-release-rights-and-privacy.md#74-increment-4-canonical-issuer-and-cookies-2026-10-15).

The production observability candidate reuses the five private-dev dashboard sources
and native Grafana notifications. It adds standard node/TLS probes and a bounded
host-only sampler under the existing monitoring envelope; the
[observability contract](../../development/observability.md#public-production-observability-proposal)
owns signal semantics and calibration. Its separate internal telemetry and view-only
analytics networks do not participate in product readiness. Grafana alone has a
notification egress bridge; no monitoring port is published.

The sampler's host timer deliberately uses root-equivalent Docker administration
only for a fixed Compose-project/service inventory, selected PID/restart/OOM fields
and bounded sanitized edge records. Standard node_exporter cannot map Compose
services to lifecycle state or certify recovery receipts; cAdvisor would add broader
container/host access and collection for this small required bridge. No Docker socket,
host PID namespace or privileged mode is granted to a monitoring container. Keep the
timer and its inputs owner-controlled. Failure preserves stale observations and alerts;
it never controls a product request or automatically resizes the host.

### Resource and work envelope (proposal, not capacity evidence)

Begin qualification with explicit memory/CPU/PID/connection/request/log/storage
bounds. This initial envelope is a local/CI hypothesis, not a claim that these
values work on netcup; executable Compose owns the prepared limits. The accepted
#275 candidate used the former 8 GB class as its hypothesis. Lite 3 selection does
not revalidate those executable ceilings: retain that evidence and qualify them on the
selected 16 GB host. The only recalibration so far is the localizer ceiling, from the
measured peak and the production OOM recorded in the
[stabilization evidence](../../development/operations-runbook.md#private-production-localization-and-grafana-stabilization).

| Memory allocation for qualification | GiB |
|---|---:|
| Application, including JVM native memory | 1.50 |
| PostgreSQL including charged page cache | 0.75 |
| Keycloak including JVM native memory | 0.75 |
| Catalogue localizer, [revised by #452](../../development/operations-runbook.md#private-production-localization-and-grafana-stabilization) | 1.75 |
| Collector / Prometheus / Grafana / Loki / Tempo total, with the host sampler | 1.44 |
| HTTPS edge | 0.125 |
| Steady service ceilings total | **6.31** |
| One deployment/backup actor, serialized | 0.50 |
| Host kernel/Docker/OS allowance | 1.00 |
| Historical #275 remainder at 8 decimal GB (~7.45 GiB), computed with the former 0.75 GiB localizer | **~1.45** |
| Planning remainder at advertised 16 decimal GB (~14.90 GiB), with these allocations | **~7.10** |

The provider's actual reported RAM decides usable headroom. Require at least
20% available host memory under the qualification workload, no OOM/sustained swap
thrashing, and room for migration/restart. If the nominal envelope misses that
target or a service limit is insufficient, revise allocations/load within the
selected plan and repeat the focused proof before approval; never call container
ceilings measured resident usage. Shared vCores are not reserved physical cores.
Serialize deployment/backup/heavy sync, bound translation concurrency and keep
product/database CPU headroom; do not sum CPU quotas as a throughput guarantee.
The monitoring allocation includes 1408 MiB of steady services, of which Loki holds
384 MiB ([ADR-0040](../../decisions/0040-aggregate-production-application-logs-in-loki.md)) and Tempo
320 MiB ([ADR-0046](../../decisions/0046-keep-sampled-production-traces-in-tempo.md)), and a separate
64 MiB sampler reserve. The 512 MiB migration actor shares the short-lived actor
allowance with backup work; it is not steady application capacity. Recovery lease and
HTTP helper containers each have a 96 MiB ceiling and must be counted alongside
owner-side volatile dump scratch and encryption/CLI processes. The lease serializes
backup/deployment/cleanup; it does not automatically serialize catalogue work. Stop
or drain acquisition/localization deliberately before those windows. Parallel test
stacks on a workstation are not representative of this envelope.

The former 8 GB hypothesis left a nominal all-ceiling remainder (~1.45 GiB),
slightly below 20% of 7.45 GiB before helper overlap. That arithmetic is historical;
the selected Lite 3 still needs actual reported RAM and workload evidence.
Assess phase overlap conservatively: deployment stops the application before
running Flyway, and backup stops consumers before dumping. Assess each phase rather
than assuming all actors coexist. Pausing translation requests saves CPU but leaves
the loaded model resident; unloading it requires a deliberate stop and checked
restart before candidate acceptance. Container ceilings cannot prove available RAM.
Monitor actual host available memory and per-service peaks; stop background work and
reject deployment if recovery margin, >=20% available RAM or >=25% free disk cannot
be retained. Repeated ceiling contact, OOM, sustained swap, pool saturation, excessive
CPU steal or growing WAL/telemetry age require bounded recalibration under #276,
not an automatic larger VPS. No pool increase or search-index change is assumed.

Storage budget covers PG data/indexes/WAL, identity, model, telemetry, rotated
logs, two retained image generations and dump/restore scratch. Require >=25%
free filesystem space under the representative dataset plus job/image overlap.
Retention is not a disk quota. Stop sync/log ingestion before exhausting storage,
preserve identity/ratings, and stop new deployments when recovery headroom is lost.
Record real disk growth/I/O, shared-CPU steal and p95/pool/resource observations;
the [qualification plan](../../research/public-production-topology.md#capacity-evidence-assumptions-and-stop-conditions)
defines the bounded experiment. No Lenovo result substitutes for VPS measurement.

### Independent secrets, data and recovery

Production runtime secrets are separate from local/private-dev and CI, stored in protected
host files outside Git, mounted only into their consumers. The owner-approved
[ADR-0036](../../decisions/0036-use-protected-actions-for-production-recovery.md) permits only
a recovery decryption-key copy and read-only S3 identity in the protected `production-recovery`
environment, consumed by an approved ephemeral GitHub-hosted job; the original key remains in WSL. Compose secrets on one
host are file delivery, not an encrypted vault. Keep restricted owner permissions,
no secret values in container metadata/arguments/logs, and coordinated role/client/file
rotation. Securely retain reconstruction material and the backup decryption key
outside the VPS/account. Application sessions, real accounts and ratings never come
from private-dev fixtures or database cloning.

Start from forward migrations, an independently configured realm and fresh local
catalogue synchronization after provider acceptance. Production registration/email
policy must satisfy [release readiness](../../research/public-production-topology.md#identity-and-abuse-findings-from-the-repository)
and the [owner-approved account baseline](../../product/product-brief.md#public-release-and-sustainability).
Seed no local users; an isolated, non-personal deployment-smoke account requires
separate credentials/lifecycle and does not prove real email delivery.

Reuse logical dumps encrypted to the owner's public key, checksummed manifests,
bounded retention and isolated restore. Proposed initial recovery objectives for
owner acceptance are **RPO <=24 hours for the last verified off-host pair** and
**RTO <=48 hours after incident detection**; neither is measured or a commercial SLA.
**Owner storage decision (#276, 2026-10-25), implemented in current private production:**
upload encrypted paired backups directly from the production VPS to OVHcloud Object
Storage Standard, full 1-AZ region Gravelines, using Object Lock Compliance retention,
least-privilege upload credentials, independent integrity verification and missed-job
alerts. The owner accepts the documented single-zone limitation; no multi-AZ or
cross-region redundancy is implied. Budget for 200 GiB actually retained, not a
provisioned capacity or enforceable spending limit. [ADR-0033](../../decisions/0033-select-lite-3-and-immutable-offhost-storage.md)
records why this supersedes the #274 Lenovo storage and destination-pull selection.
Lenovo root/Docker/agent access cannot provide the required privilege independence;
Lenovo may hold an optional expendable copy but no required recovery material.

This explicitly permits a restricted upload credential on the VPS, replacing the old rule that the
source has no destination credential. It does not permit application or identity runtime credentials
to read/delete history, change retention/ACLs or manage provider credentials. The expiry actor runs
independently of the VPS with separate credentials limited to exact-version deletion and preflight
reads. The owner confirms the private-production backup/S3 services and recovery controls are installed; public acceptance remains separate. Keep cloud management/recovery access, decryption and signing
material, and reconstruction unlock material independent of VPS, Lenovo and agents.
Provider-enforced protection of existing versions, independent detection and clean-context
cloud-only restore must be proved before operation. Direct uploads cannot authenticate future
captures from a compromised source. Do not treat a mutable success receipt as independent proof.

For production, legal archive, deletion ledger and proofs remain separately protected, with mandatory
independent copies and synchronous pre-mutation durability. Two buckets in one account are
not administratively independent; the owner accepted that reduction for the MVP in the
[ADR-0033 amendment of 2026-11-07](../../decisions/0033-select-lite-3-and-immutable-offhost-storage.md#amendment-2026-11-07-ledger-and-legal-archive-copies-in-one-ovhcloud-account):
two projects, distinct European regions and separate identities, with a synchronous two-copy
barrier implemented for review. The [data-protection design](../../development/data-protection.md#b-restricted-legal-archive)
owns their retention, sealing and access requirements. No host/storage provisioning
is authorized by recording this direction. Legal archives are not rolling backups.

Backup history, off-host copies included, is owner-limited to **35 days** (#274); the prepared
filesystem selector uses seven daily copies plus four weekly copies. It is not a cloud version/lock
policy. **Owner policy approval (#276, 2026-10-29):** capture every 12 hours, bucket-default
Compliance protection for 33 days, exact-version deletion verified within 35 days of the recovery
point, independent integrity evidence no older than 24 hours and a full verified restore at least
every 30 days (owner change on 2026-11-08 from 8 days, so that the restored pair is still inside its
33-day lock). The weekly owner effort was judged disproportionate. The owner also accepted
running that restore on the owner's own Docker engine, where the decryption key already lives,
instead of a separate SSH target; runtime hosts still never hold the key. The per-deployment Actions restore below is additional to that periodic host-loss reconstruction; it does not replace its ledger replay/readiness proof.
Provider-internal reclamation follows the contracted deletion terms; a missed exact-version deletion
deadline is an incident, never an extension. The independent actor performs deletion; keys remain
off the VPS. The
[research and implementation boundary](../../research/public-production-backup-storage.md#local-s3-adapter-evidence)
records the bounded local slice and remaining provider tests. The
[subsequent owner decision](https://github.com/rubhern/videogame-platform/issues/276#issuecomment-6491045114)
approves D3 (expiry wins over the rehearsal pin), D6 (separate-store locks) and D7 (spend/storage
thresholds), detailed in the
[decision table](../../research/public-production-backup-storage.md#owner-decisions-before-bucket-creation). Cloud expiry defaults to planning; explicit execution uses
configuration/protection preflight, durable intent and verified exact-version absence. The
[scheduled cycle](../../../deploy/public-production/README.md#scheduled-backup-cycle-276) is installed in private production: it refuses predictable failures before capturing, captures online by default ([ADR-0043](../../decisions/0043-reduce-planned-downtime-with-online-captures-and-an-application-handover.md)), falls back to the fenced capture only when the host cannot hold the online copy, uploads only after the capture, and
reopens only a fence it created. Every other fence stays closed for its owner. Public exposure, deletion-ledger barriers and archive-specific duties retain their separate acceptance requirements; do not rebuild the installed backup infrastructure. Size the
independent destination and prove the scheduled copy/check cadence; a dump left on the VPS is not a
backup against host/account loss. Failure/age must reach the owner through a tested private channel.
If this cannot operate within the budget, do not open accounts.

Two per-database dumps do not create one cross-database transaction. A pair therefore
needs one common point for both databases: either quiesce rating writes and
registration/identity mutation while capturing it (the fenced capture), or dump both
from a private offline copy of the whole cluster taken at one WAL position (the online
capture of [ADR-0043](../../decisions/0043-reduce-planned-downtime-with-online-captures-and-an-application-handover.md)), which holds exactly the state a power loss at
that position would leave. Only a fenced pair can be the pre-upgrade point an in-place
upgrade consumes. Verify the application-principal/Keycloak relationship on capture and
on isolated restore, and record the common recovery point. Restoration must reapply post-backup deletion requests before
reopening and invalidate old sessions as appropriate. Keep a minimal protected deletion
ledger outside both databases and the VPS while any backup able to restore the deleted
data exists; replay it idempotently and verify the result before reopening.
**Historical private-dev tooling (#274), retained for manual procedures; not required by
owner-approved private-dev self-service (2026-10-29):** the ledger lives on
the owner's workstation with a mandatory copy on independent owner storage, and its
driver records each step in both before running it on the host. A restore starts the
restored Keycloak without the application and the replay refuses while the application
runs; host-loss recovery is the only restore into the live project, only on a host
without that project's state, and deployments stay refused until its replay is
verified. **Production recovery implementation, reused by the operational private installation:**
[production recovery commands](../../../deploy/public-production/README.md#paired-backup-and-recovery-candidate)
add durable role fences and a startup authorization volume, paired encrypted dumps,
owner-side SSH-context restoration, destination-side bounded pull/retention and the
same Keycloak-only deletion replay gate. Local rehearsal is synthetic evidence only;
cloud access/version isolation, physical/account independence, transfer cadence,
expiry and cloud-only VPS recovery remain #276 gates. The prepared filesystem commands retain their original contract. The
[S3 transport](../../../deploy/public-production/README.md#s3-transport-preparation-276)
reuses their encrypted pair and verifier. The owner confirms private operation; public qualification is separate. The
[data-protection record](../../development/data-protection.md#phase-1-design-for-approval)
owns the future cleanup/archive design; the existing ledger design evidence remains
in [#274 research](../../research/public-release-rights-and-privacy.md#4-rights-handling-revocation-and-deletion), and the
[operations runbook](../../development/operations-runbook.md#personal-data-requests-and-account-revocation)
the procedure. Roles/secrets are
reconstructed separately. Provider snapshots can aid rollback but cannot replace
independent, encrypted, tested recovery. Rehearse host-loss reconstruction privately
before public acceptance; measure achieved RPO/RTO and record limitations.

### Immutable deployment and failure

CI builds/scans the existing frontend/BFF/monolith image; select a trusted-main
source SHA and immutable `image@sha256:…` with retained checks/SBOM/provenance.
Production dependencies (including the themed Keycloak image and localizer/model)
also need reproducible pinned identities; never build on the VPS, deploy `latest`,
or infer a digest from a movable tag. Record configuration fingerprint, source,
image/model identities, migration version and sanitized deployment/acceptance receipt.

**Implemented dependency-image publication (#275 increments 2 and 6):**
trusted `main` publishes the themed Keycloak, the localizer and the edge through the
same retained-archive path as the application:

| Image | GHCR repository | Built from |
|---|---|---|
| Application and migration actor | `ghcr.io/rubhern/videogame-platform` | Root `Dockerfile` |
| Production Keycloak | `ghcr.io/rubhern/videogame-platform-keycloak` | The shared Keycloak recipe, with event metrics compiled in |
| Catalogue localizer | `ghcr.io/rubhern/videogame-platform-catalogue-localizer` | The localizer Dockerfile, without a model |
| HTTPS edge | `ghcr.io/rubhern/videogame-platform-caddy` | The edge recipe: stock Caddy without its unused curl client, plus the [ADR-0030](../../decisions/0030-limit-public-edge-requests-with-a-caddy-module.md) module, whose Go module graph must equal stock Caddy's plus that module and its reviewed security overrides; Trivy and govulncheck scan it, and any Go advisory with an available fix fails the build |

Each is built once per trusted-main commit for `linux/amd64`, labelled with source,
revision and upstream version, inspected, scanned and given a CycloneDX SBOM; the
exact checked OCI archive is copied with preserved digests, tagged with the commit SHA,
and its published digest, platform and revision label are verified and recorded. Pull
requests build and check but never publish. Production refers only to
`repository@sha256:` digests from one main run, never to the SHA tag. The images hold no
credential, realm, identity state, user data or model: the model stays an immutable
read-only host mount, and the localizer refuses to start without it.

Owner scan policy (2026-10-19): these images fail when this repository's layers add a
HIGH or CRITICAL vulnerability or any secret finding that the pinned upstream base does
not have. Inherited base findings are recorded in the evidence and the publication
record for review, not gated, because the strict application policy would block both
images indefinitely on upstream content. Keeping the bases on their latest patch
releases stays an owner duty; the inherited findings are a release-gate input, not an
accepted risk.

Production is operational, with [public acceptance recorded under #276](../../research/public-production-release-acceptance.md). The #455 updater remains the runtime update boundary.
The [manual rehearsal](../../../deploy/public-production/README.md#manual-deployment-procedure)
retains its synthetic-only scope. Routine private-production delivery is now implemented through
[owner-approved Actions](../../../deploy/public-production/README.md#owner-approved-actions-deployment-467):
manual dispatch of exact `main`, protected production approval, distinct restricted Tailscale/SSH
identity, and the existing forward-only in-place upgrade. This repository change does not execute
a deployment or authorize host-access changes; initial setup and real-host acceptance remain separate.
Private-dev credentials/forced commands authorize only private-dev. No automatic merge-to-production,
extra environment or general root command interface is introduced.

The actor derives validated immutable publications and operational fingerprints for the selected
SHA, then requires an existing durable S3 publication and a real isolated restore by a separate
ephemeral GitHub-hosted job in the protected `production-recovery` environment of a fresh pair taken
online, while the product serves ([ADR-0043](../../decisions/0043-reduce-planned-downtime-with-online-captures-and-an-application-handover.md)). A compatible application-only release
then hands over without a fence; every other release consumes the continuous write fence of a
fenced pair taken after that restore, at most three hours after the restored pair and with equal
runtime and schema identities. Both it and `production` require owner approval and `main` only.
The recovery job alone imports the owner-authorized key copy and existing read-only S3 identity;
the original WSL copy remains independent, and no decryption key reaches the VPS/deployment job.
Prefer a decrypt-only subkey export; the explicit primary-encryption fallback and custody risk are
recorded in [ADR-0036](../../decisions/0036-use-protected-actions-for-production-recovery.md).
Readiness proves key usability, S3 admission and runner capacity before fencing. Immutable same-run
artifacts bind request, backup, plan and recovery nonce; apply independently requires successful
recovery-job completion after verified cleanup. A fenced restored pair (the memory fallback) keeps
its fence across job/SSH handoffs.
Scheduled backup locks and recovery leases are reused without changing timers; their foreign-fence
checks prevent scheduled reconciliation from reopening a deployment's backup.
After verified activation, the same rollout reconciles
existing backup-service paths and the independent #464 admin operator under an owner-accepted
access policy. It preserves the installed product ingress and issuer, including the accepted public edge. Neither the workflow nor its
receipts replace real effective-policy/owner-browser acceptance or grant public exposure.

The [in-place upgrade](../../../deploy/public-production/README.md#in-place-upgrade-of-the-installed-runtime)
remains the sole data/runtime updater: it never restores over live volumes or returns to an older
image after its migrations or realm change. Interruptions retain journals and recovery fences;
owner inspection chooses resume, forward fix or isolated recovery, without blind retries.

Retain the previous digest and recovery point. Failed migration prevents activation;
failed readiness/smoke is recorded as failure. An application rollback requires
schema compatibility; otherwise use a forward fix or assessed restore. Never revert
an applied migration. A completed release returns to its recorded predecessor only through the
owner-authorized [release rollback](../../../deploy/public-production/README.md#release-rollback-488)
([ADR-0052](../../decisions/0052-roll-back-compatible-production-releases-by-owner-triggered-reverse-handover.md)),
and only when the assessment proves both are application-only compatible. One replica means no HA promise. A compatible application-only release
hands over through a temporary candidate behind the edge, so public reads continue; BFF sessions
stay in each instance's memory (ADR-0027) and end when it stops. Every other release interrupts the
product behind the edge's maintenance response for its fenced capture, migrations and restart.
IGDB/CDN/helper/telemetry failures preserve database-only reads; overload returns
controlled bounded failure and admission restrictions instead of unbounded queues.
Close public ingress on an unresolved security/data-integrity failure.

The [public gates](../../development/delivery-lifecycle.md#public-production-gates)
separate preparation, purchase and exposure. The operations runbook will describe
production procedures as proven only after real-VPS execution. Private-dev remains
private integration until the owner separately approves retirement after launch.

### Abuse and overload boundaries

**Implemented locally for #274; no host rollout or public acceptance.** The modular
monolith remains unchanged. API admission is a resource budget per process, not a
user quota or a durable correctness invariant. Owner-approved on 2026-10-17: it is
**disabled by default**, including local and private-dev, through
`APPLICATION_API_ADMISSION_ENABLED=false`. Explicit opt-in retains 8/2 as experimental
settings. Production enablement and any values require capacity calibration in
#275/#276; there is no approved production limit in this increment. The independent production realm's
native registration flow and per-account temporary lockout remain unchanged.

| Boundary | Protection and initial rationale | Limitation |
|---|---|---|
| Product API (opt-in experiment) | [`application.yaml`](../../../backend/src/main/resources/application.yaml) owns the initial eight synchronous requests, including at most two writes. [`ApiAdmissionInterceptor`](../../../backend/src/main/java/com/videogameplatform/api/delivery/ApiAdmissionInterceptor.java) admits work after authentication/CSRF and before body conversion/controllers; rejects immediately and releases admission on completion, including failures | Eight is below the default ten-connection pool, but HTTP admission does not reserve two connections or measure DB occupancy. These values are uncalibrated hypotheses; eight requests may still contend with synchronization. An actor can monopolize capacity; admission is not fairness or sustained-rate control |
| Public reads | Existing page/search/release-group bounds, PostgreSQL filtering/counting/order/paging, JDBC timeouts and HTTP validators remain the cost boundary | Deep offsets and exact counts still cost database work. No index/query rewrite is justified by this increment; the existing query timeout and admission limit bound concurrent damage, not dataset-independent SQL cost |
| Personal writes | Existing principal-derived identity, session revocation, CSRF, DB constraints and ETag preconditions remain authoritative | No caller-selected owner or mutable in-memory quota is introduced. Retries after uncertain write outcomes still require a fresh read and explicit user action |
| Keycloak | [`abuse.env`](../../../deploy/public-production/keycloak/abuse.env) owns the initial eight HTTP workers, sixteen queued requests, five DB connections, selected native event metrics and the log level, which silences the session-logout warnings that would name an account's email. Local and private-dev Keycloak read the same file | Keycloak returns native 503 beyond its queue; it does not promise the API Problem body or Retry-After. This limits resource accumulation, not signup/reset frequency or SMTP volume |
| BFF identity navigation | Existing state, nonce, PKCE, callback allowlist, server-side tokens and session bounds | The BFF never sees direct browser submissions to Keycloak. Protecting only `/auth/start` cannot control identity abuse |

When admission is enabled, the product contract declares capacity rejection in [OpenAPI](../api/openapi.yaml):
503 `SERVICE_OVERLOADED`, `Cache-Control: no-store`, correlation and `Retry-After: 1`.
No controller/product write runs for an admission rejection. Retry reads with bounded
backoff and jitter; never replay commands automatically. A saturated instance may
reject a legitimate request, including a session read. Logout handled by Spring
Security, static assets and the separate management server remain outside MVC
admission. Current product handlers are synchronous; adding asynchronous MVC work
requires revisiting permit lifetime before enabling it. Replicas multiply admission
capacity and require a renewed DB/host budget; they never change authorization or
uniqueness semantics.

Mailjet Free's daily quota is a shared availability constraint, not an abuse control:
one adversary can consume it slowly despite minute-level limits, and verification
resends/recovery have multiple mail-triggering paths. Native Keycloak has no daily
SMTP budget. Do not claim that request counts equal messages or add an SMTP relay
service to approximate that guarantee. #276 must prove the edge limits on the real host,
observe all verification/reset sends and provider queue/failure behaviour, reserve
recovery headroom, and exercise an owner-operated incident response before accounts
open. A hard application-controlled send budget needs a separate design decision if
provider limits and the measured exposure prove insufficient. No paid plan is
approved by this increment. The [R17 assessment](../../research/public-release-rights-and-privacy.md#76-abuse-increment-and-r17-reassessment)
records the owner-accepted conditional privacy risk; the
[public gate](../../development/delivery-lifecycle.md#r17-conditional-acceptance-and-opening-conditions)
owns the mandatory compensatory controls and evidence before opening registration;
[observability](../../development/observability.md#identity-and-overload-security-signals)
owns operational signals and their privacy limits.

The [2026-10-17 admission review](../../research/public-release-rights-and-privacy.md#77-api-admission-review-2026-10-17)
records exact MVC scope, normal client fan-out and historical capacity evidence.
The approved flag removes the admission beans entirely when disabled, so it cannot
reject an otherwise admitted product request. Zero is not a disable value. When
enabled, the existing validation and synchronous permit lifecycle remain unchanged.
Settings bind at startup; change the three variables in protected private-dev
`runtime.env` and recreate the reviewed application image through the existing
approved procedure, without recompilation. Compose forwards all three settings.
This is prepared configuration, not a claim that a running host has been changed.

#### Public-edge request limits

**Implemented and locally exercised (#275 increment 6); real-host evidence belongs to
#276.** [ADR-0030](../../decisions/0030-limit-public-edge-requests-with-a-caddy-module.md)
adds one commit-pinned limiter module to the accepted Caddy edge. The
[Caddyfile](../../../deploy/public-production/caddy/Caddyfile) owns every zone, threshold
and window; the [image recipe](../../../deploy/public-production/caddy/Dockerfile) owns
the pinned inputs. The edge still terminates and bounds connections, headers, bodies
and read/write/idle time.

| Class | Per source | Aggregate |
|---|---|---|
| Product host | All requests; BFF identity navigation (`/auth/*`, `/login*`); catalogue reads; search and release exploration; writes; feedback; review reports | All requests; API; API writes; feedback; review reports |
| Identity host | All requests except the BFF's issuer calls; login submissions and non-BFF token requests; registration; recovery; the verification step; emailed action links and required actions | All requests except BFF calls; login; every mail-triggering path; BFF issuer calls |

The thresholds started from the #274 candidates (reads 10/s with burst 40, login
20/min, registration and recovery 3/min with burst 6, writes 120/min with burst 60) and
were checked against browser journeys. Long windows keep their rates with smaller bursts,
because every per-source limiter holds its events until its window passes. They remain
**calibration hypotheses**:
aggregate budgets are not measured against VPS headroom, and no limit protects against
distributed abuse. Sliding windows count attempts whether or not an address exists;
no submitted email, owner ID or session cookie is ever a key.

Feedback has a separate rolling per-source quota and aggregate budget in the existing
edge. Its budget is separate from identity-mail requests. The two consume relay quota
when both use the same provider account, so the operator must verify their combined
volume before enabling feedback. Local and private-dev use the bounded capture sink
without this public edge.

Review reports (#541) have their own rolling per-source quota and aggregate budget,
because they need no account. They send no mail by themselves: the notices they cause are
[grouped by the application](../application/mvp-use-cases.md#written-reviews-uc-032-and-uc-033-post-mvp-541)
and share the feedback relay.

- **Source identity.** Only the TCP peer keys a limit: one IPv4 address, or one IPv6
  /64 so a client cannot rotate addresses inside its prefix. No proxy is trusted, so no
  forwarding header can move or escape a quota; upstreams still trust only the edge.
  Clients behind one shared address share its quota; a household of four loading,
  browsing, signing in, registering and recovering at browser pace stays within it.
- **Refusals.** A per-source quota answers 429 with Retry-After; an exhausted aggregate
  budget answers 503 `SERVICE_OVERLOADED` with Retry-After, and is checked only after
  every per-source zone, so one source's refused requests never consume it. API paths
  get the [OpenAPI](../api/openapi.yaml) Problem Details, other paths a short Spanish
  page; both are `no-store` and carry a correlation ID. Neither queues nor sleeps.
- **BFF issuer calls.** The BFF has a fixed edge-network address. Its token, userinfo,
  JWKS and discovery calls to the canonical HTTPS issuer have their own aggregate
  budget instead of a per-source quota; any other request from that address, and any
  other client's token request, is limited normally.
- **Unattributed sources.** Docker's userland proxy presents a client as the edge
  network's fixed gateway. The edge aborts such requests rather than let every such
  client share, or escape, one quota.
- **Canonical identity paths.** Keycloak also routes a `;parameter` or a trailing slash
  to the endpoint it names, so the edge refuses those identity paths; repeated slashes
  are counted because every matcher sees the cleaned path.
- **Privacy and state.** Limiter state is in memory and resets when the edge restarts;
  it is not shared, logged by key or exported as metrics, which would label clients by
  address. Refusals therefore produce no security signal yet; see
  [observability](../../development/observability.md#identity-and-overload-security-signals).
- **Memory.** Edge memory follows the number of recent sources, not total traffic. Under
  bounded synthetic churn of thousands of distinct IPv4 addresses and IPv6 /64s at the
  production memory and CPU ceilings, the edge stayed below its memory ceiling, reclaimed
  expired limiters, kept serving new sources and never restarted; its CPU ceiling limited
  how fast new sources arrived. The [runtime guide](../../../deploy/public-production/README.md#limiter-memory)
  owns the measurement; a faster or larger distributed actor can still exhaust the edge.

Direct application/identity ports and management stay unreachable from the public
network. Tailnet-only private-dev has different ingress; do not present its network
policy as proof of a public proxy configuration.

#### Maintenance at the edge

The edge mounts the recovery actor's `recovery-state` gate read-only and checks it on
every request, so maintenance reuses the existing startup gate, lease and fail-closed
journal rather than a second mechanism. A gate without `READY`, or with `PENDING.json`,
answers 503 `SERVICE_MAINTENANCE` on both hosts, so an empty or missing gate fails
closed and an edge started during recovery routes nothing. The identity fence closes
the whole identity host, BFF calls included, while catalogue reads, product writes and
existing BFF sessions continue. Refused maintenance requests consume no quota. The
[production runtime guide](../../../deploy/public-production/README.md#identity-maintenance)
owns the adapter, its drain evidence and its refusals.
