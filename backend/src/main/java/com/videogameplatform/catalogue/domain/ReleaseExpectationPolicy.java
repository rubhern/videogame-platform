package com.videogameplatform.catalogue.domain;

import java.util.List;

/**
 * How anticipated a day of the calendar is (ATT-011, ADR-0060), on five levels: its most
 * anticipated game decides it, never how many games it holds.
 *
 * <p>The expectation of a launch release runs from 0 to 100 and never depends on its day, its
 * neighbours or a filter. It is the greater of two values: {@link #INTEREST_FACTOR} times its
 * provider interest; and its annual editorial score or, without one, {@link #PERIOD_SHARE} of its
 * period score. A period list only compares the games of its own dates, so alone it stays below the
 * highest scores.
 */
public final class ReleaseExpectationPolicy {

    /** The part of a period list's score that counts as expectation. */
    public static final double PERIOD_SHARE = 0.8d;

    /** What raises provider interest, whose log scale few games climb, to the editorial scale. */
    public static final double INTEREST_FACTOR = 1.25d;

    public static final int MAXIMUM = 100;

    /** The approved lowest expectation of levels 2 to 5; operators may tune them (#450). */
    public static final List<Long> DEFAULT_THRESHOLDS = List.of(25L, 45L, 65L, 90L);

    /** How many games on a day's strongest level raise the day by one. */
    public static final int SHARED_LEVEL_GAMES = 3;

    /** The lowest level that many games can raise: many barely known games never add up. */
    public static final int LOWEST_SHARED_LEVEL = 3;

    public static final int HIGHEST_LEVEL = 5;

    private ReleaseExpectationPolicy() {}

    /** The level of a day from its strongest game's level and how many games share it. */
    public static int dayLevel(int strongestLevel, long gamesOnIt) {
        boolean raised =
                strongestLevel >= LOWEST_SHARED_LEVEL
                        && strongestLevel < HIGHEST_LEVEL
                        && gamesOnIt >= SHARED_LEVEL_GAMES;
        return raised ? strongestLevel + 1 : strongestLevel;
    }
}
