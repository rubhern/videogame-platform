package com.videogameplatform.catalogue.application.releases;

import com.videogameplatform.catalogue.application.CatalogueReleaseDate;
import com.videogameplatform.catalogue.application.CatalogueReleaseStage;
import com.videogameplatform.catalogue.application.CatalogueReleaseStatus;
import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import com.videogameplatform.catalogue.application.details.GameDetailsResult;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Provider-independent result of browsing the current local release snapshot. */
public record BrowseReleasesResult(
        String publicationVersion,
        LocalDate evaluatedOn,
        Window window,
        ActiveFilters activeFilters,
        AvailableFilters availableFilters,
        List<Item> items,
        PageMetadata page) {

    public record Window(LocalDate from, LocalDate to) {}

    public record ActiveFilters(List<String> platformIds, List<String> regionIds) {

        public ActiveFilters {
            platformIds = List.copyOf(platformIds);
            regionIds = List.copyOf(regionIds);
        }
    }

    public record AvailableFilters(List<Taxonomy> platforms, List<Taxonomy> regions) {}

    public record Taxonomy(String id, String name) {}

    public record Item(
            String gameId,
            String slug,
            String canonicalTitle,
            CatalogueCover primaryCover,
            List<Release> releases,
            List<GameDetailsResult.Term> genres,
            Optional<FeaturedMedia> featuredMedia) {

        public Item {
            featuredMedia = Objects.requireNonNull(featuredMedia, "featuredMedia");
        }

        /** A game whose featured media was not requested. */
        public Item(
                String gameId,
                String slug,
                String canonicalTitle,
                CatalogueCover primaryCover,
                List<Release> releases,
                List<GameDetailsResult.Term> genres) {
            this(gameId, slug, canonicalTitle, primaryCover, releases, genres, Optional.empty());
        }
    }

    /** The landscape image and optional title logo of a requested game (FEAT-003, FEAT-004). */
    public record FeaturedMedia(
            FeaturedReleasesResult.FeaturedImage image,
            Optional<FeaturedReleasesResult.FeaturedLogo> logo) {}

    public record Release(
            String releaseId,
            String gameId,
            Taxonomy platform,
            Taxonomy region,
            CatalogueReleaseDate releaseDate,
            CatalogueReleaseStatus status,
            Provenance provenance,
            Instant providerUpdatedAt,
            Instant lastVerifiedAt,
            Verification verificationLevel,
            Review reviewStatus,
            CatalogueReleaseStage stage) {}

    public record Provenance(Source sourceKind, String sourceName, String sourceEntityType) {}

    public record PageMetadata(int number, int size, long totalItems, long totalPages) {}

    public enum Source {
        EXTERNAL_PROVIDER,
        PRODUCT_CURATED,
        OFFICIAL_SOURCE
    }

    public enum Verification {
        PROVIDER_ONLY,
        VERIFIED
    }

    public enum Review {
        NOT_REQUIRED,
        REQUIRED
    }
}
