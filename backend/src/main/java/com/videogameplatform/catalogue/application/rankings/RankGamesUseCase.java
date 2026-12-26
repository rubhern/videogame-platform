package com.videogameplatform.catalogue.application.rankings;

import java.util.List;

/**
 * Public application contract for UC-018: one page of the ranking of released games by the player
 * ratings of exactly one source (TOPómetro, ADR-0034), globally or on one platform scope.
 */
public interface RankGamesUseCase {

    int MAX_PAGE_SIZE = 100;
    int ANNUAL_SIZE = 10;

    /**
     * @throws com.videogameplatform.catalogue.application.releases.ReleaseQueryValidationException
     *     with {@code PLATFORM_NOT_SUPPORTED} when a scope platform is not part of the local
     *     taxonomy
     */
    GameRanking rank(Query query);

    /**
     * The one population whose ratings rank the games; sources are never combined. Each source
     * ranks only games whose score rests on at least its minimum number of ratings (RNK-002).
     */
    enum Source {
        /**
         * The IGDB players' rating mean and count stored with each game (XSC-001–XSC-004), by
         * default from fifty ratings on; the operator may tune the minimum (#450).
         */
        IGDB_PLAYERS(50),
        /**
         * The Gameómetro community mean of one contribution per rating (AGG-004), by default from
         * the first; the operator may tune the minimum (#450).
         */
        GAMEOMETRO_COMMUNITY(1);

        private final int minimumRatings;

        Source(int minimumRatings) {
            this.minimumRatings = minimumRatings;
        }

        /** The approved default minimum number of ratings. */
        public int minimumRatings() {
            return minimumRatings;
        }
    }

    /**
     * {@code platformIds} scopes the ranking to games released on those product platforms
     * (RNK-005), combining its values with OR; empty ranks every platform. {@code spanishOnly}
     * ranks only the games classified as Spanish-developed (ORI-001).
     */
    record Query(
            Source source,
            List<String> platformIds,
            int pageNumber,
            int pageSize,
            boolean currentYear,
            Integer year,
            String genreId,
            boolean spanishOnly) {
        /** Every origin. */
        public Query(
                Source source,
                List<String> platformIds,
                int pageNumber,
                int pageSize,
                boolean currentYear,
                Integer year,
                String genreId) {
            this(source, platformIds, pageNumber, pageSize, currentYear, year, genreId, false);
        }

        public Query(
                Source source,
                List<String> platformIds,
                int pageNumber,
                int pageSize,
                boolean currentYear,
                boolean indieOnly) {
            this(
                    source,
                    platformIds,
                    pageNumber,
                    pageSize,
                    currentYear,
                    null,
                    indieOnly ? "indie" : null);
            if (indieOnly && !currentYear) {
                throw new IllegalArgumentException("Indie ranking requires the annual scope");
            }
        }

        public boolean annual() {
            return currentYear || year != null;
        }

        public Query(
                Source source,
                List<String> platformIds,
                int pageNumber,
                int pageSize,
                boolean currentYear) {
            this(source, platformIds, pageNumber, pageSize, currentYear, false);
        }

        public Query(Source source, List<String> platformIds, int pageNumber, int pageSize) {
            this(source, platformIds, pageNumber, pageSize, false);
        }

        public Query {
            if (currentYear && year != null) {
                throw new InvalidRankingFilter("year");
            }
            if (source == null) {
                throw new IllegalArgumentException("A ranking source is required");
            }
            platformIds = platformIds == null ? List.of() : List.copyOf(platformIds);
            if (pageNumber < 1) {
                throw new IllegalArgumentException("Page number must be one-based");
            }
            if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
                throw new IllegalArgumentException("Page size must be between 1 and 100");
            }
        }

        /** The global ranking, across every platform. */
        public Query(Source source, int pageNumber, int pageSize) {
            this(source, List.of(), pageNumber, pageSize);
        }
    }
}
