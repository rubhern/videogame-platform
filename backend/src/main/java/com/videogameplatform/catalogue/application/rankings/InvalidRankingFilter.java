package com.videogameplatform.catalogue.application.rankings;

public final class InvalidRankingFilter extends RuntimeException {
    public InvalidRankingFilter(String parameter) {
        super(parameter);
    }
}
