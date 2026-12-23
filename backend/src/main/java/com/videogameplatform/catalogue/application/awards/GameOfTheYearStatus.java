package com.videogameplatform.catalogue.application.awards;

/** What an edition of the award has announced so far (GOTY-002). */
public enum GameOfTheYearStatus {
    /** The edition is known, its nominees are not. */
    NOMINEES_PENDING,
    /** The nominees are known and the award has not been given. */
    WINNER_PENDING,
    /** One nominee is the winner. */
    AWARDED;

    public static GameOfTheYearStatus of(int nominees, boolean winner) {
        if (nominees == 0) return NOMINEES_PENDING;
        return winner ? AWARDED : WINNER_PENDING;
    }
}
