package com.videogameplatform.api.delivery.frontend;

import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import com.videogameplatform.catalogue.application.rankings.RankGamesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseFeaturedReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.FeaturedReleasesResult.FeaturedImage;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The images the home, TOPómetro and Lanzamientos paint largest first, so the entry document can
 * preload them before any script runs (#656, ADR-0049). Each route reads what an anonymous
 * visitor's first view requests, bounded to the few items it marks high priority: the head never
 * sees the session, so a signed-in visitor's preferred platforms may show other images.
 *
 * <p>Every number mirrors the page that shows the images: a different choice there needs the same
 * change here, or the browser downloads both. A failed read only drops the preload.
 */
final class FirstPaintImages {
    private static final Logger LOGGER = LoggerFactory.getLogger(FirstPaintImages.class);

    /** The TOPómetro podium: {@code ranking-podium.tsx} gives its three covers high priority. */
    static final int PODIUM = 3;

    /** {@code PRIORITY_COVERS} of {@code releases-shell.tsx}. */
    static final int RELEASE_COVERS = 2;

    /** A hero spans the viewport: the {@code sizes} of {@code featured-art.tsx}. */
    private static final String HERO_SIZES = "100vw";

    private final BrowseFeaturedReleasesUseCase featured;
    private final RankGamesUseCase rankings;
    private final BrowseReleasesUseCase releases;

    FirstPaintImages(
            BrowseFeaturedReleasesUseCase featured,
            RankGamesUseCase rankings,
            BrowseReleasesUseCase releases) {
        this.featured = Objects.requireNonNull(featured, "featured");
        this.rankings = Objects.requireNonNull(rankings, "rankings");
        this.releases = Objects.requireNonNull(releases, "releases");
    }

    /**
     * The home's lead: the first featured release of the current month, the period the home opens
     * on ({@code DEFAULT_FEATURED_GRANULARITY}). A hero shows only landscape media; any other image
     * is a product asset or a last resort, so nothing is preloaded.
     */
    List<PageMetadata.ImagePreload> home() {
        return read(
                "home",
                () ->
                        featured
                                .browse(
                                        BrowseFeaturedReleasesUseCase.Query.current(
                                                BrowseFeaturedReleasesUseCase.Granularity.MONTH))
                                .items()
                                .stream()
                                .limit(1)
                                .map(item -> item.image())
                                .flatMap(FirstPaintImages::hero)
                                .toList());
    }

    /** The covers of the global TOPómetro's podium, from its default source. */
    List<PageMetadata.ImagePreload> topometro() {
        return read(
                "topometro",
                () ->
                        covers(
                                rankings
                                        .rank(
                                                new RankGamesUseCase.Query(
                                                        RankGamesUseCase.Source.IGDB_PLAYERS,
                                                        1,
                                                        PODIUM))
                                        .items()
                                        .stream()
                                        .map(item -> item.primaryCover())));
    }

    /** The first covers of Explorar lanzamientos in its default order, the most anticipated. */
    List<PageMetadata.ImagePreload> releases() {
        return read(
                "releases",
                () ->
                        covers(
                                releases
                                        .browse(
                                                new BrowseReleasesUseCase.Query(
                                                        null,
                                                        null,
                                                        BrowseReleasesUseCase.Sort.HYPE,
                                                        false,
                                                        List.of(),
                                                        List.of(),
                                                        1,
                                                        RELEASE_COVERS))
                                        .items()
                                        .stream()
                                        .map(item -> item.primaryCover())));
    }

    private static Stream<PageMetadata.ImagePreload> hero(FeaturedImage image) {
        if (!(image instanceof FeaturedImage.Provider provider)
                || provider.kind() == FeaturedImage.Kind.COVER) {
            return Stream.empty();
        }
        String url = provider.url().toString();
        String compact = provider.compactUrl().toString();
        // HERO_SOURCES of featured-art.tsx: the provider delivers compactUrl within 1280x720 and
        // url within 1920x1080.
        return Stream.of(
                compact.equals(url)
                        ? PageMetadata.ImagePreload.of(url)
                        : new PageMetadata.ImagePreload(
                                url, compact + " 1280w, " + url + " 1920w", HERO_SIZES));
    }

    /** Only a provider cover is an image to fetch; a product cover is a packaged asset. */
    private static List<PageMetadata.ImagePreload> covers(Stream<CatalogueCover> covers) {
        return covers.flatMap(
                        cover ->
                                cover instanceof CatalogueCover.Provider provider
                                        ? Stream.of(
                                                PageMetadata.ImagePreload.of(
                                                        provider.url().toString()))
                                        : Stream.empty())
                .toList();
    }

    /** A preload is an optimization of the page, never a reason to fail or delay its document. */
    private static List<PageMetadata.ImagePreload> read(
            String route, Supplier<List<PageMetadata.ImagePreload>> images) {
        try {
            return images.get();
        } catch (RuntimeException exception) {
            LOGGER.warn(
                    "First-paint images unavailable for {}; serving no preload: {}",
                    route,
                    exception.getClass().getSimpleName());
            return List.of();
        }
    }
}
