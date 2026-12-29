package com.videogameplatform.api.delivery.reviews;

import com.videogameplatform.api.generated.model.ReviewAuthor;
import com.videogameplatform.api.generated.model.ReviewModeration;
import com.videogameplatform.api.generated.model.ReviewReason;
import com.videogameplatform.api.generated.model.ReviewVersion;
import com.videogameplatform.identity.application.PlayerProfiles;
import com.videogameplatform.ratings.application.reviews.ReviewState;
import java.time.ZoneOffset;

/** Shapes the public and the operator's reads share. */
final class ReviewMapper {
    private ReviewMapper() {}

    /** An author Identity no longer names stays anonymous. */
    static ReviewAuthor author(PlayerProfiles.Author author) {
        return author == null
                ? new ReviewAuthor(false)
                : new ReviewAuthor(author.published()).alias(author.alias());
    }

    static ReviewModeration moderation(ReviewState state) {
        var why = state.moderation();
        return why == null
                ? null
                : new ReviewModeration(
                                ReviewReason.valueOf(why.reason()),
                                why.decidedAt().atOffset(ZoneOffset.UTC))
                        .note(why.note());
    }

    static ReviewVersion version(ReviewState.Version version) {
        return version == null
                ? null
                : new ReviewVersion(version.text(), version.containsSpoilers());
    }
}
