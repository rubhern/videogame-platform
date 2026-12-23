package com.videogameplatform.catalogue.application.awards.port;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.PreferredImage;
import com.videogameplatform.catalogue.application.cover.port.CatalogueCoverReference;
import java.util.List;
import java.util.Optional;

/** Outbound port for the public section's bounded read. */
public interface GameOfTheYearReadPort {

    /** The latest {@code limit} years with an edition, newest first. */
    List<Integer> years(int limit);

    /** The edition with its at most ten nominees: the winner, then the recorded order. */
    Optional<Edition> edition(int year);

    record Edition(int year, String sourceUrl, List<Nominee> nominees) {
        public Edition {
            nominees = List.copyOf(nominees);
        }
    }

    /** The Game is present only while the current catalogue holds it. */
    record Nominee(
            String title,
            boolean winner,
            PreferredImage image,
            int imagePosition,
            Optional<Game> game) {}

    record Game(String gameId, String title, String slug, CatalogueCoverReference cover) {}
}
