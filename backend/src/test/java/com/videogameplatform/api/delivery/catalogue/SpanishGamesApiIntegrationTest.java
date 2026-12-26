package com.videogameplatform.api.delivery.catalogue;

import static com.videogameplatform.test.RegisteredOidcSession.oidcSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.videogameplatform.api.delivery.OpenApiResponseContract;
import com.videogameplatform.catalogue.application.attention.ReconcileStoredAttentionUseCase;
import com.videogameplatform.identity.adapter.web.ProductRoleAuthorities;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * #614 behind the real security chain and PostgreSQL: every public read narrowed to Spanish games,
 * and the operator's evidence that decides which games those are.
 */
@SpringBootTest(properties = "management.server.port=0")
@AutoConfigureMockMvc
@Import(SpanishGamesApiIntegrationTest.FixedClock.class)
@Execution(ExecutionMode.SAME_THREAD)
class SpanishGamesApiIntegrationTest {
    private static final String DATABASE =
            PostgreSqlTestDatabase.isolatedDatabaseName("spanish_games_api");
    private static final String API = "/api/v1";
    private static final String ADMIN = API + "/admin/catalogue";
    private static final String SPANISH_STUDIO = "61400000-0000-4000-8000-000000000001";
    private static final String FOREIGN_STUDIO = "61400000-0000-4000-8000-000000000002";
    private static final String UNKNOWN_STUDIO = "61400000-0000-4000-8000-000000000003";
    private static final String PUBLISHER = "61400000-0000-4000-8000-000000000004";
    private static final String RANGE =
            "/releases?from=2026-08-01&to=2026-10-31&includeApproximateDates=true&pageSize=100";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired MockMvc mockMvc;
    @Autowired ReconcileStoredAttentionUseCase storedAttention;
    private JdbcTemplate admin;
    private final List<String> spanish = new ArrayList<>();
    private final List<String> adventures = new ArrayList<>();
    private String foreignGame;
    private String unknownGame;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSqlTestDatabase.configureSpringDatabase(registry, DATABASE, true);
    }

    /**
     * The seeded games, those of the tested months first: two Spanish, one foreign and one of an
     * unknown studio in turn, and every other one an adventure.
     */
    @BeforeEach
    void evidence() {
        admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(DATABASE),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        admin.update("DELETE FROM catalogue.game_spanish_origin_exception");
        admin.update("DELETE FROM catalogue.company_country_correction");
        admin.update("DELETE FROM catalogue.game_genre");
        admin.update("DELETE FROM catalogue.game_company");
        admin.update("DELETE FROM catalogue.product_setting");
        admin.update("DELETE FROM catalogue.editorial_attention_list");
        admin.update(
                """
                INSERT INTO catalogue.company (company_id, display_name, provider_country)
                VALUES (?::uuid, 'Estudio Español', 724), (?::uuid, 'Estudio Danés', 208),
                       (?::uuid, 'Estudio sin país', NULL), (?::uuid, 'Editora Española', 724)
                ON CONFLICT DO NOTHING
                """,
                SPANISH_STUDIO,
                FOREIGN_STUDIO,
                UNKNOWN_STUDIO,
                PUBLISHER);
        admin.update(
                "INSERT INTO catalogue.genre (genre_id, code, display_name) VALUES"
                        + " ('61400000-0000-4000-8000-0000000000aa', 'adventure', 'Aventura')"
                        + " ON CONFLICT DO NOTHING");
        spanish.clear();
        adventures.clear();
        List<String> games =
                admin.queryForList(
                        "SELECT game_id::text FROM catalogue.game_snapshot game ORDER BY EXISTS (SELECT 1"
                                + " FROM catalogue.release_snapshot release WHERE release.game_id ="
                                + " game.game_id AND release.period_start BETWEEN '2026-08-01' AND"
                                + " '2026-10-31') DESC, game_id",
                        String.class);
        String[] studios = {SPANISH_STUDIO, SPANISH_STUDIO, FOREIGN_STUDIO, UNKNOWN_STUDIO};
        for (int index = 0; index < games.size(); index++) {
            String game = games.get(index);
            admin.update(
                    "INSERT INTO catalogue.game_company (game_id, company_id, company_role)"
                            + " VALUES (?::uuid, ?::uuid, 'developer'), (?::uuid, ?::uuid,"
                            + " 'publisher')",
                    game,
                    studios[index % 4],
                    game,
                    PUBLISHER);
            if (index % 4 < 2) spanish.add(game);
            if (index % 2 == 0) {
                adventures.add(game);
                admin.update(
                        "INSERT INTO catalogue.game_genre (game_id, genre_id) SELECT ?::uuid,"
                                + " genre_id FROM catalogue.genre WHERE code = 'adventure'",
                        game);
            }
        }
        foreignGame = games.get(2);
        unknownGame = games.get(3);
    }

    /** Each read returns exactly its unrestricted games that are Spanish, in the same order. */
    @ParameterizedTest
    @CsvSource({
        "/releases, ReleasePage, '?from=2026-08-01&to=2026-10-31&includeApproximateDates=true&pageSize=100'",
        "/platform-games, PlatformGamesPage, '?sort=title_asc&pageSize=100'",
        "/platform-upcoming-highlights, PlatformUpcomingHighlights, '?'",
        "/featured-releases, FeaturedReleases, '?granularity=month&month=2026-09'",
        "/featured-releases/current-year, CurrentYearFeaturedReleases, '?'"
    })
    void aScopedReadHoldsOnlySpanishGames(String path, String schema, String query)
            throws Exception {
        List<String> everyone = gameIds(read(path + query));
        MockHttpServletResponse response = perform(path + query + "&spanishOnly=true");
        OpenApiResponseContract.load(path).assertJsonResponse(response, 200, schema);
        List<String> scoped = gameIds(JSON.readTree(response.getContentAsString()));

        assertThat(everyone).as(path).isNotEmpty();
        assertThat(scoped).isSubsetOf(spanish);
        // The bounded selections may admit further Spanish games that lost to others before.
        assertThat(scoped)
                .containsAll(everyone.stream().filter(spanish::contains).toList())
                .doesNotHaveDuplicates();
        assertThat(gameIds(read(path + query + "&spanishOnly=false"))).isEqualTo(everyone);

        // Its own validator: a scoped page never answers for the general one.
        mockMvc.perform(
                        get(API + path + query)
                                .header(
                                        HttpHeaders.IF_NONE_MATCH,
                                        response.getHeader(HttpHeaders.ETAG)))
                .andExpect(status().isOk());
        mockMvc.perform(
                        get(API + path + query + "&spanishOnly=true")
                                .header(
                                        HttpHeaders.IF_NONE_MATCH,
                                        response.getHeader(HttpHeaders.ETAG)))
                .andExpect(status().isNotModified());
        mockMvc.perform(get(API + path + query + "&spanishOnly=quizas"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void genreAndOriginCombineBeforeCountingAndPaging() throws Exception {
        List<String> everyone = gameIds(read(RANGE));
        JsonNode both = read(RANGE + "&spanishOnly=true&genreId=adventure");
        List<String> expected =
                everyone.stream().filter(spanish::contains).filter(adventures::contains).toList();
        assertThat(expected).isNotEmpty();
        assertThat(gameIds(both)).isEqualTo(expected);
        assertThat(both.path("page").path("totalItems").asInt()).isEqualTo(expected.size());

        JsonNode calendar = read("/release-calendar?month=2026-09&includePast=true");
        JsonNode scoped = read("/release-calendar?month=2026-09&includePast=true&spanishOnly=true");
        assertThat(total(scoped)).isLessThan(total(calendar));
        JsonNode month =
                read("/releases?from=2026-09-01&to=2026-09-30&pageSize=100&spanishOnly=true");
        assertThat(total(scoped)).isBetween(0, Math.max(1, month.path("items").size() * 4));

        for (String path :
                List.of(
                        RANGE + "&genreId=invented",
                        "/release-calendar?genreId=invented",
                        "/featured-releases?genreId=invented",
                        "/featured-releases/current-year?genreId=invented",
                        "/featured-releases?genreId=adventure&indieOnly=true",
                        "/featured-releases/current-year?genreId=adventure&indieOnly=true")) {
            mockMvc.perform(get(API + path).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("FILTER_INVALID"))
                    .andExpect(jsonPath("$.violations[0].pointer").value("/query/genreId"));
        }
    }

    @Test
    void theSpanishRankingKeepsTheMinimumsUntilTheOperatorSetsItsOwn() throws Exception {
        admin.update("DELETE FROM catalogue.game_external_score");
        List<String> released =
                admin.queryForList(
                        "SELECT game_id::text FROM catalogue.release_snapshot GROUP BY game_id"
                                + " HAVING max(period_end) < '2026-08-13' ORDER BY game_id",
                        String.class);
        List<String> launched = released.stream().filter(spanish::contains).toList();
        String few = launched.get(0);
        String many = launched.get(1);
        String foreign =
                released.stream().filter(game -> !spanish.contains(game)).findFirst().orElseThrow();
        score(few, "8.5", 40);
        score(many, "7.0", 90);
        score(foreign, "9.5", 900);

        JsonNode general = read("/game-rankings");
        assertThat(gameIds(general)).containsExactly(foreign, many);
        JsonNode inherited = read("/game-rankings?spanishOnly=true");
        assertThat(gameIds(inherited)).containsExactly(many);
        assertThat(inherited.path("page").path("totalItems").asInt()).isEqualTo(1);
        assertThat(inherited.path("minimumRatings").asInt()).isEqualTo(50);

        settings(
                Map.of(
                        "rankings.spanish-igdb-minimum-ratings", 30,
                        "rankings.spanish-community-minimum-ratings", 3,
                        "rankings.annual-spanish-igdb-minimum-ratings", 12,
                        "rankings.annual-spanish-community-minimum-ratings", 2,
                        "rankings.annual-indie-igdb-minimum-ratings", 7));

        MockHttpServletResponse response = perform("/game-rankings?spanishOnly=true");
        OpenApiResponseContract.load("/game-rankings")
                .assertJsonResponse(response, 200, "GameRankingPage");
        assertThat(gameIds(JSON.readTree(response.getContentAsString())))
                .containsExactly(few, many);
        assertThat(gameIds(read("/game-rankings"))).isEqualTo(gameIds(general));
        for (var minimum :
                List.of(
                        Map.entry("spanishOnly=true", 30),
                        Map.entry("spanishOnly=true&source=gameometro_community", 3),
                        Map.entry("spanishOnly=true&currentYear=true", 12),
                        Map.entry(
                                "spanishOnly=true&currentYear=true&source=gameometro_community", 2),
                        // The Spanish list of the year keeps its own minimum for its indies too.
                        Map.entry("spanishOnly=true&currentYear=true&indieOnly=true", 12),
                        Map.entry("currentYear=true&indieOnly=true", 7),
                        Map.entry("source=igdb_players", 50),
                        Map.entry("currentYear=true", 50))) {
            assertThat(read("/game-rankings?" + minimum.getKey()).path("minimumRatings").asInt())
                    .as(minimum.getKey())
                    .isEqualTo(minimum.getValue());
        }
        // The withdrawn scope of the section is no longer a place to store a minimum.
        mockMvc.perform(
                        get(ADMIN + "/product-settings")
                                .param("rankingScope", "spanish")
                                .with(operator()))
                .andExpect(status().is4xxClientError());
    }

    /** ATT-009, with the setting that gives the editorial block of the general views everything. */
    @Test
    void aSpanishListLeadsEverySpanishViewAndInterestOrdersTheRest() throws Exception {
        settings(Map.of("attention.editorial-weight", 1.0));
        // Interest grows against the identifier, the order an unscored tie would fall back to.
        String quiet = upcoming(1, 1);
        String known = upcoming(2, 10);
        String wanted = upcoming(3, 40);
        String famous = upcoming(4, 900);
        try {
            // The general catalogue orders by the stored interest, settled in the background.
            storedAttention.reconcile();
            Map<String, List<String>> general = new java.util.LinkedHashMap<>();
            for (String view : VIEWS) general.put(view, gameIds(read(view)));

            assertOrder(famous, wanted, known, quiet);

            // The year's own list leads, whatever the interest of the games it leaves out.
            String own = list("2026-01-01", "2026-12-31", true, Map.of(quiet, 90, known, 20));
            assertOrder(quiet, known, famous, wanted);
            // The general lists of the year and of a month do not reach these views beside it.
            list("2026-01-01", "2026-12-31", false, Map.of(wanted, 100));
            list("2026-10-01", "2026-10-31", false, Map.of(known, 100));
            assertOrder(quiet, known, famous, wanted);

            admin.update(
                    "DELETE FROM catalogue.editorial_attention_list WHERE list_id = ?::uuid", own);
            // Until the year has a list of its own the general annual one stands in.
            assertOrder(wanted, famous, known, quiet);

            admin.update("DELETE FROM catalogue.editorial_attention_list");
            list("2026-01-01", "2026-12-31", true, Map.of(quiet, 90));
            storedAttention.reconcile();
            for (String view : VIEWS) {
                assertThat(gameIds(read(view))).as(view).isEqualTo(general.get(view));
            }
        } finally {
            admin.update("DELETE FROM catalogue.editorial_attention_list");
            for (String table :
                    List.of(
                            "game_featured_evidence",
                            "game_spanish_origin_exception",
                            "release_snapshot",
                            "game_release",
                            "game_snapshot",
                            "game")) {
                admin.update(
                        "DELETE FROM catalogue."
                                + table
                                + " WHERE game_id::text LIKE '61400000-0000-4000-8000-0000000000f_'");
            }
        }
    }

    private static final List<String> VIEWS =
            List.of(
                    "/releases?from=2026-09-01&to=2026-10-31&sort=hype&pageSize=100",
                    "/platform-games?sort=interest&pageSize=100",
                    "/platform-upcoming-highlights?",
                    "/featured-releases?granularity=month&month=2026-10",
                    "/featured-releases/current-year?");

    private void assertOrder(String... expected) throws Exception {
        for (String view : VIEWS) {
            List<String> shown = gameIds(read(view + "&spanishOnly=true"));
            assertThat(shown.stream().filter(List.of(expected)::contains).toList())
                    .as(view)
                    .containsExactly(expected);
        }
    }

    /** A Spanish game that launches on one day of October 2026, wished by {@code hypes} players. */
    private String upcoming(int number, int hypes) {
        String game = "61400000-0000-4000-8000-0000000000f" + number;
        String release = "61400000-0000-4000-8000-0000000001f" + number;
        admin.update(
                "INSERT INTO catalogue.game (game_id, created_at) VALUES (?::uuid, now())", game);
        admin.update(
                """
                INSERT INTO catalogue.game_snapshot (publication_id, game_id, canonical_title, slug,
                    cover_reference, cover_source, cover_usage_mode, cover_alternative_text,
                    cover_usage_status)
                SELECT publication_id, ?::uuid, ?, ?, 'co0001', 'IGDB', 'provider_cdn_reference',
                    'Portada', 'approved'
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                game,
                "Juego " + number,
                "juego-espanol-" + number);
        admin.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at)"
                        + " VALUES (?::uuid, ?::uuid, now())",
                release,
                game);
        admin.update(
                """
                INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id,
                    platform_id, region_id, date_precision, exact_date, release_status, source_kind,
                    source_name, source_entity_type, last_synchronized_at, verification_level,
                    review_status, release_stage)
                SELECT publication_id, ?::uuid, ?::uuid, '10000000-0000-4000-8000-000000000001',
                    '20000000-0000-4000-8000-000000000001', 'day', '2026-10-08', 'announced',
                    'external_provider', 'IGDB', 'release_date', now(), 'provider_only',
                    'not_required', 'full_release'
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                release,
                game);
        admin.update(
                "INSERT INTO catalogue.game_featured_evidence (game_id, hypes, eligible_product,"
                        + " source_name, observed_at) VALUES (?::uuid, ?, true, 'IGDB', now())",
                game,
                hypes);
        admin.update(
                "INSERT INTO catalogue.game_spanish_origin_exception (game_id, decision,"
                        + " justification, decided_at) VALUES (?::uuid, 'include', 'Prueba', now())",
                game);
        return game;
    }

    private String list(String from, String to, boolean spanishList, Map<String, Integer> scores) {
        String id = java.util.UUID.randomUUID().toString();
        admin.update(
                "INSERT INTO catalogue.editorial_attention_list (list_id, range_from, range_to,"
                        + " prompt_version, loaded_at, spanish)"
                        + " VALUES (?::uuid, ?::date, ?::date, 'test@1', now(), ?)",
                id,
                from,
                to,
                spanishList);
        int rank = 0;
        for (var score : scores.entrySet()) {
            admin.update(
                    "INSERT INTO catalogue.editorial_attention_entry (list_id, game_id, entry_rank,"
                            + " score, file_title, sources) VALUES (?::uuid, ?::uuid, ?, ?, 'Juego',"
                            + " '{}')",
                    id,
                    score.getKey(),
                    ++rank,
                    score.getValue());
        }
        return id;
    }

    private void settings(Map<String, ? extends Number> values) throws Exception {
        String path = ADMIN + "/product-settings";
        long revision =
                JSON.readTree(asOperator(get(path), 200).getContentAsString())
                        .path("revision")
                        .asLong();
        mockMvc.perform(
                        body(
                                put(path),
                                Map.of(
                                        "revision",
                                        revision,
                                        "changes",
                                        values.entrySet().stream()
                                                .map(
                                                        entry ->
                                                                Map.of(
                                                                        "key",
                                                                        entry.getKey(),
                                                                        "value",
                                                                        entry.getValue()))
                                                .toList())))
                .andExpect(status().isOk());
    }

    @Test
    void theGamePageStatesTheOriginThatTheFilterUses() throws Exception {
        MockHttpServletResponse response = perform("/games/" + spanish.getFirst());
        OpenApiResponseContract.load("/games/{gameId}")
                .assertJsonResponse(response, 200, "GameDetails");
        assertThat(JSON.readTree(response.getContentAsString()).path("spanishOrigin").asBoolean())
                .isTrue();
        assertThat(read("/games/" + foreignGame).path("spanishOrigin").asBoolean()).isFalse();
        assertThat(read("/games/" + unknownGame).path("spanishOrigin").asBoolean()).isFalse();
    }

    @Test
    void onlyTheOperatorReadsTheEvidenceAndOnlyAProvenCommandChangesIt() throws Exception {
        String correction = ADMIN + "/studios/" + UNKNOWN_STUDIO + "/country-correction";
        String decision = ADMIN + "/games/" + foreignGame + "/spanish-origin";
        for (String path :
                List.of(
                        ADMIN + "/spanish-origin",
                        ADMIN + "/spanish-origin/games",
                        ADMIN + "/studios",
                        ADMIN + "/studios/" + UNKNOWN_STUDIO,
                        decision)) {
            mockMvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(
                            get(path)
                                    .accept(MediaType.APPLICATION_JSON)
                                    .with(signedIn(List.of("catalogue-reader"))))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(path).accept(MediaType.APPLICATION_JSON).with(operator()))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        }
        for (var command :
                List.of(
                        json(put(correction), correction(724)),
                        delete(correction),
                        json(put(decision), Map.of("decision", "include", "justification", "x")),
                        delete(decision))) {
            mockMvc.perform(command.with(operator()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("CSRF_VALIDATION_FAILED"));
        }
        mockMvc.perform(
                        json(put(correction), correction(724))
                                .with(signedIn(List.of("catalogue-reader")))
                                .with(csrf().asHeader()))
                .andExpect(status().isForbidden());
        assertThat(count("company_country_correction")).isZero();
        assertThat(count("game_spanish_origin_exception")).isZero();
    }

    @Test
    void aCorrectionMovesEveryGameOfTheStudioAndGoesBack() throws Exception {
        String studio = ADMIN + "/studios/" + UNKNOWN_STUDIO;
        MockHttpServletResponse missing =
                asOperator(get(ADMIN + "/studios").param("filter", "missing_country"), 200);
        OpenApiResponseContract.load("/admin/catalogue/studios")
                .assertJsonResponse(missing, 200, "StudioPage");
        JsonNode listed = JSON.readTree(missing.getContentAsString()).path("items");
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0).path("name").stringValue()).isEqualTo("Estudio sin país");
        assertThat(listed.get(0).has("effectiveCountry")).isFalse();
        // A publisher that develops nothing is not a studio.
        assertThat(
                        JSON.readTree(
                                        asOperator(
                                                        get(ADMIN + "/studios")
                                                                .param("q", "editora"),
                                                        200)
                                                .getContentAsString())
                                .path("page")
                                .path("totalItems")
                                .asInt())
                .isZero();

        String etag = perform("/platform-games?spanishOnly=true").getHeader(HttpHeaders.ETAG);
        MockHttpServletResponse corrected =
                mockMvc.perform(body(put(studio + "/country-correction"), correction(724)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.effectiveCountry").value(724))
                        .andExpect(jsonPath("$.providerCountry").doesNotExist())
                        .andExpect(
                                jsonPath("$.correction.evidenceUrl").value("https://example.com/a"))
                        .andReturn()
                        .getResponse();
        OpenApiResponseContract.load(
                        "/admin/catalogue/studios/{studioId}/country-correction", "put")
                .assertJsonResponse(corrected, 200, "Studio");
        MockHttpServletResponse detail = asOperator(get(studio), 200);
        OpenApiResponseContract.load("/admin/catalogue/studios/{studioId}")
                .assertJsonResponse(detail, 200, "StudioDetail");
        assertThat(JSON.readTree(detail.getContentAsString()).path("games"))
                .isNotEmpty()
                .allSatisfy(
                        game -> {
                            assertThat(game.path("classification").path("status").stringValue())
                                    .isEqualTo("spanish");
                            assertThat(game.path("classification").path("basis").stringValue())
                                    .isEqualTo("studio_correction");
                        });
        assertThat(read("/games/" + unknownGame).path("spanishOrigin").asBoolean()).isTrue();
        assertThat(perform("/platform-games?spanishOnly=true").getHeader(HttpHeaders.ETAG))
                .isNotEqualTo(etag);
        MockHttpServletResponse overview = asOperator(get(ADMIN + "/spanish-origin"), 200);
        OpenApiResponseContract.load("/admin/catalogue/spanish-origin")
                .assertJsonResponse(overview, 200, "SpanishOriginOverview");
        JsonNode counts = JSON.readTree(overview.getContentAsString());
        assertThat(counts.path("correctedStudios").asInt()).isEqualTo(1);
        assertThat(counts.path("studios").asInt()).isEqualTo(3);

        for (int repeat = 0; repeat < 2; repeat++) {
            mockMvc.perform(
                            delete(studio + "/country-correction")
                                    .with(operator())
                                    .with(csrf().asHeader()))
                    .andExpect(status().isNoContent())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        }
        assertThat(perform("/platform-games?spanishOnly=true").getHeader(HttpHeaders.ETAG))
                .isEqualTo(etag);
    }

    @Test
    void aDecisionExplainsItselfAndIsListed() throws Exception {
        String path = ADMIN + "/games/" + foreignGame + "/spanish-origin";
        MockHttpServletResponse decided =
                mockMvc.perform(
                                body(
                                        put(path),
                                        Map.of(
                                                "decision",
                                                "include",
                                                "justification",
                                                " La división española participa. ")))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.game.classification.status").value("spanish"))
                        .andExpect(jsonPath("$.game.classification.basis").value("game_exception"))
                        .andExpect(
                                jsonPath("$.decision.justification")
                                        .value("La división española participa."))
                        .andExpect(jsonPath("$.decision.evidenceUrl").doesNotExist())
                        .andExpect(jsonPath("$.developers[0].providerCountry").value(208))
                        .andReturn()
                        .getResponse();
        OpenApiResponseContract.load("/admin/catalogue/games/{gameId}/spanish-origin", "put")
                .assertJsonResponse(decided, 200, "GameSpanishOrigin");
        assertThat(read("/games/" + foreignGame).path("spanishOrigin").asBoolean()).isTrue();

        MockHttpServletResponse list = asOperator(get(ADMIN + "/spanish-origin/games"), 200);
        OpenApiResponseContract.load("/admin/catalogue/spanish-origin/games")
                .assertJsonResponse(list, 200, "SpanishOriginDecisionPage");
        assertThat(
                        JSON.readTree(list.getContentAsString())
                                .path("items")
                                .get(0)
                                .path("game")
                                .path("gameId")
                                .stringValue())
                .isEqualTo(foreignGame);

        mockMvc.perform(delete(path).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        assertThat(read("/games/" + foreignGame).path("spanishOrigin").asBoolean()).isFalse();
    }

    @Test
    void invalidEvidenceIsRejectedWithAPointerAndStoresNothing() throws Exception {
        String correction = ADMIN + "/studios/" + UNKNOWN_STUDIO + "/country-correction";
        String decision = ADMIN + "/games/" + foreignGame + "/spanish-origin";
        for (var change :
                List.of(
                        Map.entry("country", (Object) 0),
                        Map.entry("country", (Object) 1000),
                        Map.entry("justification", (Object) "   "),
                        Map.entry("justification", (Object) "x".repeat(1001)),
                        Map.entry("evidenceUrl", (Object) "http://example.com/a"),
                        Map.entry("evidenceUrl", (Object) "https://"),
                        Map.entry("evidenceUrl", (Object) "javascript:alert(1)"))) {
            Map<String, Object> invalid = new HashMap<>(correction(724));
            invalid.put(change.getKey(), change.getValue());
            rejected(body(put(correction), invalid), 422, "SPANISH_ORIGIN_EVIDENCE_INVALID")
                    .andExpect(jsonPath("$.violations[0].pointer").value("/" + change.getKey()));
        }
        mockMvc.perform(body(put(decision), Map.of("decision", "maybe", "justification", "Texto")))
                .andExpect(status().is4xxClientError());
        String nobody = "61400000-0000-4000-8000-00000000ffff";
        rejected(
                body(put(ADMIN + "/studios/" + nobody + "/country-correction"), correction(724)),
                404,
                "STUDIO_NOT_FOUND");
        rejected(get(ADMIN + "/studios/" + PUBLISHER).with(operator()), 404, "STUDIO_NOT_FOUND");
        rejected(
                get(ADMIN + "/games/" + nobody + "/spanish-origin").with(operator()),
                404,
                "GAME_NOT_FOUND");
        rejected(
                get(ADMIN + "/studios").param("q", "¿?").with(operator()),
                422,
                "SEARCH_QUERY_INVALID");
        rejected(
                get(ADMIN + "/studios").param("pageSize", "101").with(operator()),
                422,
                "PAGINATION_INVALID");
        mockMvc.perform(get(ADMIN + "/studios").param("country", "724").with(operator()))
                .andExpect(status().is4xxClientError());
        assertThat(count("company_country_correction")).isZero();
        assertThat(count("game_spanish_origin_exception")).isZero();
    }

    private org.springframework.test.web.servlet.ResultActions rejected(
            MockHttpServletRequestBuilder request, int status, String code) throws Exception {
        return mockMvc.perform(request.accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private void score(String game, String score, int count) {
        admin.update(
                """
                INSERT INTO catalogue.game_external_score (game_id, source_name, score_kind, score,
                    score_count, source_url, observed_at, changed_at)
                VALUES (?::uuid, 'IGDB', 'player', ?::numeric, ?,
                    'https://www.igdb.com/games/ejemplo', now(), now())
                """,
                game,
                score,
                count);
    }

    private int count(String table) {
        return admin.queryForObject("SELECT count(*) FROM catalogue." + table, Integer.class);
    }

    private static int total(JsonNode calendar) {
        int total = 0;
        for (JsonNode day : calendar.path("days")) total += day.path("gameCount").asInt();
        return total;
    }

    private static List<String> gameIds(JsonNode body) {
        List<String> ids = new ArrayList<>();
        for (JsonNode item : body.path("items")) {
            JsonNode id = item.path("gameId");
            ids.add((id.isMissingNode() ? item.path("game").path("gameId") : id).stringValue());
        }
        return ids;
    }

    private JsonNode read(String path) throws Exception {
        return JSON.readTree(perform(path).getContentAsString());
    }

    private MockHttpServletResponse perform(String path) throws Exception {
        return mockMvc.perform(get(API + path).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();
    }

    private MockHttpServletResponse asOperator(MockHttpServletRequestBuilder request, int status)
            throws Exception {
        return mockMvc.perform(request.accept(MediaType.APPLICATION_JSON).with(operator()))
                .andExpect(status().is(status))
                .andReturn()
                .getResponse();
    }

    private static Map<String, Object> correction(int country) {
        return Map.of(
                "country",
                country,
                "justification",
                "Estudio con sede en España.",
                "evidenceUrl",
                "https://example.com/a");
    }

    private static MockHttpServletRequestBuilder body(
            MockHttpServletRequestBuilder request, Map<String, ?> body) {
        return json(request, body).with(operator()).with(csrf().asHeader());
    }

    private static MockHttpServletRequestBuilder json(
            MockHttpServletRequestBuilder request, Map<String, ?> body) {
        return request.accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(body));
    }

    private static RequestPostProcessor operator() {
        return signedIn(List.of("catalogue-operator"));
    }

    private static RequestPostProcessor signedIn(List<String> roles) {
        return oidcSession(
                token ->
                        token.issuer("https://identity.example/realms/test")
                                .subject("operator-subject")
                                .audience(List.of("test-bff"))
                                .claim(ProductRoleAuthorities.ROLE_CLAIM, roles),
                new ProductRoleAuthorities());
    }

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedApplicationClock() {
            return Clock.fixed(Instant.parse("2026-08-13T10:00:00Z"), ZoneId.of("Europe/Madrid"));
        }
    }
}
