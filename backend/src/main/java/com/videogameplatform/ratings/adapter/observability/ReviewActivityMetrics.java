package com.videogameplatform.ratings.adapter.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Locale;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Committed review commands of this process, by a closed action vocabulary. */
public final class ReviewActivityMetrics {
    public enum Action {
        CREATED,
        UPDATED,
        DELETED,
        REPORTED,
        DECIDED
    }

    private final EnumMap<Action, Counter> counters = new EnumMap<>(Action.class);

    public ReviewActivityMetrics(MeterRegistry registry) {
        for (Action action : Action.values()) {
            counters.put(
                    action,
                    registry.counter(
                            "ratings.review.activity",
                            "action",
                            action.name().toLowerCase(Locale.ROOT)));
        }
    }

    public void afterCommit(Action action) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        counters.get(action).increment();
                    }
                });
    }
}
