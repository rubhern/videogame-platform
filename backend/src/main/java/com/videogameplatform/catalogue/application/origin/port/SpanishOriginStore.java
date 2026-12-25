package com.videogameplatform.catalogue.application.origin.port;

import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.CountryCorrection;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Decision;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Overview;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.PageRequest;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.Studio;
import com.videogameplatform.catalogue.application.administration.SpanishOriginEvidence.StudioFilter;
import com.videogameplatform.catalogue.domain.CatalogueSearchText;
import com.videogameplatform.catalogue.domain.SpanishOriginPolicy.DeveloperOrigin;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for the evidence about Spanish-developed Games. Selection, order, count and page
 * happen in the store. Every write is one transaction that takes the catalogue's publication lock,
 * as synchronization does, updates the stored classification and advances the catalogue revision.
 */
public interface SpanishOriginStore {

    Overview overview();

    Slice<Studio> studios(
            Optional<CatalogueSearchText> name, StudioFilter filter, PageRequest page);

    Optional<Studio> studio(String studioId);

    Slice<GameEvidence> gamesOf(String studioId, PageRequest page);

    Optional<GameEvidence> game(String gameId);

    /** Every credited developer of the Game, by name and identity. */
    List<Studio> developers(String gameId);

    Slice<GameEvidence> decidedGames(PageRequest page);

    /** False when the studio does not exist; nothing is stored then. */
    boolean correct(String studioId, CountryCorrection correction);

    boolean removeCorrection(String studioId);

    /** False when the Game is not catalogued; nothing is stored then. */
    boolean decide(String gameId, Decision decision);

    boolean removeDecision(String gameId);

    record Slice<T>(List<T> items, long totalItems) {
        public Slice {
            items = List.copyOf(items);
        }
    }

    /** What the classification of one Game follows from. */
    record GameEvidence(
            String gameId,
            String slug,
            String title,
            Optional<Integer> firstReleaseYear,
            Optional<Decision> decision,
            List<DeveloperOrigin> developers) {
        public GameEvidence {
            developers = List.copyOf(developers);
        }
    }
}
