# Growth and promotion roadmap

- **Status:** Proposed (owner review pending, 2026-11-30)
- **Owner:** Ruben Hernandez

This is the working plan for the [growth and promotion area](README.md). It covers the
phases, the expected growth and how it is reviewed, the next actions, and the issues.
GitHub Issues own the work once an item is created: its entry here becomes a link. Delete
entries that are done or dropped instead of keeping a completed checklist.

## Phases

| Phase | Goal | Autonomy | Exit condition |
|---|---|---|---|
| **1. Measure** | Know where visitors come from, what search engines index and how pages perform | Read and propose | Three consecutive weekly reports, with at least one decision taken from them, and the first targets set |
| **2. Voice and drafts** | Have consistent, grounded social posts ready each week with little owner effort | Draft and approve | A month of weekly posts published from approved drafts |
| **3. Automate what works** | Publish recurring formats without manual steps where the channel allows it | Publish recurring formats | Owner decision per format and channel |
| **4. Paid promotion** | Spend where it gives the most impact per euro | Never delegated | An owner decision per proposal; marketing has no fixed budget for now ([guardrail 1](README.md#guardrails)) |

Phases 1 and 2 can overlap. Phase 3 needs evidence from phase 2. Phase 4 has no plan of
its own: each paid proposal is decided when it is made.

## Growth expectations and review

Growth is planned as expected ranges that are reviewed regularly. A miss leads to a
diagnosis first and a correction second. Set targets from the measured baseline and keep
the readings private.

### Indicators

Prioritize activation and return when assessing growth. Reach helps explain how
players discover Gameómetro. See the [growth system](growth-system.md#measurement).

Use four consecutive Monday–Sunday weeks from the
[visibility reports](../../tools/visibility-report/README.md), ending at least three
days before collection. Keep the source calendar, extraction date and any filter
changes with each reading. Missing, partial and failed readings stay separate from
observed zeroes.

| Indicator | How to read it | Coverage and bias |
|---|---|---|
| Search impressions | Use Search Console Search Analytics for the domain, Web, no dimensions or filters, weekly total impressions. | Results can settle late. Query and page lists omit rows, so use the property total. |
| Indexed game pages | In Search Console, Page indexing → Indexed, record the report date and count for each disjoint game sitemap under `/sitemaps/games/`. Sum only a complete partition set for the same date. | Unavailable without that breakdown. Site totals include other routes, submitted URLs can be unindexed and inspection samples cannot establish the count. |
| Social audience and post reach | For each active profile record Sunday closing followers or subscribers and weekly post reach by format. Use Metricool Evolution or the network's equivalent insights. Keep the source and format fixed. | Record the sum of reported daily reach separately from unique weekly audience. Repeat viewers can count several times. Flag partial connection history and unavailable reach. Views are a separate measure. |
| Visits | Use GA4 Traffic acquisition, Sessions by Session default channel group. Retain the total and inspect Session source / medium for attribution. | Only consenting visitors appear. Internal traffic filters change comparability. The collector's top sources are truncated. |

[First-week activation](../development/observability.md#first-week-activation)
uses the restricted operator reading after deployment. Record each mature
creation cohort while its coverage is complete. Removed accounts and synthetic
human accounts affect the result.

[Verified sign-ups](../development/observability.md#verified-sign-ups) use
the first verification week after deployment. Record the private operator
reading for each closed week. A delayed verification can belong to a different
week than the activation cohort. Avoid dividing the two weekly counts.

[Return](https://github.com/rubhern/videogame-platform/issues/780) remains
**pending**. For each closed Madrid calendar month count players with a rating
or library change in at least two ISO weeks inside that month. Activity totals
cannot distinguish repeat players. Current state loses earlier changes.

### Expected shape (hypothesis)

This is general experience with new content sites, not Gameómetro evidence:

- **Months 1–3:** indexed pages and impressions grow first, while clicks stay low.
  Social reach depends almost entirely on posting consistency.
- **Months 3–6:** long-tail searches (individual games, release dates, platform
  rankings) start bringing visits. Sign-ups follow visits with a lag.
- **After six months:** growth depends on return and word of mouth (share images,
  public profiles) more than on new channels.

### Targets

After four comparable weekly readings, propose a lower bound and an expected
weekly value for the next quarter. A starting hypothesis for small counts is the
observed minimum and the median rounded to a whole count. Explain outliers and
record why the range is useful. If coverage changes or the series is unstable,
record the gap and the next review date. Assess return over complete months only.

The owner approves ranges and revisits them each quarter. Keep the readings,
proposals, approvals and reasons for changes in the private Google Drive document
for that quarter.

### Review cadence

- **Weekly:** the visibility report (#647) flags any indicator below its lower bound,
  and the [weekly growth loop](growth-system.md#weekly-loop) (#690) closes the
  experiments that are due and proposes at most three new ones.
- **Monthly:** the owner and the agent review the month against the ranges and decide
  actions.
- **Quarterly:** targets are re-set and the phase plan is revisited.

### When an indicator misses

An indicator below its lower bound for three consecutive weeks, or for a whole monthly
review, starts a diagnosis. Work down the stages, because a problem early in the funnel
explains everything after it:

1. **Measurement.** Is the data real? Check for a tracking break, consent-rate change,
   GA4 configuration, a deploy that changed routes, or bot traffic.
2. **Technical reach.** Are pages indexed, fast and error-free? Check Search Console
   exclusions, Core Web Vitals, 404s and the #537 rendering triggers.
3. **Attraction.** Do impressions turn into clicks? Low CTR points at titles,
   descriptions, link previews or post formats.
4. **Conversion.** Do visits turn into sign-ups? Check the landing pages for each source
   and the registration journey.
5. **Value.** Do players rate and come back? If not, the issue is product value, not
   promotion, and it goes to the [Product Brief](../product/product-brief.md) evidence.

Each diagnosis ends in one of three outcomes: an issue with a corrective action and the
indicator it should move; a revised range, with the reason; or an explicit decision to
wait, with a date to look again. Corrections are hypotheses too, and the next review
checks whether they moved the indicator.

## Autonomy decisions

Owner decisions that change what an agent may do, for both [departments](departments.md):

| Date | Decision | Level |
|---|---|---|
| 2026-12-07 | Agents may contact anyone who can help Gameómetro grow (creators, press, curators, directories, other sites), under [guardrail 8](README.md#guardrails) | Act and report |
| 2026-12-07 | Posts on Gameómetro's own profiles may use IGDB images in any format, including scheduled publishing ([ADR-0001](../decisions/0001-reference-igdb-cover-images.md#amendment-2026-12-07)) | Unchanged: each post is still approved |
| 2026-12-07 | A format qualifies for publishing without per-post approval after four consecutive approved weeks with no edits on a channel ([growth system D3](growth-system.md#owner-decisions)); each promotion is confirmed here | Publish recurring formats, per format and channel |
| 2026-12-12 | Zero-cost items of the strategist's weekly action plan inside the guardrails are approved unless the owner vetoes them within 24 hours; spending, national or international media, a new place for the brand and legal, rights or privacy matters still need an explicit yes ([growth system D10](growth-system.md#owner-decisions)) | Unchanged levels; approval is by default and running still needs the owner's "adelante" |
| 2026-12-15 | The Claude department may post a [community radar](departments.md#community-radar) reply in someone else's public thread from Gameómetro's own account on X, Instagram, TikTok or YouTube, once the owner approves that conversation in the daily digest session. Reddit, forums, Discord, groups and servers stay with the owner ([guardrail 5](README.md#guardrails)) | Draft and approve, per conversation |
| 2026-12-26 | Each department [schedules in Buffer](departments.md#scheduling) every piece it produces, not only Claude's videos, once the owner has approved it | Unchanged: Draft and approve |
| 2026-12-28 | The weekly releases carousel is retired on every network; at most one [carousel](departments.md#carousels) a month and specials remain. The Claude department produces and schedules a [weekly video about a single release](departments.md#weekly-release-video), within the existing two or three videos a week | Draft and approve, always: neither moves to publishing without per-post approval |

Scheduling an approved post in the publishing tool stays at **Draft and approve**.
No format has qualified yet.

## Next actions

| # | Action | Who | Depends on |
|---|---|---|---|
| A1 | Look at Search Console again on 2026-12-15 and close #649 | Owner, with the agent | — |
| A2 | Finish the weekly visibility report (#647); its GA4 section needs the numeric property ID | Agent; owner provides the ID | — |
| A3 | Set the first quarterly ranges after four weekly reports (#651) | Owner, with the agent | A2 |

## Issues

### Now

- [#647](https://github.com/rubhern/videogame-platform/issues/647) — weekly visibility
  report from Search Console, GA4 and PageSpeed Insights.
- [#649](https://github.com/rubhern/videogame-platform/issues/649) — first Search Console
  indexing baseline.
- [#651](https://github.com/rubhern/videogame-platform/issues/651) — growth baseline and
  first quarterly ranges, after four weekly reports (#647, #649).
- [#689](https://github.com/rubhern/videogame-platform/issues/689) — design of the
  agent-run growth system ([accepted design](growth-system.md)); its increments order
  the issues below.
- [#690](https://github.com/rubhern/videogame-platform/issues/690) — weekly growth loop
  with a strategist and a private experiment log.
- [#695](https://github.com/rubhern/videogame-platform/issues/695) — platform pages in the
  sitemap; after the release, check in Search Console that they are discovered.

### Next

- [#692](https://github.com/rubhern/videogame-platform/issues/692) — publishing through
  Buffer's free plan ([ADR-0054](../decisions/0054-publish-social-posts-through-buffer-free.md)),
  then automatic publishing of qualified formats.
- [#693](https://github.com/rubhern/videogame-platform/issues/693) — weekly short vertical
  video ideas from both departments, in four blocks ([video ideas](departments.md#video-ideas)),
  and the [weekly release video](departments.md#weekly-release-video).
- [#694](https://github.com/rubhern/videogame-platform/issues/694) — recurring SEO audit
  with prioritized fixes; it needs #649.
- [#697](https://github.com/rubhern/videogame-platform/issues/697) — data stories and
  outreach that earn links.
- [#696](https://github.com/rubhern/videogame-platform/issues/696) — community radar
  with replies drafted for the owner ([departments](departments.md#community-radar)).

### Later

- [#698](https://github.com/rubhern/videogame-platform/issues/698) — free directories and
  curated lists.
- **Paid promotion.** Each proposal becomes an issue or an owner decision when an agent
  makes it (phase 4).

## Related existing work

- [#529](https://github.com/rubhern/videogame-platform/issues/529) — learning to read
  GA4; the weekly report reuses its questions.
- [#536](https://github.com/rubhern/videogame-platform/issues/536) and
  [#619](https://github.com/rubhern/videogame-platform/issues/619) — branded share images
  that let players promote Gameómetro themselves.
- [#589](https://github.com/rubhern/videogame-platform/issues/589) — the social
  carousel tool, available to operators and no longer used weekly
  ([carousels](departments.md#carousels)).
