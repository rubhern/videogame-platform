package com.videogameplatform.catalogue.domain;

/**
 * Release attention, version {@value #VERSION} (ATT-001 to ATT-011, ADR-0041, ADR-0057): how much
 * attention a launch release draws. It only orders and is never shown.
 *
 * <p>General reads share one order: the Games the year's annual editorial list scores, by that
 * score; then those the period list scores, by that one; then provider interest. Interest is the
 * weighted mean of three signals, each on a log scale relative to the strongest of the catalogue:
 * Hypes, Want to Play and Visits. A derived product (remake, remaster, port, expanded game) uses
 * the greater of its own signal and a {@link #INHERITED_SHARE share} of its parent product's. A
 * release that follows another launch of its Game from an earlier month is a re-release: it counts
 * only a {@link #RE_RELEASE_SHARE share} of its own signals and no annual score.
 *
 * <p>Only a launch draws attention (ATT-007): a release whose stage is {@link #LAUNCH_STAGES a full
 * release or unknown}. A missing signal adds nothing and is never stored as zero; a release without
 * any signal or editorial score has no attention and follows every one with it.
 *
 * <p>Reads restricted to Spanish-developed Games rank them differently (ATT-009): a Game an annual
 * list scores takes the upper half of the scale, by that score, and any other Game the lower half,
 * by the provider block alone. So a list always leads, and what it leaves out is still ordered.
 *
 * <p>PostgreSQL computes and stores the attention ahead of the reads (ATT-010); this type names the
 * constants so that every reader shares one definition. The weights and shares below are the
 * approved defaults; the catalogue operator may tune them as product settings ({@link
 * AttentionWeights}, #450) without changing this shape. The editorial weight only mixes the
 * calendar's day totals (ATT-011).
 */
public final class ReleaseAttentionPolicy {

    /** The version a change of signal or scale must replace; tuned weights keep it. */
    public static final String VERSION = "attention-v1";

    /** Want to Play and Visits are provider shares of a total; the scale reads them per million. */
    public static final double SHARE_RESOLUTION = 1_000_000d;

    /** The part of a parent product's signal a derived product may claim as its own. */
    public static final double INHERITED_SHARE = 0.5d;

    /** The part of its own signals a Game first released before the range keeps. */
    public static final double RE_RELEASE_SHARE = 0.5d;

    /** The weight of the editorial block; the provider block takes the rest. */
    public static final double EDITORIAL_WEIGHT = 0.5d;

    /**
     * The release stages that count as a launch: a full release, and a release whose stage the
     * provider never stated, which is almost always an ordinary launch.
     */
    public static final java.util.List<ReleaseStage> LAUNCH_STAGES =
            java.util.List.of(ReleaseStage.FULL_RELEASE, ReleaseStage.UNKNOWN);

    /** Where the upper half of the scale starts, which only scored Spanish Games reach (ATT-009). */
    public static final int SPANISH_EDITORIAL_FLOOR = 50;

    /** Attention is compared at this many decimals of its 0–100 scale. */
    public static final int SCALE = 4;

    private ReleaseAttentionPolicy() {}
}
