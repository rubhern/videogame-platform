package com.videogameplatform.catalogue.adapter.persistence.awards;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.PreferredImage;

/** The stored featured-media role that holds each preferred image. */
final class ImageRole {

    private ImageRole() {}

    static PreferredImage of(String role) {
        return switch (role) {
            case "image" -> PreferredImage.HERO;
            case "card_image" -> PreferredImage.CARD;
            default -> throw new IllegalArgumentException("Unsupported persisted image role");
        };
    }

    static String name(PreferredImage image) {
        return switch (image) {
            case HERO -> "image";
            case CARD -> "card_image";
        };
    }
}
