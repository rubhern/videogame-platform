package com.videogameplatform.ratings.application.reviews;

import static org.assertj.core.api.Assertions.assertThat;

import com.videogameplatform.ratings.application.reviews.ReviewNotices.Outcome;
import com.videogameplatform.ratings.application.reviews.ReviewNotices.Waiting;
import com.videogameplatform.ratings.application.reviews.port.ReviewNoticeStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ReviewNoticesTest {
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final class Store implements ReviewNoticeStore {
        Optional<Waiting> due = Optional.of(new Waiting(1, 0, List.of("Juego")));
        Instant closedUntil;
        Instant retryAt;

        @Override
        public Optional<Waiting> claim(Instant now, Instant notBefore) {
            closedUntil = notBefore;
            return due;
        }

        @Override
        public void retry(Instant notBefore) {
            retryAt = notBefore;
        }
    }

    @Test
    void aSentNoticeClosesAnHourAndAFailedOneIsRetriedSooner() {
        var store = new Store();
        assertThat(new ReviewNotices(store, waiting -> true, clock).sendDue())
                .isEqualTo(Outcome.SENT);
        assertThat(store.closedUntil).isEqualTo(NOW.plusSeconds(3600));
        assertThat(store.retryAt).isNull();

        assertThat(new ReviewNotices(store, waiting -> false, clock).sendDue())
                .isEqualTo(Outcome.FAILED);
        assertThat(store.retryAt).isEqualTo(NOW.plusSeconds(300));
    }

    @Test
    void nothingIsSentWithoutADueNotice() {
        var store = new Store();
        store.due = Optional.empty();
        assertThat(
                        new ReviewNotices(
                                        store,
                                        waiting -> {
                                            throw new AssertionError("must not send");
                                        },
                                        clock)
                                .sendDue())
                .isEqualTo(Outcome.IDLE);
    }
}
