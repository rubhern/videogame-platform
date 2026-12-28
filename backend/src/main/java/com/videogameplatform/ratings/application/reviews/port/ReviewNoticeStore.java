package com.videogameplatform.ratings.application.reviews.port;

import com.videogameplatform.ratings.application.reviews.ReviewNotices.Waiting;
import java.time.Instant;
import java.util.Optional;

/** Durable grouping of the owner's notices, shared by every application instance. */
public interface ReviewNoticeStore {
    /**
     * Takes the due notice and closes the window until {@code notBefore}. Empty when none is due,
     * or when nothing waits any more.
     */
    Optional<Waiting> claim(Instant now, Instant notBefore);

    /** Makes a notice that was not accepted due again. */
    void retry(Instant notBefore);
}
