# Growth departments

- **Status:** Accepted (owner decision, 2026-12-07)
- **Owner:** Ruben Hernandez

Two agent-run "departments" do Gameómetro's growth work side by side. This page owns who
they are, what each one runs and with which tools, and how their work is measured. It
does not own the rules they follow. Both departments apply the same:

- [guardrails and autonomy levels](README.md#guardrails);
- [brand voice](brand-voice.md);
- [glossary](../product/glossary.md) labels;
- [UTM convention](utm-convention.md);
- [IGDB image rules](../decisions/0001-reference-igdb-cover-images.md#amendment-2026-12-07).

A change to any of them applies to both departments. The [roadmap](roadmap.md) owns the
phases, the autonomy decisions and the issues.

## Why two departments

The owner wants the two to complement each other, not one to replace the other. Each
department proposes its own ideas, formats and experiments. The owner keeps whichever
output works better, or both. They share one voice, so a follower never sees two brands.

| Department | Runs on | Strength |
|---|---|---|
| **ChatGPT department** | A ChatGPT agent with scheduled tasks and a private workspace | Daily operation: community, creator outreach, social scheduling and campaign measurement |
| **Claude department** | Claude Code in this repository, with the growth skills ([AI assistance](../development/ai-assistance.md)) | Work that reads or changes the repository: the weekly visibility report, SEO, data from the product, and the agent-run growth system designed in [#689](https://github.com/rubhern/videogame-platform/issues/689) |

To avoid collisions, the two share one publishing calendar in the scheduling tool. A
department checks the calendar before it proposes a post for a slot that is already taken.

## ChatGPT department

This section comes from the department's own operating playbook. Private figures,
identifiers and links stay in the department's workspace, as
[guardrail 4](README.md#guardrails) requires.

Its remit is growth, marketing and community, not product administration. Its working
split is 30 % community, 25 % content, 20 % creators, 15 % SEO and analytics, and 10 %
product opportunities and experiments.

### Routines

All times are Europe/Madrid.

| Routine | When | What it does | Output |
|---|---|---|---|
| Daily social and community recap | Daily, 22:30 | Reconciles what was actually published, sent or done, and by whom. It separates confirmed activity from drafts, scheduled posts and the owner's manual queue. It never acts on an account | A short private message to the owner |
| Community and creator radar | Tuesdays and Thursdays, 12:30 | Reads public sources and approved read-only connectors. Captures up to two useful conversations and one creator opportunity | Entries in the private community page: link, context, draft wording, the community's rules and the feasible route |
| Weekly operating review | Sundays, 17:00 | Compares delivered and scheduled posts. Reviews community, creator, analytics and SEO work. Prepares the next week's releases and editorial choices | Private dashboard update and summary, with at most three decisions for the owner |
| Analytics export | Daily, 13:00–14:00, Google Apps Script | Refreshes the last 14 complete GA4 reporting days through D−2, keeping older history | Aggregate tables in a private sheet; no notification |
| Campaign controls | Around each scheduled post | Preflight before the slot, then a delivery check and measurement at +24 h and +7 days | Notes in the private analytics page; an alert only for an actionable incident |

The **Lanzamientos destacados** carousel on Mondays is an editorial slot, not unattended
publishing. The department prepares the selection and the hook, checks the exported
slides from the [weekly social carousel](../development/operations-runbook.md#weekly-social-carousel)
and waits for approval before scheduling.

### Data and assets

- **Releases:** Gameómetro's own catalogue and calendar first. Highlights are then
  checked against the publisher's or developer's announcement. A port, a mobile launch,
  early access and a 1.0 release are never presented as a new game. If a date differs
  between territories or stores and a short caption cannot explain it, the game is left
  out.
- **Product features:** checked on the live public site. Open issues, proposals and demos
  of unfinished work count as unshipped.
- **Images:** IGDB covers under the [ADR-0001 rules](../decisions/0001-reference-igdb-cover-images.md#amendment-2026-12-07),
  original artwork, clean product footage, the official logo and approved fonts. Missing
  artwork or unclear rights mean replacing the asset or dropping the title, never
  borrowing a substitute. Masters and rights notes live in the private marketing drive.
- **Tracking hygiene:** availability checks use plain HTTP without JavaScript or
  cookies. Interface checks use a browser profile that rejected analytics, so the
  department's own visits do not count. Tagged campaign links are never opened to test
  them, because the [UTM convention](utm-convention.md#checking-a-link) owns that check.

### What it does directly and what it hands off

| Directly | Handed off or approved first |
|---|---|
| Research, fact-checking, writing, design, asset preparation, the private dashboard and measurement | Every new original post, Reel or video needs the owner's approval. A draft is not an approval |
| Sending approved posts to the scheduling tool, and editing a scheduled post when asked | Anything that needs the owner's own sign-in or a platform action only the owner can take |
| Contacting creators, press and other people who can help growth, as the [roadmap](roadmap.md#autonomy-decisions) allows | A comment, follow or reply with no permitted automated route goes to the owner's manual queue with a link and exact wording |
| Verifying publication and escalating failures. If the site is down, it may pause a pending approved post, as long as the copy, media and time are kept | No deleting, reposting or rescheduling on its own. No spending, contracts or changes to GitHub, production or the catalogue |

### Tools

| Tool | Use and limits |
|---|---|
| Buffer (free plan) | Scheduled publishing of approved posts to Instagram, TikTok and YouTube Shorts through Buffer's connector, ten queued posts per channel ([ADR-0054](../decisions/0054-publish-social-posts-through-buffer-free.md)). Media go in by public link |
| Metricool (free plan) | Social analytics and delivery checks. Publishes, within its cap of 20 posts a month, only the formats Buffer cannot publish automatically. A paid plan is a spend decision ([guardrail 1](README.md#guardrails)) |
| Gameómetro's official social accounts and a dedicated browser profile | Brand accounts only, never personal ones. Cloud tools and connectors come first, the browser profile second and manual work last. Credentials never appear in handoffs |
| Catalogue operator account and the public site | Exporting the weekly carousel and verifying features. No catalogue, synchronization, configuration or administration changes |
| Dedicated marketing Google identity | Read-only GA4 and restricted Search Console access, the analytics export script, and the private drive |
| ChatGPT workspace | Drafting, the private operating manual, dashboard and action inbox, scheduled routines, and recording original product demos. GitHub is read-only reference |

X is not connected to the scheduling tool. Discord bots on ordinary accounts and Reddit
automation without authorised tooling are not used.

## Claude department

It runs in this repository, so its work follows the
[delivery lifecycle](../development/delivery-lifecycle.md) like any other change. Today it
runs:

- the weekly [visibility report](../../tools/visibility-report/README.md) from
  Search Console, GA4 and PageSpeed Insights ([#647](https://github.com/rubhern/videogame-platform/issues/647));
- the [weekly growth loop](growth-system.md#weekly-loop) with the strategist and the
  private experiment log ([#690](https://github.com/rubhern/videogame-platform/issues/690));
- SEO, structured data and directory work with the growth skills;
- issues that turn growth findings into product changes.

The [growth system design](growth-system.md) sets its next roles and how work passes
between the two departments.

## Measurement

Both departments read results the same way, so their work can be compared:

| Layer | What is read |
|---|---|
| Delivery | Scheduled versus published, the public link and the actual time. Delays and failures are tracked apart from engagement |
| Social | Followers, reach and non-follower reach, views, saves, shares and comments. For video, watch time and completion. Comparisons hold format, platform and post age equal |
| Site and search | GA4 sessions, users, engaged sessions and acquisition by [campaign](utm-convention.md); Search Console clicks, impressions, CTR, position, queries and pages. A session is never attributed to one post without evidence, and daily unique users are never added up |
| Community and outreach | Confirmed actions by actor; contacts sent, delivered and answered, counted separately; useful feedback; the owner's manual minutes |

The [roadmap's indicators](roadmap.md#indicators) decide what counts as growth. Interest,
sign-up and activation are different stages, and none is proven by reach alone. Figures
stay in the private reports.
