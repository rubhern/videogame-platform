package com.videogameplatform.catalogue.application;

import java.util.Optional;

/**
 * What narrows a public selection before anything is ranked, counted or paged: only the Games
 * classified as Spanish-developed (ORI-001), only one product genre, both, or nothing.
 */
public record DiscoveryScope(boolean spanishOnly, Optional<String> genreId) {

    /** The whole published catalogue. */
    public static final DiscoveryScope ALL = new DiscoveryScope(false, Optional.empty());

    public DiscoveryScope {
        genreId = genreId.map(String::strip).filter(value -> !value.isEmpty());
    }

    /** A null or blank genre means every genre. */
    public static DiscoveryScope of(boolean spanishOnly, String genreId) {
        return new DiscoveryScope(spanishOnly, Optional.ofNullable(genreId));
    }
}
