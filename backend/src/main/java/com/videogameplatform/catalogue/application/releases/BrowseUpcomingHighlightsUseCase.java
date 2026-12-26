package com.videogameplatform.catalogue.application.releases;

import java.util.List;

/**
 * Public application contract for UC-020 (Próximos destacados): the most anticipated games still to
 * come across all or selected platforms inside the configured rolling horizon.
 */
public interface BrowseUpcomingHighlightsUseCase {

    /**
     * @throws ReleaseQueryValidationException with {@code PLATFORM_NOT_SUPPORTED} when a platform is not part of the local taxonomy
     */
    UpcomingHighlightsResult browse(Query query);

    /**
     * Empty lists mean all. Values within a dimension combine with OR, dimensions with AND.
     * The visitor never supplies the evaluation date or the horizon. {@code spanishOnly} admits
     * only the games classified as Spanish-developed (ORI-001), before anything is ranked.
     */
    record Query(List<String> platformIds, List<String> genreIds, boolean spanishOnly) {
        /** Games of every origin. */
        public Query(List<String> platformIds, List<String> genreIds) {
            this(platformIds, genreIds, false);
        }

        public Query(List<String> platformIds) {
            this(platformIds, List.of());
        }

        public Query {
            genreIds = List.copyOf(genreIds);
            platformIds = List.copyOf(platformIds);
        }
    }
}
