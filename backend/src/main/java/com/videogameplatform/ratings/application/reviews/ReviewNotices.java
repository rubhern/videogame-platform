package com.videogameplatform.ratings.application.reviews;

import com.videogameplatform.ratings.application.reviews.port.ReviewNoticeStore;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Tells the owner that a review needs a look: at once, then at most one notice an hour with
 * everything that waits. Names the games, never a text or an author.
 */
public final class ReviewNotices {
    static final Duration GROUPING = Duration.ofHours(1);
    static final Duration RETRY = Duration.ofMinutes(5);

    public enum Outcome {
        IDLE,
        SENT,
        FAILED
    }

    public record Waiting(long pending, long reported, List<String> titles) {
        public Waiting {
            titles = List.copyOf(titles);
        }
    }

    @FunctionalInterface
    public interface Mailer {
        boolean send(Waiting waiting);
    }

    private final ReviewNoticeStore store;
    private final Mailer mailer;
    private final Clock clock;

    public ReviewNotices(ReviewNoticeStore store, Mailer mailer, Clock clock) {
        this.store = store;
        this.mailer = mailer;
        this.clock = clock;
    }

    /** Claims before sending, so two instances never send the same notice. */
    public Outcome sendDue() {
        var now = clock.instant();
        var waiting = store.claim(now, now.plus(GROUPING));
        if (waiting.isEmpty()) {
            return Outcome.IDLE;
        }
        if (mailer.send(waiting.get())) {
            return Outcome.SENT;
        }
        store.retry(clock.instant().plus(RETRY));
        return Outcome.FAILED;
    }
}
