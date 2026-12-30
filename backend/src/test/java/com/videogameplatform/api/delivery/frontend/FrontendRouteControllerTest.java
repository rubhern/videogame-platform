package com.videogameplatform.api.delivery.frontend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.videogameplatform.catalogue.application.CatalogueFreshness;
import com.videogameplatform.catalogue.application.CatalogueReadException;
import com.videogameplatform.catalogue.application.awards.GameOfTheYearEditionNotFoundException;
import com.videogameplatform.catalogue.application.awards.GameOfTheYearStatus;
import com.videogameplatform.catalogue.application.awards.GetGameOfTheYearUseCase;
import com.videogameplatform.catalogue.application.cover.CatalogueCover;
import com.videogameplatform.catalogue.application.rankings.GameRanking;
import com.videogameplatform.catalogue.application.releases.BrowseFeaturedReleasesUseCase;
import com.videogameplatform.catalogue.application.releases.BrowseReleasesResult;
import com.videogameplatform.catalogue.application.releases.FeaturedReleasesResult;
import com.videogameplatform.catalogue.application.sharing.GetSharePreviewUseCase;
import com.videogameplatform.identity.application.PlayerProfiles;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class FrontendRouteControllerTest {
    private static final String TEMPLATE =
            """
            <!doctype html>
            <html lang="es">
              <head>
                <meta charset="UTF-8" />
                <!-- page-metadata:start -->
                <title>Gameómetro</title>
                <!-- page-metadata:end -->
                <script type="module" crossorigin src="/assets/index-abc.js"></script>
              </head>
              <body><div id="root"></div></body>
            </html>
            """;
    private static final String GAME_ID = "30000000-0000-4000-8000-000000000001";
    private static final String PS5 = "10000000-0000-4000-8000-000000000001";
    private static final String PS4 = "ff4f446a-d5cf-4c19-928a-170dc3663643";
    private static final String DREAMCAST = "6b92924b-c840-42b4-9ee2-e781d626131c";

    private final FakePreviews previews = new FakePreviews();
    private final PlayerProfiles profiles = mock(PlayerProfiles.class);
    private final List<String> firstPaintReads = new ArrayList<>();
    private GetGameOfTheYearUseCase awards =
            year -> new GetGameOfTheYearUseCase.Result(List.of(), Optional.empty());
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc =
                MockMvcBuilders.standaloneSetup(
                                new FrontendRouteController(
                                        new FrontendDocument(TEMPLATE),
                                        new PageMetadataResolver(
                                                previews,
                                                profiles,
                                                firstPaintImages(),
                                                year -> awards.get(year))))
                        .build();
    }

    @Test
    void publicAliasHasUnstoredNoindexPreviewAndRevocationKeepsAReal404() throws Exception {
        when(profiles.published("LUNA"))
                .thenReturn(
                        Optional.of(
                                new PlayerProfiles.Published(
                                        "private-owner-id", "luna", true, false, null)));
        var visible =
                mockMvc.perform(get("/u/LUNA"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(header().doesNotExist("ETag"))
                        .andReturn();
        assertThat(visible.getResponse().getContentAsString())
                .contains("<meta name=\"robots\" content=\"noindex\" />")
                .contains("<meta property=\"og:title\" content=\"@luna · Gameómetro\" />")
                .contains("http://localhost/u/luna")
                .doesNotContain("private-owner-id");

        when(profiles.published("LUNA")).thenReturn(Optional.empty());
        var hidden =
                mockMvc.perform(get("/u/LUNA").header("If-None-Match", "*"))
                        .andExpect(status().isNotFound())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andReturn();
        assertThat(hidden.getResponse().getContentAsString())
                .doesNotContain("@luna", "http://localhost/u/luna");
    }

    @Test
    void gameUrlCarriesItsTitleSummaryCoverAndCanonicalUrlWithoutJavaScript() throws Exception {
        previews.games.put(
                GAME_ID,
                game(
                        "Hollow Knight: Silksong",
                        "Explora un reino   gobernado\npor la seda y el canto.",
                        cover()));

        String html = page("/games/" + GAME_ID + "/old-slug", 200);

        assertThat(html)
                .contains("<title>Hollow Knight: Silksong · Gameómetro</title>")
                .contains(
                        "<meta name=\"description\" content=\"Explora un reino gobernado por la"
                                + " seda y el canto.\" />")
                .contains(
                        "<link rel=\"canonical\" href=\"http://localhost/games/"
                                + GAME_ID
                                + "/hollow-knight-silksong\" />")
                .contains(
                        "<meta property=\"og:url\" content=\"http://localhost/games/"
                                + GAME_ID
                                + "/hollow-knight-silksong\" />")
                .contains(
                        "<meta property=\"og:image\" content=\"https://images.igdb.com/igdb/image/"
                                + "upload/t_cover_big_2x/co1abc.jpg\" />")
                .contains("<meta property=\"og:image:alt\" content=\"Portada de Silksong\" />")
                .contains("<meta property=\"og:locale\" content=\"es_ES\" />")
                .contains("<meta property=\"og:type\" content=\"website\" />")
                .contains("<meta name=\"twitter:card\" content=\"summary_large_image\" />")
                .doesNotContain("og:image:width")
                .contains("<script type=\"module\" crossorigin src=\"/assets/index-abc.js\">");
        // The slug-less route resolves to the same canonical page.
        assertThat(page("/games/" + GAME_ID, 200))
                .contains("/games/" + GAME_ID + "/hollow-knight-silksong\" />");
    }

    @Test
    void gamePagePreloadsTheCoverInTheRenditionThePageShowsBeforeTheBundle() throws Exception {
        previews.games.put(GAME_ID, game("Silksong", null, cover()));

        String html = page("/games/" + GAME_ID + "/hollow-knight-silksong", 200);

        String preload =
                "<link rel=\"preload\" as=\"image\" fetchpriority=\"high\""
                        + " href=\"https://images.igdb.com/igdb/image/upload/t_cover_big_2x/"
                        + "co1abc.webp\" />";
        assertThat(html).contains(preload);
        assertThat(html.indexOf(preload)).isLessThan(html.indexOf("/assets/index-abc.js"));
        // A game without an approved provider cover shows a packaged asset: nothing to preload.
        previews.games.put(GAME_ID, game("Pragmata", null, new CatalogueCover.Unavailable()));
        assertThat(page("/games/" + GAME_ID + "/pragmata", 200)).doesNotContain("rel=\"preload\"");
    }

    @Test
    void landingPagesPreloadTheirFirstPaintOnlyOnTheirPlainPath() throws Exception {
        assertThat(page("/", 200))
                .contains(
                        "<link rel=\"preload\" as=\"image\" fetchpriority=\"high\""
                                + " href=\"https://images.igdb.com/a/t_1080p/ar1.webp\""
                                + " imagesrcset=\"https://images.igdb.com/a/t_720p/ar1.webp 1280w,"
                                + " https://images.igdb.com/a/t_1080p/ar1.webp 1920w\""
                                + " imagesizes=\"100vw\" />");
        assertThat(page("/topometro", 200)).contains("href=\"https://images.igdb.com/a/co1.webp\"");
        assertThat(page("/lanzamientos", 200))
                .contains("href=\"https://images.igdb.com/a/co1.webp\"");
        assertThat(firstPaintReads).containsExactly("featured", "ranking", "releases");
        // A shared link's campaign parameters show the default view too (#650).
        assertThat(page("/?utm_source=instagram&utm_medium=social&utm_campaign=bio", 200))
                .contains("href=\"https://images.igdb.com/a/t_1080p/ar1.webp\"");
        firstPaintReads.removeLast();

        // A query string selects another view, whose images the head cannot know.
        for (String path :
                List.of(
                        "/?week=2026-W49",
                        "/topometro?source=gameometro_community",
                        "/lanzamientos?utm_source=x&sort=date")) {
            assertThat(page(path, 200)).doesNotContain("rel=\"preload\"");
        }
        // Other public pages paint text or packaged assets first.
        assertThat(page("/lanzamientos/destacados", 200)).doesNotContain("rel=\"preload\"");
        assertThat(firstPaintReads).hasSize(3);
    }

    @Test
    void escapesSpecialCharactersAndKeepsAccentedLettersLiteral() throws Exception {
        previews.games.put(
                GAME_ID,
                game("Ñu \"Quote\" <b>Tag</b> & 'Él'", "<script>alert(1)</script> & más", cover()));

        String html = page("/games/" + GAME_ID + "/x", 200);

        assertThat(html)
                .contains(
                        "<title>Ñu &quot;Quote&quot; &lt;b&gt;Tag&lt;/b&gt; &amp; &#39;Él&#39;"
                                + " · Gameómetro</title>")
                .contains("content=\"&lt;script&gt;alert(1)&lt;/script&gt; &amp; más\"")
                .doesNotContain("<b>Tag")
                .doesNotContain("<script>alert");
    }

    @Test
    void unknownOrMalformedGamesGetGenericTagsAndNotFound() throws Exception {
        for (String path :
                List.of("/games/" + GAME_ID + "/missing", "/games/" + GAME_ID, "/games/pragmata")) {
            String html = page(path, 404);
            assertThat(html)
                    .contains("<title>Gameómetro</title>")
                    .contains("<meta name=\"robots\" content=\"noindex\" />")
                    .doesNotContain("rel=\"canonical\"")
                    .doesNotContain("og:url")
                    .contains("/assets/share/gameometro.png")
                    // The SPA still loads and shows its own not-found state.
                    .contains("/assets/index-abc.js");
        }
    }

    @Test
    void aFailedCatalogueReadKeepsTheGamePageAvailableWithGenericTags() throws Exception {
        previews.failure = new CatalogueReadException(new RuntimeException("outage"));

        assertThat(page("/games/" + GAME_ID + "/x", 200))
                .contains("<title>Gameómetro</title>")
                // An outage must never tell crawlers to drop a real page.
                .doesNotContain("noindex")
                .doesNotContain("og:url");
    }

    @Test
    void gameWithoutSummaryOrApprovedCoverUsesTheDescriptionRuleAndDefaultImage() throws Exception {
        previews.games.put(GAME_ID, game("Pragmata", null, new CatalogueCover.Unavailable()));

        assertThat(page("/games/" + GAME_ID + "/pragmata", 200))
                .contains(
                        "content=\"Lanzamientos por plataforma de Pragmata y puntuaciones de la"
                                + " comunidad de Gameómetro.\"")
                .contains(
                        "<meta property=\"og:image\" content=\"http://localhost/assets/share/"
                                + "gameometro.png\" />")
                .contains("<meta property=\"og:image:width\" content=\"1200\" />")
                .contains("<meta property=\"og:image:height\" content=\"630\" />");
    }

    @Test
    void publicPagesDescribeThemselvesWithTheDefaultImage() throws Exception {
        Map<String, String> titles =
                Map.ofEntries(
                        Map.entry("/", "Gameómetro – Lanzamientos y ranking de videojuegos"),
                        Map.entry("/topometro", "TOPómetro · Gameómetro"),
                        Map.entry(
                                "/topometro/mejores-del-ano",
                                "Mejores juegos del año · Gameómetro"),
                        Map.entry("/goty", "GOTY: el Juego del Año · Gameómetro"),
                        Map.entry("/lanzamientos", "Lanzamientos · Gameómetro"),
                        Map.entry("/lanzamientos/proximos", "Próximos destacados · Gameómetro"),
                        Map.entry("/lanzamientos/catalogo", "Explorar catálogo · Gameómetro"),
                        Map.entry("/lanzamientos/destacados", "Destacados · Gameómetro"),
                        Map.entry(
                                "/lanzamientos/destacados/mas-esperados",
                                "Los juegos más esperados · Gameómetro"),
                        Map.entry(
                                "/lanzamientos/calendario",
                                "Calendario de lanzamientos · Gameómetro"),
                        Map.entry("/plataformas", "Plataformas · Gameómetro"),
                        Map.entry(
                                "/videojuegos-espanoles",
                                "Videojuegos españoles del año · Gameómetro"),
                        Map.entry(
                                "/videojuegos-espanoles/proximos",
                                "Próximos videojuegos españoles · Gameómetro"),
                        Map.entry(
                                "/videojuegos-espanoles/lanzamientos",
                                "Lanzamientos de videojuegos españoles · Gameómetro"),
                        Map.entry(
                                "/videojuegos-espanoles/catalogo",
                                "Catálogo de videojuegos españoles · Gameómetro"),
                        Map.entry(
                                "/videojuegos-espanoles/topometro",
                                "Mejores videojuegos españoles · Gameómetro"),
                        Map.entry("/sobre-gameometro", "Sobre Gameómetro · Gameómetro"),
                        Map.entry("/contacto", "Contacto y sugerencias · Gameómetro"),
                        Map.entry("/privacidad", "Política de privacidad · Gameómetro"),
                        Map.entry("/condiciones", "Condiciones de uso · Gameómetro"),
                        Map.entry("/aviso-legal", "Aviso legal · Gameómetro"),
                        Map.entry(
                                "/cookies", "Cookies y almacenamiento del navegador · Gameómetro"));
        // Every described public page is listed here, so each one is proven to be served.
        var legal = java.util.Set.of("/privacidad", "/condiciones", "/aviso-legal", "/cookies");
        assertThat(titles.keySet())
                .containsExactlyInAnyOrderElementsOf(
                        java.util.Arrays.stream(PageMetadataResolver.PublicPage.values())
                                .map(PageMetadataResolver.PublicPage::path)
                                .toList());
        java.util.Set<String> descriptions = new java.util.HashSet<>();
        for (var entry : titles.entrySet()) {
            String html = page(entry.getKey() + "?q=ignored", 200);
            String marker = "<meta name=\"description\" content=\"";
            int start = html.indexOf(marker) + marker.length();
            descriptions.add(html.substring(start, html.indexOf('"', start)));
            assertThat(html)
                    .contains("<title>" + entry.getValue() + "</title>")
                    .contains("http://localhost/assets/share/gameometro.png");
            if (legal.contains(entry.getKey())) {
                assertThat(html).contains("<meta name=\"robots\" content=\"noindex\" />");
                assertThat(SearchIndexingController.PAGE_PATHS).doesNotContain(entry.getKey());
            } else {
                assertThat(html).doesNotContain("noindex");
                assertThat(SearchIndexingController.PAGE_PATHS).contains(entry.getKey());
            }
            assertThat(html)
                    // The canonical URL never carries a query string.
                    .contains(
                            "<link rel=\"canonical\" href=\"http://localhost"
                                    + entry.getKey()
                                    + "\" />");
        }
        // Each public page describes itself differently.
        assertThat(descriptions).hasSize(titles.size());
    }

    @Test
    void anAwardEditionIsNamedAfterItsYearAndWinnerAndTheNewestIsTheSectionItself()
            throws Exception {
        awards =
                year ->
                        new GetGameOfTheYearUseCase.Result(
                                List.of(2026, 2025),
                                Optional.of(
                                        new GetGameOfTheYearUseCase.Edition(
                                                year.orElse(2026),
                                                GameOfTheYearStatus.AWARDED,
                                                "https://thegameawards.com/",
                                                List.of(
                                                        new GetGameOfTheYearUseCase.Nominee(
                                                                "Expedition 33",
                                                                true,
                                                                Optional.empty())))));

        assertThat(page("/goty", 200))
                .contains("<title>GOTY 2026 · Gameómetro</title>")
                .contains("Expedition 33 ganó el Juego del Año 2026")
                .contains("rel=\"canonical\" href=\"http://localhost/goty\"");
        assertThat(page("/goty/2026", 200))
                .contains("rel=\"canonical\" href=\"http://localhost/goty\"");
        assertThat(page("/goty/2025", 200))
                .contains("<title>GOTY 2025 · Gameómetro</title>")
                .contains("rel=\"canonical\" href=\"http://localhost/goty/2025\"");
        awards =
                year -> {
                    throw new GameOfTheYearEditionNotFoundException();
                };
        assertThat(page("/goty/2015", 404)).contains("noindex");
        awards =
                year -> {
                    throw new CatalogueReadException(new RuntimeException("outage"));
                };
        assertThat(page("/goty/2025", 200))
                .contains("<title>GOTY: el Juego del Año · Gameómetro</title>");
    }

    @Test
    void platformPagesAreNamedAfterTheirPlatform() throws Exception {
        previews.platforms.put(PS5, "PlayStation 5");

        assertThat(page("/plataformas/playstation-5/catalogo", 200))
                .contains("<title>Juegos de PlayStation 5 · Explorar catálogo · Gameómetro</title>")
                .contains("href=\"http://localhost/plataformas/playstation-5/catalogo\"");
        assertThat(page("/plataformas/" + PS5 + "/topometro", 200))
                .contains("<title>TOPómetro de PlayStation 5 · Gameómetro</title>")
                // A legacy link to the filtered TOPómetro (#625), not a page of its own.
                .contains("rel=\"canonical\" href=\"http://localhost/topometro\"");
        assertThat(page("/plataformas/playstation-5/proximos", 200))
                .contains(
                        "<title>Juegos más esperados de PlayStation 5 · Próximos destacados ·"
                                + " Gameómetro</title>");
        // A featured platform's own ID opens the same page, whose one address is its key.
        assertThat(page("/plataformas/" + PS5 + "/proximos", 200))
                .contains("href=\"http://localhost/plataformas/playstation-5/proximos\"");
        // A key that names no platform is not found: the browser shows that state.
        assertThat(page("/plataformas/unknown-platform/proximos", 404))
                .contains("<title>Gameómetro</title>")
                .contains("<meta name=\"robots\" content=\"noindex\" />")
                .doesNotContain("canonical");
    }

    @Test
    void onlyPlatformsOnOfferHavePages() throws Exception {
        previews.platforms.put(PS4, "PlayStation 4");
        previews.platforms.put(DREAMCAST, "Dreamcast");

        assertThat(page("/plataformas/" + PS4 + "/catalogo", 200))
                .contains("<title>Juegos de PlayStation 4 · Explorar catálogo · Gameómetro</title>")
                .contains("href=\"http://localhost/plataformas/" + PS4 + "/catalogo\"");
        // The catalogue knows it, but the page says it is not available: never a soft 404.
        for (String page : List.of("catalogo", "proximos", "topometro")) {
            assertThat(page("/plataformas/" + DREAMCAST + "/" + page, 404))
                    .contains("noindex")
                    .doesNotContain("canonical");
        }
    }

    @Test
    void aFailedPlatformReadKeepsThePageWithItsUnnamedTitle() throws Exception {
        previews.failure = new CatalogueReadException(new RuntimeException("outage"));

        assertThat(page("/plataformas/playstation-5/topometro", 200))
                .contains("<title>TOPómetro · Gameómetro</title>")
                .doesNotContain("noindex");
    }

    @Test
    void privateAndSearchRoutesGetOnlyGenericTagsAndAreNeverIndexed() throws Exception {
        for (String path :
                List.of(
                        "/search?q=secret",
                        "/mis-puntuaciones",
                        "/mis-puntuaciones/estadisticas",
                        "/mis-plataformas",
                        "/mi-perfil",
                        "/mi-perfil/borrado",
                        "/bienvenida",
                        "/administracion/catalogo?year=1997")) {
            String html = page(path, 200);
            assertThat(head(html))
                    .isEqualTo(head(page("/mi-perfil", 200)))
                    .contains("<title>Gameómetro</title>")
                    .contains("<meta name=\"robots\" content=\"noindex\" />")
                    .doesNotContain("secret")
                    .doesNotContain("canonical");
        }
        // Generic routes never read the catalogue, so nothing user-related can reach them.
        assertThat(previews.reads).isZero();
    }

    @Test
    void theDocumentIsPublicRevalidatedAndConditional() throws Exception {
        MvcResult result =
                mockMvc.perform(get("/topometro"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-cache, public"))
                        .andExpect(content().contentType("text/html;charset=UTF-8"))
                        .andReturn();
        String etag = result.getResponse().getHeader("ETag");
        assertThat(etag).matches("\"[0-9a-f]{32}\"");

        mockMvc.perform(get("/topometro").header("If-None-Match", etag))
                .andExpect(status().isNotModified());
    }

    @Test
    void doesNotCaptureServerOwnedRouteRoots() throws Exception {
        mockMvc.perform(get("/api")).andExpect(status().isNotFound());
        mockMvc.perform(get("/auth")).andExpect(status().isNotFound());
        mockMvc.perform(get("/login")).andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator")).andExpect(status().isNotFound());
        mockMvc.perform(get("/login/oauth2/code/keycloak")).andExpect(status().isNotFound());
        // Only a platform's catalogue, TOPómetro and upcoming highlights live under a platform.
        mockMvc.perform(get("/plataformas/ps5/novedades")).andExpect(status().isNotFound());
        mockMvc.perform(get("/plataformas/PS_5/catalogo")).andExpect(status().isNotFound());
        mockMvc.perform(get("/plataformas/PS_5/topometro")).andExpect(status().isNotFound());
        mockMvc.perform(get("/plataformas/PS_5/proximos")).andExpect(status().isNotFound());
        assertThat(previews.reads).isZero();
    }

    private String page(String path, int expectedStatus) throws Exception {
        return mockMvc.perform(get(path))
                .andExpect(status().is(expectedStatus))
                .andReturn()
                .getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String head(String html) {
        return html.substring(
                html.indexOf(FrontendDocument.START), html.indexOf(FrontendDocument.END));
    }

    private static GetSharePreviewUseCase.GamePreview game(
            String title, String summary, CatalogueCover cover) {
        // The page shows the same provider cover as WebP.
        CatalogueCover pageCover =
                cover instanceof CatalogueCover.Provider provider
                        ? new CatalogueCover.Provider(
                                URI.create(provider.url().toString().replace(".jpg", ".webp")),
                                provider.alternativeText(),
                                provider.attribution())
                        : cover;
        return new GetSharePreviewUseCase.GamePreview(
                GAME_ID, "hollow-knight-silksong", title, summary, cover, pageCover);
    }

    /** One provider image per landing read, recording which read ran. */
    private FirstPaintImages firstPaintImages() {
        String base = "https://images.igdb.com/a/";
        var attribution =
                new CatalogueCover.Attribution("IGDB", URI.create("https://www.igdb.com/games/x"));
        var cover =
                new CatalogueCover.Provider(URI.create(base + "co1.webp"), "Portada", attribution);
        var item =
                new BrowseReleasesResult.Item("game", "slug", "Title", cover, List.of(), List.of());
        LocalDate monday = LocalDate.of(2026, 11, 30);
        return new FirstPaintImages(
                query -> {
                    firstPaintReads.add("featured");
                    return new FeaturedReleasesResult(
                            BrowseFeaturedReleasesUseCase.Granularity.WEEK,
                            monday,
                            new BrowseReleasesResult.Window(monday, monday.plusDays(6)),
                            new FeaturedReleasesResult.Navigation(
                                    Optional.empty(), Optional.empty()),
                            new FeaturedReleasesResult.Selection.Ranked(
                                    CatalogueFreshness.FRESH,
                                    Instant.parse("2026-11-29T10:00:00Z")),
                            List.of(
                                    new FeaturedReleasesResult.Item(
                                            item,
                                            new FeaturedReleasesResult.FeaturedImage.Provider(
                                                    FeaturedReleasesResult.FeaturedImage.Kind
                                                            .ARTWORK,
                                                    FeaturedReleasesResult.FeaturedImage
                                                            .Presentation.FILL,
                                                    URI.create(base + "t_1080p/ar1.webp"),
                                                    URI.create(base + "t_720p/ar1.webp"),
                                                    "Arte",
                                                    attribution),
                                            Optional.empty(),
                                            Optional.empty())));
                },
                query -> {
                    firstPaintReads.add("ranking");
                    return new GameRanking(
                            "v1",
                            query.source(),
                            1,
                            List.of(
                                    new GameRanking.Item(
                                            1,
                                            "game",
                                            "slug",
                                            "Title",
                                            cover,
                                            List.of(),
                                            null,
                                            Optional.empty(),
                                            new GameRanking.Score.Community(BigDecimal.TEN, 3))),
                            new GameRanking.PageMetadata(1, query.pageSize(), 1, 1));
                },
                query -> {
                    firstPaintReads.add("releases");
                    return new BrowseReleasesResult(
                            "v1",
                            monday,
                            null,
                            null,
                            null,
                            List.of(item),
                            new BrowseReleasesResult.PageMetadata(1, query.pageSize(), 1, 1));
                });
    }

    private static CatalogueCover cover() {
        return new CatalogueCover.Provider(
                URI.create("https://images.igdb.com/igdb/image/upload/t_cover_big_2x/co1abc.jpg"),
                "Portada de Silksong",
                new CatalogueCover.Attribution(
                        "IGDB", URI.create("https://www.igdb.com/games/silksong")));
    }

    private static final class FakePreviews implements GetSharePreviewUseCase {
        final Map<String, GamePreview> games = new HashMap<>();
        final Map<String, String> platforms = new HashMap<>();
        RuntimeException failure;
        int reads;

        @Override
        public Optional<GamePreview> game(String gameId) {
            reads++;
            if (failure != null) throw failure;
            return Optional.ofNullable(games.get(gameId));
        }

        @Override
        public Optional<String> platformName(String platformId) {
            if (failure != null) throw failure;
            return Optional.ofNullable(platforms.get(platformId));
        }
    }
}
