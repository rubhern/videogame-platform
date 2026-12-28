# ADR-0059: Count verified self-registrations by first verification week

- **Status:** Accepted (owner decision, 2026-12-27)
- **Owner:** Ruben Hernandez
- **Scope:** First verified sign-ups (#778)

## Context

Verification events may repeat. A registration can be verified weeks later or
arrive with a trusted email through [the broker flow](0045-offer-google-and-microsoft-sign-in-through-keycloak-brokering.md).
Current account totals cannot establish either provenance or verification week.

## Decision

Allow one image-level Keycloak listener for the two Gameómetro realms.
On successful self-registration, store a pending marker or the Madrid ISO week
if the email is already verified. Only successful email verification can turn a
pending marker into a week. Keep that first week until account deletion.
Include local and social sign-ups, including people who later become operators.
Exclude service accounts, administrative creation, imports and linking an
existing identity. Preserve the [identity boundary](0007-use-keycloak-as-the-initial-identity-provider.md).

## Consequences

The listener runs with the Keycloak transaction. A restricted operator reads
only the weekly aggregate. General event storage and logging listeners stay
disabled. No event history, exact verification timestamp, profile field for
editing, new token claim or product database copy is needed. A deleted account
drops out of subsequent readings. No earlier verification can be reconstructed
from the current email flag. See [coverage and readings](../development/observability.md#verified-sign-ups).
Revisit if account provenance, access, retention or the Keycloak event contract changes.
