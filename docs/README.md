# Documentation map

This page is the single index of maintained documentation and the ownership rule
behind it: every kind of information has one canonical owner, and any other document
links to it instead of restating it.

Records distinguish Gameómetro's accepted learning MVP (`v0.1.0`), current private
`dev` operation and post-MVP evolution, and the gated public-release direction. The
[Product Brief](product/product-brief.md) owns current product positioning and
direction; MVP records retain the accepted baseline. Future capabilities and revisit
triggers are labelled explicitly and do not imply delivery commitments.

## Canonical ownership

| Information | Canonical source | Other documents may contain |
|---|---|---|
| Project orientation and repository map | [Root README](../README.md) | Links and a short local context |
| Backend/frontend immediate use | [Backend README](../backend/README.md), [frontend README](../frontend/README.md), [Postman README](../backend/postman/README.md) | Module-specific commands and troubleshooting |
| IGDB development exploration and provider query examples | [IGDB Postman quick guide](../backend/postman/igdb-exploration.md) | Links; product scope and acquisition rules remain with their approved owners |
| Product user, problem, value, positioning, direction, MVP boundary, evidence standard, and risks | [Product Brief](product/product-brief.md) | Links to evidence and decisions |
| Growth and promotion: guardrails, channels, agent autonomy levels, growth indicators and review, roadmap; brand voice and editorial line of the social channels; growth departments and their tools; the agent-run growth system design | [Growth and promotion](marketing/README.md), its [roadmap](marketing/roadmap.md), the [brand voice guide](marketing/brand-voice.md), the [growth departments](marketing/departments.md), the [growth system design](marketing/growth-system.md) and the [daily digest setup](marketing/daily-digest.md) | Links; positioning, budget, analytics and indexing stay with their owners |
| Weekly visibility collector: prerequisites, settings, sections and run | [Visibility report collector](../tools/visibility-report/README.md) | `collect.py` owns the exact requests and output shape |
| Private growth log tool: prerequisites, settings, run and the unattended weekly run | [Growth log tool](../tools/growth-loop/README.md) | `growth_log.py` owns the exact requests and changes format |
| Accepted MVP journey and release cut | [MVP story map](product/mvp-story-map.md) | Acceptance criteria, not implementation tasks |
| Product assumptions, resolved questions, and terminology | [Assumptions and decisions](product/assumptions-and-decisions.md) and [glossary](product/glossary.md) | No architecture or workflow rules |
| Domain concepts and invariants | [Domain model](architecture/domain/mvp-domain-model.md) | Conceptual rules, never schemas or HTTP shapes |
| Application operations, guarantees, and stable errors | [Use cases](architecture/application/mvp-use-cases.md) | No HTTP or framework mechanics |
| Current system structure and dependency boundaries | [Solution architecture](architecture/mvp-solution-architecture.md) | Links to durable ADRs and specific contracts |
| Browser HTTP wire contract | [OpenAPI](architecture/api/openapi.yaml) | Paths, schemas, examples, security, and responses |
| Cross-operation HTTP policy | [API conventions](architecture/api/api-conventions.md) | Rules not already clear in OpenAPI |
| Approved stack and technology policy | [Technology baseline](architecture/technology/mvp-technology-baseline.md) | Version lines and selection policy; exact versions stay in manifests |
| Environments, topology, deployment, secrets, backup, and recovery policy | [Platform and delivery design](architecture/deployment/mvp-platform-and-delivery.md) | No human workflow or copy of scripts |
| Documentation portal usage, content transformation and static build | [Portal README](../documentation/README.md) | Links; document authority stays with this map and its canonical owners |
| Private-dev operator commands and host procedures | [Private-dev README](../deploy/private-dev/README.md) | Compose, scripts, and collector config own the mechanics |
| Public-production runtime configuration, secret inventory, prepared operator commands, manual rotation and validation boundary | [Public-production README](../deploy/public-production/README.md) | Compose, the Caddyfile and the contract test own the mechanics |
| Architecture diagrams | [Diagram catalogue](architecture/diagrams/README.md) | One question per view; owning records stay authoritative |
| Durable architecture decisions | [ADRs](decisions/README.md) | Context, decision, alternatives, consequences, and revisit triggers |
| Local workstation, topology, and reset boundary | [Local setup](development/local-setup.md) | Compose and `.env.example` own executable detail |
| Frontend visual language and mandatory screen/component rules | [Frontend design guidelines](development/frontend-design.md) | Links and local implementation context, never duplicated visual rules |
| Bundled platform-logo provenance, reuse notices and outstanding permissions | [Platform asset register](../frontend/public/assets/platforms/README.md) | Links; visual rules stay with the frontend design guidelines |
| OpenAPI change sequence and generation boundaries | [OpenAPI workflow](development/openapi.md) | Manifests own generator options |
| Flyway authoring, privilege, seed, and validation policy | [Database migrations](development/database-migrations.md) | SQL owns the schema |
| Health, correlation, logs, metrics, tracing, and telemetry safety | [Observability](development/observability.md) | `application.yaml` owns runtime settings |
| Plain-language reading of Grafana: alerts, dashboards, logs and traces | [Grafana guide](development/grafana-guide.md) | Explanations only; provisioning files own every query, threshold and timing, and the validator keeps its alert list complete |
| CI gate contract and command mapping | [Continuous integration](development/continuous-integration.md) | Workflows and scripts own job mechanics |
| Approved Spanish registration notice, privacy, terms, legal notice and cookies | [Public legal texts](legal/public-texts-es.md) | Links; public routes expose only the approved sections, never editorial metadata |
| Processing activities, supplier/transfer register, rights and breach handling | [Data-protection record](development/data-protection.md) | Operator runbook owns commands; research owns point-in-time legal evidence |
| Proven operational procedures and evidence boundary | [Operations runbook](development/operations-runbook.md) | Links to the executable owner of each command; never policy |
| Human change flow, risk, versioning, validation policy, and Definition of Done | [Delivery lifecycle](development/delivery-lifecycle.md) | No deployment-command duplication |
| GitHub Issue/Project statuses and fields | [Work management](development/work-management.md) | The live Project is authoritative for status |
| AI agent configuration, skills, and external-skill provenance | [AI assistance](development/ai-assistance.md) | `AGENTS.md` and `CLAUDE.md` own the instructions themselves |
| Historical evidence, spikes, and point-in-time reviews | [Research](research/README.md) | Method, evidence, limitations, conclusion; never current operations |
| Original direction | [Vision PDF](reference/video-game-platform-vision.pdf) | Historical Spanish vision, translated to English on 2026-07-24; narrowed by the approved product records |

## Authority and maintenance rules

Approved product/architecture records and ADRs outrank explanatory READMEs. OpenAPI,
Flyway SQL, manifests, configuration, and scripts outrank prose for the executable
details they define. If authoritative sources conflict, report and resolve the
conflict; do not choose silently.

Avoid patch-level dependency versions, command internals, generated schema detail,
or CI job mechanics in prose when a maintained executable source already expresses
them. Keep historical evidence only when it explains a current decision or a
reopening condition. Git history, issue timelines, and CI run logs are not copied
into evergreen documentation.

A new document needs a distinct long-lived responsibility, an intended consumer, a
canonical owner in the table above, and a reason it cannot fit in an existing source.

## Portal inclusion

Every new maintained documentation page must be available and discoverable in the
documentation portal in the same change. Apply this rule when updating, moving,
renaming or removing documentation too: keep navigation, links, assets, heading
anchors and source status consistent. The repository source remains authoritative;
never create an editable portal copy.

Tracked Markdown under `docs/` is loaded automatically. Review its placement in
[`documentation/content-map.mjs`](../documentation/content-map.mjs) and add a meaningful
title, reader group and ordering when needed; automatic inclusion alone is not useful
navigation. For maintained documentation outside `docs/`, explicitly include its
canonical source in that map. Preserve the distinction between current, approved but
pending, proposed and historical material. Agent instructions, vendored skill manuals,
generated output, ignored content and secrets are not reader documentation and must
not be published merely to satisfy this rule. The
[portal workflow](../documentation/README.md#content-and-maintenance) owns the mechanics.

Before handing off a documentation change, run `bash scripts/validate-docs.sh`. When
published content, routes, links or portal navigation change, also run
`npm --prefix documentation run build`, which checks internal links, anchors, assets
and the local search index. Confirm new or moved pages appear in the intended sidebar
group and can be found in production-preview search. Use the focused browser and
visual checks from the portal workflow when navigation, search or diagrams change.
Document any deliberate reader-content exclusion with its reason in the change
review; never leave a maintained page silently absent or misclassified.
