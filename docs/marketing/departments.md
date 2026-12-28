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
| **ChatGPT department** | A ChatGPT agent with scheduled tasks and a private workspace | Day-to-day operation: community, creator outreach, its own social pieces and campaign measurement |
| **Claude department** | Claude Code in this repository, with the growth skills ([AI assistance](../development/ai-assistance.md)) | Work that reads or changes the repository: the weekly visibility report, SEO, data from the product, and the agent-run growth system designed in [#689](https://github.com/rubhern/videogame-platform/issues/689) |

The owner also has a claude.ai Project, [Gameometro Crecimiento](#gameometro-crecimiento-project),
to ask questions and decide. It is not a third department: it produces and runs nothing.

## Scheduling

Each department schedules in Buffer the pieces it produces, once the owner has approved
them ([ADR-0054](../decisions/0054-publish-social-posts-through-buffer-free.md#amendment-2026-12-26),
owner decision 2026-12-26). The two share one publishing calendar in the scheduling tool:

- A department checks the shared calendar before it proposes a slot and again before it
  schedules a piece.
- The same piece is never scheduled by both departments.
- Metricool is for analytics and for the formats Buffer cannot publish.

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
| Community and creator radar ([#696](https://github.com/rubhern/videogame-platform/issues/696)) | Tuesdays and Thursdays, 12:30 | Runs the department's [community radar](#community-radar). Keeps up to five conversations per run, at most ten a week, each with a drafted reply, plus one creator opportunity. It never posts | Entries in the private community page and a private message to the owner with that run's list |
| Weekly operating review | Sundays, 17:00 | Compares delivered and scheduled posts, and separates confirmed activity from drafts and the owner's manual queue. Reviews community, creator, analytics and SEO work. Prepares the next week's releases and editorial choices, and proposes its four [video ideas](#video-ideas). On the first Sunday of each month it also reads Search Console's **Pages** totals and crawl stats ([monthly reading](../development/operations-runbook.md#search-engine-indexing)) | Private dashboard update and summary, with at most three decisions for the owner |
| Analytics export | Daily, 13:00–14:00, Google Apps Script | Refreshes the last 14 complete GA4 reporting days through D−2, keeping older history | Aggregate tables in a private sheet; no notification |
| Campaign controls | Around each scheduled post | Preflight before the slot, then a delivery check and measurement at +24 h and +7 days | Notes in the private analytics page; an alert only for an actionable incident |

The department sends no daily summary. The only one is the Claude department's
[daily digest](growth-system.md#daily-digest) (owner decision, 2026-12-26).

### Carousels

There is no weekly releases carousel on any network (owner decision, 2026-12-28). What
remains always needs the owner's approval before it is scheduled:

- **Monthly:** at most one **Lanzamientos destacados** carousel a month. The ChatGPT
  department prepares the selection and the hook, and checks the slides exported with the
  [social carousel tool](../development/operations-runbook.md#weekly-and-monthly-social-carousels).
- **Specials:** one-off carousels for a specific occasion, with no fixed cadence. The
  owner decides case by case which department produces each one.

The Claude department's [weekly release video](#weekly-release-video) is now the fixed
weekly format about releases.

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
| [Scheduling](#scheduling) its own approved posts, and editing one of them when asked | Anything that needs the owner's own sign-in or a platform action only the owner can take |
| Contacting creators, press and other people who can help growth, as the [roadmap](roadmap.md#autonomy-decisions) allows | A comment, follow or reply with no permitted automated route goes to the owner's manual queue with a link and exact wording |
| Verifying publication and escalating failures. If the site is down, it may pause a pending approved post, as long as the copy, media and time are kept | No deleting, reposting or rescheduling on its own. No spending, contracts or changes to GitHub, production or the catalogue |

### Tools

| Tool | Use and limits |
|---|---|
| Buffer (free plan) | Scheduled publishing of approved posts to Instagram, TikTok and YouTube Shorts through Buffer's connector, ten queued posts per channel ([ADR-0054](../decisions/0054-publish-social-posts-through-buffer-free.md)). Media go in by public link. Only for the pieces this department produces ([scheduling](#scheduling)) |
| Metricool (free plan) | Social analytics and delivery checks. Publishes, within its cap of 20 posts a month, only the formats Buffer cannot publish automatically. A paid plan is a spend decision ([guardrail 1](README.md#guardrails)) |
| Gameómetro's official social accounts and a dedicated browser profile | Brand accounts only, never personal ones. Cloud tools and connectors come first, the browser profile second and manual work last. Credentials never appear in handoffs |
| Catalogue operator account and the public site | Exporting [carousels](#carousels) and verifying features. No catalogue, synchronization, configuration or administration changes |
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
- the [daily digest](growth-system.md#daily-digest), the only daily summary the owner
  receives ([#705](https://github.com/rubhern/videogame-platform/issues/705));
- the [scheduling](#scheduling) in Buffer of the pieces it produces, once approved;
- the [weekly release video](#weekly-release-video), produced and scheduled once the owner
  approves it;
- four [video ideas](#video-ideas) a week, in the Friday daily digest
  ([#693](https://github.com/rubhern/videogame-platform/issues/693));
- the [community radar](#community-radar), in the Tuesday and Thursday daily digests
  ([#696](https://github.com/rubhern/videogame-platform/issues/696));
- SEO, structured data and directory work with the growth skills;
- issues that turn growth findings into product changes.

The [growth system design](growth-system.md) sets its next roles and how work passes
between the two departments.

## Gameometro Crecimiento Project

A claude.ai Project where the owner asks questions and decides, from the computer or the
phone. It reads the rules in this folder, the private marketing drive and Metricool. It
does not publish, schedule, use Buffer or write to Drive. The
[growth advisor](growth-system.md#growth-advisor) section owns what it reads and its limits.

## Community radar

Both departments look for conversations where Gameómetro can genuinely help, and draft
a reply for each one ([#696](https://github.com/rubhern/videogame-platform/issues/696)).
The owner wants a wide and varied choice and picks the ones that fit (owner decision,
2026-12-13), so the two radars search the same networks and may propose the same
conversation. Each proposal says which department found it.
In third-party communities, posting stays with the owner ([guardrail 5](README.md#guardrails)).
On X, Instagram, TikTok and YouTube, the Claude department posts a reply from the
brand's account once the owner approves that conversation
([autonomy decisions](roadmap.md#autonomy-decisions)).

| Department | When | Delivered through |
|---|---|---|
| ChatGPT | Tuesdays and Thursdays, 12:30 | Its private community page and a private message to the owner |
| Claude | Tuesday and Thursday [daily digests](daily-digest.md) | The digest's *Conversaciones* block |

Each department keeps up to five conversations per run, at most ten a week. Both follow
the same rules:

- **Sources.** Every network and forum where a conversation can be read, with a few
  searches per network and run, never bulk collection. Bluesky, Reddit, forums and
  YouTube are read without signing in. X, Instagram and TikTok are searched from the
  brand's own accounts, like a person would, and the search stops if a network asks for
  a verification. A department never joins a server, group or community to read it, so
  Discord stays out. Comments and mentions on Gameómetro's own profiles belong to the
  [daily digest](growth-system.md#daily-digest), not to the radar.
- **Selection.** A conversation qualifies when Gameómetro's public data answers it: a
  question about upcoming releases, a release date, what to play on a platform or how a
  game is rated. Conversations in Spanish come first. Candidates are scored by
  relevance, then by recency, and only recent threads that still accept replies are
  kept. Threads about a person, any harassment or conflict, and legal, rights or
  privacy questions are skipped.
- **Draft.** The reply follows the [brand voice](brand-voice.md#5-a-reply-in-someone-elses-thread).
  It answers the question first, with facts checked against Gameómetro's public site.
  It mentions Gameómetro only when that is genuinely relevant and the community's rules
  allow it. On X, Instagram, TikTok and YouTube, a link to
  Gameómetro carries the `radar` campaign of the
  [UTM convention](utm-convention.md#links-to-copy); on any other network it carries no
  parameters.
- **Entry.** Each conversation comes with:
  - the department that found it;
  - the public thread link;
  - the question, paraphrased in one line;
  - the community's self-promotion rule;
  - the draft reply, and whether it mentions Gameómetro.
- **Before posting.** Whoever posts the reply, agent or owner, opens the thread again
  first and checks that the brand has not already replied, because the other department
  may have proposed the same conversation. If it has, the reply is dropped.
- **Personal data.** Only the thread link identifies anyone. No names, handles, profile
  details or copies of other people's posts are kept, as the
  [data-protection record](../development/data-protection.md#record-of-processing-activities)
  requires.
- **Measurement.** Each department counts the conversations it proposed and how many the
  owner answered: ChatGPT in its weekly summary, Claude in the digest's *ejecución*
  documents. The counts never name who wrote the conversations, and they show which
  radar's proposals the owner actually uses.

## Video ideas

Every week both departments propose ideas for short vertical videos (Reels, TikTok and
Shorts), and the owner picks the ones to make
([#693](https://github.com/rubhern/videogame-platform/issues/693), owner decision
2026-12-13). An idea costs little and a finished video costs a lot, so only the ideas
the owner picks are produced.

| Department | When | Delivered through |
|---|---|---|
| Claude | The Friday [daily digest](daily-digest.md) | The digest's *Ideas de vídeo* block |
| ChatGPT | The Sunday weekly operating review | Its private summary to the owner |

Each department proposes **one idea per block** every week:

| Block | What it shows |
|---|---|
| **Funcionalidad** | One real use of the live site: marking a game as wished, setting *Jugando*, searching for a game. Only features already in production, under their [glossary](../product/glossary.md) labels |
| **Información con la web** | Useful information found on Gameómetro: the week's releases, next month's, upcoming indies. Facts come only from Gameómetro's data ([guardrail 2](README.md#guardrails)) |
| **Humor** | Video-game humour unrelated to the site, in the [brand voice](brand-voice.md#tone). Original material only: no game footage, other people's memes or music the brand has no right to use |
| **Libre** | Anything else the department expects to attract people, within the voice and the guardrails |

- **No technical limits on ideas.** A department proposes what it thinks will work,
  whether or not it can produce it itself. How an idea is made, and with which tool,
  is decided when the owner picks it.
- **Idea.** Each idea has its block, the hook for the first second, a short script, what
  is seen on screen, where its facts come from and why it could work.
- **Choice.** The owner picks the ideas to make and who produces each one: either
  department, or the owner. Two or three videos are made a week in total, and the
  [weekly release video](#weekly-release-video) is one of them, so one or two come from
  the ideas. An idea handed to the other
  department goes to it through the *Entregas* folder.
- **Publishing.** Every video is approved before it goes out. The department that
  produced it schedules it, as with any other piece ([scheduling](#scheduling)).
- **Measurement.** Each published video that comes from an idea carries its block and
  the department that proposed it. The weekly summary reports its views, non-follower
  reach and social sessions by [campaign](utm-convention.md). Experiment E5 compares the
  blocks and the departments.

## Weekly release video

Every week the Claude department produces one short vertical video about a **single
release**, for Reels, TikTok and Shorts (owner decision, 2026-12-28).

- **Quota.** It counts towards the existing two or three videos a week; it does not add
  one.
- **Approval.** The owner approves each video before Claude [schedules](#scheduling) it.
- **Facts and images.** The same [release checks and image rules](#data-and-assets) apply
  as to any other piece, and links use the `video` [campaign](utm-convention.md).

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
