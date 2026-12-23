package com.videogameplatform.catalogue.application.awards.port;

import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.Detail;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.PreferredImage;
import com.videogameplatform.catalogue.application.administration.GameOfTheYearEditions.Summary;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Outbound port for the operator's stored editions; every write is one transaction. */
public interface GameOfTheYearStore {

    /** At most {@code limit} editions, newest first. */
    List<Summary> editions(int limit);

    /** Which of the given years already have an edition. */
    Set<Integer> stored(Set<Integer> years);

    Optional<Detail> find(int year);

    /** Stores every edition, each replacing the one of its year. */
    void save(List<NewEdition> editions, Instant loadedAt);

    boolean delete(int year);

    /** Nominees in their recorded order. */
    record NewEdition(int year, String sourceUrl, List<NewNominee> nominees) {
        public NewEdition {
            nominees = List.copyOf(nominees);
        }
    }

    record NewNominee(
            String title,
            Optional<String> gameId,
            boolean winner,
            PreferredImage image,
            int imagePosition) {}
}
