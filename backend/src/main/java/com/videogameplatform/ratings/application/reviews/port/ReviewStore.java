package com.videogameplatform.ratings.application.reviews.port;

import com.videogameplatform.ratings.application.reviews.PlayerReviews.Exported;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.OwnReview;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.Page;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.PublicReview;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.Decision;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.HeldTerms;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.ModeratedReview;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.View;
import com.videogameplatform.ratings.domain.Review;
import com.videogameplatform.ratings.domain.ReviewReason;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Current-state store. Every transition runs inside one transaction that holds the affected rows,
 * so the rules a text is judged with are the ones in force when it is saved.
 */
public interface ReviewStore {
    /** What decides whether a new text waits: read under the author's lock. */
    record Rules(boolean trusted, List<String> heldTerms) {}

    Page<PublicReview> published(String gameId, int page, int pageSize);

    Optional<OwnReview> find(String userId, String gameId);

    OwnReview create(
            String userId,
            String gameId,
            boolean showScore,
            LocalDate today,
            Instant now,
            Function<Rules, Review> first);

    OwnReview edit(
            String userId,
            String gameId,
            boolean showScore,
            String expectedVersion,
            Instant now,
            BiFunction<Review, Rules, Review> change);

    void delete(String userId, String gameId, String expectedVersion);

    void report(String reviewId, ReviewReason reason, String details, Instant now);

    void export(String userId, Consumer<Exported> consume);

    Page<ModeratedReview> moderated(View view, int page, int pageSize);

    ModeratedReview decide(
            String reviewId,
            Decision decision,
            String expectedVersion,
            Instant now,
            UnaryOperator<Review> change);

    HeldTerms heldTerms();

    HeldTerms replaceHeldTerms(HeldTerms terms);
}
