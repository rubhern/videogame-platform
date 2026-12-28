# ADR-0061: Measure monthly return across distinct weeks

- **Status:** Accepted (owner decision, 2026-12-28)
- **Owner:** Ruben Hernandez
- **Scope:** Monthly returning players (#780)

## Context

The [growth indicator](../marketing/roadmap.md#indicators) needs evidence of
activity on both sides of a week boundary inside the same month. Current
ratings and library entries lose earlier changes. The first-week activation
record omits library actions and expires before some months end.

## Decision

Catalogue owns one temporary row per internal player and Madrid calendar month.
Store the first active ISO week's Monday. A different week replaces it with a
return marker. Keep neither action details nor a sequence of visits. Delete
the row on account erasure or within seven days after month end.

Ratings notifies Catalogue through its rated-games application contract inside
the rating transaction. A Catalogue-owned PostgreSQL trigger
observes library membership, state and position changes by the application role
in the same database. It passes only the owner identifier to the same function.
The unique key serializes concurrent activity. The operator reads only totals
from the product database. No identity join or external analytics is needed.

## Consequences

The extra write can abort the originating transaction. A new library write path
or a change to the runtime role requires reviewing this trigger. Deletions can
reduce a later reading. Missed months cannot be reconstructed. Follow the
[reading and recovery procedure](../development/observability.md#monthly-return).
