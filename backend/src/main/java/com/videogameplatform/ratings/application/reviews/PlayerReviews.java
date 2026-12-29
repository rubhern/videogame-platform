package com.videogameplatform.ratings.application.reviews;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Written reviews of one game (UC-032). Author identifiers are for internal use: delivery resolves
 * them to a public alias and never returns them.
 */
public interface PlayerReviews {
    Page<PublicReview> published(String gameId, int page, int pageSize);

    Optional<OwnReview> find(String userId, String gameId);

    /**
     * @param hasAlias whether the author holds a public alias, which only Identity knows
     */
    OwnReview create(String userId, String gameId, Text text, boolean hasAlias);

    OwnReview edit(String userId, String gameId, Text text, String expectedVersion);

    void delete(String userId, String gameId, String expectedVersion);

    /** Anonymous; it asks the operator to look and never changes what is public (UC-033). */
    void report(String reviewId, String reason, String details);

    /** Every review of one author in bounded batches. */
    void export(String userId, Consumer<Exported> consume);

    record Text(String text, boolean containsSpoilers, boolean showScore) {}

    record PublicReview(
            String reviewId,
            String authorId,
            String text,
            boolean containsSpoilers,
            BigDecimal score,
            Instant publishedAt,
            Instant editedAt) {}

    record OwnReview(
            String reviewId,
            String gameId,
            ReviewState state,
            boolean showScore,
            Instant createdAt,
            Instant updatedAt,
            String versionToken) {}

    record Exported(String title, OwnReview review) {}

    record Page<T>(List<T> items, long totalItems) {
        public Page {
            items = List.copyOf(items);
        }
    }
}
