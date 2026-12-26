package com.videogameplatform.catalogue.application.releases.port;

import com.videogameplatform.catalogue.application.cover.port.CatalogueCoverReference;
import com.videogameplatform.catalogue.application.details.GameDetailsResult;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesResult.Taxonomy;
import com.videogameplatform.catalogue.application.releases.port.FeaturedReleaseReadPort.MediaReference;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import com.videogameplatform.catalogue.domain.ReleaseDate;
import com.videogameplatform.catalogue.domain.ReleaseStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Outbound query port for UC-020 from the current publication.
 *
 * <p>The store selects the qualifying releases of the platform scope inside the horizon, keeps the
 * distinct games still new to the scope, ranks them by the local Hypes signal with a unique final
 * tie-breaker, limits the ranking and presents one release per ranked game, so request memory stays
 * {@code O(limit)}.
 */
public interface UpcomingHighlightsReadPort {

    /** Empty when no catalogue publication exists yet. */
    Optional<Result> findUpcomingHighlights(Criteria criteria);

    /**
     * The scope's product platform identifiers, the trusted evaluation date, the horizon's
     * inclusive last day, the ranking bound and the attention weights.
     */
    record Criteria(
            List<String> platformIds,
            LocalDate evaluatedOn,
            LocalDate horizonEnd,
            int limit,
            AttentionWeights attention,
            List<String> genreIds,
            boolean spanishOnly) {
        public Criteria(
                List<String> platformIds,
                LocalDate evaluatedOn,
                LocalDate horizonEnd,
                int limit,
                AttentionWeights attention,
                List<String> genreIds) {
            this(platformIds, evaluatedOn, horizonEnd, limit, attention, genreIds, false);
        }

        /** The approved attention weights. */
        public Criteria(
                List<String> platformIds, LocalDate evaluatedOn, LocalDate horizonEnd, int limit) {
            this(platformIds, evaluatedOn, horizonEnd, limit, AttentionWeights.DEFAULT, List.of());
        }

        public Criteria {
            platformIds = List.copyOf(platformIds);
            attention = attention == null ? AttentionWeights.DEFAULT : attention;
            Objects.requireNonNull(evaluatedOn, "evaluatedOn");
            genreIds = List.copyOf(genreIds);
            if (horizonEnd == null || horizonEnd.isBefore(evaluatedOn)) {
                throw new IllegalArgumentException("An upcoming horizon needs ordered bounds");
            }
            if (limit < 1) {
                throw new IllegalArgumentException("An upcoming ranking must be bounded");
            }
        }
    }

    /**
     * {@code platforms} holds the requested platforms the taxonomy knows; when it is shorter than
     * the request nothing was ranked. {@code candidates} states whether any game qualifies at all,
     * which tells an unranked scope apart from an empty one.
     */
    record Result(
            List<Taxonomy> platforms,
            boolean candidates,
            List<Item> items,
            List<Taxonomy> suggestions,
            boolean validGenres) {
        public Result(List<Taxonomy> platforms, boolean candidates, List<Item> items) {
            this(platforms, candidates, items, List.of(), true);
        }

        public Result {
            suggestions = List.copyOf(suggestions);
            platforms = List.copyOf(platforms);
            items = List.copyOf(items);
        }
    }

    /**
     * One ranked game in ranking order, the time its Hypes were last observed, its stored hero and
     * card images, and its presented release with the persisted status evidence.
     */
    record Item(
            String gameId,
            String slug,
            String canonicalTitle,
            CatalogueCoverReference cover,
            Instant popularityObservedAt,
            Optional<MediaReference> image,
            Optional<MediaReference> cardImage,
            List<GameDetailsResult.Term> genres,
            Taxonomy platform,
            Taxonomy region,
            ReleaseDate releaseDate,
            ReleaseStatus status) {
        public Item {
            Objects.requireNonNull(image, "image");
            Objects.requireNonNull(cardImage, "cardImage");
            genres = List.copyOf(genres);
        }
    }
}
