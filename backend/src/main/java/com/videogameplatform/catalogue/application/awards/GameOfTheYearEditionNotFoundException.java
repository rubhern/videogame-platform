package com.videogameplatform.catalogue.application.awards;

/** No available Game of the Year edition has the requested year. */
public final class GameOfTheYearEditionNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public GameOfTheYearEditionNotFoundException() {
        super("The Game of the Year edition is not available", null, false, false);
    }
}
