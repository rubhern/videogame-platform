# AI assistance configuration

This document owns how AI coding agents are configured in this repository: which
instruction files each agent reads, where skills live, and the provenance, licensing,
and update policy for external skills.

It does not restate the rules those files contain. [`AGENTS.md`](../../AGENTS.md) owns
the instructions themselves and the instruction/skill precedence;
[`docs/README.md`](../README.md) owns documentation ownership; the
[delivery lifecycle](delivery-lifecycle.md) owns validation selection and the
Definition of Done.

## Instruction files

| File | Read by | Responsibility |
|---|---|---|
| [`AGENTS.md`](../../AGENTS.md) | Codex, and Claude Code through the import below | The complete, agent-independent instruction set |
| [`CLAUDE.md`](../../CLAUDE.md) | Claude Code | `@AGENTS.md` import plus the behaviour specific to Claude Code |
| [`.agents/skills/AGENTS.md`](../../.agents/skills/AGENTS.md) | Agents applying any repository skill | Shared repository obligations inherited by project-specific and external skills |
| [`.claude/rules/`](../../.claude/rules) | Claude Code | Path-scoped hard constraints loaded when a matching file is read |
| [`.claude/settings.json`](../../.claude/settings.json) | Claude Code | Versioned permissions |
| [`.codex/config.toml`](../../.codex/config.toml) | Codex | Sandbox and approval policy |
| [`.worktreeinclude`](../../.worktreeinclude) | Claude Code | Ignored files copied into a new worktree |

`AGENTS.md` is the single instruction source. Claude Code does not read it directly,
so `CLAUDE.md` imports it with `@AGENTS.md` and adds only what differs for that agent.
Never copy instructions between the two files.

A rule in `.claude/rules/` is a restriction plus a pointer to the document that owns
the reasoning. It never becomes a second explanation of an approved decision.

Both agents run with wide local autonomy. `.codex/config.toml` grants Codex full
access with no approval prompts. `.claude/settings.json` is versioned and shared, and
expresses the same intent in three lists:

- **allow**: the repository validation scripts, the Maven Wrapper, npm, and read-only
  `gh` commands run without a prompt.
- **ask**: `git commit`, `git push`, `git merge`, pull-request creation and merge, and
  artefact publication are permitted but prompt every time, so they happen only when
  the owner asks for them. `AGENTS.md` states the rule this enforces.
- **deny**: reads of `.env` files and credential stores. `.env.example` and
  `backend/.env.example` stay readable because they hold placeholders; a deny rule
  cannot carry an exception, so the patterns match the real files only.

`.claude/settings.local.json` and `.claude/worktrees/` are ignored machine-local
state.

## Skills

`.agents/skills/` holds the single canonical copy of every skill.
`.claude/skills/` contains symlinks into it, so both agents read identical text and no
skill is ever maintained twice. Add or edit a skill under `.agents/skills/` and link
it; never create a Claude-only or Codex-only copy.

External skills are advisory. They never authorize a platform, service, paid resource,
deployment target, or change to an approved architecture decision. `AGENTS.md` owns
the precedence and states which skill applies to which area.

All skills inherit the mandatory
[portal inclusion rule](../README.md#portal-inclusion) through the root instructions
and [shared skill instructions](../../.agents/skills/AGENTS.md). Project-specific
entrypoints link to that canonical rule; Claude reads the same entrypoints through
its symlinks and the Markdown-scoped documentation rule. Keep this shared coverage
when adding or updating a skill instead of modifying vendored upstream manuals.

### Project-specific skills

| Name | Purpose |
|---|---|
| `product-brief-review` | Review the Product Brief and product-alignment evidence without inventing decisions. |
| `scalability-by-design` | Review APIs, queries, persistence and other data paths for bounded work, deterministic behavior and evidence-based scale. |
| `videogame-platform-backend-development` | Implement, refactor, debug, or review the backend according to the approved project architecture and contracts. |
| `videogame-platform-frontend-development` | Implement, refactor, debug, test, or review the React/TypeScript frontend according to the approved SPA, BFF, OpenAPI, state, accessibility, and testing decisions. |
| `validate` | Select the smallest local validation set that can detect a regression in what changed. |
| `openapi-change` | Change a product-facing HTTP contract in the required contract-first order. |
| `issue-implement` | Take a GitHub issue from `Ready` to a reviewable working tree, including documentation and the Project board. |
| `growth-loop` | Run the weekly growth loop as the strategist: record the week's figures, review experiments and propose at most three in the private log through [`tools/growth-loop`](../../tools/growth-loop/README.md), following the [growth system design](../marketing/growth-system.md#weekly-loop). |
| `visibility-report` | Turn the weekly visibility data from [`tools/visibility-report`](../../tools/visibility-report/README.md) into a private report with at most three proposals, following the [growth and promotion](../marketing/README.md) guardrails. |
| `seo-monthly-audit` | Run the monthly SEO audit from [`tools/seo-audit`](../../tools/seo-audit/README.md) and write a private report with at most five proposals; turn the owner-accepted ones into issues, following the [growth system design](../marketing/growth-system.md). |

### CLI-managed external skills

The generated [`skills-lock.json`](../../skills-lock.json) owns source, upstream path,
and content tracking for these skills.

| Name | Purpose | Use when |
|---|---|---|
| `terraform-style-guide` | HashiCorp Terraform organization, naming, formatting, security, and review guidance. | Writing or reviewing Terraform if infrastructure-as-code is reintroduced; the repository defines no Terraform after the OCI path was retired (#124). |
| `terraform-test` | Terraform test files, plan/apply modes, assertions, mocks, and CI test patterns. | Adding or troubleshooting `.tftest.hcl`; prefer plan or mock evidence unless an approved test explicitly requires resources. |
| `dockerfile-optimise` | Docker build caching, multi-stage images, minimal runtimes, and container hardening guidance. | Changing or reviewing a Dockerfile or image build; this skill is experimental upstream, and the repository's supported-runtime, non-root, immutable-image contract remains authoritative. |
| `github-actions-templates` | Generic GitHub Actions test, build, security, matrix, and deployment patterns. | Changing workflows after applying the repository's selective pull-request gates, complete trusted-`main` integration, least privilege, GHCR, and protected deployment rules. |
| `observability-monitoring` | Generic metrics, logs, traces, dashboards, alerts, and Prometheus/Grafana patterns. | Working on an evidenced observability need; bounded labels, safe telemetry, optional OpenTelemetry-compatible export, zero cost, and the constrained private environment override its production/distributed examples. |

### Manually vendored external skills

| Name | Purpose | Upstream repository | Upstream path | Commit SHA | License | Incorporated | Modification status |
|---|---|---|---|---|---|---|---|
| `java-springboot` | General Spring Boot development guidance. | `github/awesome-copilot` | `skills/java-springboot` | `318066d2213b510e89b500ed0d53506c54093ddc` | MIT; GitHub, Inc. | 2026-08-18 | `vendored-unmodified` |
| `architecture-patterns` | General Clean, Hexagonal, and DDD architecture patterns. | `wshobson/agents` | `plugins/backend-development/skills/architecture-patterns` | `367cb6a4a182cf7e9b0a17c9429f7411ddd9cf35` | MIT; Copyright (c) 2024 Seth Hobson | 2026-08-18 | `vendored-unmodified` |
| `tdd` | Behavior-focused red/green test-driven development. | `mattpocock/skills` | `skills/engineering/tdd` | `9c9f36ccd3995266cd675468af71639c8dde1ec5` | MIT; Copyright (c) 2026 Matt Pocock | 2026-08-18 | `vendored-unmodified` |
| `vercel-react-best-practices` | React and Next.js performance review guidance; framework-specific advice remains subordinate to the project SPA baseline. | `vercel-labs/agent-skills` | `skills/react-best-practices` | `dd089a8c752c966dee8bf0f27cb625ba193ffd9e` | MIT declared in skill frontmatter; no separate upstream license notice at this commit | 2026-08-22 | `vendored-unmodified` |
| `vercel-composition-patterns` | React 19 composition and component-API guidance. | `vercel-labs/agent-skills` | `skills/composition-patterns` | `dd089a8c752c966dee8bf0f27cb625ba193ffd9e` | MIT declared in skill frontmatter; no separate upstream license notice at this commit | 2026-08-22 | `vendored-unmodified` |
| `react-testing` | Behavior-focused React, Vitest/RTL, accessibility, and E2E test-boundary guidance. | `affaan-m/ecc` | `skills/react-testing` | `d8409a4b0813771235555e32e3d8046a73988bfa` | MIT; Copyright (c) 2026 Affaan Mustafa | 2026-08-22 | `vendored-unmodified` |
| `frontend-accessibility-best-practices` | React accessibility guidance for semantics, keyboard, focus, announcements, motion, and touch. | `sergiodxa/agent-skills` | `skills/frontend-accessibility-best-practices` | `40e21b46189d5c7de6610b68a25280af863f8775` | MIT; Copyright (c) 2026 Sergio Xalambrí | 2026-08-22 | `vendored-unmodified` |
| `frontend-design` | Visual-direction guidance for distinctive, non-templated interfaces; advisory input to owner-requested visual exploration, never above the frontend design guidelines. | `anthropics/skills` | `skills/frontend-design` | `dbd4588f9e1033efb41dad4bef2f7947c8993d44` | Apache-2.0; notice in the vendored `LICENSE.txt` | 2026-10-16 | `vendored-unmodified` |
| `redesign-existing-projects` | Audit-first redesign of an existing interface that removes generic generated-UI patterns without breaking behaviour. | `Leonxlnx/taste-skill` | `skills/redesign-skill` | `f624f37a8c650b9cc550253104925efe4c8de246` | MIT; Copyright (c) 2026 Leonxlnx | 2026-10-16 | `vendored-unmodified` |
| `programmatic-seo` | Template pages at scale, thin-content risk and indexation strategy, such as the game pages. | `coreyhaines31/marketingskills` | `skills/programmatic-seo` | `68882ca594fc09dccb6385118df4b06ded66a26e` | MIT; Copyright (c) 2025 Corey Haines | 2026-12-07 | `vendored-unmodified` |
| `seo-audit` | Indexing, canonical, redirect, on-page and Core Web Vitals diagnosis. | `coreyhaines31/marketingskills` | `skills/seo-audit` | `68882ca594fc09dccb6385118df4b06ded66a26e` | MIT; Copyright (c) 2025 Corey Haines | 2026-12-07 | `vendored-unmodified` |
| `schema` | JSON-LD structured data and rich-result eligibility. | `coreyhaines31/marketingskills` | `skills/schema` | `68882ca594fc09dccb6385118df4b06ded66a26e` | MIT; Copyright (c) 2025 Corey Haines | 2026-12-07 | `vendored-unmodified` |
| `social` | Organic posts, carousels, short-form video and content calendars. | `coreyhaines31/marketingskills` | `skills/social` | `68882ca594fc09dccb6385118df4b06ded66a26e` | MIT; Copyright (c) 2025 Corey Haines | 2026-12-07 | `vendored-unmodified` |
| `community-marketing` | Building and running an online community and judging whether one is worth it. | `coreyhaines31/marketingskills` | `skills/community-marketing` | `68882ca594fc09dccb6385118df4b06ded66a26e` | MIT; Copyright (c) 2025 Corey Haines | 2026-12-07 | `vendored-unmodified` |
| `directory-submissions` | Choosing directories and listings that build domain authority, and tracking them. | `coreyhaines31/marketingskills` | `skills/directory-submissions` | `68882ca594fc09dccb6385118df4b06ded66a26e` | MIT; Copyright (c) 2025 Corey Haines | 2026-12-07 | `vendored-unmodified` |

Available upstream MIT notices are preserved under
[`.agents/skills/licenses/`](../../.agents/skills/licenses). The Vercel skills carry
their MIT declaration in their unmodified `SKILL.md` frontmatter; the pinned upstream
commit does not contain a separate license notice to copy. `frontend-design` ships its
Apache-2.0 notice inside the skill directory, so the vendored tree preserves it.

`redesign-existing-projects` is installed under its frontmatter name, which differs
from its upstream directory. Its upstream repository's default skill (`taste-skill`)
was not vendored: it targets public marketing pages and runs scripts that fetch
third-party imagery, which the catalogue's provider artwork rules exclude. The two
visual skills recommend practices that the
[frontend design guidelines](frontend-design.md) reject; outside an owner-requested
experiment, the guidelines win.

The unmodified `react-testing` entrypoint contains optional cross-links to other ECC
skills and repository-level rules outside its upstream skill directory. Those packages
are not runtime resources of `react-testing` and were not implicitly vendored; every
resource internal to the requested upstream directory is present.

The six `coreyhaines31/marketingskills` skills (#655) keep their upstream `references/`
and `evals/`; the MIT notice is preserved in the licenses directory. The upstream
repository is SaaS-oriented, so its advice is subordinate to the
[growth and promotion guardrails](../marketing/README.md#guardrails), as `AGENTS.md`
states. When reading them:

- They cross-reference skills that were not vendored, such as `content-strategy`,
  `ai-seo`, `link-building`, `copywriting`, `launch`, `cro` and `ad-creative`. Those
  references stay unresolved: an agent continues with the vendored skill's own
  guidance and never installs a missing skill on its own.
- `seo-audit`, `social` and `programmatic-seo` name third-party tools, including
  products the upstream maintainer builds or partners with, and say so. Naming a tool
  never authorizes using or paying for it.
- `social` describes publishing through a scheduling tool, and `directory-submissions`
  describes an agent filling and submitting listing forms. Here either needs the
  autonomy level the guardrails assign to that channel and an explicit owner decision.
- The commercial upstream skills (`ads`, `ad-creative`, `paywalls`, `pricing`,
  `cold-email`, `sms`, `popups`, `offers`, `sales-enablement` and similar) were
  deliberately not vendored.

The pinned Vercel trees contain upstream Markdown trailing whitespace. The reviewed
change whitespace gate excludes only those two byte-identical vendored paths; all
repository-owned files remain subject to `git diff --check`.

`scripts/validate-docs.sh` reads the `vendored-unmodified` rows of the table above to
decide which skill trees are exempt from repository link rules. Keep the table shape
when editing it.

## Add a project-specific skill

1. Create `.agents/skills/<name>/SKILL.md` with `name` and `description` frontmatter,
   where `name` matches the directory.
2. Link it: `ln -s ../../.agents/skills/<name> .claude/skills/<name>`.
3. Add the skill to the project-specific table above and to the required-file list in
   `scripts/validate-docs.sh`.
4. Run `bash scripts/validate-docs.sh`.
5. Start a new agent session; a skill added mid-session is not discovered.

## Update a vendored skill

1. Inspect the upstream skill tree and repository license at the candidate commit.
2. Record the exact commit SHA; never vendor from a floating branch without pinning
   the resolved commit.
3. Replace the complete skill directory with the upstream directory, including all
   referenced files, scripts, metadata, and assets.
4. Do not adapt upstream content silently. Put project-specific constraints in
   `AGENTS.md` or a project-specific skill.
5. Update the table above and the preserved license notice when necessary.
6. Validate frontmatter, unique names, internal references, and repository docs.
7. Review the complete diff and confirm that the external advice remains subordinate
   to approved repository decisions.
8. Start a new agent session when the discovery catalogue needs to refresh.
