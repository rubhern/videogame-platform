package com.videogameplatform.ratings.application.reviews;

import com.videogameplatform.ratings.application.reviews.PlayerReviews.Page;
import java.time.Instant;
import java.util.List;

/** The catalogue operator's review queue and decisions (UC-033). */
public interface ReviewModeration {
    Page<ModeratedReview> list(View view, int page, int pageSize);

    ModeratedReview decide(String reviewId, Decision decision, String expectedVersion);

    HeldTerms heldTerms();

    HeldTerms replaceHeldTerms(HeldTerms terms);

    enum View {
        /** A text waits for approval, or a report is open. */
        ATTENTION,
        PUBLISHED,
        /** Rejected or hidden. */
        WITHDRAWN
    }

    enum Action {
        APPROVE,
        REJECT,
        HIDE,
        RESTORE,
        DISMISS_REPORTS
    }

    /**
     * @param reason a reason name, required exactly by {@code REJECT} and {@code HIDE}
     */
    record Decision(Action action, String reason, String note) {}

    record Report(String reason, String details, Instant reportedAt) {}

    record HeldTerms(List<String> terms, long revision) {
        public HeldTerms {
            terms = List.copyOf(terms);
        }
    }

    record ModeratedReview(
            String reviewId,
            String authorId,
            String gameId,
            String slug,
            String title,
            ReviewState state,
            List<Report> openReports,
            Instant createdAt,
            Instant updatedAt,
            String versionToken) {
        public ModeratedReview {
            openReports = List.copyOf(openReports);
        }
    }
}
