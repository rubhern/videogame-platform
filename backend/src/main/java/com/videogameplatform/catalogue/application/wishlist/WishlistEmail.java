package com.videogameplatform.catalogue.application.wishlist;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/** Optional launch-day notices independent of the web inbox and its reading state (UC-028). */
public class WishlistEmail {
    public static final String NOTICE_VERSION = "wishlist-launch-email-v1";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalTime START = LocalTime.of(9, 0);
    private static final LocalTime END = LocalTime.of(21, 0);
    private static final int CANDIDATES_PER_RUN = 32;
    private static final int SENDS_PER_RUN = 4;
    private static final int DAILY_BUDGET = 40;
    private static final int GAMES_PER_MESSAGE = 20;

    private final Store store;
    private final Clock clock;
    private final boolean deliveryAvailable;

    public WishlistEmail(Store store, Clock clock, boolean deliveryAvailable) {
        this.store = store;
        this.clock = clock.withZone(MADRID);
        this.deliveryAvailable = deliveryAvailable;
    }

    public Preference preference(String owner, String verifiedEmail) {
        return new Preference(
                consent(owner).map(Consent::enabled).orElse(false),
                deliveryAvailable && verifiedEmail != null);
    }

    public Optional<Consent> consent(String owner) {
        return store.consent(UUID.fromString(owner));
    }

    public Preference change(
            String owner, String verifiedEmail, boolean enabled, String noticeVersion) {
        if (!NOTICE_VERSION.equals(noticeVersion))
            throw new IllegalArgumentException("Invalid consent notice");
        var id = UUID.fromString(owner);
        if (enabled) {
            if (!deliveryAvailable || verifiedEmail == null) throw new EnrollmentUnavailable();
            store.enable(id, verifiedEmail, UUID.randomUUID(), clock.instant(), noticeVersion);
        } else {
            store.disable(id, clock.instant());
        }
        return preference(owner, verifiedEmail);
    }

    public void unsubscribe(UUID capability) {
        store.unsubscribe(capability, clock.instant());
    }

    /** Short claim transactions commit before SMTP, which may have accepted a timed-out send. */
    public void sendDue(
            Predicate<String> erasurePending,
            Mailer mailer,
            java.util.function.Consumer<Outcome> record) {
        var now = clock.instant();
        var local = now.atZone(MADRID);
        if (!deliveryAvailable
                || local.toLocalTime().isBefore(START)
                || !local.toLocalTime().isBefore(END)) return;
        var day = local.toLocalDate();
        var tomorrow = day.plusDays(1).atTime(START).atZone(MADRID).toInstant();
        int claimed = 0;
        for (int candidate = 0;
                candidate < CANDIDATES_PER_RUN && claimed < SENDS_PER_RUN;
                candidate++) {
            // An unusually slow run stops admitting work when its same-day sending window closes.
            if (!LocalTime.now(clock).isBefore(END) || !LocalDate.now(clock).equals(day)) return;
            switch (store.claim(
                    day,
                    day.atStartOfDay(MADRID).toInstant(),
                    now,
                    tomorrow,
                    DAILY_BUDGET,
                    GAMES_PER_MESSAGE)) {
                case NoWork() -> {
                    return;
                }
                case NoLaunch() -> {}
                case BudgetExhausted() -> {
                    record.accept(Outcome.BUDGET_EXHAUSTED);
                    return;
                }
                case Delivery delivery -> {
                    claimed++;
                    record.accept(
                            store.withRecipient(
                                    delivery,
                                    recipient -> {
                                        if (erasurePending.test(delivery.owner().toString()))
                                            return Outcome.SUPPRESSED;
                                        return mailer.send(recipient, delivery)
                                                ? Outcome.ACCEPTED
                                                : Outcome.UNCONFIRMED;
                                    }));
                }
            }
        }
    }

    public record Preference(boolean enabled, boolean canEnable) {}

    public record Consent(
            boolean enabled, Instant acceptedAt, Instant withdrawnAt, String noticeVersion) {}

    public record Game(String gameId, String slug, String title) {}

    public enum Outcome {
        ACCEPTED,
        UNCONFIRMED,
        SUPPRESSED,
        BUDGET_EXHAUSTED
    }

    public sealed interface Claim permits NoWork, NoLaunch, BudgetExhausted, Delivery {}

    public record NoWork() implements Claim {}

    public record NoLaunch() implements Claim {}

    public record BudgetExhausted() implements Claim {}

    public record Delivery(
            UUID owner, UUID capability, LocalDate launchDay, List<Game> games, boolean more)
            implements Claim {}

    @FunctionalInterface
    public interface Mailer {
        boolean send(String recipient, Delivery delivery);
    }

    public interface Store {
        Optional<Consent> consent(UUID owner);

        void enable(UUID owner, String recipient, UUID capability, Instant now, String version);

        void disable(UUID owner, Instant now);

        void unsubscribe(UUID capability, Instant now);

        Claim claim(
                LocalDate day,
                Instant dayStarts,
                Instant now,
                Instant tomorrow,
                int dailyBudget,
                int gameLimit);

        Outcome withRecipient(Delivery delivery, Function<String, Outcome> deliver);
    }

    public static final class EnrollmentUnavailable extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
