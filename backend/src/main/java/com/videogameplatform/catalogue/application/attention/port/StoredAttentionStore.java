package com.videogameplatform.catalogue.application.attention.port;

import com.videogameplatform.catalogue.domain.AttentionLevels;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import java.time.Instant;
import java.util.Objects;

/** Outbound port for the attention each catalogue presentation stores and the scale it follows. */
public interface StoredAttentionStore {

    Scale scale();

    /** The strongest levels now. It reads every signal once, so it runs only when one may differ. */
    AttentionLevels strongestLevels(double inheritedShare);

    /**
     * Opens the next revision, which leaves every game stale until it is scored again. Changes
     * nothing when another instance already replaced the given one.
     */
    void replace(Scale replaced, AttentionWeights weights, AttentionLevels levels);

    /** Keeps the scale and records that its levels were compared after the last synchronization. */
    void confirm(Scale compared);

    /**
     * Scores up to {@code games} stale games in one transaction and answers how many it settled.
     * Zero means none is left that another writer does not hold.
     */
    int rescore(int games);

    /**
     * @param synchronizedAt the end of the last synchronization when this scale was read
     * @param signalsDue whether that synchronization ended after the levels were last compared
     */
    record Scale(
            long revision,
            AttentionWeights weights,
            AttentionLevels levels,
            Instant synchronizedAt,
            boolean signalsDue) {
        public Scale {
            Objects.requireNonNull(weights, "weights");
            Objects.requireNonNull(levels, "levels");
            Objects.requireNonNull(synchronizedAt, "synchronizedAt");
        }
    }
}
