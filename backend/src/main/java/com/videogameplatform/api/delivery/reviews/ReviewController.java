package com.videogameplatform.api.delivery.reviews;

import com.videogameplatform.api.delivery.ApiRequestException;
import com.videogameplatform.api.generated.ReviewsApi;
import com.videogameplatform.api.generated.model.GameReview;
import com.videogameplatform.api.generated.model.GameReviewPage;
import com.videogameplatform.api.generated.model.PageMetadata;
import com.videogameplatform.api.generated.model.PersonalReview;
import com.videogameplatform.api.generated.model.PersonalReviewStatus;
import com.videogameplatform.api.generated.model.ProblemCode;
import com.videogameplatform.api.generated.model.ReviewReportSubmission;
import com.videogameplatform.api.generated.model.ReviewWrite;
import com.videogameplatform.identity.application.CurrentUser;
import com.videogameplatform.identity.application.CurrentUserUnavailableException;
import com.videogameplatform.identity.application.PlayerProfiles;
import com.videogameplatform.ratings.application.reviews.PlayerReviews;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.OwnReview;
import com.videogameplatform.ratings.application.reviews.PlayerReviews.PublicReview;
import com.videogameplatform.ratings.application.reviews.ReviewRejectedException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Written reviews of a game (UC-032) and their anonymous reports (UC-033). Joins the bounded page
 * with Identity's public aliases, so no response carries a user identifier.
 */
@RestController
@RequestMapping("/api/v1")
public class ReviewController implements ReviewsApi {
    private final CurrentUser user;
    private final PlayerReviews reviews;
    private final PlayerProfiles profiles;
    private final HttpServletRequest request;

    ReviewController(
            CurrentUser user,
            PlayerReviews reviews,
            PlayerProfiles profiles,
            HttpServletRequest request) {
        this.user = user;
        this.reviews = reviews;
        this.profiles = profiles;
        this.request = request;
    }

    @Override
    public ResponseEntity<GameReviewPage> listGameReviews(
            String gameId, Integer page, Integer pageSize) {
        var found = reviews.published(gameId, page, pageSize);
        var authors =
                profiles.authors(
                        found.items().stream()
                                .map(PublicReview::authorId)
                                .collect(Collectors.toSet()));
        return ok(
                new GameReviewPage(
                        found.items().stream()
                                .filter(review -> authors.containsKey(review.authorId()))
                                .map(review -> review(review, authors.get(review.authorId())))
                                .toList(),
                        new PageMetadata(
                                page,
                                pageSize,
                                found.totalItems(),
                                Math.ceilDiv(found.totalItems(), (long) pageSize))));
    }

    @Override
    public ResponseEntity<Void> reportReview(UUID reviewId, ReviewReportSubmission report) {
        requireNoQuery();
        reviews.report(reviewId.toString(), report.getReason().name(), report.getDetails());
        return noContent();
    }

    @Override
    public ResponseEntity<PersonalReview> getMyReview(String gameId) {
        return own(
                ResponseEntity.ok(),
                reviews.find(owner(), gameId)
                        .orElseThrow(
                                () ->
                                        new ReviewRejectedException(
                                                ReviewRejectedException.Reason.NOT_FOUND)));
    }

    @Override
    public ResponseEntity<PersonalReview> putMyReview(
            String csrfToken,
            String gameId,
            ReviewWrite write,
            String ifNoneMatch,
            String ifMatch) {
        requireNoQuery();
        boolean create = ifNoneMatch != null;
        if (create == (ifMatch != null)) {
            throw new ApiRequestException(ProblemCode.PRECONDITION_REQUIRED, "/headers/If-Match");
        }
        if (create && !"*".equals(ifNoneMatch)) {
            throw new ApiRequestException(ProblemCode.REQUEST_MALFORMED, "/headers/If-None-Match");
        }
        String expected = create ? null : ReviewEntityTags.version(ifMatch);
        var text =
                new PlayerReviews.Text(
                        write.getText(), write.getContainsSpoilers(), write.getShowScore());
        var saved =
                user.changeAsCurrentUser(
                        id ->
                                create
                                        ? reviews.create(
                                                id, gameId, text, profiles.settings(id).isPresent())
                                        : reviews.edit(id, gameId, text, expected));
        return own(
                create
                        ? ResponseEntity.created(URI.create("/api/v1/me/reviews/" + saved.gameId()))
                        : ResponseEntity.ok(),
                saved);
    }

    @Override
    public ResponseEntity<Void> deleteMyReview(String csrfToken, String ifMatch, String gameId) {
        requireNoQuery();
        String expected = ReviewEntityTags.version(ifMatch);
        user.changeAsCurrentUser(
                id -> {
                    reviews.delete(id, gameId, expected);
                    return null;
                });
        return noContent();
    }

    private static GameReview review(PublicReview review, PlayerProfiles.Author author) {
        var body =
                new GameReview(
                        UUID.fromString(review.reviewId()),
                        ReviewMapper.author(author),
                        review.text(),
                        review.containsSpoilers(),
                        review.publishedAt().atOffset(ZoneOffset.UTC));
        body.setScore(review.score());
        if (review.editedAt() != null) {
            body.setEditedAt(review.editedAt().atOffset(ZoneOffset.UTC));
        }
        return body;
    }

    private static ResponseEntity<PersonalReview> own(
            ResponseEntity.BodyBuilder response, OwnReview review) {
        var state = review.state();
        String entityTag = ReviewEntityTags.of(review.versionToken());
        var body =
                new PersonalReview(
                        UUID.fromString(review.reviewId()),
                        review.gameId(),
                        state.latest().text(),
                        state.latest().containsSpoilers(),
                        review.showScore(),
                        PersonalReviewStatus.valueOf(state.status()),
                        state.publiclyVisible(),
                        review.createdAt().atOffset(ZoneOffset.UTC),
                        review.updatedAt().atOffset(ZoneOffset.UTC),
                        entityTag);
        // A waiting text is not explained by the reason an earlier one was withdrawn for.
        if (!"PENDING".equals(state.status())) {
            body.setModeration(ReviewMapper.moderation(state));
        }
        return response.cacheControl(CacheControl.noStore()).eTag(entityTag).body(body);
    }

    private String owner() {
        return user.currentUserId().orElseThrow(CurrentUserUnavailableException::new);
    }

    private void requireNoQuery() {
        if (request.getQueryString() != null) {
            throw new ApiRequestException(ProblemCode.REQUEST_PARAMETER_UNKNOWN, "/query");
        }
    }

    private static ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
