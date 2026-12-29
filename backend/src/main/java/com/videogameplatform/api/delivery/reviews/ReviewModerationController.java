package com.videogameplatform.api.delivery.reviews;

import com.videogameplatform.api.generated.ReviewModerationApi;
import com.videogameplatform.api.generated.model.ModeratedReview;
import com.videogameplatform.api.generated.model.ModeratedReviewPage;
import com.videogameplatform.api.generated.model.PageMetadata;
import com.videogameplatform.api.generated.model.PersonalReviewStatus;
import com.videogameplatform.api.generated.model.ReviewDecision;
import com.videogameplatform.api.generated.model.ReviewHeldTerms;
import com.videogameplatform.api.generated.model.ReviewHoldReason;
import com.videogameplatform.api.generated.model.ReviewModerationView;
import com.videogameplatform.api.generated.model.ReviewReason;
import com.videogameplatform.api.generated.model.ReviewReport;
import com.videogameplatform.api.generated.model.ReviewedGame;
import com.videogameplatform.identity.application.PlayerProfiles;
import com.videogameplatform.ratings.application.reviews.ReviewModeration;
import com.videogameplatform.ratings.application.reviews.ReviewModeration.HeldTerms;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The operator's review queue (UC-033). The security boundary has already required the catalogue
 * operator authority, and CSRF proof for every command.
 */
@RestController
@RequestMapping("/api/v1")
public class ReviewModerationController implements ReviewModerationApi {
    private final ReviewModeration moderation;
    private final PlayerProfiles profiles;

    ReviewModerationController(ReviewModeration moderation, PlayerProfiles profiles) {
        this.moderation = moderation;
        this.profiles = profiles;
    }

    @Override
    public ResponseEntity<ModeratedReviewPage> listModeratedReviews(
            ReviewModerationView view, Integer page, Integer pageSize) {
        var found =
                moderation.list(
                        view == null
                                ? ReviewModeration.View.ATTENTION
                                : ReviewModeration.View.valueOf(view.name()),
                        page,
                        pageSize);
        var authors =
                profiles.authors(
                        found.items().stream()
                                .map(ReviewModeration.ModeratedReview::authorId)
                                .collect(Collectors.toSet()));
        return ok(
                new ModeratedReviewPage(
                        found.items().stream()
                                .map(review -> review(review, authors.get(review.authorId())))
                                .toList(),
                        new PageMetadata(
                                page,
                                pageSize,
                                found.totalItems(),
                                Math.ceilDiv(found.totalItems(), (long) pageSize))));
    }

    @Override
    public ResponseEntity<ModeratedReview> decideReview(
            String csrfToken, String ifMatch, UUID reviewId, ReviewDecision decision) {
        var decided =
                moderation.decide(
                        reviewId.toString(),
                        new ReviewModeration.Decision(
                                ReviewModeration.Action.valueOf(decision.getAction().name()),
                                decision.getReason() == null ? null : decision.getReason().name(),
                                decision.getNote()),
                        ReviewEntityTags.version(ifMatch));
        var body =
                review(
                        decided,
                        profiles.authors(Set.of(decided.authorId())).get(decided.authorId()));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(body.getEntityTag())
                .body(body);
    }

    @Override
    public ResponseEntity<ReviewHeldTerms> getReviewHeldTerms() {
        return ok(terms(moderation.heldTerms()));
    }

    @Override
    public ResponseEntity<ReviewHeldTerms> replaceReviewHeldTerms(
            String csrfToken, ReviewHeldTerms write) {
        return ok(
                terms(
                        moderation.replaceHeldTerms(
                                new HeldTerms(write.getTerms(), write.getRevision()))));
    }

    private static ModeratedReview review(
            ReviewModeration.ModeratedReview review, PlayerProfiles.Author author) {
        var state = review.state();
        return new ModeratedReview(
                        UUID.fromString(review.reviewId()),
                        new ReviewedGame(review.gameId(), review.slug(), review.title()),
                        ReviewMapper.author(author),
                        PersonalReviewStatus.valueOf(state.status()),
                        state.publiclyVisible(),
                        state.hidden(),
                        state.holds().stream()
                                .map(ReviewHoldReason::valueOf)
                                .collect(Collectors.toCollection(java.util.LinkedHashSet::new)),
                        review.openReports().stream()
                                .map(
                                        report ->
                                                new ReviewReport(
                                                                ReviewReason.valueOf(
                                                                        report.reason()),
                                                                report.reportedAt()
                                                                        .atOffset(ZoneOffset.UTC))
                                                        .details(report.details()))
                                .toList(),
                        review.createdAt().atOffset(ZoneOffset.UTC),
                        review.updatedAt().atOffset(ZoneOffset.UTC),
                        ReviewEntityTags.of(review.versionToken()))
                .publishedText(ReviewMapper.version(state.published()))
                .draft(ReviewMapper.version(state.draft()))
                .moderation(ReviewMapper.moderation(state));
    }

    private static ReviewHeldTerms terms(HeldTerms terms) {
        return new ReviewHeldTerms(terms.terms(), terms.revision());
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
