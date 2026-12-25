package com.videogameplatform.catalogue.application.attention.internal;

import com.videogameplatform.catalogue.application.attention.ReconcileStoredAttentionUseCase;
import com.videogameplatform.catalogue.application.attention.port.StoredAttentionStore;
import com.videogameplatform.catalogue.application.settings.CurrentProductSettings;
import com.videogameplatform.catalogue.domain.AttentionLevels;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** ATT-010. Correctness lives in the store: this only decides when a scale stops being valid. */
public final class StoredAttentionService implements ReconcileStoredAttentionUseCase {

    /** Small enough that a player rating one of the batch's games barely waits for it. */
    static final int GAMES_PER_BATCH = 100;

    /** A step leaves most of the database's time to visitors, whatever the backlog. */
    static final Duration STEP = Duration.ofSeconds(5);

    private final StoredAttentionStore store;
    private final CurrentProductSettings settings;
    private final Clock clock;

    public StoredAttentionService(
            StoredAttentionStore store, CurrentProductSettings settings, Clock clock) {
        this.store = store;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public void reconcile() {
        alignScale();
        Instant end = clock.instant().plus(STEP);
        int settled;
        do {
            settled = store.rescore(GAMES_PER_BATCH);
        } while (settled > 0 && clock.instant().isBefore(end));
    }

    private void alignScale() {
        StoredAttentionStore.Scale scale = store.scale();
        AttentionWeights weights = settings.current().attention();
        boolean reweighted = !scale.weights().equals(weights);
        if (!reweighted && !scale.signalsDue()) {
            return;
        }
        AttentionLevels strongest = store.strongestLevels(weights.inheritedShare());
        if (reweighted || scale.levels().driftedFrom(strongest)) {
            store.replace(scale, weights, strongest);
        } else {
            store.confirm(scale);
        }
    }
}
