package com.videogameplatform.api.delivery.catalogue.administration;

import static com.videogameplatform.test.RegisteredOidcSession.oidcSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.videogameplatform.api.delivery.OpenApiResponseContract;
import com.videogameplatform.identity.adapter.web.ProductRoleAuthorities;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
import tools.jackson.databind.ObjectMapper;

/**
 * UC-029 behind the real security chain and PostgreSQL: the operator's file, its preview and load,
 * and the public section through nominations, the winner, the year's rollover and older editions.
 */
@SpringBootTest(properties = "management.server.port=0")
@AutoConfigureMockMvc
@Execution(ExecutionMode.SAME_THREAD)
class GameOfTheYearApiIntegrationTest {
    private static final String DATABASE =
            PostgreSqlTestDatabase.isolatedDatabaseName("game_of_the_year_api");
    private static final String ISSUER = "https://identity.example/realms/test";
    private static final String ROOT = "/api/v1/admin/catalogue/game-of-the-year";
    private static final String PUBLIC = "/api/v1/game-of-the-year";
    private static final String PUBLICATION = "00000000-0000-4000-8000-000000000615";
    private static final String PS5 = "10000000-0000-4000-8000-000000000001";
    private static final String WORLDWIDE = "20000000-0000-4000-8000-000000000001";
    private static final String EXPEDITION = "30000000-0000-4000-8000-000000000001";
    private static final String HADES = "30000000-0000-4000-8000-000000000002";
    private static final String TWIN = "30000000-0000-4000-8000-000000000003";
    private static final String OTHER_TWIN = "30000000-0000-4000-8000-000000000004";
    private static final OpenApiResponseContract OVERVIEW =
            OpenApiResponseContract.load("/admin/catalogue/game-of-the-year");
    private static final OpenApiResponseContract PREVIEW =
            OpenApiResponseContract.load("/admin/catalogue/game-of-the-year/previews", "post");
    private static final OpenApiResponseContract LOAD =
            OpenApiResponseContract.load("/admin/catalogue/game-of-the-year/editions", "post");
    private static final OpenApiResponseContract DETAIL =
            OpenApiResponseContract.load("/admin/catalogue/game-of-the-year/editions/{year}");
    private static final OpenApiResponseContract SECTION =
            OpenApiResponseContract.load("/game-of-the-year");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** A file as a model returns it: fenced, with a member the schema does not name. */
    private static final String FILE =
            """
            ```json
            {
              "schemaVersion": 1,
              "generator": { "prompt": "game-of-the-year@1" },
              "editions": [
                { "year": 2025, "source": "https://thegameawards.com/nominees/game-of-the-year",
                  "games": [
                    { "title": "Hades II", "igdbSlug": "wrong-slug", "winner": false },
                    { "title": "Clair Obscur: Expedition 33", "igdbSlug": "expedition-33--1",
                      "winner": true, "image": "card", "imagePosition": 65 },
                    { "title": "Twin", "igdbSlug": null, "winner": false },
                    { "title": "Never catalogued", "winner": false }
                  ] }
              ]
            }
            ```
            """;

    @Autowired MockMvc mockMvc;
    private JdbcTemplate admin;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSqlTestDatabase.configureSpringDatabase(registry, DATABASE, false);
    }

    @BeforeEach
    void catalogue() {
        admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(DATABASE),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        admin.update("DELETE FROM catalogue.game_of_the_year_edition");
        if (admin.queryForObject(
                        "SELECT count(*) FROM catalogue.catalogue_publication", Integer.class)
                == 0) {
            admin.update(
                    "INSERT INTO catalogue.catalogue_publication (publication_id,"
                            + " catalogue_version, published_at, last_synchronized_at,"
                            + " source_kind, source_name, is_current) VALUES (CAST(? AS uuid),"
                            + " 'goty-v1', now(), now(), 'external_provider', 'IGDB', true)",
                    PUBLICATION);
            game(EXPEDITION, "Clair Obscur", "expedition-33--1", "2025-04-24");
            game(HADES, "Hades II", "hades-ii", "2025-09-25");
            game(TWIN, "Twin", "twin", "2025-01-01");
            game(OTHER_TWIN, "Twin", "twin--1", "2025-01-01");
        }
    }

    @Test
    void onlyTheOperatorReadsThePromptAndOnlyAProvenCommandPreviews() throws Exception {
        mockMvc.perform(get(ROOT).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(
                        get(ROOT)
                                .accept(MediaType.APPLICATION_JSON)
                                .with(signedIn(List.of("catalogue-reader"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(preview(FILE).with(operator()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_VALIDATION_FAILED"));

        MockHttpServletResponse overview =
                mockMvc.perform(get(ROOT).accept(MediaType.APPLICATION_JSON).with(operator()))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andExpect(jsonPath("$.prompt.version").value("game-of-the-year@1"))
                        .andExpect(jsonPath("$.editions").isEmpty())
                        .andReturn()
                        .getResponse();
        OVERVIEW.assertJsonResponse(overview, 200, "GameOfTheYearOverview");
        assertThat(
                        JSON.readTree(overview.getContentAsString())
                                .path("prompt")
                                .path("template")
                                .asString())
                .contains("{{YEARS}}", "\"schemaVersion\": 1", "https://thegameawards.com");
    }

    @Test
    void aPreviewMatchesEachNomineeAndStoresNothing() throws Exception {
        MockHttpServletResponse response =
                mockMvc.perform(preview(FILE).with(operator()).with(csrf().asHeader()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.editions[0].year").value(2025))
                        .andExpect(jsonPath("$.editions[0].status").value("awarded"))
                        .andExpect(jsonPath("$.editions[0].replaces").value(false))
                        // A wrong slug falls back to the exact title.
                        .andExpect(jsonPath("$.editions[0].nominees[0].match.gameId").value(HADES))
                        .andExpect(
                                jsonPath("$.editions[0].nominees[0].match.matchedBy")
                                        .value("title"))
                        .andExpect(
                                jsonPath("$.editions[0].nominees[1].match.gameId")
                                        .value(EXPEDITION))
                        .andExpect(
                                jsonPath("$.editions[0].nominees[1].match.matchedBy")
                                        .value("igdb_slug"))
                        .andExpect(
                                jsonPath("$.editions[0].nominees[2].warnings[0]")
                                        .value("ambiguous_title"))
                        .andExpect(
                                jsonPath("$.editions[0].nominees[3].warnings[0]")
                                        .value("unmatched"))
                        .andReturn()
                        .getResponse();
        PREVIEW.assertJsonResponse(response, 200, "GameOfTheYearPreview");
        assertThat(editions()).isZero();
    }

    @Test
    void aLoadAppliesAssignmentsAndTheSectionShowsTheWinnerFirst() throws Exception {
        MockHttpServletResponse loaded =
                mockMvc.perform(
                                load(
                                                FILE,
                                                List.of(
                                                        Map.of(
                                                                "year",
                                                                2025,
                                                                "position",
                                                                3,
                                                                "gameId",
                                                                TWIN),
                                                        Map.of("year", 2025, "position", 1)))
                                        .with(operator())
                                        .with(csrf().asHeader()))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.editions[0].nomineeCount").value(4))
                        .andExpect(jsonPath("$.editions[0].unmatchedCount").value(2))
                        .andExpect(
                                jsonPath("$.editions[0].winnerTitle")
                                        .value("Clair Obscur: Expedition 33"))
                        .andReturn()
                        .getResponse();
        LOAD.assertJsonResponse(loaded, 201, "GameOfTheYearLoadResult");

        MockHttpServletResponse detail =
                mockMvc.perform(get(ROOT + "/editions/2025").with(operator()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.nominees[1].image").value("card"))
                        .andExpect(jsonPath("$.nominees[1].imagePosition").value(65))
                        .andExpect(jsonPath("$.nominees[2].game.gameId").value(TWIN))
                        .andReturn()
                        .getResponse();
        DETAIL.assertJsonResponse(detail, 200, "GameOfTheYearEditionDetail");

        MockHttpServletResponse section =
                mockMvc.perform(get(PUBLIC).accept(MediaType.APPLICATION_JSON))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.years[0]").value(2025))
                        .andExpect(jsonPath("$.edition.status").value("awarded"))
                        .andExpect(jsonPath("$.edition.nominees[0].winner").value(true))
                        .andExpect(
                                jsonPath("$.edition.nominees[0].title")
                                        .value("Clair Obscur: Expedition 33"))
                        .andExpect(jsonPath("$.edition.nominees[0].game.gameId").value(EXPEDITION))
                        .andExpect(
                                jsonPath("$.edition.nominees[0].game.ratingEligibility.eligible")
                                        .value(true))
                        // The operator left Hades II without a Game, so it keeps its title alone.
                        .andExpect(jsonPath("$.edition.nominees[1].title").value("Hades II"))
                        .andExpect(jsonPath("$.edition.nominees[1].game").doesNotExist())
                        .andExpect(jsonPath("$.edition.nominees[3].game").doesNotExist())
                        .andReturn()
                        .getResponse();
        SECTION.assertJsonResponse(section, 200, "GameOfTheYear");
        mockMvc.perform(
                        get(PUBLIC)
                                .header(
                                        HttpHeaders.IF_NONE_MATCH,
                                        section.getHeader(HttpHeaders.ETAG)))
                .andExpect(status().isNotModified());
    }

    @Test
    void aYearMovesFromNoNomineesToNomineesToItsWinnerAndLeavesOtherYearsAlone() throws Exception {
        MockHttpServletResponse none =
                mockMvc.perform(get(PUBLIC).accept(MediaType.APPLICATION_JSON))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.years").isEmpty())
                        .andExpect(jsonPath("$.edition").doesNotExist())
                        .andReturn()
                        .getResponse();
        SECTION.assertJsonResponse(none, 200, "GameOfTheYear");
        loadOk(FILE);
        loadOk(file(edition(2026)));
        mockMvc.perform(get(PUBLIC))
                .andExpect(jsonPath("$.edition.year").value(2026))
                .andExpect(jsonPath("$.edition.status").value("nominees_pending"))
                .andExpect(jsonPath("$.edition.nominees").isEmpty());

        loadOk(file(edition(2026, "Twin", "Hades II")));
        mockMvc.perform(get(PUBLIC))
                .andExpect(jsonPath("$.edition.status").value("winner_pending"))
                .andExpect(jsonPath("$.edition.nominees[0].title").value("Twin"));

        String awarded =
                file(edition(2026, "Twin", "Hades II"))
                        .replace(
                                "\"title\":\"Hades II\"", "\"title\":\"Hades II\",\"winner\":true");
        mockMvc.perform(preview(awarded).with(operator()).with(csrf().asHeader()))
                .andExpect(jsonPath("$.editions[0].replaces").value(true));
        loadOk(awarded);
        mockMvc.perform(get(PUBLIC))
                .andExpect(jsonPath("$.edition.status").value("awarded"))
                .andExpect(jsonPath("$.edition.nominees[0].title").value("Hades II"));
        mockMvc.perform(get(PUBLIC).param("year", "2025"))
                .andExpect(jsonPath("$.edition.nominees.length()").value(4));

        mockMvc.perform(delete(ROOT + "/editions/2026").with(operator()).with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(ROOT + "/editions/2026").with(operator()).with(csrf().asHeader()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(PUBLIC)).andExpect(jsonPath("$.edition.year").value(2025));
    }

    @Test
    void theSectionOffersTheLatestTenEditionsNewestFirst() throws Exception {
        String[] editions =
                IntStream.rangeClosed(2015, 2026)
                        .mapToObj(GameOfTheYearApiIntegrationTest::edition)
                        .toArray(String[]::new);
        loadOk(file(editions));

        MockHttpServletResponse section =
                mockMvc.perform(get(PUBLIC).param("year", "2017"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.years.length()").value(10))
                        .andExpect(jsonPath("$.years[0]").value(2026))
                        .andExpect(jsonPath("$.years[9]").value(2017))
                        .andExpect(jsonPath("$.edition.year").value(2017))
                        .andReturn()
                        .getResponse();
        SECTION.assertJsonResponse(section, 200, "GameOfTheYear");
        MockHttpServletResponse older =
                mockMvc.perform(get(PUBLIC).param("year", "2016"))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("GAME_OF_THE_YEAR_EDITION_NOT_FOUND"))
                        .andReturn()
                        .getResponse();
        SECTION.assertJsonResponse(older, 404, "Problem");
        mockMvc.perform(get(PUBLIC).param("year", "1999"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FILTER_INVALID"));
        mockMvc.perform(get(PUBLIC).param("page", "1"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void anInvalidFileOrAssignmentIsRejectedWithAPointerAndStoresNothing() throws Exception {
        expectInvalid(preview("not json"), "/content");
        expectInvalid(preview(""), "/content");
        expectInvalid(
                preview(FILE.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")),
                "/content/schemaVersion");
        expectInvalid(
                preview(FILE.replace("https://thegameawards.com", "https://example.com")),
                "/content/editions/0/source");
        expectInvalid(
                preview(FILE.replace("\"winner\": false", "\"winner\": true")),
                "/content/editions/0/games/1/winner");
        expectInvalid(
                preview(FILE.replace("\"imagePosition\": 65", "\"imagePosition\": 101")),
                "/content/editions/0/games/1/imagePosition");
        expectInvalid(preview(file(edition(2025), edition(2025))), "/content/editions/1/year");
        expectInvalid(
                load(FILE, List.of(Map.of("year", 2025, "position", 9, "gameId", TWIN))),
                "/assignments/0/position");
        expectInvalid(
                load(
                        FILE,
                        List.of(
                                Map.of(
                                        "year",
                                        2025,
                                        "position",
                                        3,
                                        "gameId",
                                        "30000000-0000-4000-8000-000000000999"))),
                "/assignments/0/gameId");
        assertThat(editions()).isZero();
    }

    private void loadOk(String content) throws Exception {
        mockMvc.perform(load(content, List.of()).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isCreated());
    }

    private static String file(String... editions) {
        return "{\"schemaVersion\":1,\"editions\":[" + String.join(",", editions) + "]}";
    }

    private static String edition(int year, String... titles) {
        return "{\"year\":"
                + year
                + ",\"source\":\"https://thegameawards.com/rewind/year-"
                + year
                + "\",\"games\":["
                + Stream.of(titles)
                        .map(title -> "{\"title\":\"" + title + "\"}")
                        .collect(Collectors.joining(","))
                + "]}";
    }

    private void expectInvalid(MockHttpServletRequestBuilder request, String pointer)
            throws Exception {
        MockHttpServletResponse response =
                mockMvc.perform(request.with(operator()).with(csrf().asHeader()))
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.code").value("GAME_OF_THE_YEAR_FILE_INVALID"))
                        .andExpect(jsonPath("$.violations[0].pointer").value(pointer))
                        .andReturn()
                        .getResponse();
        PREVIEW.assertJsonResponse(response, 422, "Problem");
    }

    private int editions() {
        return admin.queryForObject(
                "SELECT count(*) FROM catalogue.game_of_the_year_edition", Integer.class);
    }

    private void game(String id, String title, String igdbSlug, String day) {
        admin.update(
                "INSERT INTO catalogue.game (game_id, created_at) VALUES (CAST(? AS uuid), now())",
                id);
        admin.update(
                "INSERT INTO catalogue.game_snapshot (publication_id, game_id, canonical_title,"
                        + " slug, cover_reference, cover_source, cover_usage_mode,"
                        + " cover_alternative_text, cover_usage_status, cover_source_url) VALUES"
                        + " (CAST(? AS uuid), CAST(? AS uuid), ?, ?, 'co0001', 'IGDB',"
                        + " 'provider_cdn_reference', ?, 'approved', ?)",
                PUBLICATION,
                id,
                title,
                igdbSlug.replace("--", "-") + "-local",
                "Portada de " + title,
                "https://www.igdb.com/games/" + igdbSlug);
        String release = id.replace("30000000", "40000000");
        admin.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at) VALUES"
                        + " (CAST(? AS uuid), CAST(? AS uuid), now())",
                release,
                id);
        admin.update(
                "INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id,"
                        + " platform_id, region_id, date_precision, exact_date, release_status,"
                        + " source_kind, source_name, source_entity_type, last_synchronized_at,"
                        + " verification_level, review_status, release_stage) VALUES (CAST(? AS"
                        + " uuid), CAST(? AS uuid), CAST(? AS uuid), CAST(? AS uuid), CAST(? AS"
                        + " uuid), 'day', CAST(? AS date), 'announced', 'external_provider',"
                        + " 'IGDB', 'release_date', now(), 'provider_only', 'not_required',"
                        + " 'full_release')",
                PUBLICATION,
                release,
                id,
                PS5,
                WORLDWIDE,
                day);
    }

    private static MockHttpServletRequestBuilder preview(String content) throws Exception {
        return post(ROOT + "/previews")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("content", content)));
    }

    private static MockHttpServletRequestBuilder load(
            String content, List<Map<String, Object>> assignments) throws Exception {
        return post(ROOT + "/editions")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                        JSON.writeValueAsString(
                                Map.of("content", content, "assignments", assignments)));
    }

    private static RequestPostProcessor operator() {
        return signedIn(List.of("catalogue-operator"));
    }

    private static RequestPostProcessor signedIn(List<String> roles) {
        return oidcSession(
                token ->
                        token.issuer(ISSUER)
                                .subject("operator-subject")
                                .audience(List.of("test-bff"))
                                .claim(ProductRoleAuthorities.ROLE_CLAIM, roles),
                new ProductRoleAuthorities());
    }
}
