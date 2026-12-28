# Growth and promotion

- **Status:** Proposed (owner review pending, 2026-11-30)
- **Owner:** Ruben Hernandez

This area owns how Gameómetro is made discoverable and promoted: search visibility,
social channels, community, measurement of reach, and the agent-assisted way that work
is done. The [roadmap](roadmap.md) owns the phases, the growth indicators and their
review, the next actions and the issues. The [UTM convention](utm-convention.md)
owns the campaign values of every link Gameómetro shares. The [brand voice guide](brand-voice.md) owns
how Gameómetro sounds and what its social channels publish. The [departments](departments.md) page owns
who does the growth work and with which tools, and the [growth system design](growth-system.md)
owns the roles, channel facts, runtime and increment order.

Everything here is a **hypothesis** until evidence or an explicit owner decision
supports it. No channel, audience or growth figure is validated yet.

## What this area does not own

It links to these owners instead of restating them:

| Topic | Canonical owner |
|---|---|
| Positioning, target user, value and public-release direction | [Product Brief](../product/product-brief.md) |
| Product running-cost ceiling, non-commercial status and the LSSI interpretation it rests on | [Product Brief: public release and sustainability](../product/product-brief.md#public-release-and-sustainability) |
| Product terminology (Destacados, TOPómetro, Lanzamientos…) | [Glossary](../product/glossary.md) |
| Indexing mechanics, route inventory and rendering reopening triggers | [Search-engine discoverability research](../research/search-engine-discoverability.md) and the code it names |
| GA4 consent boundary and event dictionary | [ADR-0038](../decisions/0038-measure-product-use-with-consent-gated-ga4.md) and [product analytics research](../research/product-analytics.md) |
| Use of IGDB images outside the site | [ADR-0001 amendment](../decisions/0001-reference-igdb-cover-images.md#amendment-2026-12-07) |
| Social carousel export procedure (which carousels are published: [departments](departments.md#carousels)) | [Operations runbook](../development/operations-runbook.md#weekly-and-monthly-social-carousels) |
| Personal data, suppliers and transfers | [Data-protection record](../development/data-protection.md) |
| Visual rules for any branded image | [Frontend design guidelines](../development/frontend-design.md) |
| Agent configuration and the skill catalogue | [AI assistance](../development/ai-assistance.md) |

## Guardrails

These follow from the owners above and hold for every channel and every agent:

1. **No spend without an owner decision.** Paid advertising, boosted posts, paid
   tools and paid API tiers each need an owner decision. Marketing has no fixed budget
   for now: any agent may propose a spend with its cost, the indicator it should move
   and the free alternative, and proposals are ranked by expected impact per euro
   ([growth system](growth-system.md#costs)). A change of activity towards anything commercial also
   reopens the LSSI interpretation in the Product Brief.
2. **Grounded content only.** Posts and reports state facts that come from
   Gameómetro's own public data, Search Console or GA4. An agent never invents a
   release date, score, ranking or user statement.
3. **No personal data.** Content uses aggregated, public data. A player appears only
   through an opt-in public profile and only in the way that profile already allows.
   Reports keep aggregate figures only and never raw identifiers.
4. **Traffic figures stay private.** The repository is public. Weekly figures live
   outside it (for example in an ignored local folder); GitHub receives only the
   proposals derived from them.
5. **Platform rules first.** Each network's automation and self-promotion rules
   decide what may be automated. Communities with strict self-promotion rules
   (Reddit, forums, Discord servers) are never posted to by an agent.
6. **Credentials stay outside the repository and out of agent context.** Scripts
   read them; agents do not.
7. **Repository change rules still apply.** Anything that changes the product, its
   runtime or its topology follows the [delivery lifecycle](../development/delivery-lifecycle.md)
   like any other change.
8. **Outreach is honest and one to one.** An agent that contacts someone names
   Gameómetro, says that AI assisted when the channel or the conversation calls for it,
   and writes to one person at a time through a channel that welcomes that kind of
   message. It never sends bulk or automated messages, never offers money, exchanges or
   partnerships the owner has not decided, and stops when someone asks it to. Contact
   details stay in the department's private workspace, never in the repository.

## Agent operating model

Two growth [departments](departments.md), one run by a ChatGPT agent and one by Claude
Code in this repository, work side by side under the same guardrails, voice and autonomy
levels. The owner also consults a claude.ai Project,
[Gameometro Crecimiento](departments.md#gameometro-crecimiento-project), which only reads
and advises. Within each department, deterministic scripts collect data and agents interpret it. Each
kind of work has an autonomy level:

| Level | Meaning | Applies to |
|---|---|---|
| **Read and propose** | The agent reads data and writes a report or proposal; nothing leaves the workstation without the owner | SEO and analytics reports, campaign ideas, community-listening summaries |
| **Draft and approve** | The agent prepares a post or reply; the owner approves or edits it before publication | Social posts, captions, replies |
| **Act and report** | The agent acts on its own and records what it did for the owner's review | Contacting people who can help growth (creators, press, curators, directories, other sites), under guardrail 8 |
| **Publish recurring formats** | A format that has run well under approval may be published automatically on a channel whose rules allow it | Only after an explicit owner decision per format and channel |
| **Never** | Not delegated to an agent | Spending money, posting in third-party communities, replying to legal, rights or privacy requests |

A change of level for a format or channel is an owner decision recorded in the
[roadmap](roadmap.md).

## Channels

| Channel | Status | Notes |
|---|---|---|
| Google Search | Active | Owner reports the domain property is verified and the sitemap submitted (2026-11-30) |
| Instagram | Active, primary social profile | Approved posts are published through the scheduling tool ([departments](departments.md#tools)) |
| TikTok | Active | Video; published through the scheduling tool |
| YouTube | Active | Shorts; published through the scheduling tool |
| X | Profile with a tracked bio link | Not connected to the scheduling tool; its API is paid |
| Bluesky | Set aside (owner decision, 2026-12-07) | Fewer networks, less work; can return through the scheduling tool |
| Threads | Name reservation only | Not maintained |
| Third-party communities | Manual, owner only | See guardrail 5 |
