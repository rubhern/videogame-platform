# ADR-0058: Measure first-week rating activation with temporary weekly timestamps

- **Status:** Accepted (owner decision, 2026-12-27)
- **Owner:** Ruben Hernandez
- **Scope:** First-week activation (#779)

## Context

The [growth indicator](../marketing/roadmap.md#indicators) needs account creation
time and evidence of a committed rating. Account totals, command counters and
current ratings lose the relationship, the timing or removed ratings.
[ADR-0007](0007-use-keycloak-as-the-initial-identity-provider.md) keeps the
identity database outside product ownership.

## Decision

Ratings retains the first creation time per internal user and Madrid ISO week
for at most 28 days, independently of the rating's subsequent removal. Keep no
game or score in this record. Account erasure includes these rows. A restricted
owner operation may match them to account identifiers and creation times in the
product realm. Include all human accounts regardless of sign-in method and
exclude service accounts. Only the aggregate leaves that operation.

## Consequences

The application needs no identity database grant. A transactional insert adds
one indexed write path and can fail the rating transaction. A full activity
history, per-player metric dimensions and analytics tracking would exceed the
approved purpose. A weekly operator reading is needed while coverage is intact.
See [activation measurement](../development/observability.md#first-week-activation)
for coverage and recovery limits. Revisit before extending access, retention,
the population or the purposes of this data.
