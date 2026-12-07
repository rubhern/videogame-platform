package com.videogameplatform.catalogue.adapter.email;

import com.videogameplatform.catalogue.application.wishlist.WishlistEmail;
import com.videogameplatform.identity.application.AccountDeletionStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import org.springframework.scheduling.annotation.Scheduled;

public final class WishlistEmailScheduler {
    private final WishlistEmail email;
    private final AccountDeletionStore erasure;
    private final WishlistEmail.Mailer mailer;
    private final MeterRegistry meters;

    public WishlistEmailScheduler(
            WishlistEmail email,
            AccountDeletionStore erasure,
            WishlistEmail.Mailer mailer,
            MeterRegistry meters) {
        this.email = email;
        this.erasure = erasure;
        this.mailer = mailer;
        this.meters = meters;
        for (var outcome : WishlistEmail.Outcome.values()) {
            counter(outcome);
        }
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000, scheduler = "wishlistEmailTaskScheduler")
    public void send() {
        email.sendDue(erasure::blocked, mailer, outcome -> counter(outcome).increment());
    }

    private io.micrometer.core.instrument.Counter counter(WishlistEmail.Outcome outcome) {
        return meters.counter(
                "wishlist.email.result", "outcome", outcome.name().toLowerCase(Locale.ROOT));
    }
}
