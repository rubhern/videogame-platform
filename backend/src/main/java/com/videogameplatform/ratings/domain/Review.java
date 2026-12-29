package com.videogameplatform.ratings.domain;

import java.time.Instant;
import java.util.Set;

/**
 * Moderation state of one review: the approved text, and at most one later text that waits for the
 * operator or was refused. Either may be absent, never both. A transition that does not apply
 * throws {@link IllegalStateException}.
 */
public record Review(Published published, Draft draft, boolean hidden, Moderation moderation) {

    public enum Status {
        PUBLISHED,
        PENDING,
        REJECTED,
        HIDDEN
    }

    public record Version(ReviewText text, boolean containsSpoilers) {}

    public record Published(Version version, Instant publishedAt, Instant editedAt) {}

    public record Draft(
            Version version, boolean rejected, Instant submittedAt, Set<ReviewHold> holds) {
        public Draft {
            holds = Set.copyOf(holds);
        }
    }

    public record Moderation(ReviewReason reason, String note, Instant decidedAt) {}

    public Review {
        if (published == null && (draft == null || hidden)) {
            throw new IllegalArgumentException("A review needs a text, and a public one to hide");
        }
        if (moderation == null && (hidden || (draft != null && draft.rejected()))) {
            throw new IllegalArgumentException("A withdrawn text states why");
        }
    }

    public static Review create(Version version, Set<ReviewHold> holds, Instant now) {
        return holds.isEmpty()
                ? new Review(new Published(version, now, null), null, false, null)
                : new Review(null, new Draft(version, false, now, holds), false, null);
    }

    /**
     * The author's new version. Changing only the spoiler warning needs no approval; a new text
     * does whenever {@code holds} is not empty or the review is hidden.
     */
    public Review edit(Version next, Set<ReviewHold> holds, Instant now) {
        if (next.text().equals(latest().text())) {
            return draft == null
                    ? new Review(
                            new Published(next, published.publishedAt(), published.editedAt()),
                            null,
                            hidden,
                            moderation)
                    : new Review(
                            published,
                            new Draft(next, draft.rejected(), draft.submittedAt(), draft.holds()),
                            hidden,
                            moderation);
        }
        if (published != null && !hidden && next.text().equals(published.version().text())) {
            // Back to the text already approved: nothing is left to review.
            return new Review(
                    new Published(next, published.publishedAt(), published.editedAt()),
                    null,
                    false,
                    null);
        }
        var reasons = java.util.EnumSet.noneOf(ReviewHold.class);
        reasons.addAll(holds);
        if (hidden) {
            reasons.add(ReviewHold.HIDDEN);
        }
        if (reasons.isEmpty()) {
            return publish(next, now);
        }
        // Waiting since the first text the operator has not seen, so edits never lose the turn.
        Instant since = pending() ? draft.submittedAt() : now;
        return new Review(
                published,
                new Draft(next, false, since, reasons),
                hidden,
                hidden ? moderation : null);
    }

    public Review approve(Instant now) {
        requireApplicable(pending());
        return publish(draft.version(), now);
    }

    public Review reject(Moderation why) {
        requireApplicable(pending());
        return new Review(
                published,
                new Draft(draft.version(), true, draft.submittedAt(), draft.holds()),
                hidden,
                why);
    }

    public Review hide(Moderation why) {
        requireApplicable(publiclyVisible());
        return new Review(published, draft, true, why);
    }

    public Review restore() {
        requireApplicable(hidden);
        return new Review(
                published, draft, false, draft != null && draft.rejected() ? moderation : null);
    }

    public boolean pending() {
        return draft != null && !draft.rejected();
    }

    public boolean publiclyVisible() {
        return published != null && !hidden;
    }

    /** What the author reads: a waiting text first, then why the latest one is not public. */
    public Status status() {
        if (draft != null) {
            return draft.rejected() ? Status.REJECTED : Status.PENDING;
        }
        return hidden ? Status.HIDDEN : Status.PUBLISHED;
    }

    public Version latest() {
        return draft != null ? draft.version() : published.version();
    }

    private Review publish(Version version, Instant now) {
        return new Review(
                published == null
                        ? new Published(version, now, null)
                        : new Published(version, published.publishedAt(), now),
                null,
                false,
                null);
    }

    private static void requireApplicable(boolean applicable) {
        if (!applicable) {
            throw new IllegalStateException("The decision does not apply to this review");
        }
    }
}
