# Social publishing routes beyond Metricool's free cap

- **Status:** Decided (#692). Point-in-time evidence from 2026-12-12; the owner chose
  route B on 2026-12-13 ([ADR-0054](../decisions/0054-publish-social-posts-through-buffer-free.md)),
  and the [growth system design](../marketing/growth-system.md#channels) owns the current
  route.

## Question

The [weekly action plan](../marketing/growth-system.md#weekly-loop) asks for 7–10 posts
a week (D9). Metricool's free plan publishes 20 posts a month. Which no-cost routes
publish more, and how do they compare with a paid Metricool plan on posts gained, owner
effort, account risk and credential handling?

## Facts checked on 2026-12-12

A fact marked *unverified* comes from a third-party page or conflicting sources.

**Metricool Free.** One brand, one profile per network, LinkedIn and X excluded. The
cap counts **published** posts per calendar month, and a post sent to several networks
counts once per network: one video on TikTok, Reels and Shorts uses three of the 20.
Posts scheduled beyond the cap wait until the next month
([plan differences](https://help.metricool.com/en/main-differences-between-free-and-paid-plans-bl0v9)).
Instagram, TikTok and YouTube Shorts all publish from the free plan today, as Gameómetro's
own published posts show.

**Measured demand.** In December the ChatGPT department publishes one piece to one
network at a time, at roughly four to five posts a week, which reaches the cap in the
last week of the month. D9's 7–10 posts a week is 30–43 a month: Metricool Free covers
about half.

| Route | Networks | Posts gained per month | Owner effort | Account risk | Credentials |
|---|---|---|---|---|---|
| **A. Native schedulers for the overflow.** Meta Business Suite (Instagram), TikTok Studio on the web, YouTube Studio | All three | Unlimited within each network's own limits | One upload per post in each network's tool, about 3–5 minutes each; 10–23 uploads a month at the D9 pace | None: the network's own tool | None new: the owner's existing sign-in |
| **B. A second free scheduler.** Buffer Free: 3 channels, 10 queued posts per channel, refilled as they publish, no monthly cap ([pricing](https://buffer.com/pricing)). Publer Free is similar: 3 accounts, 10 pending posts each ([Publer Free](https://publer.com/help/en/article/what-is-included-in-publer-free-dliovh)) | Instagram, TikTok business profile, YouTube Shorts | Unlimited at a 10-post queue per channel | Creating the account and connecting the networks once; then the same scheduling work as in Metricool, in a second calendar | Low. Buffer says some formats on these networks fall back to a phone reminder that the owner finishes by hand (*unverified* which formats on Free) | A new supplier holds OAuth connections to the three brand accounts |
| **C. Other free plans.** Zoho Social Free has no TikTok or YouTube ([pricing](https://www.zoho.com/social/pricing.html)); Later and Hootsuite have no free plan (*unverified*, third-party) | Instagram at most | None useful | — | — | — |
| **D. Own publisher.** A script on the Instagram API, or self-hosted Postiz (AGPL-3.0), whose self-hosted edition needs its own developer app and approval per network ([README](https://github.com/gitroomhq/postiz-app)) | Instagram only in practice: TikTok and YouTube keep uploads from an unaudited client private ([channels](../marketing/growth-system.md#channels)) | Instagram: 50–100 a day, Meta's pages disagree ([content publishing](https://developers.facebook.com/docs/instagram-platform/content-publishing/)) | An app, a token, a running process and its upkeep | Medium: a token for the brand account in Gameómetro's hands | A new credential store and a running component: an ADR first |
| **E. Paid reference: Metricool Starter.** From about EUR 16 a month billed yearly or EUR 20 monthly (*unverified* which figure is which) ([pricing](https://metricool.com/pricing/)) | All three, plus the networks Free excludes | Unlimited, subject to fair use | None beyond today's | None new | None new |

**Native scheduler windows, *unverified*.** Instagram: up to 25 posts a day and 75 days
ahead from the app, or 30 days without a Meta One subscription according to another Meta
page ([Instagram help](https://help.instagram.com/iphone-app/439971288310029),
[Meta One](https://www.meta.com/help/subscriptions/1931535524918664/)). TikTok: 15 minutes
to 10 days ahead on the web, for business and creator accounts
([TikTok](https://ads.tiktok.com/business/en/blog/introducing-video-scheduler-now-you-can-plan-tiktoks-in-advance));
one third-party guide says 30 days. YouTube: scheduling is part of YouTube Studio's
visibility step; the daily upload limit depends on feature access
([feature access](https://support.google.com/youtube/answer/9890437)).

## Controls each route needs

The issue asks for calendar capacity across routes, a log of every post traceable to its
source data, and one documented action that stops all publishing.

- **One stop action.** Metricool alone has one: pause the queue. Route A keeps it if the
  overflow posts are uploaded live, never queued in a native scheduler; a queued native
  post would add a stop step per network. Route B adds a second queue to pause. Route D
  adds a process to stop.
- **Log.** Metricool keeps every post and the ChatGPT department's daily recap reconciles
  them. Overflow posts from route A or B need the same recap line, with the network link
  and the source piece.
- **Capacity.** The weekly plan states how many posts go through Metricool and how many
  through the overflow route, so the cap is never discovered on publish day.

## Assessment

- **A** gains every missing post at no cost and with no new supplier, for about one to two
  hours of owner work a month at the D9 pace. It is what D9 already says until #692
  decides.
- **B** removes most of that manual work, but adds a supplier holding the brand
  accounts, a second calendar for the ChatGPT department, and the reminder fallback.
  Under the [runtime rule](../marketing/growth-system.md#runtime-and-controls) it holds
  credentials outside the existing services, so it needs an ADR first, and an entry in
  the [supplier register](../development/data-protection.md).
- **C** and **D** do not pay off: C does not cover the networks, and D gains Instagram
  only, at the cost of an ADR, a token and a running component.
- **E** removes the manual work for a monthly fee. Under D7 it competes on impact per euro;
  there is no evidence yet that social posts move Gameómetro's sessions, so the
  comparison has no benefit side to weigh.

**Proposal.** Route A now, with overflow posts uploaded live so that pausing Metricool
stays the single stop action. At the first monthly quota review (January), the strategist
compares the hours route A cost with Metricool Starter's fee and the social sessions by
campaign, and proposes Starter under D7 only if the posts show an effect. Route B stays
the fallback if the manual work grows and the owner prefers no spend.

## Owner decision

The owner corrected the demand on 2026-12-13. Each weekly piece already goes to all
three networks, Metricool publishing one and the owner copying the rest by hand, so
about 15 posts a week. Route A therefore automates nothing. The owner chose route B,
on the condition that an agent schedules into it as the ChatGPT department does in
Metricool. Buffer's official connector, included in the free plan, allows that
([Buffer MCP](https://buffer.com/mcp)). The owner's test published one video
automatically and publicly on Instagram, TikTok and YouTube.

## Limitations

- Prices and limits come from vendor pages read on one day; vendors change them often.
- Native scheduler windows rely on secondary sources where the official help page could
  not be read.
- The owner-effort figures are estimates, not measurements.
