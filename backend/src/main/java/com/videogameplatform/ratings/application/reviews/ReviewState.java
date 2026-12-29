package com.videogameplatform.ratings.application.reviews;

import com.videogameplatform.ratings.domain.Review;
import java.time.Instant;
import java.util.List;

/**
 * What a review says and why it is or is not public. {@code status}, hold and moderation reasons
 * are the stable names of the domain vocabulary.
 *
 * @param published the approved text, present also while the review is hidden
 * @param draft the later text that waits or was rejected, or null
 */
public record ReviewState(
        String status,
        boolean publiclyVisible,
        boolean hidden,
        Version published,
        Instant publishedAt,
        Version draft,
        List<String> holds,
        Moderation moderation) {

    public record Version(String text, boolean containsSpoilers) {}

    public record Moderation(String reason, String note, Instant decidedAt) {}

    public ReviewState {
        holds = List.copyOf(holds);
    }

    public static ReviewState of(Review review) {
        var published = review.published();
        var draft = review.draft();
        var why = review.moderation();
        return new ReviewState(
                review.status().name(),
                review.publiclyVisible(),
                review.hidden(),
                published == null ? null : version(published.version()),
                published == null ? null : published.publishedAt(),
                draft == null ? null : version(draft.version()),
                draft == null
                        ? List.of()
                        : draft.holds().stream().sorted().map(Enum::name).toList(),
                why == null
                        ? null
                        : new Moderation(why.reason().name(), why.note(), why.decidedAt()));
    }

    /** The author's latest text. */
    public Version latest() {
        return draft != null ? draft : published;
    }

    private static Version version(Review.Version version) {
        return new Version(version.text().value(), version.containsSpoilers());
    }
}
