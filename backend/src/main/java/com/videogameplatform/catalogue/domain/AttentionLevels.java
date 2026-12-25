package com.videogameplatform.catalogue.domain;

/**
 * The strongest level each provider signal reaches in the whole catalogue, on the log scale of
 * {@link ReleaseAttentionPolicy}: the reference of the attention stored for Explorar catálogo
 * (ATT-010).
 */
public record AttentionLevels(double hypes, double wantToPlay, double visits) {

    /**
     * How far a reference may move before stored attention is computed again. The order hardly
     * depends on it: only the proportion between the three signals does. On the log scale this is
     * roughly the strongest game losing a third of its signal or gaining half.
     */
    static final double TOLERANCE = 0.05;

    public AttentionLevels {
        if (!level(hypes) || !level(wantToPlay) || !level(visits)) {
            throw new IllegalArgumentException("A signal level is a finite, non-negative number");
        }
    }

    /** Whether attention computed with these levels no longer represents the current ones. */
    public boolean driftedFrom(AttentionLevels current) {
        return drifted(hypes, current.hypes)
                || drifted(wantToPlay, current.wantToPlay)
                || drifted(visits, current.visits);
    }

    private static boolean drifted(double stored, double current) {
        return Math.abs(stored - current) > TOLERANCE * Math.max(stored, current);
    }

    private static boolean level(double value) {
        return Double.isFinite(value) && value >= 0;
    }
}
