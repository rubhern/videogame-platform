package com.videogameplatform.catalogue.application.awards;

import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import com.videogameplatform.catalogue.application.releases.FeaturedReleasesResult.FeaturedImage;
import java.util.List;
import java.util.Optional;

/**
 * Reads one Game of the Year edition from local state (UC-029). The section offers the latest ten
 * loaded editions; without a requested year it shows the newest, so a new calendar year keeps the
 * last edition until the operator loads the next one.
 */
public interface GetGameOfTheYearUseCase {

    /** The editions a visitor may choose. */
    int VISIBLE_EDITIONS = 10;

    /**
     * @throws GameOfTheYearEditionNotFoundException when the requested year is not one of the
     *     visible editions
     */
    Result get(Optional<Integer> year);

    /** The visible years, newest first, and the edition; absent only when none is loaded. */
    record Result(List<Integer> years, Optional<Edition> edition) {
        public Result {
            years = List.copyOf(years);
        }
    }

    /** The winner first, when there is one, then the others in their recorded order. */
    record Edition(int year, GameOfTheYearStatus status, String sourceUrl, List<Nominee> nominees) {
        public Edition {
            nominees = List.copyOf(nominees);
        }
    }

    /** An official nominee under its recorded title, with its Game when the catalogue holds it. */
    record Nominee(String title, boolean winner, Optional<Game> game) {}

    /** The image position is where, in per cent, a narrower frame keeps the landscape image. */
    record Game(
            String gameId,
            String slug,
            CatalogueCover cover,
            FeaturedImage image,
            int imagePosition) {}
}
