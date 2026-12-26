# ADR-0054 — Publish social posts through Buffer's free plan

- **Status:** Accepted
- **Date:** 2026-12-13
- **Owner:** Ruben Hernandez
- **Issue:** [#692](https://github.com/rubhern/videogame-platform/issues/692)
- **Related:** [route comparison](../research/social-publishing-routes.md),
  [growth system design](../marketing/growth-system.md#channels)

## Context

The [weekly action plan](../marketing/growth-system.md#weekly-loop) asks for 7–10 posts
a week, and the owner already publishes each weekly piece on Instagram, TikTok and
YouTube Shorts. Metricool's free plan publishes 20 posts a month and counts one post
per network. In practice it published one network per piece, and the owner copied the
rest to the other networks by hand.

The growth design requires an ADR before a route holds credentials outside the existing
services. Buffer would hold the brand accounts' publishing connections, and its
connectors would give the ChatGPT department and Claude a way to schedule into it.

## Decision

Publish approved posts through **Buffer's free plan**. It has three channels (Instagram,
TikTok, YouTube), ten queued posts per channel at a time, and no monthly cap.

- **Who schedules.** The ChatGPT department schedules each approved piece on the
  channels it is meant for, through Buffer's official connector. Claude's Buffer
  connector is a fallback. Claude may use it only for an item the owner has approved,
  after the owner's "adelante" in that session. The [2026-12-13 amendment](#amendment-2026-12-13) adds
  Claude's own approved videos, and the [2026-12-26 amendment](#amendment-2026-12-26)
  replaces this split.
- **Approval does not change.** Every post is still approved under the
  [autonomy matrix](../marketing/growth-system.md#autonomy-matrix). Buffer removes the
  manual copying, not the approval.
- **Metricool stays for analytics.** That includes the growth advisor's read-only
  connector. It is also the fallback publisher, within its free cap, for any format
  Buffer cannot publish automatically.
- **Credentials.** The owner connects the networks in Buffer and the Buffer connectors
  in ChatGPT and claude.ai. No password or API key appears in a chat, handoff, log or the
  repository (guardrail 6). The strategist's unattended run does not get Buffer's tools.
- **Stop.** Pause Buffer's queue. Disconnecting a connector stops an agent from
  scheduling but does not stop posts already queued.

The owner's test on 2026-12-13 published one video automatically and publicly on all
three networks.

## Amendment 2026-12-13

The owner decided that both departments propose weekly
[video ideas](../marketing/departments.md#video-ideas) and that the department that
produces a chosen video also publishes it
([#693](https://github.com/rubhern/videogame-platform/issues/693)). So Claude's Buffer
connector is no longer only a fallback:

- Claude schedules the videos it produced once the owner has approved each one. It
  does so after the owner's "adelante" in that session, and after checking the shared
  calendar.
- The ChatGPT department still schedules everything else.
- The same piece is never scheduled by both departments.

The rest of the decision is unchanged.

## Amendment 2026-12-26

The owner decided that each department schedules in Buffer the pieces it produces, of any
format, once the owner has approved them. This replaces who schedules in the original
decision and in the 2026-12-13 amendment:

- The ChatGPT department schedules its own pieces, no longer everything except Claude's
  videos.
- Claude schedules its own pieces, no longer only its videos, and stops being a fallback
  for the other department's.
- The same piece is never scheduled by both, and the shared calendar is checked before
  scheduling.
- Metricool stays for analytics and for the formats Buffer cannot publish.

Approval, credentials and the stop action are unchanged. The
[departments page](../marketing/departments.md#scheduling) owns the current split.

## Alternatives considered

- **Native schedulers for the overflow.** No new supplier, but it keeps the manual
  copying, which is the cost #692 set out to remove.
- **Metricool Starter.** Removes the cap for a monthly fee. There is no evidence yet that
  social posts bring visits to the site, so the fee has nothing to weigh against (D7).
- **An own publisher.** Gains Instagram only, because TikTok and YouTube keep uploads
  from unaudited clients private. It would need a token and a running component.

## Consequences

- One queue for all three networks, and the approved weekly pieces go out without
  copying by hand.
- A supplier holds publishing access to the three brand accounts. Buffer receives the
  brand's posts and media, not Gameómetro users' personal data.
- Buffer's connector takes media by public link, not by upload. Each piece must be
  reachable at a public URL until it publishes.
- Some formats fall back to a phone reminder (for example, Instagram music or stickers).
  Those formats stay in Metricool or are finished by hand.
- AI-content labels and TikTok's commercial disclosure have not yet been checked in
  Buffer. Until they are, a piece that needs one is labelled by hand after publishing or
  goes through Metricool.

## Reconsider when

- Buffer's free plan loses the channels, the queue or the connector.
- A fourth network becomes active (Free allows three channels).
- Social posts show a measurable effect on sessions, which reopens a paid plan under D7.
- A recurring format qualifies for publishing without per-post approval (D3); that
  automation is decided then, against this route.
