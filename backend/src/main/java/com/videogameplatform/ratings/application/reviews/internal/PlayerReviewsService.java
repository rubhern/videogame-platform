package com.videogameplatform.ratings.application.reviews.internal;

import com.videogameplatform.catalogue.application.details.GetGameDetailsUseCase;
import com.videogameplatform.ratings.application.GetRatingContextUseCase;
import com.videogameplatform.ratings.application.port.GameListingProjection;
import com.videogameplatform.ratings.application.reviews.PlayerReviews;
import com.videogameplatform.ratings.application.reviews.ReviewModeration;
import com.videogameplatform.ratings.application.reviews.ReviewRejectedException;
import com.videogameplatform.ratings.application.reviews.ReviewRejectedException.Reason;
import com.videogameplatform.ratings.application.reviews.port.ReviewStore;
import com.videogameplatform.ratings.domain.Review;
import com.videogameplatform.ratings.domain.ReviewHoldPolicy;
import com.videogameplatform.ratings.domain.ReviewReason;
import com.videogameplatform.ratings.domain.ReviewText;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Reuses the rating eligibility to author, and never touches a rating. */
// Modulith observability uses a class proxy for this bean, which exposes two use cases.
public class PlayerReviewsService implements PlayerReviews, ReviewModeration {
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final int MAX_NOTE = 500;
    private static final int MAX_TERMS = 300;
    private static final int MAX_TERM = 60;

    private final ReviewStore store;
    private final GetGameDetailsUseCase games;
    private final GetRatingContextUseCase ratingContext;
    private final GameListingProjection listing;
    private final Clock clock;

    public PlayerReviewsService(
            ReviewStore store,
            GetGameDetailsUseCase games,
            GetRatingContextUseCase ratingContext,
            GameListingProjection listing,
            Clock clock) {
        this.store = store;
        this.games = games;
        this.ratingContext = ratingContext;
        this.listing = listing;
        this.clock = clock;
    }

    @Override
    public Page<PublicReview> published(String gameId, int page, int pageSize) {
        return store.published(gameId, page, pageSize);
    }

    @Override
    public Optional<OwnReview> find(String userId, String gameId) {
        return store.find(userId, gameId);
    }

    @Override
    public OwnReview create(String userId, String gameId, Text text, boolean hasAlias) {
        var version = version(text);
        if (store.find(userId, gameId).isPresent()) {
            throw new ReviewRejectedException(Reason.ALREADY_EXISTS);
        }
        var eligibility = ratingContext.eligibility(games.get(gameId));
        if (!eligibility.eligible()) {
            throw ReviewRejectedException.notEligible(eligibility.reason());
        }
        if (!hasAlias) {
            throw new ReviewRejectedException(Reason.ALIAS_REQUIRED);
        }
        listing.refresh(gameId);
        Instant now = clock.instant();
        return store.create(
                userId,
                gameId,
                text.showScore(),
                LocalDate.ofInstant(now, MADRID),
                now,
                rules ->
                        Review.create(
                                version,
                                ReviewHoldPolicy.holds(
                                        version.text(), rules.trusted(), rules.heldTerms()),
                                now));
    }

    @Override
    public OwnReview edit(String userId, String gameId, Text text, String expectedVersion) {
        var version = version(text);
        Instant now = clock.instant();
        return store.edit(
                userId,
                gameId,
                text.showScore(),
                expectedVersion,
                now,
                (current, rules) ->
                        current.edit(
                                version,
                                ReviewHoldPolicy.holds(
                                        version.text(), rules.trusted(), rules.heldTerms()),
                                now));
    }

    @Override
    public void delete(String userId, String gameId, String expectedVersion) {
        store.delete(userId, gameId, expectedVersion);
    }

    @Override
    public void report(String reviewId, String reason, String details) {
        store.report(
                reviewId,
                ReviewReason.valueOf(reason),
                note(details, Reason.REPORT_INVALID),
                clock.instant());
    }

    @Override
    public void export(String userId, Consumer<Exported> consume) {
        store.export(userId, consume);
    }

    @Override
    public Page<ModeratedReview> list(View view, int page, int pageSize) {
        return store.moderated(view, page, pageSize);
    }

    @Override
    public ModeratedReview decide(String reviewId, Decision decision, String expectedVersion) {
        boolean withdraws = decision.action() == Action.REJECT || decision.action() == Action.HIDE;
        if (withdraws != (decision.reason() != null)) {
            throw new ReviewRejectedException(Reason.DECISION_INVALID);
        }
        Instant now = clock.instant();
        String note = note(decision.note(), Reason.DECISION_INVALID);
        var why =
                withdraws
                        ? new Review.Moderation(ReviewReason.valueOf(decision.reason()), note, now)
                        : null;
        UnaryOperator<Review> change =
                switch (decision.action()) {
                    case APPROVE -> review -> review.approve(now);
                    case REJECT -> review -> review.reject(why);
                    case HIDE -> review -> review.hide(why);
                    case RESTORE -> Review::restore;
                    case DISMISS_REPORTS -> UnaryOperator.identity();
                };
        return store.decide(
                reviewId,
                new Decision(decision.action(), decision.reason(), note),
                expectedVersion,
                now,
                change);
    }

    @Override
    public HeldTerms heldTerms() {
        return store.heldTerms();
    }

    @Override
    public HeldTerms replaceHeldTerms(HeldTerms terms) {
        var normalized = new LinkedHashSet<String>();
        for (String raw : terms.terms()) {
            String term = ReviewHoldPolicy.words(raw);
            if (term.length() < 2 || term.length() > MAX_TERM) {
                throw new ReviewRejectedException(Reason.HELD_TERMS_INVALID);
            }
            normalized.add(term);
        }
        if (normalized.size() > MAX_TERMS) {
            throw new ReviewRejectedException(Reason.HELD_TERMS_INVALID);
        }
        return store.replaceHeldTerms(
                new HeldTerms(normalized.stream().sorted().toList(), terms.revision()));
    }

    private static Review.Version version(Text text) {
        try {
            return new Review.Version(ReviewText.of(text.text()), text.containsSpoilers());
        } catch (IllegalArgumentException _) {
            throw new ReviewRejectedException(Reason.TEXT_INVALID);
        }
    }

    private static String note(String raw, Reason invalid) {
        try {
            return ReviewText.note(raw, MAX_NOTE).orElse(null);
        } catch (IllegalArgumentException _) {
            throw new ReviewRejectedException(invalid);
        }
    }
}
