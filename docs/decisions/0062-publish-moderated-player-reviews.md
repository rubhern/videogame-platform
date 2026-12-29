# ADR-0062: Publish moderated player reviews

- **Status:** Accepted (owner decision, 2026-12-28)
- **Owner:** Ruben Hernandez
- **Scope:** Written game reviews and their moderation (#541)

## Context

A written review is the first public text a player authors in Gameómetro. One person
operates the service, so moderation has to stay small, reach that person by email and
work before anything is public.

## Decision

- Ratings owns reviews, reports and moderation in its own tables. A review is
  independent of a rating: neither creates, changes or removes the other, and no
  review takes part in a score. The author may show their current score beside the text.
- The author signs with the alias of [ADR-0053](0053-publish-revocable-player-profiles-by-alias.md).
  Choosing one to sign a review does not publish the profile.
- The first two reviews of each author wait for approval. Later ones publish at once,
  unless the text carries a link, an email address, a phone number or a term the
  operator holds. A rejection or a hiding returns the author to prior approval.
- One row keeps the published text and at most one waiting text, so an approved
  version stays public while its edit waits.
- Anyone can report a review without an account. A report never hides a review by
  itself, and nothing about the person reporting is stored.
- The existing catalogue operator role moderates, inside the existing administration page.
- The notice to the operator goes through the feedback mail channel: at once, then
  grouped for an hour. It names games and links to the panel, never the text.
- Resolved reports and moderation decisions are deleted after twelve months. This is a
  product choice, not a confirmed legal term.

## Alternatives

- **Publish first, moderate on report.** Less work, but a new account could publish
  spam or insults until somebody reports them.
- **Approve everything.** Safest, but the queue grows with the community and trusted
  authors gain nothing.
- **Automatic or external text moderation.** It sends personal text to a third party
  and needs its own evaluation.
- **A moderation module or role.** One operator does not justify the extra boundary.

## Consequences

- Publication depends on one person's attention; a waiting review can stay unread.
- The checks for links, contact details and held terms are simple and can be avoided.
  Reports cover what they miss.
- Without the feedback mail channel nobody is notified. The queue still works.
- The operator role now covers personal text. Review that before granting it to
  another person.
- Reopen this decision if the queue stays unattended for days, reports become an
  attack, or a second moderator is needed.

[The use cases](../architecture/application/mvp-use-cases.md#written-reviews-uc-032-and-uc-033-post-mvp-541)
own the behaviour and the [processing record](../development/data-protection.md#record-of-processing-activities)
the personal data.
