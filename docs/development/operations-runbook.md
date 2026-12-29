# Operations runbook

This runbook answers the operational questions of the private learning MVP with
procedures that have already been executed in the environment they target. It links
to the executable owner of each command instead of copying it; the
[platform and delivery design](../architecture/deployment/mvp-platform-and-delivery.md)
owns the policy behind every section and the
[private-dev README](../../deploy/private-dev/README.md) owns the operator commands
for `vgpdev`.

Evidence standard: a procedure appears here as **proven** only when the owner ran it
and recorded the outcome in the linked issue or pull request. Anything else is marked
**not exercised**. Repository validation (for example
`scripts/test-private-dev-deployment.sh`) proves logic, not host behaviour.

The accepted MVP is private, single-host and zero-cost. Nothing here claims public production,
high availability or automatic recovery. Retained private-dev metrics and aggregated logs are
disposable operational history.

The [public target](../architecture/deployment/mvp-platform-and-delivery.md#public-production-target)
and [separate purchase/exposure gates](delivery-lifecycle.md#public-production-gates)
follow the accepted ADR-0025 design; the gates remain open. The
[first private bootstrap failed](#failed-private-bootstrap) and grants no runtime
acceptance. The [production recovery candidate](../../deploy/public-production/README.md#paired-backup-and-recovery-candidate)
owns prepared commands and the synthetic host-loss exercise, with its real-host limits. Record
real-VPS evidence here only when those procedures are executed; private-dev evidence
does not certify production networking, capacity, email or recovery.

## Environment responsibilities

| Environment | Where | Who operates it | Data | Runbook sections |
|---|---|---|---|---|
| `local` | Ubuntu 24.04 on WSL2 | Each developer | Disposable, generated secrets | Local workstation |
| `test` | GitHub Actions | CI only | Generated fixtures | Not operated by hand; see [continuous integration](continuous-integration.md) |
| `dev` | `vgpdev`, owner tailnet only | Owner, over SSH through Tailscale | Persistent learning data: ratings, identity, curation | Everything from *Diagnosing private dev* onward |

Commands that mutate or deploy the live `dev` stack run only on `vgpdev`; the
deployment script refuses any other host, and a local reset never targets `dev`.
Isolated or off-host operations (backup integrity verification, the isolated restore
rehearsal) may run elsewhere as their canonical procedure describes. The local
wrapper refuses any Compose project other than its own.

## Local workstation

Owner: [local setup](local-setup.md) and `scripts/local-dependencies.sh`.

| Question | Proven procedure |
|---|---|
| Are prerequisites right? | `bash scripts/validate-prerequisites.sh` |
| Start / verify / stop dependencies | `bash scripts/local-dependencies.sh up`, `verify`, `status`, `logs`, `down` |
| Run the complete packaged application | `bash scripts/local-dependencies.sh application` |
| Run a migrated backend from source | [Database migrations](database-migrations.md#validate) |
| Inspect health, info, metrics, last sync | [Observability](observability.md#local-inspection) |
| Trigger a local catalogue synchronization | **Solicitar sincronización** at `/administracion/catalogo` with an operator session ([catalogue synchronization](#catalogue-synchronization)); fallback: [Backend README](../../backend/README.md#persistence-and-observability) (`POST /actuator/cataloguesync` on `127.0.0.1:8081`) |

Destructive: `bash scripts/local-dependencies.sh reset`.

- Target: only the fixed local Compose project's containers, network and PostgreSQL
  volume. Repository files, `.env` files, images and unrelated volumes are untouched.
- Precondition: confirm the volume holds disposable project-local data. A local
  database that already applied a migration you still need is not disposable.
- Recovery: there is none; the data is gone. Re-run `up` and, if needed, the seed
  path in [database migrations](database-migrations.md).

Common local symptom: every login returns to the game as "not completed". Cause and
fix are documented in [local setup](local-setup.md#disposable-reset) (the stored
Keycloak client secret no longer matches `.env`; `verify` reports it).

## Production host foundation

**Foundation observed under #276; runtime qualification failed subsequently.** On
2026-10-27 the owner supplied the production tailnet SSH route and loaded its key into
the existing workstation agent. The agent inspected the host without `sudo`, changed
no host configuration and started no container. Private addresses, provider identifiers
and SSH material are deliberately omitted here.

| Area | Observed evidence and limit |
|---|---|
| Foundation | Debian 13, x86_64, 8 visible CPUs, about 16 GiB RAM, 320 GiB virtual disk, cgroup v2; ample idle memory/disk. This is not workload/capacity acceptance |
| Installed tooling | Owner confirms working Docker/Compose and no production containers/data. The initial unprivileged Docker API refusal does not contradict that confirmation; effective privileged configuration, isolation and workload qualification remain pending |
| Checkout | Owner confirms a clean root-owned `/srv/gameometro/repo` at `77fb089f9b8f046be5d2c0720084183043290831`. This is an administration checkout, not the accepted product candidate. No global `safe.directory` exception was added |
| Clock | Owner confirms NTP recovered after permitting provider-firewall UDP/123 replies. This supersedes the initial `NTPSynchronized=no` blocker. Recheck synchronization before timestamp/lease-sensitive operation; the installer agent changed no host time settings |
| Network | No TCP 80/443 listener observed; SSH listens on all IPv4/IPv6 interfaces. Host routes showed no collision with the prepared fixed edge/telemetry subnets. Docker configuration explicitly selects bounded-runtime-compatible `local` logging; effective forwarding/NAT, IPv6, UDP listeners, provider firewall and external denial remain unverified |
| Protected inputs | Production configuration/state parent directories are root-only. Their contents could not be inspected; secrets, model, metrics, recovery material and journals are unknown, not absent |

The GitHub source comparison shows the checkout is 24 commits ahead of the
[signed candidate](../research/public-production-candidate-acceptance.md#owner-acceptance-record),
including changed realm/Remember Me integration and a new ranking migration. The
checkout's [main build](https://github.com/rubhern/videogame-platform/actions/runs/40481303443)
and [Security](https://github.com/rubhern/videogame-platform/actions/runs/40481303535)
were successful. Neither source ancestry nor green CI transfers #275 acceptance or
selects a production version. Exact publications/digests, retained artefacts, current
scans, model and runtime fingerprints still need selection/review. The accepted
candidate's eMudhra mitigation/positive-negative TLS condition remains a pre-opening
gate. Its signed evidence is unchanged.

The owner must run these **read-only** commands manually where privilege is needed;
the agent must not request the sudo password, join the Docker group or loosen files:

```bash
sudo docker version --format '{{.Server.Version}}'
sudo docker ps -a --format '{{.Names}} {{.State}} {{.Ports}}'
sudo docker volume ls
sudo docker network ls
sudo docker info --format '{{.CgroupVersion}} {{.Driver}} {{.LoggingDriver}}'
sudo git --no-optional-locks -C /srv/gameometro/repo status --porcelain
sudo nft list ruleset
sudo /usr/sbin/sshd -T | grep -E '^(passwordauthentication|kbdinteractiveauthentication|permitrootlogin|pubkeyauthentication|listenaddress|allowusers|allowgroups) '
sudo ss -H -lntup
sudo journalctl -u systemd-timesyncd --no-pager -n 30
sudo stat -c '%U:%G %a %n' /etc/gameometro/production /etc/gameometro/production/runtime.env /etc/gameometro/production/secrets /var/lib/gameometro/production /var/lib/gameometro/production/catalogue-models/tcbig-initial /var/lib/gameometro/production/metrics
sudo find /etc/gameometro/production/secrets -maxdepth 1 -printf '%f %u:%g %m %y\n'
```

Keep raw firewall/socket/daemon metadata private and return sanitized findings.
Network names alone do not prove subnet isolation: inspect each relevant Docker
network privately, check every published binding and compare effective IPv4/IPv6
rules with the netcup firewall and tailnet access policy. Review applicable SSH
`Match` blocks with the actual connection context; `sshd -T` alone is insufficient.
No listener is not proof of firewall enforcement. Independent external denial tests
and Docker packet-path qualification remain pending. Metadata checks never read
secret values; effective per-consumer access and independent reconstruction still
need authorized qualification.

The [next private stages](../../deploy/public-production/README.md#next-private-implementation-stages)
own prepared operator work and the remaining proposed cloud/release stages. No purchase terms, bucket, backup, deployment,
public exposure or production version is accepted by this foundation observation.

### Failed private bootstrap

**Owner-reported evidence, 2026-10-28 (#276); not independently re-inspected in
this correction.** Attempt `41b0b52d-2c21-4c27-96a3-c886dc74c4a7` failed in phase
`postgres`: PostgreSQL exited with code 2 because `/docker-entrypoint-initdb.d`
was inaccessible (`Permission denied`). Four candidate directory bind sources had
mode 0700; their files were readable. Shutdown was recorded as `confirmed` and the
PostgreSQL volume was reported empty. No migration, working runtime, recovery or
public acceptance follows from this attempt. These are historical observations,
not proof of the host's current state or authorization to discard it.

The [operator procedure](../../deploy/public-production/README.md#private-first-installation-and-validation)
owns corrected bundle preparation and early preflight refusal. The
[synthetic-state disposition proposal](../../deploy/public-production/README.md#failed-synthetic-bootstrap-disposition)
separates preservation from exact-target disposal, requires renewed identity and
emptiness checks and separate authorization, and has not been executed. Retain the
original journal, intent, failure sidecar and gate evidence. The signed #275 candidate
and its image identities and acceptance remain unchanged.

## Public-production manual deployment

The [host foundation record](#production-host-foundation) owns observed and owner-confirmed prerequisites.
The [private first-install procedure](../../deploy/public-production/README.md#private-first-installation-and-validation)
owns the separate adapter; its [first attempt failed](#failed-private-bootstrap).

**Prepared for local synthetic rehearsal; not exercised on a real host.** The
[production operator procedure](../../deploy/public-production/README.md#manual-deployment-procedure)
owns the command, reviewed inputs, refusal/retry behaviour and sanitized receipts.
It uses the existing production Compose runtime and trusted immutable publications.
The command blocks real-host operation unconditionally while backup/recovery and
release prerequisites remain unsatisfied. Its disposable transition exercise preserves
synthetic database state between attempts and removes that state at final teardown.

Review the attempt's outcome, failure phase, source/image/configuration identities,
previous installed version and migration version before retry. A failed migration
prevents activation; failed readiness/smoke stops the candidate. Do not restart the old
image against an unassessed schema, revert Flyway, or force past incomplete state.
Follow the linked schema-compatibility/refusal procedure; unresolved recovery requires
an assessed forward fix or separately approved recovery. A rehearsal receipt is local
logic/runtime evidence only. Record real-host acceptance here after a later approved
host procedure has actually been exercised.

## Diagnosing private dev

Owner: [private-dev README](../../deploy/private-dev/README.md) and
`scripts/validate-private-dev-runtime.sh`. The commands in this section inspect the
live stack, so run them on `vgpdev`, from the checkout, with the protected runtime
file at `/etc/videogame-platform/dev/runtime.env`.

Proven on `vgpdev` (#43, #36, #44, #45):

- Static validation of the reviewed topology without touching services:
  `bash scripts/validate-private-dev-runtime.sh --env-file <runtime.env>`.
- The original bounded telemetry receipt check with a disposable collector. The
  extended metrics-stack smoke now has a separate evidence boundary below.
- Stack state, logs and resource use of the `dev` Compose project with
  `docker compose --env-file <runtime.env> --file deploy/private-dev/compose.yaml ps`,
  `logs <service>` and `docker stats --no-stream`. Add `--profile application` when
  the question is about the `application` service.
- Edge routes: `tailscale serve status` (two HTTPS routes, 443 and 8443) and
  `tailscale funnel status` (must report nothing enabled).
- Restart and full-reboot persistence of PostgreSQL, Keycloak and the collector,
  with database ownership preserved (#43 evidence).

Not exercised on `vgpdev`: `validate-private-dev-runtime.sh --env-file <runtime.env>
--live`. The mode exists and is validated in the repository; treat its first host run
as new evidence to record.

Interpretation:

- `GET /api/v1/releases` answering `CATALOGUE_NOT_READY` is an approved state of a
  database without any publication, not an incident. Deployment health never depends
  on IGDB.
- Readiness covers only PostgreSQL and the catalogue store. IGDB, the cover CDN,
  catalogue-localizer and the collector being down never make the application unready.
- The application management port (`8081`), PostgreSQL, OTLP and Keycloak management
  have no host listener by design. A "connection refused" from the host to those ports
  is correct.

## Metrics storage and dashboards

Owner: [Metrics dashboards](../../deploy/private-dev/README.md#metrics-dashboards).
The optional local startup is owned by
[local setup](local-setup.md#local-metrics-and-logs); local lifecycle tests prove
argument handling and secret/reset boundaries. The disposable local smoke
(`bash scripts/test-local-observability.sh --smoke`, requiring free local ports)
also proved loopback OTLP receipt, Prometheus queries, authenticated Grafana
provisioning and actual container bounds with the pinned images on 2026-09-27.
Its synthetic probe and empty application panels are not real application or
private-host evidence.
The owner-running local application has also supplied real OTLP, bounded product
traffic and manual synchronization evidence recorded on #158. Its functional review
distinguishes exact process totals, retained samples and the durable run report as
explained in [observability](observability.md#interpretation-and-evidence-limits).
That local evidence does not satisfy private-host acceptance.
[Observability](observability.md#private-dev-dashboards) explains the three views and
the limits of their product-learning proxies.

**Not yet exercised on `vgpdev` for #158.** The extended disposable smoke validates
repository configuration and data flow only. Host acceptance must record real OTLP
arrival, authenticated queries over the owner SSH tunnel, one representative panel
per dashboard category, retained samples after Prometheus/Grafana recreation, and
idle/normal-use CPU/memory/PID/disk measurements. Readiness and product reads must
continue during a bounded metrics-stack outage. Record outcomes in
[#158](https://github.com/rubhern/videogame-platform/issues/158), never infer them from
container limits or synthetic samples.

If a dashboard is empty, first check its time range and whether that operation has
occurred since application startup. Then inspect Collector receipt, Prometheus
scrape health and Grafana datasource health using the linked validator. A scrape
failure isolates the handoff; absent application series with a healthy scrape can
mean an OTLP export failure. Never recover telemetry by exposing Actuator or changing
product readiness. Follow the linked procedure for recreation and recovery without
touching PostgreSQL volumes.

## Private-dev alerts

Owner: [alert semantics and limits](observability.md#private-dev-alerts) and
[provisioning/rollout procedure](../../deploy/private-dev/README.md#private-dev-alerts).
**Live alert rollout/evaluation is not exercised.** Isolated validation proves rule
logic and provisioned behaviour only; #269 records controlled lifecycle evidence and
the earlier read-only host inventory. Telegram is prepared but disabled by default;
no real message delivery or independent detection of host/Grafana failure is proven.

| Alert | First owner action |
|---|---|
| Unexpected server errors | Open Application / HTTP and Platform logs for contributing error codes and time range; check private readiness and correlate deployment changes. Expected personal-rating absence and empty-catalogue responses are excluded. |
| Sustained product-route latency | Open Application / HTTP for the route/method, then Runtime / Resources for Hikari and bounded database diagnostics; inspect expensive search patterns without logging raw search input. |
| Hikari connection acquisition pressure (Telegram: *Database connection pool pressure*) | Inspect pending, acquisition timeouts and HTTP 503s in Runtime / Resources; examine database activity/locks and query durations. Reduce an optional operator workload if safe; do not tune pool/quota/SQL without evidence and a separate decision. |
| Application telemetry unavailable | Check both scrape targets and advancing application uptime in Runtime / Resources, then private readiness/product reads. Healthy scrapes with frozen uptime suggest broken export or an unavailable application; failed scrapes locate a collection problem. A Prometheus query error identifies unavailable telemetry, not proven application downtime. |
| Catalogue synchronization needs attention | Open Catalogue Synchronization's retained run reports and the run's `finished` log line; its `failures=` tally names each stage and reason. Inspect credentials, provider responses or the datastore as the reasons indicate, and retry only a justified bounded interval. Confirm success in the durable ledger; automatic alert resolution only expires recent failure evidence. The [failure policy](#when-a-synchronization-needs-an-operator) says what is not an incident. |

A single ordinary error, short queue or restart, idle traffic, normal sync, skip or
lack of sync is intentionally quiet. During planned maintenance, allow the pending
period to absorb short interruptions; a longer interruption remains visible and
must be interpreted with maintenance context. Follow [incident handling](#incident-handling)
for persistent degradation. If Grafana is unavailable, use existing SSH/container
inspection; this alert set has no independent watchdog.

## Telegram delivery

Only production Grafana delivers alerts; private-dev delivers none
([#550](https://github.com/rubhern/videogame-platform/issues/550)). Follow the
[production activation procedure](../../deploy/public-production/README.md#host-telemetry-and-alert-delivery).
In Grafana, inspect Alerting's rule instances, notification policies, contact point
and notification errors. A firing rule does not prove message delivery. For failed
HTTPS sends, inspect the bounded Grafana info logs for redacted errors, token revocation,
chat access, outbound DNS/TLS/connectivity or Telegram rate limiting. Do not print the
rendered contact settings, enable notifier debug logs, or paste token-bearing URLs.
When delivery is disabled, a brief closed-loopback HTTPS error from an old persisted
receiver is expected while policy reconciliation finishes; the wrapper prevents a send.
A timeout is ambiguous; do not assume safe duplicate-free manual replay. Native
integration retries are limited as described in [observability](observability.md#notification-boundary).

Operational resolved messages mean the predicate cleared. Sync resolved messages mean
the failure window closed; inspect the durable report for a subsequent successful run.
Ordinary restarts fit within the operational pending windows. Planned longer work
should have an owner-managed Grafana silence, without changing provisioned rules.
Telegram cannot notify when this same host or Grafana is unavailable.

## Production monitoring

**Prepared candidate, not a deployed operation.** Provisioning and secret/operator
inputs are in the [production runtime guide](../../deploy/public-production/README.md#production-observability-candidate);
[observability](observability.md#production-alert-interpretation-and-calibration)
owns threshold meaning, unknown-data behaviour and #276 calibration.

On a warning, compare traffic trend with host/container headroom and Hikari/database
pressure. Pause acquisition/translation and deployment overlap before raising limits.
For disk warnings, inspect WAL, telemetry, image generations and backup scratch; stop
new jobs before crossing the approved reserve. Never delete identity/ratings or the
last verified recovery pair to silence a warning. A critical CPU/memory, OOM/restart,
error or identity signal needs private readiness checks and bounded diagnostics;
use the existing edge/identity-maintenance controls if integrity or recovery is uncertain.
Aggregate identity events warrant checking relay allowance and narrowing exposure;
never add addresses, accounts or tokens to notification text.

For missing telemetry, inspect the Collector, scrape limits/targets, textfile timer,
Caddy safe encoder schema and Grafana datasource health. Compare the last host/export
heartbeat; an absent series is not healthy zero traffic. A stopped telemetry component
must leave product reads and readiness available. For a stale upload or a cycle needing the owner, follow the
[scheduled cycle procedure](../../deploy/public-production/README.md#when-the-owner-is-needed). For missing/failed backup proof,
check the source backup attempt, independent pull, protected isolation review and the
matching full restore/deletion-replay receipt. A local dump or checksum-only receipt
must never reset the verified off-host recovery-point age.

For TLS warnings, inspect both certificate chains and Caddy renewal diagnostics/state
privately. Verify persistence and the actual ACME path; never erase certificate state
as an automatic fix. A local probe is insufficient evidence of external availability.
When an alert closes, confirm the actual service and next successful operation; a sync
window expiring does not mean a later sync succeeded. Keep notification grouping and
repeat timing; do not send raw logs or identifiers to Telegram. Test delivery and recovery
through the owner channel before exposure, then verify the independent-device cadence
for host loss and stale backup checks under #276.

## Product growth

Read [monthly return](observability.md#monthly-return) on days 1–6 and verify cleanup on day 7, including after recovery.

For the owner-only [verified sign-up count](observability.md#verified-sign-ups),
use the week of verification. For the separate creation cohort and recovery checks, follow
[first-week activation](observability.md#first-week-activation).

Open **Gameómetro · Growth** for observed registrations, verification actions and
rating commands. Check source/target health and the activation date before treating
an empty or zero value as no activity. The optional Keycloak/Prometheus overlay is
applied by every promotion while `PRIVATE_DEV_PRODUCT_GROWTH_ENABLED=true`; the private
Keycloak image compiles event metrics before optimized startup. The
[operator procedure](../../deploy/private-dev/README.md#separable-product-growth-rollout)
owns enabling, verification and disabling. Do not change public identity/verification
policy for these metrics.
No growth activity while idle is normal, and an email-verification event is not a new
registration. **Registered users** is the exact number of
[accounts that exist now](observability.md#registered-account-count). An error there means the
reader or the identity database is unavailable: rerun the
[reader provisioning](../../deploy/private-dev/README.md#metrics-dashboards) first. Organic
totals and lifetime milestones are unsupported; the dashboard states those limits.

Registration notices are window observations, sent by production only, with its alerts. No closing message is sent when
the window ends; several registrations can share one notice, and sparse/restarted
collection can miss one. The displayed count is an estimate, not an exact account
total. A passing TLS mock is not delivery evidence; the owner's contact-point test is. Ratings counters
only observe committed
commands; direct SQL fixtures are excluded, synthetic API callers are included. Use
the current active SQL total for inventory, never counter subtraction or a rolling
window for a lifetime milestone. The [durable follow-up proposal](observability.md#proposed-durable-notification-follow-up)
owns the remaining business-delivery semantics. No milestone notification is enabled.

## Product analytics (GA4)

Consent-gated Google Analytics 4 (#507,
[ADR-0038](../decisions/0038-measure-product-use-with-consent-gated-ga4.md)) is off in every
deployment until production configures a measurement ID. The application owns what it sends;
the property's own settings are owner operations that must match the decision before the ID is
configured:

1. Create one GA4 property for Gameómetro (time zone Europe/Madrid, currency EUR) with a
   single **Web** data stream for `https://gameometro.com`. Its **Measurement ID**
   (`G-…`) is public, not a secret.
2. In the data stream, turn **Enhanced measurement** off entirely. The application sends its
   own page views from route templates; enhanced measurement would add raw URLs, site search
   terms and outbound links.
3. **Data retention**: event data 14 months. **Data collection**: Google signals off.
   **Ads personalization**: off for every region. **Account data sharing settings**: all off.
4. In the account details, review and accept the **Data Processing Terms** and record the
   controller's contact. Confirm Google LLC's active
   [Data Privacy Framework](https://www.dataprivacyframework.gov/) certification.
5. Define the owner's address as **internal traffic** and set the *Internal Traffic* data
   filter to **Active**.
6. Register the event-scoped custom dimensions the application sends: `route`,
   `previous_route`, `authenticated`, `has_rating`, `action`, `mode`, `platform_count`,
   `step`, `count`, `state`, `period`, `direction`, `offset`, `list`, `position`,
   `filter`, `results` and `intent`. The
   [event dictionary](../../frontend/src/features/analytics/events.ts) owns their values.
7. Activate with a reviewed change that sets `APPLICATION_GA4_MEASUREMENT_ID` on the
   production `application` service and in the production runtime contract test, then
   upgrade. A malformed ID refuses startup. Check the public read
   (`/api/v1/web-analytics`), accept the notice in a clean browser profile and watch
   **Realtime**; page locations must show route templates only.

To stop measuring, remove the ID the same way: the notice, the footer control and every Google
request disappear, and the document policy closes again. Deleting collected data is a property
operation (data deletion request or property deletion). Review Q1–Q4 of the
[evaluation](../research/product-analytics.md#validation-and-stop-criteria) 6–8 weeks after
activation.

## Search-engine indexing

Only production is indexable: its Compose file sets `APPLICATION_SEARCH_INDEXING_ORIGIN`,
and every other deployment serves `Disallow: /` and no sitemap
([audit and design](../research/search-engine-discoverability.md)).

**Performed on production (#537).** Steps 1 to 3 are done on production. The baseline
observations of 2026-12-01 and 2026-12-15 are recorded in #649. Step 1 on `vgpdev` is not
recorded. After the upgrade that ships it:

1. Check `https://gameometro.com/robots.txt` (`/search`, `/auth/`, `/login` and the personal
   and administration APIs disallowed, one `Sitemap:` line) and `https://gameometro.com/sitemap.xml` (a sitemap index whose children list
   only `https://gameometro.com/` URLs, `platforms.xml` among them since #695). On `vgpdev`, `robots.txt` must be
   `Disallow: /`.
2. Verify the `gameometro.com` domain property in Google Search Console with a DNS TXT
   record. Bing Webmaster Tools can import it; that step is optional.
3. Submit `https://gameometro.com/sitemap.xml`. After the first crawl, review
   **Pages** (indexed versus excluded and why) and **Sitemaps** (read status,
   discovered URLs). Use URL inspection on one game page to compare crawled HTML with
   the rendered page; that comparison feeds the #537 rendering evaluation.
4. Record what was observed in #537. Do not claim coverage, ranking or Core Web Vitals
   results before Search Console reports them.

**Monthly reading.** Search Console's API does not expose the **Pages** totals (indexed,
not indexed and the reasons) or the crawl stats. The ChatGPT department reads them in the
Search Console interface during its first Sunday review of each month, and reports them
in that week's summary ([departments](../marketing/departments.md#routines)). The
strategist copies them into its report, and the
[monthly SEO audit](../../tools/seo-audit/README.md) uses them. The weekly visibility
report already covers search performance, the sitemap and Core Web Vitals field data.

## Weekly visibility report

Not yet proven over several weeks (#647). Once a week, the owner runs the
[visibility collector](../../tools/visibility-report/README.md), which owns its
prerequisites, settings and command, and asks an agent to apply the
`visibility-report` skill to the result. The report and its figures stay on the
workstation; only owner-approved proposals become issues. The
[growth and promotion roadmap](../marketing/roadmap.md#growth-expectations-and-review)
owns the review cadence.

## Log aggregation and search

Owner: [Log aggregation and exploration](../../deploy/private-dev/README.md#log-aggregation-and-exploration)
for rollout, disk checks, persistence, outage, rollback and narrowly targeted
history recovery; [observability](observability.md#private-dev-log-exploration) for
Explore queries and interpretation.

**Not exercised on `vgpdev` for #159.** The repository adds a disposable logging
smoke with known ECS events, exact label checks, authenticated Grafana queries and
recreation/outage checks. Passing it does not prove private-host delivery, security,
capacity or eventual retention deletion. Record host outcomes in
[#159](https://github.com/rubhern/videogame-platform/issues/159) before marking those
procedures proven; do not infer them from the existing metrics or deployment evidence.

Host acceptance remains: reviewed application recreation with its current immutable
digest, real correlated events searchable through the owner tunnel, bounded local
cache inspection, no public IPv4/IPv6 receiver/API, Loki history surviving recreation,
product readiness/reads during logging outage, and representative idle/load/disk
measurements plus eventual compactor deletion. Follow the linked procedure for disk
pressure or corrupt disposable history. Query absence alone is insufficient evidence
of physical deletion, and collector/UDP availability is insufficient evidence of
lossless collection. No audit-log, alerting, AI diagnostic or retained-trace capability
is claimed.

## Deploying an immutable digest

Owner: [Owner-triggered deployment](../../deploy/private-dev/README.md#owner-triggered-deployment)
and `deploy/private-dev/bin/deploy-private-dev`.

Proven: the command completed on `vgpdev` with a `success` evidence record for a
trusted `main` revision, and that deployment served the MVP acceptance in #45. Its
earlier runs recorded real failures at the smoke phase; each was diagnosed from the
smoke output and fixed forward (#144–#149, #170).

Before invoking it:

1. Choose a `main` revision whose required checks, image publication and scan/SBOM
   evidence you have reviewed. Take the digest from that publication; never from a tag.
2. Confirm the dependency stack, including the required catalogue-localizer, is healthy (`ps` above) and that nobody else is
   deploying. The command holds one host lock and refuses concurrency.
3. Know the current Flyway version and whether the new revision adds migrations. A
   migration failure leaves the previous application running; a smoke failure records
   `failure` even though the candidate may still answer.

The command records one JSON file per deployment under
`/var/lib/videogame-platform/dev/deployment-evidence/` and prints its path. That
file is the deployment record; do not summarize it elsewhere except as a link or the
outcome/phase pair in an issue comment.

A deployment is never a named release or product acceptance. The
[delivery lifecycle](delivery-lifecycle.md) owns release and acceptance records.

**Original path exercised on `vgpdev` for #160:** the
[owner-approved Actions promotion](../../deploy/private-dev/README.md#owner-approved-actions-promotion)
has a successful retained host receipt (`outcome=success`, `phase=complete`) in
[the original promotion run](https://github.com/rubhern/videogame-platform/actions/runs/37339424266).
That proves the previous promotion path, including its technical smoke. **Acceptance
of the refined single-dispatch flow remains pending**. Local doubles prove the new
discovery/refusal logic; they do not prove the changed environment configuration or
authorize a host change or deployment.

Before marking the refined flow proven, record the owner's implementation/host approval,
the saved reviewer-free, main-only environment policy with bypass disabled, exact
dispatch-SHA/run/attempt/digest derivation and tailnet restrictions, forced-command/forwarding denial,
pinned host-key verification, refusal of stale/mismatched CI and runtime evidence,
and one owner-dispatched promotion without input fields or a second approval, with
successful original host evidence and matching browser startup version/revision.
Check that dependency container identities
and configurations were not recreated by application promotion. Exercise lock contention
and the applicable failure/recovery path through the existing procedures, without
reverting an applied migration. Record outcomes in
the current delivery issue. #160 is closed; the localization lifecycle and its new
host acceptance are tracked in [#257](https://github.com/rubhern/videogame-platform/issues/257).
Its closure does not supply new runtime evidence. A failed or interrupted workflow requires inspecting
protected host logs/evidence before another owner action, even if the application answers.

## Catalogue synchronization

Owner: [Backend README](../../backend/README.md) for the command semantics,
[ADR-0017](../decisions/0017-discover-catalogue-members-automatically-from-igdb.md)
for reconciliation,
[`application.yaml`](../../backend/src/main/resources/application.yaml) for executable
policy defaults and bounds, `backend/.env.example` for local configuration and
[private-dev Compose](../../deploy/private-dev/compose.yaml) for private-dev settings. These are acquisition policies, not product/business invariants.

Post-MVP (#155, implemented and accepted in private dev): opt-in recurring near-term
and upcoming policies invoke the same UC-009 application path as the exceptional
`POST /actuator/cataloguesync`. `CATALOGUE_SYNC_SCHEDULING_ENABLED` defaults off in
`application.yaml`, independently of credentials. Public production turns it on with the
default policies and no cron override (#484). Local and private dev turn it on with only the
weekly upcoming policy: the near-term cron is `-`
([ADR-0037](../decisions/0037-align-local-and-private-dev-with-production.md)). The
[production upgrade](../../deploy/public-production/README.md#in-place-upgrade-of-the-installed-runtime)
owns that guard. Each policy accepts a six-field Spring cron; `-`
disables only that policy. Non-negative past/future day offsets derive an inclusive
window from one evaluation of the application clock in `Europe/Madrid`; neither the
host timezone nor the UTC provider date-query boundary changes this evaluation.
Cron changes take effect on application recreation. Since #450 the configured windows are only
the defaults of the four synchronization window settings an operator may override under
**Ajustes** ([product settings](#product-settings)); a changed window applies from the next
scheduled run. Invalid cron expressions, and windows outside their setting's range, are
configuration errors detected at startup.

Initial policy rationale: daily off-peak near-term refresh covers the weeks around today
that release exploration opens on. Weekly upcoming refresh covers
roughly six months ahead, keeping wider acquisition less frequent. The default start
times are staggered to reduce contention; the precise crons/offsets stay in
`application.yaml` and can be tuned after observing run duration and provider volume.
Their overlap is deliberate and uses stable-reference idempotence; distinct policy windows
are not merged. Repeated pending occurrences of the same policy coalesce into one slot,
and each successful run refreshes the coverage of its own window.

The widest future window among the policies not disabled with `-` (the upcoming policy's
180 days by default) is the configured forward acquisition horizon. Since #450 it no longer
bounds Destacados's monthly navigation: the months-forward setting does, and **Ajustes** warns
when Destacados, the calendar or Próximos destacados reach beyond the horizon. Check coverage
before claiming that a browsable month was actually acquired.

One dedicated scheduler thread serializes recurring work. If a long run delays the
other policy, its date window is evaluated at actual invocation. Missed occurrences
of a running policy and downtime are not reconstructed. #246 adds durable deferral of an
already-due window when UC-009 is occupied, with at most one slot per policy. Recorded
pending periodic work can drain after restart; historical work never starts at startup.
Terminal failures wait for the next cron, while an ownership-busy result keeps its slot;
see [historical coordination](#historical-synchronization).
All callers retain PostgreSQL active-provider ownership/fencing: contention with a
manual/repair run (or another instance) reports `SYNCHRONIZATION_ALREADY_RUNNING`
and does no provider work. Existing provider request paging, request timeouts and
bounded rate-aware retries remain unchanged;
total time/network/database work grows with Games in the configured window, while
memory stays bounded by page/aggregate size. Revisit cadence/windows if runs consume
an unacceptable part of their interval; historical maintenance remains in #246.

Coverage answers whether, and when, a release-date period was last scanned completely.
For example: has December 1997 ever been loaded? Read it with
`GET /actuator/cataloguecoverage?from=…&to=…`, which the
[backend README](../../backend/README.md#persistence-and-observability) documents.
[ADR-0017](../decisions/0017-discover-catalogue-members-automatically-from-igdb.md#coverage-and-freshness)
owns its semantics. A covered period with `failedGames` above zero was read completely, but
some Games kept their last valid state; look in that run's log for the reason. Investigate a
run that did not cover its window, such as `SYNCHRONIZATION_INTERRUPTED`, through the
retained run reports above. Judge a covered period's scan age against the decision at hand,
because no staleness threshold exists. An uncovered period is input for a deliberate
operator interval, never an automatic backfill.

Post-MVP (#247, implemented; awaiting owner review): the same evidence is readable without
SSH at `/administracion/catalogo`, reached from **Mi cuenta → Panel de administrador**
by a session signed in with the `catalogue-operator` role
([ADR-0028](../decisions/0028-authorize-catalogue-operators-with-a-bff-client-role.md)). It
shows the run in flight, flagged when it has stopped giving heartbeats, the last twenty
retained runs with their outcome code and counters, and coverage by decade, year and month
with each period's last complete scan. Its "recent" reading is a presentation policy of
seven days, not a threshold. The [private-dev runbook](../../deploy/private-dev/README.md#catalogue-operator-role)
owns how the role is configured, granted and revoked.

Post-MVP (#248, implemented; awaiting owner review): **Solicitar sincronización** on the
same page is the preferred ad-hoc path. The operator chooses an inclusive `from`–`to`
interval of at most 184 days between 1950 and 2099; the request answers once the run owns
the single synchronization, before any provider call, and the page then follows that run in
**Ejecución actual** and **Ejecuciones recientes**, reading the status every five seconds
until the run finishes. It is the ordinary UC-009 run: the same reconciliation, coverage,
progress logs and run report as every trigger, recorded under the `administration` trigger
meters. A run in flight from any trigger rejects the request with
`SYNCHRONIZATION_ALREADY_RUNNING` and starts nothing, so pause scheduling before planned
manual work; without provider credentials it is `SYNCHRONIZATION_DISABLED`. Nothing retries
automatically. The run executes on one background worker of the application instance that
accepted it: stopping or recreating the application interrupts it, and a run the stopping
application could not complete is recorded as abandoned by the next run start once its
heartbeat is older than `CATALOGUE_SYNC_ABANDON_RUN_AFTER`, as for the management command. Avoid recreating
the application while a requested run is in flight. Intervals longer than half a year belong
to several requests, one after another, until resumable backfill
([#246](https://github.com/rubhern/videogame-platform/issues/246)) exists.

Post-MVP (#246 spike; prepared, not yet proven on `vgpdev`): to measure one historical month
before that backfill is designed, the owner launches it with the
[historical synchronization pilot](../../deploy/private-dev/README.md#historical-synchronization-pilot).
It uses the management command below and leaves sanitized evidence; the
[research record](../research/historical-sync-pilot.md) owns how to read that evidence.

Post-MVP (#342, implemented; awaiting owner review): **Ejecución actual** can end the run in
flight, whatever started it: a scheduled, management or requested run.

- **Detener sincronización** is the normal action. After a confirmation it records a stop
  request on that run, by its identifier, and the panel reads *Detención solicitada* while
  the run continues. The worker stops at its next safe point, before its next provider page
  or Game. The provider call and Game write in progress finish first, bounded by the
  provider request timeout and retries and by the write transaction timeout. The run then
  appears in **Ejecuciones recientes** as *Detenida* (`SYNCHRONIZATION_STOPPED`, `partial` if
  it committed Games, otherwise `failed`). A run that reads its last page before a safe point
  keeps its ordinary result and notes that the stop came too late. Committed Games stay, no
  coverage is recorded for the interval, earlier coverage stays, nothing retries, and
  scheduling is unchanged. Request the interval again to cover it.
- **Abandonar ejecución** is the exceptional recovery for an orphaned run. It is offered only
  while the run is reported without recent heartbeats, older than
  `CATALOGUE_SYNC_ABANDON_RUN_AFTER`, typically after the application stopped mid-run.
  The server re-checks the heartbeat in the same statement that closes the run as
  *Abandonada por un operador* (`SYNCHRONIZATION_ABANDONED_BY_OPERATOR`) and frees ownership
  at once. A live worker's heartbeat wins: the answer is then `SYNCHRONIZATION_RUN_NOT_STALE`
  and the run keeps going, so stop it instead. A worker that resumes after an abandonment
  is refused at its next write, safe point or completion, records nothing more, and logs
  `SYNCHRONIZATION_OWNERSHIP_LOST`.

Neither action kills a process, interrupts a transaction or rolls back committed Games.
Before abandoning a run whose application is still up, check the application log for that
run's recent progress: a heartbeat older than the period means no page or Game finished in
that time, which a long provider outage with retries can also cause. A finished or replaced
run answers `SYNCHRONIZATION_RUN_FINISHED` or `SYNCHRONIZATION_RUN_NOT_FOUND` and changes
nothing. Without the product origin, the BFF or Keycloak, no break-glass equivalent
exists: an orphaned run is still taken over by the next run start once its heartbeat is
older than the period, the management command included.

The management command below stays the break-glass and diagnostic path: when the product
origin, the BFF session or Keycloak is unavailable, or when the blocking report is wanted
directly in the shell.

Runtime provider/trigger failure preserves last-valid Game state and stays outside
readiness and product reads. Inspect trigger outcome/duration and existing run/provider
counters via the [observability catalogue](observability.md); scheduled failure uses
`SYNCHRONIZATION_TRIGGER_FAILED`, while a returned report retains its existing stable
code. A terminal skipped trigger is visible in logs/meters even when no new durable run is
written; repeated ownership-busy admission is deferred rather than counted as a finished
scheduled trigger on every drain tick. The manual command remains available on private management for exceptional
recovery; pause scheduling before prolonged manual maintenance. The product API reaches
synchronization only through the operator's bounded request and the historical lifecycle,
which never hold a browser request open for provider work; no visitor request reaches it, and it is never a deployment prerequisite. Without
IGDB credentials UC-009 reports `SYNCHRONIZATION_DISABLED` and changes nothing.

Recurring catalogue synchronization has been exercised and accepted in private dev. 
Acceptance evidence is recorded in #155, not inferred from the
proven manual procedure below. After owner review and explicit deployment/host
authorization, enable scheduling in protected `runtime.env`, retaining secrets in
files; exercise both policies (temporarily shorten crons/windows if needed), observe
moving Madrid windows, successful/repeated idempotent results and a busy-run skip,
then verify readiness and release-exploration/search/game reads during a bounded provider
failure. Record evidence in #155 and restore the selected operational settings. To
recover, disable scheduling and recreate the same approved application digest; use
the exceptional manual command only as needed. Local/CI tests use fixtures/fakes and require no live credentials.

Local (proven): the `curl` commands in the backend README against `127.0.0.1:8081`,
with credentials only in the ignored `backend/.env`.

Private dev (proven on `vgpdev`; this is the source of the current `dev` catalogue):

1. Write the Twitch/IGDB client id and secret into the protected files
   `igdb-client-id` and `igdb-client-secret` under `PRIVATE_DEV_SECRETS_DIR`. Never
   place them in `runtime.env`, Compose metadata or a shell history.
2. Recreate the `application` container with the currently deployed digest. The
   entrypoint wrapper reads the two files once at start, so a running container keeps
   synchronization disabled until it is recreated.
3. Run the POST from inside the container, because the management port is
   container-internal and BusyBox `wget` is present for the health check:

   ```bash
   docker compose --env-file /etc/videogame-platform/dev/runtime.env \
     --file deploy/private-dev/compose.yaml --profile application \
     exec application wget -q -O - --header 'Content-Type: application/json' \
     --post-data '{"from":"<YYYY-MM-DD>","to":"<YYYY-MM-DD>"}' \
     http://127.0.0.1:8081/actuator/cataloguesync
   ```

   The call holds the session until the whole interval is reconciled; prefer a short
   interval per run. The same `exec` form with a plain `wget -q -O -` on the same URL
   reads the last run.
4. Verify the product afterwards through the private HTTPS origin (release exploration
   around today, search, one game page), as done for #45.
5. For exceptional manual-only operation, keep scheduling disabled. To disable all
   provider acquisition, empty both credential files and recreate the application.

Following a run: the POST blocks, so watch the application log from a second shell.
The same filter works for plain (local) and ECS JSON (private dev) lines:

```bash
docker compose --env-file /etc/videogame-platform/dev/runtime.env \
  --file deploy/private-dev/compose.yaml --profile application \
  logs --follow --since 5m application | grep 'Catalogue synchronization'
```

Locally, `docker compose logs --follow application | grep 'Catalogue synchronization'`
does the same. Expect `started`, then a `progress` line at least every minute, then one
`finished` line with the outcome, stable code, assessment and a `failures=stage/REASON=count`
tally.
`skipped` names `SYNCHRONIZATION_DISABLED` or `SYNCHRONIZATION_ALREADY_RUNNING`. A
`game failed` or `run failure` line names the stage and reason. A progress line with
rising counters means the run is advancing slowly. No progress line for more than about
two minutes and no `finished` line means one provider call or write is stuck beyond
its timeout and retries. The event model and levels are in
[observability](observability.md#application-logs). This procedure is verified by tests
and a local probe only; it is not yet proven on `vgpdev`. The
`catalogue.synchronization.*` meters remain the aggregate signal.

### When a synchronization needs an operator

Post-MVP (#246 spike follow-up; implemented, awaiting owner review). Every finished run keeps
its outcome, failed-Game count, failure tally and coverage. Its assessment,
[defined in observability](observability.md#correlation-logs-metrics-and-traces), adds only whether someone has to act:

| Assessment | What happened | Operator action |
|---|---|---|
| `clean` | Every Game succeeded | None |
| `data_quality` | The whole interval was read and covered; each failed Game failed with a known IGDB data inconsistency, such as a work the provider did not return or releases that repeat one another | None for the run. The Games keep their last valid state and are retried by the next run of that interval |
| `stopped` | An operator stopped it | None beyond the decision that caused it. The interval is not covered; request it again when wanted |
| `skipped` | Disabled, or another run owned the provider | None, unless credentials were expected |
| `attention` | Failed, interrupted before reading the whole interval, lost its ownership, or failed a Game for any other reason | Alerts. Read the tally and act on its reasons |

Intervene when the alert fires, and when the same interval fails the same Games with the
same data-quality reason on successive runs while its coverage stays old. Also intervene
when a data-quality reason appears that earlier runs never showed, or when a run's
data-quality failures are clearly out of line with comparable intervals: compare
`failed_games` with `data_quality_failed_games` on the synchronization dashboard and in the run
reports. These are review triggers, not thresholds: no evidence yet supports a percentage
that would mean a provider or importer problem. Review them when looking at the dashboard
after scheduled runs or a planned backfill, and open an issue for a recurring reason instead
of retrying blindly. Isolated data-quality failures in a covered interval need no action.

Featured releases (#151) rank each month by the IGDB Hypes signal that this same run
acquires with the existing Game request, together with first-release and distinct-product
evidence, for every Game it reconciles. Nothing
refreshes it between runs, so keep the current month's interval synchronized (for
example `from` the first and `to` the last day of the month) when Destacados should
reflect current attention. Signals older than `CATALOGUE_RELEASES_FRESHNESS_THRESHOLD`
make the selection stale: it stays served and says when attention was last observed.
The same run selects each Game's featured image from the artworks and screenshots of its
work request and its logo from one bounded logo lookup per page; nothing is fetched
between runs, and images are never downloaded. The finished line reports
`popularity[observed cleared unavailable]` and `media[images logos logos_unavailable]`;
a `page lookup unavailable` line names the provider failure of a logo lookup. Invalid
featured evidence keeps its last valid state; a valid missing/zero Hypes or missing first
release excludes a Game from ranking. The forward migration removes Visits data, so
re-synchronize the desired months after upgrading; it never converts Visits to Hypes.
Since #458 the same run also reads, once per provider page, each Game's Want to Play and Visits
and a derived product's parent signals (ADR-0041); a failed lookup is a `page lookup unavailable`
line with the `provider_attention` stage and keeps the last valid signals. Explicit repair does not
refresh them. After upgrading to that version, re-synchronize the months Destacados should rank, or
the new signals stay absent and the ranking rests on Hypes and editorial lists alone.
`catalogue.featured.selection{freshness="stale"}` or `{status="popularity_unavailable"}`
on reads means the next run should cover that period, and a high `lead_image="fallback"`
share means its Games have no usable artwork or screenshot yet. Explicit
current-release repair refreshes featured evidence with each Game but does not look up logos.

### Editorial anticipation lists

The annual list leads every general order, then the period list, then provider interest
(`UC-023`, [ADR-0057](../decisions/0057-rank-every-general-view-by-one-stored-editorial-order.md)).
Load or refresh the annual list first: the period prompt includes its games. Once a month, before the month starts and again when the press changes
its mind, open **Interés editorial** in `/administracion/catalogo`:

1. Choose the period (a calendar month by default, at most 92 days) and copy the prompt into a
   language model with web search.
2. Download the JSON file the model delivers and choose it under **Fichero** (or paste the answer
   when the model could not create a file), then **Previsualizar**. Nothing is stored yet.
3. Review the warnings. Use **Elegir juego** for an unmatched or ambiguous entry, for example a
   bundle that should score its main game, and **Excluir** for an entry that should not count. A
   date that differs from the catalogue is information only, and the catalogue keeps its date. A game
   that outranks one of the annual list stays below it anyway; if it deserves more, refresh the
   annual list.
4. **Cargar lista**. Loading the same period again replaces its list; that is how a correction is
   made. A list overlapping another period is refused until that list is deleted.

The period list changes weekly and monthly Destacados, Explorar's **Interés** order, the calendar's
day preview, Próximos destacados and Explorar catálogo shortly after loading, once the background step scores
its games. Deleting it returns its period to the provider signals
alone. No model or provider is called by the application.

For annual selections open **Interés editorial › Lo mejor del año**. Enter the year in
**Año de la lista** and choose **Ver año**. Check **Lista de [año]** before copying the
prompt. Preview and load the JSON as above. Refresh the same year to replace only its list.
Check the catalogue if a game is excluded or its confirmed date has changed. See the [annual decision](../decisions/0041-rank-release-attention-by-igdb-signals-and-an-editorial-list.md#annual-editorial-attention).

### Game of the Year editions

The public **GOTY** section shows what the operator loads
([`UC-029`](../architecture/application/mvp-use-cases.md#game-of-the-year-uc-029-post-mvp-615)).
Update it twice a year, when The Game Awards announces the nominees and after the ceremony:

1. Open **Interés editorial › GOTY** in `/administracion/catalogo`, choose the years and copy the
   prompt into a language model with web search. Check its answer against the official page.
2. Choose the JSON file under **Fichero** and select **Previsualizar**. Nothing is stored yet.
3. Correct any warning with **Elegir juego**, or leave the nominee with its title alone.
4. Select **Cargar edición**. Each year in the file replaces its own edition. To add the winner,
   load the same year again with `"winner": true` on one game.

`image` (`hero` or `card`) chooses between a game's two stored landscape images, and
`imagePosition` (0 to 100) keeps the subject in view when a narrow frame crops it. The change
shows on the next read. If a loaded edition is wrong, load it again or use **Eliminar**.

### Spanish games

**Videojuegos españoles** shows the games that a studio from Spain developed
([`UC-030` and `UC-031`](../architecture/application/mvp-use-cases.md#spanish-developed-games-uc-030-and-uc-031-post-mvp-614)).
IGDB lacks the country of most studios, so review it once a month and before promoting the section.
Open **Interés editorial › Videojuegos españoles** in `/administracion/catalogo`.

To correct a studio:

1. Search by name, or keep **Sin país**, which lists first the studios with the most interest.
2. Select **Ver y corregir** and compare **País según IGDB** with a reliable public source: the
   studio's own site, a press kit or specialised media.
3. Choose the country, write the justification, add the source and select **Corregir el país**. It
   applies to every game of the studio from the next read, and no synchronization changes it.
4. To undo it, select **Quitar la corrección y usar IGDB**.

Use a decision about one game only when its studios' countries cannot answer, such as a Spanish
division of an international company, or a Spanish studio that only made a conversion:

1. Select **Buscar un juego**, or **Revisar** on a game of a studio.
2. Choose **Incluir como videojuego español** or **Excluir como videojuego español**, with its
   justification and source.
3. **Automático** and **Volver a la clasificación automática** remove the decision.

The [coverage record](../research/spanish-games-coverage.md#proposed-initial-corrections) holds the first
corrections proposed, with their sources.

**Existing catalogue.** No separate backfill command exists. After the upgrade, the first
synchronization that reads its whole interval also reads the countries of the stored studios, up to
50,000 of them. Until then the section is empty. To fill it at once, request a short interval, such as today, in
**Ejecuciones**. Then check that **Pendientes de consultar en IGDB** is near zero. If it is not, look for the
`company countries refreshed` line of that run and request another one: it continues where the last one
ended. Countries are read again after 30 days.

**Order by interest.** Once or twice a year, load the list that orders the section. Open
**Interés editorial › Españoles del año**, check the year (the current one by default) and follow the
[annual procedure](#editorial-anticipation-lists). The scores compare Spanish games with one another.
Load **Lo mejor del año** first: the Spanish prompt includes its Spanish games. The preview names those the
file leaves out and marks a game that overtakes one of them. The Spanish list still decides this section, so
correct the file, or load it as it is when you agree with it.
**No consta como español** marks a game that will not count yet: select **Revisar origen**, check its
studios and include it, or correct its studio in **Videojuegos españoles**. The list applies at once
after that, without loading it again. Without a list for the year, the section uses the scores of **Lo
mejor del año** and then provider interest.

**Ranking minimums.** **Configuración › TOPómetro** has four values for the Spanish ranking: IGDB and
Gameómetro, for **TOPómetro español** and for **Mejores españoles del año**. They start at the general
defaults and changing them never affects the general rankings.

### Product settings

Owner: [ADR-0042](../decisions/0042-manage-approved-product-settings-in-postgresql.md) and
[`UC-024`](../architecture/application/mvp-use-cases.md#product-settings-uc-024-post-mvp-450);
Open **Configuración** in `/administracion/catalogo` with an operator session.
Choose **TOPómetro** for ranking minimums or **Ajustes** for other settings.
For an exception select a platform or genre, edit the desired source and choose
**Guardar mínimos específicos**. Clear that field and save to remove the exception.
Check the entry rule on the corresponding public ranking. The lowest applicable minimum wins.

For base settings follow these steps.

1. Change the values, or **Restaurar por defecto** for a value an operator set, then **Guardar
   cambios**. Every change in one save applies, or none does. A warning that another change came
   first means the page has read the current values again: review them and save again.
2. Read the coverage notice under **Sincronización programada**. When Destacados, the calendar or
   Próximos destacados reach beyond the scheduled acquisition, either widen the weekly days
   forward (applied at the next scheduled run) or request a synchronization of that interval in
   **Ejecuciones**. Showing a period never acquires it.
3. Public pages use the new values from their next request; there is no restart. Each accepted
   save logs `Product settings changed` with the revision and the changed key families.
4. The exception is every **Interés** order, Destacados included, which is stored. After an
   interest weight changes, the application logs `Release attention scale replaced` and scores the
   catalogue again in the background, without IGDB. Until it finishes, the order mixes games
   scored with the old and the new weights. This query, read-only, counts the games left:

   ```sql
   SELECT count(*) FROM catalogue.platform_game_presentation_revision
   WHERE scale_revision < (SELECT revision FROM catalogue.attention_scale);
   ```

   The same step picks up the games whose signals a synchronization or an editorial list changed.
   The views of **Videojuegos españoles** are computed on each request and never wait for it. The
   calendar's colours read the same stored values, so they change with the order (`ATT-011`).

Recovery: **Restaurar por defecto** for one value. If a stored value no longer fits a later
release, the page labels it as not valid and the default already applies. To return every
setting to its default without the page, delete the overrides with the migration role:
`DELETE FROM catalogue.product_setting;`. The audit in `catalogue.product_setting_change` keeps
the history, and backups carry both tables with the rest of the catalogue schema.


The same Game request also acquires the summary, developer and publisher credits, genres and
game modes that the game page serves (#233). A valid answer replaces them, including clearing
what the provider no longer states; `details[unavailable]` on the finished line counts Games
that kept their last valid details because that metadata was invalid. Existing Games gain
these details only when a run or repair reconciles them again.

The same Game request also acquires the IGDB player score and its rating count (#255
phase 1 acquisition; phase 2 discovery presentation). The finished line's
`player_score[observed absent unavailable created updated removed unchanged]` group
reports what each run did:
- The first three count committed Games with a usable score, with a valid answer
  stating none or zero ratings, and that kept their last valid score because the
  answer was invalid or had no attribution page.
- The other four say what those writes did to stored usable scores.
- `player_score_invalid` mapping failures name the invalid answers.

There is no score backfill, expiry or vote threshold. A Game gains or refreshes its score
only when something reconciles it again:
- the scheduled near-term and upcoming windows refresh the Games those windows select;
- a manual interval refreshes the Games with a release date in it;
- the explicit current-release repair below can refetch every known Game under its
  existing approval rules.

Games outside those paths keep no score state, which Grafana reports as never checked
rather than as missing scores.

To check acquisition, open the synchronization dashboard's **IGDB player scores** row:
- After a run, its point in *Player-score results per run* should match the finished line.
- Normal re-runs are mostly *unchanged*. A burst of *removed* or *updated* scores, any
  *discarded* answers, or nonzero *Invalid score answers* deserves a look at the run's
  log and mapping failures.
- *Never checked* and the *30+ days* check-age band show how much of the catalogue the
  current windows leave untouched. That is expected for older Games and is never a
  reason to hide a score.

PostgreSQL allows one active run; an abandoned
worker is fenced after `CATALOGUE_SYNC_ABANDON_RUN_AFTER`, by the next run start or an
operator's abandonment, before a successor can write. Provider failure never deletes local Games, Releases or covers; the previous
valid publication keeps serving.


## Weekly and monthly social carousels

The tool stays available for weeks and months, but it has no weekly use: the weekly carousel
was retired on 2026-12-28. Use it for the monthly carousel and for approved specials, as
[departments](../marketing/departments.md#carousels) sets out.

Gameómetro prepares a snapshot from the same public selection as Destacados. The browser
loads the images from IGDB's CDN. Scheduling and publication stay outside Gameómetro.

1. As a catalogue operator, open **Redes sociales** in `/administracion/catalogo`.
   The default is the current week. For the monthly carousel, choose **Mes** and **Mes siguiente**
   from the current period. Check the displayed month and year, especially in December.
2. Select **Instagram** or **X**. Review the dates, artwork and ordering. The slides follow
   Destacados rank. The caption lists day-precision releases in calendar order. An empty
   period produces no export.
3. Write a short **Entradilla** following the [brand voice guide](../marketing/brand-voice.md).
   Each network keeps its own draft until you change periods or leave the page. X counts the
   link at its shortened length and drops whole lines from the end if necessary. Check the
   number included and shorten the opening if needed. An invalid X draft cannot be copied or shared.
4. Use **Descargar todas**, individual **Descargar** buttons or **Compartir imágenes** on
   supported devices. Keep the numbered PNGs together by period and network. Instagram gets
   the complete set. X gets up to four images, starting with the cover.
5. Use **Copiar texto**. Instagram relies on the profile link. The X link includes the
   selected period and [campaign](../marketing/utm-convention.md#links-to-copy).
   In the external scheduler, attach the corresponding images in order, paste the text and
   select the intended publication time in Europe/Madrid. Recheck dates and the preview
   before publication. A scheduled post does not track later catalogue changes.

Each slide credits **Datos e imágenes: IGDB**.
[ADR-0001](../decisions/0001-reference-igdb-cover-images.md#amendment-2026-12-07)
records that decision and when to reopen it. If a slide shows the product fallback instead of
the game's image, IGDB's CDN did not answer the browser's cross-origin request. Reload the
page, and post that slide only if the fallback is acceptable. The
[frontend design guidelines](frontend-design.md#catalogue-administration) own the slide
composition.

## Current provider-release repair

**Disposable-copy evidence (2026-10-02, #212):** the packaged candidate reconciled complete
IGDB aggregates for Young Suns, Ace Combat 8 and Rushcremental in a PostgreSQL 18 copy of
12,764 stored releases. Young Suns changed from eight to six current releases: absent
references `957758` and `957760` were removed, and public detail no longer exposed them.
Ace Combat 8 kept all six Full/Advance Access references; Rushcremental kept all six
Beta/Full references. Previews changed neither serving state nor validators. Repeating
each repair changed zero Games/releases and preserved the revision; eligibility stayed
unchanged in all three examples. The source catalogue was read only. The copy was restored
from its dump during the exercise. This proves bounded complete-Game repair, not a completed
full-catalogue or persistent private-dev cleanup.

The [repair tool](../../scripts/repair-release-stages.py) retains its existing filename and
private `releasestagerepair` command, but now uses complete Game reconciliation for both stage
and obsolete-reference repair. It also recomputes provider-only review under the
[domain rule](../architecture/domain/mvp-domain-model.md#boundaries-and-concepts), so known-stage
Games with stale review requirements are included. Use a fresh checkpoint after a policy
correction; a completed older checkpoint does not revisit Games. Validate preview, apply and
second-run idempotence on a disposable database before seeking approval for persistent apply.
Check that unambiguous review requirements clear while Unknown/conflicting evidence remains
protected. No Flyway data migration or direct SQL clearing is needed. Keep credentials in the
protected application environment,
never CLI arguments or reports. Use loopback management; forward private-dev management
locally when applicable. Persistent apply requires explicit owner approval after reviewing
the candidate, preview and recovery plan. The applied stage migration remains unchanged.

```bash
# Report only: date windows are planned; known Games are completely refetched and previewed.
python3 scripts/repair-release-stages.py \
  --management-url http://127.0.0.1:8081 --from 2024-01-01 --to 2026-12-31

# Apply only to the intended approved target; choose a protected checkpoint location.
python3 scripts/repair-release-stages.py \
  --management-url http://127.0.0.1:8081 --from 2024-01-01 --to 2026-12-31 \
  --apply --checkpoint /tmp/current-release-repair.json
```

Dates scope ordinary discovery replay; they do not restrict the subsequent known-Game
repair. Windows default to seven days (maximum 31), Game batches to ten (maximum 100).
The tool then keyset-pages every known typed IGDB Game, including Games with known stages,
undated releases, or no release remaining in a discovery window. Total work grows with all
known Games; each repair batch normally uses two provider requests, and a Game the batch cannot
deliver two more of its own, with configured bounded retries and release overflow checks. Provider calls happen outside write transactions.
The indexed cursor orders by internal Game ID; memory follows batch size plus the configured
per-Game release bound. No provider vocabulary, inferred stale tuple or direct SQL write
exists in the tool.

Each known Game delegates to ordinary synchronization's validation and atomic
create/update/delete transaction. Missing typed release references are removed only when
the complete aggregate is valid and the current evidence is owned exclusively by the IGDB
Release Date boundary. Local/curated, official, unreferenced and other-provider evidence is
preserved. Verified conflicting returned evidence retains its identity and value. Stage,
date/lifecycle, review and verification follow the normal reconciliation rules; stage has
no new eligibility policy. Content removal advances the existing revision and public
validators. Dry-run exercises these exact writes and constraints in a rolled-back
transaction, emits no listing event and changes neither catalogue, revision nor run history.
Its counters are predicted changes, not applied changes.

A failed/partial/skipped window or Game batch stops without advancing that checkpoint
cursor. Successful Games already committed remain valid; replay reconciles them idempotently
while the failing Game preserves its entire last valid state. Unavailable or invalid provider
evidence is not guessed or deleted. Fix/retry the failure rather than skipping its checkpoint.
The command is absent from the browser/product port and rejects cross-site writes.

Initial/final summaries count current Unknown releases, references eligible for inspection
(`repairableUnknown` is not a promise of supported stage evidence), evidence without supported
references, and known Games. Batch reports contain normal reconciliation counters, including
`deletedReleases`, and the outcome. Reports written before this counter existed read it as
zero; malformed existing fields remain errors. A complete checkpoint performs summaries only; use a fresh
checkpoint to revisit later provider changes. Checkpoints bind the target/options and algorithm
version; old stage-only checkpoints are rejected and require a fresh checkpoint. Files contain
no credentials and are written atomically with private permissions. Keep them outside `/tmp`
when restart durability matters.

The deterministic tool tests are `python3 scripts/test-repair-release-stages.py`; focused
backend tests cover completeness, ownership, same-reference identity, per-Game rollback,
idempotence, public evidence/eligibility and private management boundaries. The
[migration policy](database-migrations.md) owns deployment compatibility. Rolling back only
the application cannot restore deleted provider records; in private dev, which keeps no
backup, a resynchronization reacquires them ([private-dev recovery](#private-dev-recovery)).

## Private-dev recovery

Owner: [Rollback and host-loss recovery](../../deploy/private-dev/README.md#rollback-and-host-loss-recovery).

Private dev keeps no backup since 2026-11-09
([ADR-0037](../decisions/0037-align-local-and-private-dev-with-production.md)); backups,
restore and their rehearsals exist only in
[public production](../../deploy/public-production/README.md#paired-backup-and-recovery-candidate).
The retired private-dev backup, isolated restore and rollback assessment were proven on
2026-09-19 (#44, PR #166); that evidence no longer describes a current procedure.

Rollback versus forward fix: an applied migration is never reverted. Redeploy an older
digest only while it is schema-compatible; otherwise fix forward on `main`. Every real
`vgpdev` recovery so far was a forward fix (#144–#149, #166, #170); redeploying an older
digest as a rollback has **not** been exercised.

Host loss: rebuild the [host foundation](../../deploy/private-dev/README.md#host-foundation),
deploy the last-good digest, re-provision the smoke account and identity configuration, and
resynchronize the catalogue. Accounts and ratings are lost. **Not exercised.**

## Secret rotation

**Not exercised.** No credential, client secret, Keycloak admin password, IGDB
credential has been rotated on `vgpdev` since creation. The
[platform design](../architecture/deployment/mvp-platform-and-delivery.md#private-dev-runtime-boundary)
states the constraint (replacing a file does not rotate an already-created PostgreSQL
role or imported Keycloak client; the owning service state and the file must change
as one reviewed operation), but there is no proven sequence. Do not improvise one
during an incident: open an issue, rehearse on a disposable local stack first,
and add the procedure here after it has run.

## Incident handling

Follow detect → contain → restore valid state → verify → record cause and follow-up.
The platform design's failure table defines the required behaviour; this section
records what has actually happened and what to collect.

Contain means stop making things worse: do not revert a migration, never run
`flyway clean` or a reset against `dev`, never delete and recreate a product user
(`sub` is identity), never publish a management, database or telemetry port, never
enable Tailscale Funnel or router forwarding, and never paste a secret into a log,
issue or chat.

| Symptom | Seen | Contain and restore | Evidence to collect |
|---|---|---|---|
| Deployment records `failure` at a smoke phase while the candidate answers | Yes: CSRF logout `403` behind Tailscale Serve (PR #170); OIDC profile and metric-order failures (#146–#149) | Leave the previous or candidate container as is; compare migration versions; fix forward on `main` and redeploy. | Evidence JSON (phase, completed checks), smoke output with Problem Details, `docker compose logs application`, correlation id |
| Deployment stops at the migration phase | Not yet on `vgpdev` | Nothing was activated. Diagnose from the migration actor output; fix forward. Never edit an applied migration. | Migration actor output, current `flyway_schema_history` version |
| Releases page shows `CATALOGUE_NOT_READY` | Expected after a clean deploy without a sync | Not an incident; run a synchronization when catalogue data is wanted. | `GET /api/v1/releases` response |
| Synchronization reports failure or partial success | Not yet on `vgpdev` | Local reads keep serving the previous publication. Read the last run, fix credentials or wait out the provider, rerun the same interval (idempotent). | Last-run report, `catalogue.synchronization.*` meters, application log outcome code |
| Login loops locally after a fresh `.env` | Yes, locally | Documented in [local setup](local-setup.md#disposable-reset). | `local-dependencies.sh verify` output |
| Production regression found after a release was reported successful | Not yet | Assess a [release rollback](#production-release-rollback); roll back only on `ALLOW` and an owner decision, otherwise fix forward. | Assessment JSON, rollback journal, both SHAs and digests, time of first symptom |
| Host unreachable or storage lost | Not yet | [Private-dev recovery](#private-dev-recovery): rebuild and redeploy; data is not recovered. | Host and disk state, last-good digest |

Record: for a deployment, the JSON evidence file; for a recovery or acceptance, an
issue comment in the form used on #44 and #45 (what was proven, the
digest, migration version and outcome, and the explicit evidence limitation). Open a
follow-up issue when a cause remains unresolved or corrective work is still needed.

## Password-recovery mail

Owner: [private-dev README](../../deploy/private-dev/README.md#password-recovery-mail-sink).
**Local and disposable-gate evidence, 2026-10-14 (#273):** Keycloak sends through
Mailpit; request, single-use link, successful reset and sign-in, reused, expired and
tampered links, unknown usernames and email addresses, and the existing-realm
configuration command are proven in the real identity gate. The workstation
`configure-mail`/`verify` path on an existing local realm
([local setup](local-setup.md#password-recovery-and-mailpit)), and the rollout, live
validation, end-to-end reset through the owner tunnel and reboot persistence on
`vgpdev` are **not exercised**; record their first run in #273.

## Google and Microsoft sign-in

Owners: the [public-production README](../../deploy/public-production/README.md#google-and-microsoft-sign-in-548)
for enabling, rotating and disabling on the production host, the
[private-dev README](../../deploy/private-dev/README.md#google-and-microsoft-sign-in) and
[local setup](local-setup.md#google-and-microsoft-sign-in).
**Disposable-gate evidence only, 2026-11-14 (#548):** `validate-social-sign-in.sh` proves the
reviewed flow on stand-in OIDC providers. Real Google and Microsoft registrations, sign-in on
`vgpdev` and in production are **not exercised**; record their first run in #548.

| Symptom | Contain and restore |
|---|---|
| A provider is down or refuses | The sign-in page reports it in Spanish and email and password keep working. Wait; nothing to change |
| A provider secret leaked or expired | Revoke or create it at the provider, replace the owner file and apply again |
| A provider must stop at once | `--disable` (production) or the matching local/private-dev command; linked identities stay |
| A person lost their Google or Microsoft account | They recover access with password recovery for the account's email; the link stays until an operator removes it through the Admin API on request |
| A person asks to unlink a provider | Remove that federated identity through the Admin API only if the account keeps a password or another provider |

## Visitor feedback mail

Use one synthetic message with a unique marker and no personal information. In
local packaged and private-dev environments, inspect the existing owner-only
Mailpit UI. For an authorized
[production activation](../../deploy/public-production/README.md#feedback-receiving-channel),
verify the marked message in the configured inbox, check sender and content, and
remove the test copy. Exercise refusal or interruption in a disposable environment
and verify the form retains the draft without reporting success.

For a failed or ambiguous send, use the route, correlation ID and stable error
code in the application request telemetry. In production, the
[log exploration](observability.md#production-log-exploration) queries tell a disabled
channel from a relay refusal. Check the configured channel, relay
quota and SMTP connectivity without logging SMTP exchanges, addresses or message
content. A relay acceptance only confirms handoff. Check the relay's delivery or
bounce evidence and the mailbox before retrying an ambiguous smoke test. Review
and minimize real correspondence according to the
[processing record](data-protection.md).

## Written reviews (#541)

**Something waits.** Open **Administración del catálogo → Comunidad → Reseñas** as a
catalogue operator. The queue shows what waits, oldest first; the email only announces it.

**Take a review down now.** Choose **Publicadas**, find the review and hide it with a reason. It leaves the
public page on the next read. **Rechazadas y ocultas** lists it, and **Volver a mostrar** restores it.

**No email arrives.** Notices use the [feedback mail channel](#visitor-feedback-mail) and
do not exist while it is disabled. A refused send is retried every five minutes and logged
without the text. The queue does not depend on mail, so check it directly meanwhile.

## Personal-data requests and account revocation

**#274 locally prepared, pending owner review and CI:** the
[approved design and evidence boundary](data-protection.md#local-implementation-and-acceptance)
now have administrative implementations and draft product review pages. Existing
private-dev erasure/replay behavior remains available. Production cleanup execution
requires the [#275 deny/drain adapter](../../deploy/public-production/README.md#identity-maintenance),
its real-host drain acceptance (#276) and protected archive/proof/holds stores; no real
timer is installed. Real-VPS/cloud-only qualification remains #276 under the superseding
[storage decision](../architecture/deployment/mvp-platform-and-delivery.md#independent-secrets-data-and-recovery);
Lenovo is no longer mandatory. No host changes
or legal publication are authorized by local success.

Policy: the [data-protection procedure](data-protection.md#rights-request-procedure)
owns request verification, deadlines, recipients and legal limitations. The
[platform design](../architecture/deployment/mvp-platform-and-delivery.md#account-revocation-and-the-management-interface)
and [ADR-0027](../decisions/0027-revoke-and-end-bff-sessions-in-the-application.md)
own the revocation boundary. `deploy/private-dev/bin/personal-data` acts on one runtime; `personal-data-ledger`
runs on the owner's workstation and owns the ledger. The
[private-dev procedure](../../deploy/private-dev/README.md#personal-data-requests)
gives the exact host command. **Disposable-gate evidence only (#274):**
`scripts/validate-personal-data.sh` proves every path below with synthetic accounts;
it is **not exercised** on `vgpdev`.

Before acting, verify the requester with a fresh check of account control under the
[rights procedure](data-protection.md#rights-request-procedure); a matching sender
header alone is insufficient. The owner finds the Keycloak user ID in the Admin Console.
Never act on an identifier supplied by the requester, and give each request an opaque
reference (for example `REQ-2026-0001`), never an address or a name. Reply within one
month.

### The deletion ledger

An append-only file kept in two private copies (`0700` directory, `0600` file, both
refused otherwise), never on the host: the working copy on the owner's workstation
(`--ledger`) and one on storage independent of it (`--ledger-copy`), such as the owner's
drive that already holds the off-host backup copies and the backup key material. Each
line records an identifier, a step outcome or a time; no address, name, rating value or
reason.

`erase` and `retry` refuse to run without both copies, and every record, the request
first, is written and fsynced to both before the step it announces starts. So no
erasure can begin, and no step can run, unless its record would survive the loss of
either the workstation or the host. When an append was interrupted between the copies,
the next run completes the shorter one from the longer; copies that differ in any other
way stop every command until the owner compares them. A lost copy is rebuilt from the
other the same way. Never edit either by hand. Keep each entry at least 35 days after
completion, while any backup could restore the erased data; an incomplete entry is never
removed.

### Export (access and portability)

```bash
personal-data-ledger --ledger <ledger> --host-command "<host command>" \
  export --request <reference> --keycloak-user-id <id> --output <private-dir>/export-<reference>.json
```

The JSON holds the Keycloak profile (with any names stored before they stopped being
collected), the account's current Keycloak sessions with their start, last access and
IP address, the Google or Microsoft sign-in linked to the account with the identifiers that
provider gave it (#548), every rating with its game, title, value and times, and the preferred
platforms (#295) with whether a choice was ever made. It is written once
as `0600` and never overwritten; nothing is stored on the host. Send it only to the
account's verified address, then delete the file. An export creates no ledger entry.

### Erasure

```bash
personal-data-ledger --ledger <ledger> --host-command "<host command>" \
  erase --request <reference> --keycloak-user-id <id>
```

The request is recorded before the first change, then each step in order, every one
recorded and safe to repeat: **revoke** (disable the Keycloak account, end its
Keycloak sessions, revoke its BFF sessions, repeat expecting zero), **delete-ratings**
(which also deletes the preferred platforms, #295, under its existing recorded name),
**delete-identity** and **verify** (no account, Keycloak session, rating, preferred
platform or BFF session left). Live statistics read current ratings. The shared operational deletion adapter also
replaces the persisted Catalogue community-score projection under Ratings' per-game
lock in the same bounded transaction, including during restore replay. It removes a
projection with no remaining votes. Existing public cache revalidation limits still apply. A step refuses to run out of order.

On any failure the entry stays incomplete and the account stays disabled once
revocation has run, so a half-erased account cannot act. Fix the cause and run
`personal-data-ledger … retry`, which repeats every step of every incomplete entry. A
failed BFF revocation (`HTTP 503`, no response) means the guarantee is missing: restart
the application, which discards every in-memory session, then retry. `status` lists
entries by reference and Keycloak user ID only.

### Restriction without erasure

To restrict or object (D10), disable the account in the Admin Console and sign it out
(**Sessions → Sign out**), then revoke its BFF sessions inside the application
container, because the management port is container-internal:

```bash
docker compose --env-file /etc/videogame-platform/dev/runtime.env \
  --file deploy/private-dev/compose.yaml --profile application \
  exec application wget -q -O - --header 'Content-Type: application/json' \
  --post-data '{"userId":"<UserId>"}' \
  http://127.0.0.1:8081/actuator/sessionrevocation
```

Take the `UserId` from `personal-data … identify --keycloak-user-id <id>`, which derives
it from the exact issuer the application runs with. `200 {"revokedSessions":N}` then a
repeat answering `0` completes it; `400 INVALID_USER_ID` means a wrong value; a `503` or
any doubt means restart the application. Re-enabling later needs nothing in the
application.

### Restore replay before reopening

A restored backup can predate erasures. The replay starts only the restored Keycloak,
refuses while the application runs, reapplies every entry, not only those after the
recovery point, verifies each one and records a receipt with the ledger's SHA-256. It
stops without changes if the target derives a different `UserId`, which means the
issuer changed. Two paths run it:

- Production recovery replays as part of a restore; the
  [production recovery commands](../../deploy/public-production/README.md#paired-backup-and-recovery-candidate)
  own it.
- From the workstation, against a restored runtime whose Keycloak already runs:
  `personal-data-ledger … --host-command "<restored runtime host command>" replay
  --receipt <private-dir>/replay-<runtime>-<date>.json`.

Private dev keeps no backup, so it never needs a replay.

Start the application only after a verified replay. An entry still incomplete in the
ledger is then finished with `retry` against the live runtime.

## Not covered

Real owner Telegram delivery remains unverified; use the [reviewed procedure](#telegram-delivery)
after explicit authorization. Independent host-loss notification is not implemented.

Public production, high availability, staging, automatic rollback,
OS and Docker update cadence, pinned-image refresh, disk pruning and hardware
monitoring cadence. The
[infrastructure review](../research/mvp-closeout-review/infrastructure-review.md)
lists these as proposals; none has an exercised procedure yet.

## Catalogue localization

**Local implementation evidence, 2026-10-04 (#235):** real IGDB sample inference with
both approved OPUS candidates, PostgreSQL source/derived persistence, idempotency,
claim fencing, last-valid preservation, bounded/restartable backfill, timeout/invalid
output and PostgreSQL-only Spanish HTTP responses. The owner reports that the model
selection already exists on `vgpdev` and that the helper was temporarily removed
during #160 preparation. The required base-runtime migration, promotion with unchanged
helper identity and reboot persistence in #257 are **not exercised** by this change.
Earlier issue closure is not evidence for this new lifecycle; shared-host resources
and translation quality have not been remeasured here.
[ADR-0022](../decisions/0022-localize-catalogue-content-during-acquisition.md) owns the
comparison evidence and resource extrapolation. [Backend README](../../backend/README.md#catalogue-translation-runtime-and-models)
owns model/runtime installation; [private-dev README](../../deploy/private-dev/README.md#catalogue-localization-helper)
owns the single standard-runtime migration and helper activation/update/rollback.

Normal synchronization commits provider source first, then attempts localization
through the narrow acquisition boundary. Known taxonomy references receive curated
Spanish labels without inference. Unknown taxonomy sources and English IGDB summaries
reuse an unchanged normalized fingerprint or request translation. Failed translation
never fails an otherwise valid Game. Source and provenance remain local; last-valid
Spanish content is retained and explicitly marked when its source changed. Editorial
and other-source summaries are outside enrichment ownership.

Use [Traducciones](#translation-administration-acceptance) for operator-controlled
execution. For a capped diagnostic pass on a local backend or through an existing
private management tunnel, use the bounded management command:

```bash
python3 scripts/localize-catalogue.py \
  --checkpoint .local-secrets/catalogue-localization-checkpoint.json \
  --batch-size 10 --max-batches 100
```

Use `--url` for the existing management forwarding procedure. Private dev keeps
Actuator container-internal; use the same management tunnel/container namespace as
current-release repair. A POST to `/actuator/cataloguelocalize` accepts `afterKind`,
`afterId` and `limit` (1–100); omitted cursor begins a fresh sweep. It returns the last
cursor, inspection/outcome counts and `completed`. The CLI saves acknowledged cursors
atomically, stops at its batch budget or first failed/busy batch and resumes with the
same checkpoint. Checkpoints bind the target URL and format; a different target
requires a fresh checkpoint. Interrupted requests replay safely. Failed batches retain their
original cursor, so successes are skipped on retry. A completed checkpoint stays
completed; start a fresh checkpoint for later source changes. No provider request,
scheduler, broker or complete-catalogue load occurs. A sweep's total database work
scales with visited targets; application memory stays proportional to the batch.

Inspect `catalogue.localization.*` and application/helper logs. A timeout is ambiguous:
the helper may still be computing, so its database reservation survives for up to five
minutes. Other failed/invalid work releases its reservation for retry; a crashed worker
is also recoverable after expiry. An expired worker cannot overwrite a successor.
The current source is rechecked under the publication/target locks before publication.

For source-preserving diagnosis, inspect a bounded set of pending rows rather than
printing the full catalogue or raw provider payloads:

```sql
SELECT g.game_id, catalogue.spanish_source_fingerprint(g.summary_text) AS source_fingerprint,
       l.fingerprint IS NOT NULL AS last_valid_retained, t.claimed_until, t.translated_at
FROM catalogue.game_snapshot g
LEFT JOIN catalogue.game_summary_translation l ON l.game_id=g.game_id
LEFT JOIN catalogue.content_translation t
  ON t.fingerprint=catalogue.spanish_source_fingerprint(g.summary_text)
WHERE g.summary_kind='sourced' AND g.summary_language='en'
  AND g.summary_source_kind='external_provider' AND g.summary_source_name='IGDB'
  AND l.fingerprint IS DISTINCT FROM catalogue.spanish_source_fingerprint(g.summary_text)
ORDER BY g.game_id LIMIT 50;
```

A missing helper, bad model/tokenizer checksum, wrong non-root mount permissions,
invalid output or an exceeded source/output/token bound preserves the source and
last-valid content. Correct the configuration/model and replay; do not erase catalogue
state to clear a translation error. A source beyond the runtime's explicit bound is
preserved without truncation and needs operator investigation. Successful translations
persist across model/runtime restarts and upgrades.

Before owner acceptance of the new lifecycle on `vgpdev`:

1. Keep the already installed model selected; promotion
   [reconciles the helper](../../deploy/private-dev/README.md#runtime-or-model-changes).
   Verify the manifest/licence and run a small
   representative backfill using actual local source. Review short/long translations,
   proper nouns and game terminology; accept or reject the quality limitation.
2. Measure inference and end-to-end batch throughput with the application, PostgreSQL,
   identity and telemetry running. Capture steady/peak RSS and CPU, verify limits and
   estimate historical backfill duration from that host's observed sample distribution.
   `tools/catalogue-localization/measure.py --model <dir> --samples <IGDB-json> --output <ignored-path>`
   repeats the bounded native model comparison; arrays are capped at 20 samples.
3. Interrupt/resume the same checkpoint and repeat a completed-content sweep; unchanged
   content must consume no new inference. Change a controlled source in a disposable
   copy, confirm refresh, and stop the helper to verify last-valid/new-source behavior.
4. With the helper stopped, read translated game details through the private browser
   HTTP boundary and verify source attribution, last-valid status and cache validators.
5. Capture IDs/image/configuration for all persistent services, dispatch a normal
   application promotion of a revision that does not change the helper and confirm only
   the application changed. Verify the internal endpoint remains present, then confirm
   localizer recovery after an owner-approved host reboot. A helper that is still
   missing or unhealthy after reconciliation must fail the promotion before
   migration/activation; it must not block existing reads.
6. Record the new lifecycle evidence on #257, linking earlier #235/#160 evidence
   where relevant. Full affected-area CI, owner diff review and private-host
   acceptance remain gates before closing this follow-up.

### Translation administration acceptance

**Prepared for #448.** Owner review, affected-area CI and separately authorized
target acceptance remain pending. Complete the
[#452 localization and Grafana checklist](#private-production-localization-and-grafana-stabilization)
first. Use its reviewed runtime, verified fresh off-host PostgreSQL and Keycloak
backup, helper/model readiness, bounded soak, resource headroom and restart
evidence. If the installed target already went through the transition, verify its
evidence and current state before the run. Keep the management port private.

1. Sign in with the catalogue operator role and open
   `/administracion/catalogo?tab=traducciones`. Record the timestamp and before
   coverage for summaries, genres and game modes. Compare the counts with the
   [Grafana coverage contract](observability.md#catalogue-localization), allowing
   for acquisition and the coverage cache. Confirm no other synchronization,
   management backfill or pending helper lease is active. Pick a window without
   scheduled acquisition and agree a monitoring window and stop criteria.
2. In a disposable or authorized target, use **Ejecutar traducciones pendientes**
   and confirm. Record the execution ID and verify progress across a reload.
   Use **Detener traducciones** after one or more batches. Observe **Detenida**
   with its saved counts and cursor, then explicitly **Reanudar traducciones**.
   A stopped or restarted application never starts a translation pass on its
   own. After an abrupt loss, allow up to six minutes for the checkpoint lease
   to expire before resuming. A helper request with an ambiguous timeout can
   also leave a separate five-minute source reservation.
3. For the authorized full pass, monitor batch outcomes, throughput, localizer
   CPU, anonymous/peak memory, OOM/restart events, Grafana and product readiness.
   Use the stop control on unexpected errors, pressure or contention and
   confirm the latest batch has settled. A fully unsuccessful three-target
   batch pauses the pass. Other failures remain visible while the scan continues.
   Review helper logs and the bounded SQL sample above before retrying.
   **Reanudar traducciones** continues at the saved checkpoint after a failed
   batch or worker interruption. **Reintentar traducciones** after a finished
   pass with failures visits the outstanding work in a new pass, skipping
   already-current results. The CLI can run a small diagnostic replay separately.
4. Record the after coverage once the one-minute snapshot has expired. For each
   residual exception, record the internal identity, field, current source
   fingerprint, whether a last-valid translation is served, the observed reason
   and the next action. For large residuals, page the summary query above with
   `AND g.game_id > :last_game_id` before its ordering. For genre and game-mode
   exceptions inspect their respective tables in UUID order, join the current
   `source_label` fingerprint to `content_translation` and compare
   `label_origin` and `translation_fingerprint`. A live claim needs time to
   settle, a released/expired claim needs a reviewed retry, and an immutable
   cached translation over the taxonomy bound requires investigation. A new
   source behind the checkpoint may need another pass. Keep source payloads
   out of the evidence record.
5. Verify representative game pages and `GET /api/v1/games/{gameId}` against
   PostgreSQL. Include a current Spanish machine translation credited to
   Gameómetro with the IGDB English original, a changed English source with
   an explicitly stale Spanish translation, a missing translation served as
   English and an editorial summary. Inspect curated and machine genre and
   game-mode labels against their stored source and origin. Use a disposable
   target to exercise a helper outage or change a fixture source, then confirm
   product reads and last-valid content remain available. Replay unchanged
   content and verify no inference or publication rewrite for those targets.
6. Record sanitized before/after counts, samples, retries, timings and resource
   observations on [#448](https://github.com/rubhern/videogame-platform/issues/448).
   Keep the issue open for any outstanding execution or acceptance.

### Private production localization and Grafana stabilization

Prerequisite of the [bulk backfill](https://github.com/rubhern/videogame-platform/issues/448).
The checklist below is **prepared, not executed**: it needs separate owner authorization
for every host step, and a failed step stops the sequence.

**Local evidence, 2026-11-06 (#452), no VPS access.** Accepted localizer and pinned Grafana
images under the production CPU, PID and read-only limits, on a 16 GB WSL2 workstation with
the local TC-big model and real IGDB summaries. These reproduce the reported symptoms; they
do not prove what happened on the VPS or measure its speed.

| Localizer workload | Ceiling | Observed |
|---|---|---|
| 800 real summaries, up to 1,238 characters | 768 MiB | Anonymous memory flat at 386 MiB after warmup, peak 410 MiB, no failure, 1.3 requests/s |
| 200 longest real summaries, up to 3,432 characters | 768 MiB | Anonymous memory 447 to 460 MiB. Total reached the ceiling through reclaimable model cache: 641 reclaim events, no OOM |
| Bounded 18–20k-character inputs, real words | 1536 MiB | Peak 617 MiB, 11–20 s per request |
| One word repeated to 20k characters: decodes to the output bound and is rejected | 4 GiB | Peak 1,334 MiB, about 165 s per request |
| The same degenerate input, repeated | 768 MiB | **Exit 137, `OOMKilled=true`**, on the second pass |
| The same degenerate input, repeated | 1536 MiB | Survived, peak 1,482 MiB: only 54 MiB of headroom |
| The degenerate input twice, then 400 real summaries including the longest | 1792 MiB | Peak 1,337 MiB, 455 MiB of headroom, no OOM or reclaim event. The two degenerate requests were rejected as designed. Anonymous memory then held at 510 to 517 MiB: retained after the spike, without progressive growth |

| Finding | Status |
|---|---|
| Localizer exited 137 at 768 MiB while completing translations | Confirmed on the VPS |
| A single bounded request can need nearly twice that ceiling | Reproduced locally. The production request that caused it is unknown |
| Progressive retained growth | No evidence: real workloads stayed flat. Unproven on the VPS until the soak below |
| Grafana exited 2 with `newosproc`, `errno=11`, `OOMKilled=false` | Confirmed on the VPS |
| "have N already" counts one process, not the cgroup | Reproduced: the same message appeared with `have 7 already` under a lower PID ceiling, with exit 2 and no OOM |
| Idle Grafana used 107 of 128 tasks, peak 112: 13 backend plugin processes at about 7 threads each | Measured locally. Disabling 11 unused plugins gave 32, peak 36. Thread counts may differ with the VPS core count |
| VPS cause: 34 Grafana threads plus about 91 plugin threads reached `pids.max` | **Strong inference, not proven**: the crashed cgroup is gone. Step 1 tests it; `RLIMIT_NPROC` and host-wide limits are not excluded by repository evidence |

Decisions from that evidence: the localizer ceiling is 1792 MiB, because 1.5 GiB leaves
under the soak's 128 MiB margin at the measured worst case, and the host envelope has
room. Grafana's PID and memory ceilings stay unchanged, because removing unused processes
addresses the demonstrated demand. Neither model nor runtime changes.

**Never during this procedure:** `down -v`, volume or journal deletion, `prune`, a manual
`READY`, a Flyway revert, an image change or a full-catalogue backfill. Run every step as
root on the host, with `runtime=/var/lib/gameometro/production/first-install/runtime.json`.

```bash
compose() { docker compose -p gameometro-production -f "$runtime" --profile '*' "$@"; }
```

1. **Capture evidence, read-only.** Record Grafana's actual limit before changing it. A low
   `pids.current` plus a high thread count in one process does not match the local
   mechanism: stop and reassess the plugin fix.

   ```bash
   grafana=$(compose ps -q grafana)
   docker exec "$grafana" sh -c 'cat /sys/fs/cgroup/pids.current /sys/fs/cgroup/pids.peak /sys/fs/cgroup/pids.max /sys/fs/cgroup/pids.events; ulimit -u
     for p in /proc/[0-9]*; do echo "$(cat $p/comm) $(ls $p/task | wc -l)"; done'
   docker logs --since 240h "$grafana" 2>&1 | grep -c newosproc
   cat /proc/sys/kernel/threads-max /proc/sys/kernel/pid_max
   systemctl show docker.service --property=TasksMax
   ```

2. **Confirm nothing is running.** Both counts must be zero, and no backfill or scheduled
   command may be active.

   ```bash
   compose exec -T postgres gosu postgres psql -XAt -d videogame_platform -c "SELECT count(*) FROM catalogue.synchronization_run WHERE run_status='running'; SELECT count(*) FROM catalogue.content_translation WHERE claimed_until > now();"
   ```

3. **Protect the imported catalogue.** Take a [paired backup](../../deploy/public-production/README.md#paired-backup-and-recovery-candidate)
   with the protected public keyring, verify it, copy it off the host, verify the copy there,
   and record its size against free `/dev/shm`, disk and the off-host destination. The earlier pair
   predates the bulk import and does not protect it. Then `thaw`, restart the stopped
   consumers and confirm readiness. Keep a root-owned 0600 copy of the pair's `manifest.json`
   on the host: the transition requires it, no older than 24 hours.

   ```bash
   compose up -d --no-deps --wait --pull never keycloak application caddy grafana
   ```

4. **Stage the reviewed operator source.** After merge and green trusted-main CI, follow the
   [root-owned checkout rules](../../deploy/public-production/README.md#future-authorized-host-sequence)
   for `/srv/gameometro/operations/REVIEWED_SHA`, then record the fingerprint. This does not
   touch the runtime.

   ```bash
   tool=/srv/gameometro/operations/REVIEWED_SHA/scripts
   python3 "$tool/install_private_production.py" --print-adapter-fingerprint
   ```

5. **Review the plan, then apply.** The first command is read-only. Compare its changed
   fields with the [transition table](../../deploy/public-production/README.md#post-acceptance-runtime-transition)
   before running the second, which restarts only the localizer and Grafana. A refusal
   changes nothing in the runtime: correct the cause, do not work around it.

   ```bash
   python3 "$tool/private_production_acceptance.py"
   python3 "$tool/private_production_acceptance.py" --apply \
     --accepted-configuration-sha256 "$REVIEWED_ACCEPTED_SHA256" \
     --backup-manifest /var/lib/gameometro/private-qualification-evidence/manifest.json \
     --acceptance-reference "$OWNER_DECISION_REFERENCE" \
     --operational-revision REVIEWED_SHA --adapter-fingerprint "$REVIEWED_ADAPTER_SHA256"
   python3 "$tool/private_production_acceptance.py" --verify
   ```

   From here use `runtime=/var/lib/gameometro/production/compose.accepted.json`.

6. **Confirm Grafana.** Expect about 30–40 tasks and only the PostgreSQL and Prometheus
   plugins. Through the [private tunnel](../../deploy/public-production/README.md#production-observability-candidate),
   check that every panel of the Catalogue Localization section loads: coverage should match
   the issue's inventory, about 157k eligible summaries, and process panels may show no data until
   work runs. Resource panels need the host sampler from this revision, which is a separate
   authorization. Recheck `pids.peak` and `pids.events` after 24 hours and after opening the
   dashboards: any `max` event means the diagnosis is incomplete.

7. **Soak the localizer.** Select ordinary and the longest real sources, then run the
   [bounded soak](../../tools/catalogue-localization/soak.py) against the helper's own
   loopback. It writes nothing and starts no backfill. Sorting by length scans the summaries once.

   ```bash
   filter="summary_kind='sourced' AND summary_language='en' AND summary_source_kind='external_provider' AND summary_source_name='IGDB'"
   compose exec -T postgres gosu postgres psql -XAt -d videogame_platform -c "SELECT json_agg(summary_text) FROM ((SELECT summary_text FROM catalogue.game_snapshot WHERE $filter ORDER BY game_id LIMIT 400) UNION ALL (SELECT summary_text FROM catalogue.game_snapshot WHERE $filter ORDER BY length(summary_text) DESC, game_id LIMIT 100)) s" > /root/localization-soak.json
   docker exec -i "$(compose ps -q catalogue-localizer)" python -c "$(cat /srv/gameometro/operations/REVIEWED_SHA/tools/catalogue-localization/soak.py)" \
     --max-requests 1000 --max-seconds 3600 --sample-every 5 < /root/localization-soak.json | tee /root/localization-soak-report.json
   rm /root/localization-soak.json
   ```

   A non-zero exit or any `blocking` reason blocks #448. In particular,
   `anonymous-memory-growth` is the retained-growth signal, and `oom-kill` or
   `insufficient-ceiling-headroom` means the ceiling needs new evidence. Then run one small
   real path, with the backfill's [existing checkpoint rules](#catalogue-localization), and watch
   coverage move: `--batch-size 10 --max-batches 10`.

8. **Exercise recovery.** Kill the localizer process from the host, not with `docker kill`,
   which counts as an intentional stop. The restart count must rise, the model must become
   ready and product reads must stay available. Repeat with Grafana. Then stop the localizer
   with `compose stop catalogue-localizer` and confirm it stays stopped until
   `compose up -d --no-deps --pull never catalogue-localizer`. A daemon restart or host reboot
   is a separate owner decision with a maintenance window. Expect the
   [documented behaviour](../../deploy/public-production/README.md#post-acceptance-runtime-transition),
   then `--verify`, readiness and a catalogue read.

   ```bash
   kill -9 "$(docker inspect --format '{{.State.Pid}}' "$(compose ps -q catalogue-localizer)")"
   docker inspect --format '{{.RestartCount}} {{.State.Health.Status}}' "$(compose ps -q catalogue-localizer)"
   ```

9. **Decide.** Record sanitized results on the issue. Only stable soak, stable Grafana and
   the verified pair unblock #448, whose
   [resource review](https://github.com/rubhern/videogame-platform/issues/448) still applies.
   To return to the former restart state at any point, run
   `private_production_acceptance.py --revert-restart`, which the
   [rollback limits](../../deploy/public-production/README.md#post-acceptance-runtime-transition)
   describe. An unrecoverable data problem follows the paired-recovery procedure on an empty
   target, never a change to the live volume.

### Private production maintenance plan

**Executed for #276 through public opening (2026-11-07/08); owner-accepted 2026-11-08.** The
[release record](../research/public-production-release-acceptance.md) holds the evidence and remaining items.
Use this single sequence for the installed private production runtime. Detailed commands
remain in their linked procedures; approval records, source identities and sanitized
results belong in the issue and PR. This plan does not retire private-dev. Preparation
and publication authorization does not authorize host mutation, cloud mutation or exposure.

| Phase | Delegated work and exit evidence | Owner authorization, grouped for the phase |
|---|---|---|
| 1. Review and publication | Correct and review the notice migration; focused tests, portal checks and current-commit PR CI; record operational fingerprint and compatibility | Branch, commit, push and PR are authorized for this change. Present the complete review before a separate merge decision |
| 2. Private maintenance window | After merge and fresh trusted-main publication, inspect host/source/permissions, stage the exact reviewed operator, target and images, review the new plan hash, take a fresh fenced pair, secure an independent copy and isolated restore, apply and verify the upgrade and private owner journey | One bounded authorization naming host, target/operator SHAs, reviewed plan hash, window, permitted service interruption, pair/copy destinations, key custody and reference. It may cover staging, capture, copy, isolated restore, apply and same-plan resume for diagnosed transient failures. An unexpected delta or forward fix returns for review |
| 3. Manual cloud qualification | Verify effective credentials and provider retention/permission tests, fresh capacity admission, protected cost monitoring/alerts before first upload; capture/copy/restore-check a fresh pair from the current candidate if the earlier pair is ineligible, then upload and explicitly thaw only after required checks; verify independently and reconstruct into an empty isolated target with the source host and Lenovo unavailable; replay current deletions and prove archive/ledger durability | One separate bounded authorization naming test/production buckets, exact roles, synthetic test objects, allowed writes and exact-version test deletions, a fresh capture window and reopening scope, transfer/storage allowance, independent restore target and notification test recipient. Decide the proposed VPS list-only admission identity separately from approved retention parameters. It grants no recurring execution or deletion of live retained pairs |
| 4. Automation activation | Qualify capture serialization, off-VPS observation/expiry, missing-job and firing/recovery delivery, restart/reboot, failed-run fencing and manual fallback. Verify current recovery evidence and separately protected reconstruction material | Separate explicit activation decision listing each timer, workflow variable/environment, cadence, uploader/observer/expiry credential scope and stop conditions. Include account cleanup only after its own deployed durability/fencing acceptance; merging prepared code activates nothing |
| 5. Restricted launch qualification | Complete the remaining real-host capacity, IPv4/IPv6 isolation, abuse/shared-IP/spoofing, SMTP/quota, certificate, privacy/provider and synthetic external-journey checks required by the exposure gate. The [public ingress transition](../../deploy/public-production/README.md#public-ingress-transition-276) publishes with registration closed and reverts on failure | Separate authorization for any temporary DNS/ACME or public test route, exact scope and expiry, with real registration closed. Accept measured recovery and residual limitations only after reviewing evidence |
| 6. Public opening | Present the complete release identity and evidence matrix, unresolved risks and closure/recovery procedure | Separate explicit public go/no-go naming the accepted release, hostnames and signup/ingress change. No maintenance or automation approval implies this decision |

The [upgrade procedure](#private-production-in-place-upgrade),
[S3 preparation guide](../../deploy/public-production/README.md#s3-transport-preparation-276),
[scheduled-cycle contract](../../deploy/public-production/README.md#scheduled-backup-cycle-276)
and [public-production gates](delivery-lifecycle.md#public-production-gates) own execution
and acceptance. Reuse valid accepted evidence, including #275, and execute only missing
or changed checks. Provider/account/contract decisions already recorded remain valid;
verify effective access and current evidence instead of requesting them again.
Generate the post-merge read-only plan before requesting approval of its exact hash.
Prepare the maintenance and manual-cloud decisions together when their inputs are
known; a fresh cloud capture must cover the upgraded runtime. Start authorized
[provider tests](../research/public-production-backup-storage.md#tests-that-validate-the-semantics)
early: the synthetic one-day-lock test must actually reach expiry before post-expiry
deletion can be accepted. Use that waiting period for independent qualification work;
do not shorten production retention to speed it up. The VPS list-only admission
identity is [approved](../decisions/0033-select-lite-3-and-immutable-offhost-storage.md) (2026-11-07),
and public opening still requires effective privacy/processor safeguards and the
owner's support/rights-contact coverage decision.

**Risks and recovery.** Schedule interruption for the entire fenced period; a backup
closes writers and an interrupted upgrade may keep them closed. Retain the original pair,
source/configuration identities, journals and notice snapshots. Inspect before resuming;
abandon only before schema/identity advancement, otherwise use a reviewed forward fix
or an explicitly authorized paired restore into empty state. Never remove a fence or
roll back an image over an advanced schema. A stale pair cannot qualify an upload:
take a fresh pair within the transport's admission window, under the authorized window.
Cloud lock/permission failures, ambiguous deletions, missing independent evidence or
cost/capacity excursions stop that phase and keep exposure closed. Preserve intent
receipts, reconcile exact versions, and restore with current independent deletion-ledger
replay before reopening. Do not shorten retention or bypass Compliance protection.

Stop recurring work when its acceptance fails; preserve evidence and protected state.
Stopping an expiry worker needs incident handling and a manual qualified fallback so
the retention deadline is still met. Missing notifications require an independent
check; they are not a healthy result. Credentials and decryption/reconstruction
material stay in protected stores, outside chat, Git and public CI output. Actual
RPO/RTO and operator availability are measured acceptance inputs, not promises in this
prepared plan. The owner retains credential/MFA entry and final risk/activation/exposure
decisions; bounded technical preparation, execution and evidence collection can be delegated.

### Private production in-place upgrade

The [upgrade contract](../../deploy/public-production/README.md#in-place-upgrade-of-the-installed-runtime)
owns behaviour, refusals and forward-recovery limits. The owner reports #455 was used for the
latest validated private deployment. Routine releases use the
[owner-approved Actions procedure](../../deploy/public-production/README.md#owner-approved-actions-deployment-467)
after its one-time setup; the checklist below remains the manual contingency route.
Every host step needs explicit owner authorization, which may be grouped under the
[maintenance phase](#private-production-maintenance-plan); a failed step stops the sequence.

**Prerequisites:**

- The [stabilization checklist](#private-production-localization-and-grafana-stabilization)
  is complete, so `private_production_acceptance.py --verify` passes.
- This tool is merged with green trusted-main CI. Its revision and the target are separate identities:
  the tool may be newer than the target.
- The target has green build and security runs, and is still within its 30-day publication retention,
  as is the operator revision. Past that, plan refuses; choose a newer target.
- The target's realm import differs from the active one only by the
  [reviewed session and registration-notice migrations](../../deploy/public-production/README.md#in-place-upgrade-of-the-installed-runtime),
  and contains the matching reviewed notice actor when that extension applies.
- `control.SUPPORTED` lists the host's exact Docker and Compose pair. Otherwise the plan refuses.
- The owner has a maintenance window for the whole fenced period, an independent destination, and a
  machine with the decryption keyring, Docker and this repository for the restore check.

**Never during this procedure:** the first installer, `down -v`, volume, journal or bundle deletion,
`prune`, a manual `READY` or fence removal, `flyway repair`, an older image, an ad-hoc Compose start,
a restore over live volumes, the account-deletion overlay, a backfill or public ingress.

Run every host step as root, attached to the interactive SSH session: no `nohup`, and stdin stays open.

1. **Stage the operator source and target commit.** Follow the
   [root-owned checkout rules](../../deploy/public-production/README.md#future-authorized-host-sequence)
   for `/srv/gameometro/operations/REVIEWED_SHA`, make the target commit available in the
   administration checkout, and record the fingerprint. This does not touch the runtime.

   ```bash
   tool=/srv/gameometro/operations/REVIEWED_SHA/scripts
   python3 "$tool/install_private_production.py" --print-adapter-fingerprint
   git -C /srv/gameometro/repo fetch origin main
   ```

2. **Review the plan while the runtime is open.** It is read-only. Record `planSha256`, and compare
   source SHAs, digests, [kept dependencies](../../deploy/public-production/README.md#rebuilt-dependencies-617),
   Flyway change set, realm delta, changed services and setting names, and prerequisites with the issue that authorizes this upgrade. `keycloakAdministratorAuthenticates`
   must be `true` here: nothing can prove it once writers are fenced, and the realm migration needs it
   after Flyway. Any refusal is a stop: correct the cause, not the check.

   ```bash
   upgrade() { python3 "$tool/private_production_upgrade.py" --target-revision "$TARGET_SHA" --operational-revision REVIEWED_SHA --adapter-fingerprint "$REVIEWED_ADAPTER_SHA256" "$@"; }
   upgrade | python3 -m json.tool
   ```

3. **Stage the bundle.** Review `compose.target.json` and `upgrade-plan.json` in the bundle. The
   runtime is still untouched.

   ```bash
   upgrade --stage --plan-sha256 "$REVIEWED_PLAN_SHA256"
   ```

   If the plan's `activation` is `handover`, no pair, fence or window is needed: run the
   [application handover](../../deploy/public-production/README.md#application-handover-adr-0043)
   instead of the following steps, then `upgrade --verify`. On failure it restores the previous
   application by itself; `upgrade --inspect` tells whether `--abandon` is still needed.

   ```bash
   upgrade --handover --plan-sha256 "$REVIEWED_PLAN_SHA256" --owner-reference "$OWNER_REFERENCE"
   ```

4. **Take the pair; writers stay closed from here.** Use the active configuration and the recovery
   actor of the same bundle. The first upgrade uses `compose.accepted.json` and the installed
   candidate. Later ones use `configurationFile` from `upgrades/ACTIVE.json` and its bundle. Do **not** `thaw`.

   ```bash
   admin=/var/lib/gameometro/production
   recovery=/srv/gameometro/installations/9ffc05a-private/candidate/deploy/public-production/bin/recovery
   python3 "$recovery" backup --config "$admin/compose.accepted.json" --project gameometro-production \
     --state "$admin/first-install/recovery" --keyring /protected/public-keyring --recipient OWNER_40_HEX_FINGERPRINT \
     --destination /protected/backups/NEW_PAIR --receipt /protected/receipts/backup.json
   python3 "$recovery" verify --backup /protected/backups/NEW_PAIR --receipt /protected/receipts/integrity.json
   ```

5. **Prove it elsewhere.** On the independent destination,
   [pull and verify](../../deploy/public-production/README.md#independently-secured-copy-and-retention)
   the pair. On the owner machine that holds the decryption keyring, restore it into a throwaway
   PostgreSQL with synthetic role passwords. Compare its size with free `/dev/shm`, disk and the
   destination first. Copy both sanitized receipts to the host, root-owned at 0600.

   ```bash
   python3 scripts/rehearse-private-production-upgrade.py --restore-check \
     --backup /protected/independent-backups/NEW_PAIR --keyring /owner/private-keyring \
     --receipt /protected/receipts/restore.json
   ```

6. **Confirm the fenced plan, then apply.** The hash must be unchanged and `writersFencedByBackup`
   true. The apply needs the owner's separate authorization reference.

   ```bash
   upgrade --plan-sha256 "$REVIEWED_PLAN_SHA256" | python3 -m json.tool
   upgrade --apply --plan-sha256 "$REVIEWED_PLAN_SHA256" --backup /protected/backups/NEW_PAIR \
     --offhost-receipt /protected/receipts/pull.json --restore-receipt /protected/receipts/restore.json \
     --owner-reference "$OWNER_DECISION_REFERENCE"
   ```

   A refusal before the claim changes nothing: to end the window, run `recovery thaw` and restart
   the consumers as in the [stabilization checklist](#private-production-localization-and-grafana-stabilization).

7. **Verify.** Expect the target version, zero published ports and every service healthy. Then, over
   private access, sign in with the owner's existing account, with and without Remember Me, read the
   catalogue, and check that the Grafana localization panels load. An `optionalDegraded` service is
   recorded, not fenced: diagnose it, then start it from the active file.

   ```bash
   upgrade --verify
   ```

8. **Record the result.** Post sanitized results on the issue, including the final Flyway endpoint,
   source and digests. Keep the pair and the old bundle. From now on use `configurationFile` from
   `upgrades/ACTIVE.json`, as the [contract](../../deploy/public-production/README.md#in-place-upgrade-of-the-installed-runtime) requires.

**If it stops.** Start read-only, and take the exit the
[interruption table](../../deploy/public-production/README.md#in-place-upgrade-of-the-installed-runtime) gives:

```bash
upgrade --inspect | python3 -m json.tool
```

Do not start any service by hand; the
[fence table](../../deploy/public-production/README.md#in-place-upgrade-of-the-installed-runtime) shows
why that gains nothing. If `migrationActorRunning` is true, wait for it. A closed SSH session or a reboot
needs no other action before this step. After a reboot, confirm PostgreSQL is back first.

Once the owner accepts the cause as transient, `--resume --plan-sha256 "$REVIEWED_PLAN_SHA256"` repeats the
claimed upgrade. `--abandon` applies only before the schema or identity moved.
Otherwise publish a fix on `main`, then plan, `--stage` and `--apply` the newer SHA with
`--forward-fix-of "$FAILED_SHA"`, or request a paired restore on an empty target. No older image returns.
A forward-fix target carries the same realm-delta limit, so a fix built on a commit with another realm
change also needs the tool extended first.

### Production release rollback

The [rollback contract](../../deploy/public-production/README.md#release-rollback-488) owns
eligibility, verdicts and limits; this is the owner sequence for a regression found after a release
was reported successful. It has been rehearsed on disposable real services, **never on the VPS**. Every step that
changes the host needs the owner's explicit authorization for this incident.

1. **Diagnose and contain.** Confirm the regression and note when it started; the
   [incident table](#incident-handling) lists what to collect. Close public ingress first for an
   unresolved security or data-integrity failure. Do not start, stop or recreate services by hand.
2. **Assess, read-only.** Use the operator export of the active release, and the full SHA of
   `previous.revision` in `upgrades/ACTIVE.json` as the target. Record `assessmentSha256`.

   ```bash
   tool=/srv/gameometro/operations/ACTIVE_SHA/scripts
   rollback() { python3 "$tool/production_rollback.py" --target-revision "$LAST_KNOWN_GOOD_SHA" --operational-revision ACTIVE_SHA --adapter-fingerprint "$ADAPTER_SHA256" "$@"; }
   rollback | python3 -m json.tool
   ```

   - `ALLOW`: review both identities, `changedServices`, `flyway`, `expectedImpact` and the source
     range, including whether it contains a security fix, before deciding.
   - `REFUSE`: correct the named precondition (for example wait for a synchronization or a backup)
     and assess again.
   - `FORWARD_FIX_OR_RECOVER`: stop here and go to step 5.
3. **Apply, only on the owner's decision.**

   ```bash
   rollback --apply --assessment-sha256 "$REVIEWED_ASSESSMENT_SHA256" --owner-reference "$OWNER_DECISION_REFERENCE"
   ```

   A refusal before the claim changes nothing. A failure after it restores the release that was
   running (`undone`). If the controller dies, run `rollback --inspect`, then `rollback --abandon`.
   If only the backup units failed, run `rollback --reconcile-services`.
4. **Validate.** Run the upgrader's `--verify` with `--target-revision "$LAST_KNOWN_GOOD_SHA"`.
   Then from the owner device: catalogue read, sign-in with and without Remember Me, a rating read
   and write, the profile, sign-out, and the Grafana health panels. Post the sanitized result on the
   incident issue: both SHAs, digests, Flyway endpoint, journal name and timings.
5. **Escalate when a rollback is unavailable.** Publish a fix on `main` and release it normally
   (Actions deployment, or `--forward-fix-of` for an interrupted upgrade). Request the separately
   authorized [paired restore on an empty target](../../deploy/public-production/README.md#restoration-and-deletion-gate)
   only for damaged data. It loses writes made after the pair, so it needs its own decision.

## Documentation portal

Owner: [Private-dev portal procedure](../../deploy/private-dev/README.md#documentation-portal).
The independent static portal is prepared for owner review. Local generation,
browser and container checks establish repository behaviour only; they do not prove
tailnet policy, HTTPS device access, restart persistence, host resource headroom or
non-tailnet IPv4/IPv6 denial. Those remain real-host acceptance under #38 after
explicit deployment approval. Application/Keycloak routes and the separate Grafana
ingress retain their own acceptance boundaries.

## Privacy phase-2 administration

These are local preparation commands, not authorization to use real accounts. Follow
the [approved policy and limits](data-protection.md#local-implementation-and-acceptance)
and the verified existing host-command procedure above. All paths below are
placeholders for private owner storage; do not put real source data in this repository,
CI, agent-accessible workspaces or private-dev mounts. Each directory must already
exist with owner-only access; archive roots and keys must be separate. The second
archive/ledger copy must have an independently qualified failure domain, which path
validation alone cannot establish.

Pass global arguments before the subcommand. For example, use the same reviewed
host command as the existing rights procedure, with its exact production HTTPS issuer
ending `/realms/gameometro` and the selected container names. Production mutation
requires a named application container even when stopped; a missing or uninspectable
container never proves session absence. The [candidate audit](../research/public-production-candidate-acceptance.md)
records the synthetic restore-time container and origin/issuer/database pairing;
#276 must qualify actual host permissions and identity before real use:

```bash
personal-data-ledger --ledger <owner-ledger> --ledger-copy <independent-ledger> \
  --cloud-copies <owner-only cloud.json> \
  --host-command "<reviewed production host command>" \
  cleanup-unverified
```

Production mutation always needs `--cloud-copies`; the
[runtime guide](../../deploy/public-production/README.md#paired-backup-and-recovery-candidate)
owns the two-copy barrier and the `ledger-fetch` used before recovery replay.

This probes only, reports candidates and never enters maintenance. For any profiled
erasure/cleanup, add the following global options: `--archive-root <owner-archive>`,
`--archive-copy <independent-archive>`, `--proof-root <separate-proof-store>`,
`--holds <protected-holds-store>`, `--gnupg-home <off-VPS-owner-keyring>`,
`--recipient <full-encryption-key-fingerprint>` and `--signer <full-signing-key-fingerprint>`.
Use owner-unlocked GPG keys; pass no passphrase in arguments, environment or logs.
The [scheduled production cleanup](../../deploy/public-production/README.md#scheduled-unverified-account-cleanup)
uses its own dedicated keys instead
([ADR-0044](../decisions/0044-run-the-unverified-account-cleanup-unattended-on-the-production-vps.md)).
To replay, review, verify or purge its `CLEAN-` archives here, import its exported keys and pass its
recipient and signer.
The existing `erase --request <opaque-reference> --keycloak-user-id <UUID>` selects
the ordinary profile automatically from the account’s explicit verification state in production. No individual ratings
are retained by that profile. A protected `<subject-UUID>.json` hold file selects a
particular-case profile; its closed source scope is `caseReference`, `reason`,
`gameIds` (at most 100 canonical UUIDs) and optional UTC `until` (at least initial
three-year expiry). No file is the normal case; malformed/missing stores refuse.

Only after #275/#276 drain acceptance may `cleanup-unverified --execute
--maintenance-command "<trusted adapter>"` be used or scheduled. The adapter accepts
`enter`, `check` or `exit`, each followed by `--run-id <UUID>`, and returns JSON
`{"issuer":"<exact HTTPS issuer>","runId":"<same UUID>","state":"drained"}`
for enter/check, or `state: "released"` for exit. It must deny all relevant native
identity mutation entry points and drain in-flight requests, serialize administrative
identity/restore/deployment operations, keep that fence until exit, and settle
management requests before release even after client timeout. A reload/sleep or
self-asserted JSON is insufficient. The production adapter is
[`identity-maintenance`](../../deploy/public-production/README.md#identity-maintenance) (#275); it is
prepared for local exercise through its linked production privacy transport; real-host
acceptance remains #276. The protected Admin credential must permit filtered
user reads, management-client discovery and effective client-role reads; inability
to establish role exclusion stops execution. Execute performs
key/storage preflight, locks the ledger, re-reads candidates, checks the fence and
uses the existing erasure steps; `exit` is attempted even if enter loses its response.
A failed exit is an operational failure requiring owner recovery, never proof that
normal identity service resumed. Inspect backlog/skips; resolve incomplete operations
with the same archive options and `retry --maintenance-command "<trusted adapter>"`
before another cleanup. Cleanup retry re-enters the fence and rechecks the original
recorded cutoff, verification, effective administrative roles and particular holds;
newly verified/protected accounts stop for private reconciliation. It reuses the first
capture, also when identity deletion already completed. Legacy private-dev `retry`
and restore `replay` keep their existing semantics. Missing-cutoff staged cleanup
entries require explicit reconciliation, not a reconstructed eligibility guess. Empty probes do not
retry committed incomplete operations; inspect `status` as part of owner monitoring.

Restore replay remains deletion-only for completed and legacy requests. If the ledger
contains an incomplete profiled operation, pass the same protected archive/key/proof/
holds options: replay must recover its first source without recapturing data or
resetting expiry. A missing first source, new ordinary-case hold or newly verified/
protected incomplete-cleanup account blocks replay and reopening. Reconcile privately
with the original runtime/source or a reviewed recovery decision; do not mark the
entry complete or discard its reference to bypass the refusal. Explicit cleanup
retry may finish original capture under the fence; replay never takes a new snapshot.

With the same protected archive/key options, `archive-verify --request <reference>`
checks both copies without outputting source fields. `archive-review --request
<reference>` records annual review; add `--hold-reason <opaque-case-reference>` and/or
`--extend-until <UTC-time>` for justified retention, or `--release-hold` after its
reason expires. Use an opaque case/ground reference in command arguments; keep
personal correspondence in protected storage. CLI output reports dates/hold state,
not private grounds/history. Review history is signed and bounded; staged `.pending`
files or conflicting signed copies stop verification and purge for owner reconciliation.
Never discard those files as routine cleanup or bypass a requested hold. `archive-purge --request <reference>` is dry-run; add `--execute`
only for the reviewed expired case. Repeat for explicitly selected cases; there is
no automatic whole-archive scan or purge schedule. Preserve destruction proofs when
restoring stores, then reapply purge to any restored matching ciphertext before
access. Signed partial destruction can resume; unsigned intent or inconsistent
review states require private reconciliation. Snapshot/media disposal and protected
hold/proof retention are separately verified operator responsibilities.

## Historical synchronization

Implemented under #246; owner review and deployed private-dev acceptance remain pending.
Use **Sincronización y cobertura → Sincronización histórica** with a catalogue-operator
session. Select explicit inclusive dates and whether months completely covered under the current import
policy are omitted or reprocessed, then review the confirmation. The initial intended historical interval is
recorded in the [pilot evidence](../research/historical-sync-pilot.md#completed-measurements-and-conclusion);
never run that full interval merely to accept the mechanism.

Inspect the requested interval, pending month, completed/omitted/remaining month counts,
progress, current available counters, processing totals, known data-quality failures,
start/activity times and stable last reason. Totals cover completed month attempts only;
Games can occur in more than one month and omitted months contribute no processing counts.
Unavailable in-flight counters are unknown, not zero. Progress is persisted on the backend;
closing the browser does not stop work. The ordinary **Cobertura** tab remains the canonical
view of scanned dates. Empty month checkpoints and known data-quality completion never
promise that every Game was acquired without errors.

**Detener histórico** requests its next safe stop and preserves committed Games and completed
months. It affects only the target's linked run, never another periodic/manual run. Wait for
**Detenida**. Resume deliberately repeats the pending partial month through ordinary
idempotent synchronization. **Deteniéndose** is acceptance of a stop request, not completion.

To discard the checkpoint and choose a new interval, confirm **Cancelar histórico**.
Wait for **Sin iniciar**, then choose the new dates and select **Iniciar histórico**.
For **Cancelación pendiente** after interruption, resolve any active linked run as below
and select **Completar cancelación**. See [UC-017](../architecture/application/mvp-use-cases.md#historical-catalogue-synchronization-uc-017-post-mvp-246)
for what the command discards and preserves.

Scheduled updates get the next run slot after a month and history waits between chunks.
A due near-term or upcoming window stays pending, with at most one latest window per policy;
both take priority before history continues automatically. **Esperando otra sincronización**
with the scheduled-turn reason identifies this wait. You do not need to resume history after
a regular run; stopping history while it waits still stops only history.

Recorded periodic intent survives shutdown/restart and an enabled scheduler drains it without
requiring another due event. It can replay an ambiguous interrupted regular window through
UC-009 idempotence. This never starts a stopped/interrupted historical target. Disabling a
periodic policy cancels its pending slot; globally disabling scheduling cancels both at startup.
Terminal scheduled failures retain the existing next-cron retry policy, while shutdown
interruption preserves pending intent. No missed-downtime cron backlog is reconstructed.

The target is meant to run unattended. A month with a few failed Games is completed; they appear in
**Cobertura** as failed Games, and an unexplained one also raises the synchronization alert.
**Esperando para reintentar** means that the month was interrupted or failed and repeats by itself
after 1, 5 or 15 minutes; stopping or cancelling still works during the wait. Only **Requiere
atención** needs you: the month kept failing, too many of its Games failed, or its run lost ownership.

When the target requires attention, inspect the stable reason and existing acquisition/incident
procedures before **Reanudar histórico**. After restart, status reports interruption and no
historical work resumes automatically. If the linked ordinary run still appears active,
wait for it to finish or stop it through its named controls; abandon only a stale run whose
process is confirmed gone. Read status after an ambiguous command before repeating it.

**Acquiring newly importable work types.** Widening the import policy (#456) affects only
provider works seen by a later run, because a deferred work leaves no local trace. Coverage therefore
records the import policy revision of each scan. Recurring windows pick up new works by themselves.
For periods already covered, start a historical target over their dates: omitting covered months
skips only those scanned under the current revision, so both choices acquire the new works, and
every month covered before the change counts as work to do. **Cobertura** still shows it as
scanned. Known Games resolve by reference and stay unchanged, except for
whatever IGDB itself changed. Record the Games added, duration and failed Games per month, and
the pending month as the resume point. The owner authorizes such a run, per environment; for #456
the owner has left it undecided, so only recurring windows acquire these works for now.

For owner-authorized private-dev acceptance after review and promotion, choose a small
representative interval crossing a month boundary, record the target and run identifiers,
stop while the second month is active, restart the application only under the existing
maintenance procedure, and verify no provider work starts before explicit resume. Resume
and confirm the first completed month is retained and the second is replayed without new
duplicate identities/releases. Exercise a fully covered skip and an empty month against
controlled fixtures, review data-quality versus operational failure states, and verify a
scheduled update takes its turn. Record duration/resource evidence with the
[existing pilot procedure](../../deploy/private-dev/README.md#historical-synchronization-pilot).
The present change provides automated local evidence; it does not claim this deployed
acceptance or authorize deployment/full historical import.


## Self-service account deletion

**Functional implementation prepared for owner review (#272); production operational
acceptance remains #276. No live installation, activation or credential provisioning is implied.**

Owner decision (2026-10-29): private dev does not require backups, independent deletion
ledgers, legal archives or suppression proofs. Its explicit `private-dev` completion policy
reuses the same #274 idempotent `revoke`, `delete-ratings`, `delete-identity`, `verify` engine
steps without evidence hooks. PostgreSQL retains admission, policy, access fences, leases
and retries. Only current verified absence acknowledges completion; no fake evidence digest
is produced. The private profile and non-production realm are both required at startup;
the production realm rejects this policy. Claims and readiness are policy-scoped, and a
private executor cannot acknowledge an independently governed request. Changing policy with
pending independently governed requests requires explicit reconciliation, never silent downgrade.

A same-host supervised administrative runner is sufficient for private dev. It reads existing
protected host credentials and polls capability-authenticated management on loopback. Neither
Docker access nor identity administration credentials enter the application. This policy has
no host-loss or backup-replay guarantee. Do not restore a pre-deletion private-dev snapshot
and reopen accounts assuming replay protection: recreate the disposable development data
or reconcile all affected identities explicitly. Production retains the full independent
pre-mutation evidence, legal-archive and replay sequence below. The
[private-dev guide](../../deploy/private-dev/README.md#automatic-self-service-deletion)
owns its one-time activation and supervision.

The independent-evidence policy (mandatory in production) uses this sequence:

1. The BFF validates the principal, deliberate confirmation, same-origin CSRF and a recent
   signed OIDC authentication. No browser-supplied owner is accepted. Admission requires an
   explicitly enabled protected executor with a fresh authenticated heartbeat.
2. One intent per principal is committed to Identity's PostgreSQL table. It immediately fences
   authenticated access and personal writes, survives application restart and is never itself
   presented as erasure evidence. HTTP `202` means pending. A short-lived opaque HttpOnly
   receipt permits status reads only after session revocation.
3. `personal-data-self-service-runner`, running in the existing protected administrative
   context, polls the private `accountdeletionexecutor` operation. It owns no web request and
   the web application launches no process or SSH connection. A claim leases one row for
   fifteen minutes, revokes all BFF sessions and verifies personal writes have drained before
   returning the principal-derived work. An unsettled drain releases the claim for retry and
   starts no destructive step.
4. The runner invokes `personal-data-self-service`, which reuses the existing #274 ledger,
   archive and erasure orchestration. The request is fsynced to both ledger copies before
   identity/data mutations, the fixed legal profile and any relevant hold are sealed before
   data removal, and every erasure step remains idempotent. Keycloak credentials, keys,
   protected source and both evidence copies remain in the administrative environment.
5. Only a completed matching ledger entry, sealed suppression proof and current verification
   of absence produce a successful receipt. Its ledger/proof digests are acknowledged using
   the private executor credential and exact request/claim. PostgreSQL requires evidence
   digests for a complete row. Missing evidence, foreign/stale claims and failures cannot
   certify completion; the public status never treats acceptance as success.
6. Failure stays pending and blocked. A failed attempt waits five minutes; a crashed runner's
   claim becomes eligible after its fifteen-minute lease. A restarted runner repeats that
   same recorded request and first archive, including when the identity was already removed.
   A lost acknowledgement never loses independent erasure evidence. Expired acknowledgements
   are refused; the next claim re-verifies the completed engine operation. No account is
   automatically re-enabled. Divergent ledgers, missing archive/holds and storage failures
   require repair of that failed prerequisite, not manual fulfillment of normal requests.
7. Acceptance ends the requesting BFF session and immediately returns the browser to the
   anonymous home, without a waiting screen or success claim. Processing does not depend on
   the browser. The restricted status API remains available through its receipt; old status-page
   bookmarks redirect home. A lost/expired receipt neither completes nor cancels queued work.

For a workstation rehearsal with synthetic accounts, use the explicit
[local launcher](local-setup.md#automatic-account-deletion-with-synthetic-local-accounts).
Its local evidence files exercise this protocol and do not qualify production storage.

### Protected executor configuration

The supported `identity.deletion-executor.enabled` and `credential-file` properties are
initialized from `ACCOUNT_DELETION_EXECUTOR_ENABLED` and
`ACCOUNT_DELETION_EXECUTOR_CREDENTIAL_FILE`. Both default to disabled/unconfigured.
An enabled instance refuses startup unless the dedicated capability file is private and
holds 32 random bytes encoded as 64 lowercase hexadecimal characters. Production carries both
settings off in its base Compose; the
[production procedure](../../deploy/public-production/README.md#self-service-account-deletion)
turns them on. This capability is not a Keycloak, BFF or end-user credential. Keep it outside Git and browser responses.
The endpoint exists only with explicit enablement and a separate management port. It is
never on the product port, edge allowlist or public OpenAPI, and rejects browser-originated
commands. Every action also requires the dedicated Bearer capability, even on loopback.

Start the runner with `personal-data-self-service-runner --config <private-json-file>` in
the owner's existing protected administration context. It is the one added process because
independent evidence/keys must survive loss of the web host. It serves no HTTP interface,
introduces no broker/database/service and never polls from a browser. Supervision restarts
this command; production durable state remains PostgreSQL and the existing #274 ledger.
A source-only systemd unit is prepared for the owner-approved private-dev policy. Production runs
the same loop through `deploy/public-production/bin/account-deletion` and its own unit
([ADR-0047](../decisions/0047-run-self-service-account-deletion-on-the-production-vps.md)). The
bounded `--once` option
is for qualification/tests; ordinary operation continuously processes new requests.

The private config pins `issuer`, an argument-array `host_command` for the existing runtime
adapter, `ledger`, `ledger_copy`, `proof_root`, `archive_root`, `archive_copy`, `gnupg_home`,
`recipient`, `signer`, `holds`, plus `credential_file` and the exact `management_url` ending
in `/actuator/accountdeletionexecutor`. The URL must be HTTPS or loopback HTTP. The HTTP
client disables environment proxies and redirects and bounds time/response bytes. In
production the management port answers only on the application container's loopback: the
production runner builds this configuration from the unattended cleanup's, and reaches the
port through `docker exec` with the capability on stdin. No SSH client is added to the web
application.

Startup preflights both ledger/archive paths, signing/decryption keys and suppression/hold
stores before announcing readiness. A heartbeat every twenty seconds remains fresh for sixty
seconds, including during processing. Losing readiness stops new admissions; already accepted
work remains blocked and recoverable. Each engine attempt has a ten-minute child deadline.
Restart/forced interruption relies on the existing two-copy write-ahead/retry guarantees.
Coordinate capability rotation by restarting the application and runner with the new protected
file. Keep management inaccessible to browsers/other networks throughout qualification.

### Production integration and cost

The implementation reuses the existing administrative runtime and a single polling process.
It requires no additional paid service by design, but actual availability, equipment and
operating costs still need qualification; existing owner equipment is not an uptime promise.
Production activation ([#543](https://github.com/rubhern/videogame-platform/issues/543)) reuses
the qualified #539 custody and qualifies the runner with a synthetic account: end-to-end
deletion, interruption recovery and restore replay on a disposable copy. Private `vgpdev` can use its explicitly configured same-host `private-dev` executor;
its installation and live acceptance remain pending. No production requirement is
silently waived to enable a development demo.

Local/CI can use disposable PostgreSQL/Keycloak and synthetic identities, keys and temporary
ledger/archive paths. Those exercises prove protocol and recovery behavior, not physical
storage independence. `AutomaticAccountDeletionIntegrationTest` exercises real PostgreSQL,
management authentication, browser admission, GPG and the existing engine with a synthetic
identity-provider seam. The personal-data gate additionally exercises the automatic runner
against real disposable Keycloak/BFF/PostgreSQL, an interrupted deletion, runner restart and
replay of a backup taken before admission. Functional implementation and production operating
acceptance are separate; neither synthetic files nor a green test authorize production opening.

Inspect pending age privately and `account.deletion.attempts` with bounded `verified`/`retry`
outcomes. Metrics and application state are not independent erasure evidence. Pending intents
are never purged. A rollback to a version without the access fence is unsafe during pending
work: keep authenticated entry closed and resolve/verify it first. Admission is ordinary PostgreSQL durable state, subject to its established host-loss RPO
until the protected runner has recorded it independently. A `202` is not an independent
erasure receipt. No product/identity erasure starts in that interval; operators must reconcile
restored intent and ledger state before reopening. Process restarts preserve committed intent;
the pre-opening replay guarantee applies to every independently recorded erasure, even if its
admission row was lost. A restored database is never sufficient: replay every independently recorded erasure before reopening, including operations
whose admission row is absent from that backup.
