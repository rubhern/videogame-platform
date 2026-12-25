package com.videogameplatform.catalogue.application.attention.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.videogameplatform.catalogue.application.attention.port.StoredAttentionStore;
import com.videogameplatform.catalogue.application.settings.TestProductSettings;
import com.videogameplatform.catalogue.domain.AttentionLevels;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StoredAttentionServiceTest {

    private static final AttentionLevels LEVELS = new AttentionLevels(7, 7, 7);
    private static final AttentionWeights OTHER_WEIGHTS =
            new AttentionWeights(2, 1, 1, 0.5, 0.5, 0.5);

    private final RecordingStore store = new RecordingStore();
    private final SteppingClock clock = new SteppingClock();
    private final StoredAttentionService service =
            new StoredAttentionService(store, TestProductSettings.defaults(), clock);

    @Test
    void readsNoSignalWhileNothingChanged() {
        service.reconcile();

        assertThat(store.calls).containsExactly("rescore");
    }

    @Test
    void keepsTheScaleWhenASynchronizationBarelyMovesTheStrongestSignals() {
        store.signalsDue = true;
        store.strongest = new AttentionLevels(7.1, 7, 7);

        service.reconcile();

        assertThat(store.calls).containsExactly("strongest 0.5", "confirm", "rescore");
    }

    @Test
    void replacesTheScaleWhenASynchronizationMovesTheStrongestSignals() {
        store.signalsDue = true;
        store.strongest = new AttentionLevels(9, 7, 7);

        service.reconcile();

        assertThat(store.calls).containsExactly("strongest 0.5", "replace", "rescore");
        assertThat(store.levels).isEqualTo(store.strongest);
        assertThat(store.weights).isEqualTo(AttentionWeights.DEFAULT);
    }

    @Test
    void replacesTheScaleWhenTheOperatorChangesAWeight() {
        store.weights = OTHER_WEIGHTS;

        service.reconcile();

        assertThat(store.calls).containsExactly("strongest 0.5", "replace", "rescore");
        assertThat(store.weights).isEqualTo(AttentionWeights.DEFAULT);
    }

    @Test
    void leavesTheRestOfABacklogToTheNextStep() {
        store.stale = 10_000;
        clock.perReading = java.time.Duration.ofSeconds(2);

        service.reconcile();

        // Two more batches fit before the step ends; a drained backlog stops earlier.
        assertThat(store.calls).containsExactly("rescore", "rescore", "rescore");
        assertThat(store.stale).isEqualTo(10_000 - 3 * StoredAttentionService.GAMES_PER_BATCH);
    }

    private static final class RecordingStore implements StoredAttentionStore {
        private final List<String> calls = new ArrayList<>();
        private AttentionWeights weights = AttentionWeights.DEFAULT;
        private AttentionLevels levels = LEVELS;
        private AttentionLevels strongest = LEVELS;
        private boolean signalsDue;
        private int stale;

        @Override
        public Scale scale() {
            return new Scale(3, weights, levels, Instant.EPOCH, signalsDue);
        }

        @Override
        public AttentionLevels strongestLevels(double inheritedShare) {
            calls.add("strongest " + inheritedShare);
            return strongest;
        }

        @Override
        public void replace(Scale replaced, AttentionWeights next, AttentionLevels current) {
            calls.add("replace");
            weights = next;
            levels = current;
        }

        @Override
        public void confirm(Scale compared) {
            calls.add("confirm");
        }

        @Override
        public int rescore(int games) {
            calls.add("rescore");
            int settled = Math.min(games, stale);
            stale -= settled;
            return settled;
        }
    }

    private static final class SteppingClock extends Clock {
        private Instant now = Instant.parse("2026-12-25T10:00:00Z");
        private java.time.Duration perReading = java.time.Duration.ZERO;

        @Override
        public Instant instant() {
            Instant reading = now;
            now = now.plus(perReading);
            return reading;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
