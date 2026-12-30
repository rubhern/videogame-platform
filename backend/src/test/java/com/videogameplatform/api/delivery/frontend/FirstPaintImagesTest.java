package com.videogameplatform.api.delivery.frontend;

import static org.assertj.core.api.Assertions.assertThat;

import com.videogameplatform.catalogue.application.CatalogueReadException;
import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import com.videogameplatform.catalogue.application.rankings.GameRanking;
import com.videogameplatform.catalogue.application.rankings.RankGamesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesResult;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.FeaturedReleasesResult.FeaturedImage;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FirstPaintImagesTest {
    private static final String IGDB = "https://images.igdb.com/igdb/image/upload/";
    private static final CatalogueCover.Attribution ATTRIBUTION =
            new CatalogueCover.Attribution("IGDB", URI.create("https://www.igdb.com/games/x"));

    private final List<Object> queries = new ArrayList<>();
    private FeaturedImage leadImage = landscape("t_720p/ar1.webp", "t_1080p/ar1.webp");
    private List<CatalogueCover> covers = List.of(cover("co1"), cover("co2"), cover("co3"));
    private RuntimeException failure;

    private final FirstPaintImages images =
            new FirstPaintImages(
                    Clock.fixed(Instant.parse("2026-12-31T23:15:00Z"), ZoneId.of("Europe/Madrid")),
                    query -> {
                        queries.add(query);
                        fail();
                        return ranking(covers.stream().limit(query.pageSize()).toList());
                    },
                    query -> {
                        queries.add(query);
                        fail();
                        return releases(covers.stream().limit(query.pageSize()).toList());
                    });

    @Test
    void theHomePreloadsItsLeadArtworkWithTheHeroSources() {
        assertThat(images.home())
                .containsExactly(
                        new PageMetadata.ImagePreload(
                                IGDB + "t_1080p/ar1.webp",
                                IGDB + "t_720p/ar1.webp 1280w, " + IGDB + "t_1080p/ar1.webp 1920w",
                                "100vw"));
        LocalDate today = LocalDate.of(2027, 1, 1);
        assertThat(queries)
                .containsExactly(
                        new BrowseReleasesUseCase.Query(
                                today.plusDays(1),
                                today.plusDays(30),
                                BrowseReleasesUseCase.Sort.HYPE,
                                false,
                                List.of(),
                                List.of(),
                                1,
                                1,
                                null,
                                true));
    }

    @Test
    void aHeroWithASingleRenditionPreloadsOneSource() {
        leadImage = landscape("t_720p/ar1.webp", "t_720p/ar1.webp");

        assertThat(images.home())
                .containsExactly(PageMetadata.ImagePreload.of(IGDB + "t_720p/ar1.webp"));
    }

    @Test
    void aHeroThatShowsNoLandscapeMediaPreloadsNothing() {
        // A hero never presents a cover: it shows the packaged fallback first.
        leadImage =
                new FeaturedImage.Provider(
                        FeaturedImage.Kind.COVER,
                        FeaturedImage.Presentation.CONTAIN,
                        URI.create(IGDB + "t_cover_big_2x/co1.webp"),
                        URI.create(IGDB + "t_cover_big_2x/co1.webp"),
                        "Portada",
                        ATTRIBUTION);
        assertThat(images.home()).isEmpty();

        leadImage = new FeaturedImage.Product("Sin imagen");
        assertThat(images.home()).isEmpty();
    }

    @Test
    void topometroPreloadsThePodiumOfTheDefaultSource() {
        assertThat(images.topometro())
                .extracting(PageMetadata.ImagePreload::url)
                .containsExactly(
                        IGDB + "t_cover_big_2x/co1.webp",
                        IGDB + "t_cover_big_2x/co2.webp",
                        IGDB + "t_cover_big_2x/co3.webp");
        assertThat(queries)
                .containsExactly(
                        new RankGamesUseCase.Query(
                                RankGamesUseCase.Source.IGDB_PLAYERS, 1, FirstPaintImages.PODIUM));
    }

    @Test
    void releasesPreloadTheFirstCoversOfTheMostAnticipatedOrder() {
        assertThat(images.releases())
                .extracting(PageMetadata.ImagePreload::url)
                .containsExactly(
                        IGDB + "t_cover_big_2x/co1.webp", IGDB + "t_cover_big_2x/co2.webp");
        assertThat(queries)
                .containsExactly(
                        new BrowseReleasesUseCase.Query(
                                null,
                                null,
                                BrowseReleasesUseCase.Sort.HYPE,
                                false,
                                List.of(),
                                List.of(),
                                1,
                                FirstPaintImages.RELEASE_COVERS));
    }

    @Test
    void onlyProviderCoversArePreloaded() {
        covers =
                List.of(
                        new CatalogueCover.Product("/assets/covers/fallback.svg", "Sin portada"),
                        cover("co2"),
                        new CatalogueCover.Unavailable());

        assertThat(images.topometro())
                .containsExactly(PageMetadata.ImagePreload.of(IGDB + "t_cover_big_2x/co2.webp"));
    }

    @Test
    void aFailedReadDropsOnlyThePreload() {
        failure = new CatalogueReadException(new RuntimeException("outage"));

        assertThat(images.home()).isEmpty();
        assertThat(images.topometro()).isEmpty();
        assertThat(images.releases()).isEmpty();
    }

    private void fail() {
        if (failure != null) throw failure;
    }

    private static FeaturedImage landscape(String compact, String url) {
        return new FeaturedImage.Provider(
                FeaturedImage.Kind.ARTWORK,
                FeaturedImage.Presentation.FILL,
                URI.create(IGDB + url),
                URI.create(IGDB + compact),
                "Arte",
                ATTRIBUTION);
    }

    private static CatalogueCover cover(String id) {
        return new CatalogueCover.Provider(
                URI.create(IGDB + "t_cover_big_2x/" + id + ".webp"), "Portada", ATTRIBUTION);
    }

    private static GameRanking ranking(List<CatalogueCover> covers) {
        List<GameRanking.Item> items = new ArrayList<>();
        for (CatalogueCover cover : covers) {
            items.add(
                    new GameRanking.Item(
                            items.size() + 1L,
                            "game-" + items.size(),
                            "slug",
                            "Title",
                            cover,
                            List.of(),
                            null,
                            Optional.empty(),
                            new GameRanking.Score.Community(BigDecimal.TEN, 3)));
        }
        return new GameRanking(
                "v1",
                RankGamesUseCase.Source.IGDB_PLAYERS,
                50,
                items,
                new GameRanking.PageMetadata(1, items.size(), items.size(), 1));
    }

    private BrowseReleasesResult releases(List<CatalogueCover> covers) {
        return new BrowseReleasesResult(
                "v1",
                LocalDate.of(2026, 12, 5),
                null,
                null,
                null,
                covers.stream()
                        .map(
                                cover ->
                                        new BrowseReleasesResult.Item(
                                                "game",
                                                "slug",
                                                "Title",
                                                cover,
                                                List.of(),
                                                List.of(),
                                                Optional.of(
                                                        new BrowseReleasesResult.FeaturedMedia(
                                                                leadImage, Optional.empty()))))
                        .toList(),
                new BrowseReleasesResult.PageMetadata(1, covers.size(), covers.size(), 1));
    }
}
