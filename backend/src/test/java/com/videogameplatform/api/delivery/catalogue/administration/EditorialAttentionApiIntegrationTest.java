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
import java.time.Clock;
import java.time.Year;
import java.util.List;
import java.util.Map;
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
 * UC-023 behind the real BFF security chain and PostgreSQL: the prompt, the preview of a file as a
 * language model returns it, the operator's assignments, the range rules and deletion.
 */
@SpringBootTest(
        properties = {
            "management.server.port=0",
            // June 1 in Madrid, when Más esperados starts using the next annual list.
            "platform.clock.fixed-instant=2026-05-31T22:00:00Z"
        })
@AutoConfigureMockMvc
@Execution(ExecutionMode.SAME_THREAD)
class EditorialAttentionApiIntegrationTest {
    private static final String DATABASE =
            PostgreSqlTestDatabase.isolatedDatabaseName("editorial_attention_api");
    private static final String ISSUER = "https://identity.example/realms/test";
    private static final String ROOT = "/api/v1/admin/catalogue/editorial-attention";
    private static final String PUBLICATION = "00000000-0000-4000-8000-000000000458";
    private static final String PS5 = "10000000-0000-4000-8000-000000000001";
    private static final String WORLDWIDE = "20000000-0000-4000-8000-000000000001";
    private static final String PHANTOM = "30000000-0000-4000-8000-000000000001";
    private static final String GEARS = "30000000-0000-4000-8000-000000000002";
    private static final String KINGDOM = "30000000-0000-4000-8000-000000000003";
    private static final OpenApiResponseContract OVERVIEW =
            OpenApiResponseContract.load("/admin/catalogue/editorial-attention");
    private static final OpenApiResponseContract PREVIEW =
            OpenApiResponseContract.load("/admin/catalogue/editorial-attention/previews", "post");
    private static final OpenApiResponseContract LOAD =
            OpenApiResponseContract.load("/admin/catalogue/editorial-attention/lists", "post");
    private static final OpenApiResponseContract DETAIL =
            OpenApiResponseContract.load("/admin/catalogue/editorial-attention/lists/{listId}");
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * A file as a model returns it: fenced, with members the schema does not name, and an IGDB
     * slug with the {@code --N} suffix IGDB gives a game whose title another one shares.
     */
    private static final String FILE =
            """
            ```json
            {
              "schemaVersion": 1,
              "range": { "from": "2026-10-01", "to": "2026-10-31" },
              "generatedAt": "2026-11-12T10:00:00Z",
              "generator": { "prompt": "editorial-anticipation@1", "model": "test-model" },
              "entries": [
                { "rank": 1, "igdbSlug": "gears-of-war-e-day--1", "title": "Gears of War: E-Day",
                  "releaseDate": "2026-10-06", "platforms": ["Xbox"], "score": 100,
                  "rationale": "Headline launch.", "sources": ["https://a.test", "https://b.test"],
                  "dateConflict": "2026-10-06 per a.test" },
                { "rank": 2, "igdbSlug": "phantom-blade-0", "title": "Phantom Blade Zero",
                  "releaseDate": "2026-10-29", "score": 96, "sources": ["https://c.test"] },
                { "rank": 3, "igdbSlug": null, "title": "KINGDOM HEARTS Collection [I~III]",
                  "releaseDate": null, "score": 59, "sources": [] }
              ]
            }
            ```
            """;

    @Autowired MockMvc mockMvc;
    @Autowired Clock clock;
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
        admin.update("DELETE FROM catalogue.editorial_attention_list");
        if (admin.queryForObject(
                        "SELECT count(*) FROM catalogue.catalogue_publication", Integer.class)
                == 0) {
            admin.update(
                    "INSERT INTO catalogue.catalogue_publication (publication_id,"
                            + " catalogue_version, published_at, last_synchronized_at,"
                            + " source_kind, source_name, is_current) VALUES (CAST(? AS uuid),"
                            + " 'editorial-v1', now(), now(), 'external_provider', 'IGDB', true)",
                    PUBLICATION);
            game(PHANTOM, "Phantom Blade Zero", "phantom-blade-zero", "2026-10-29");
            game(GEARS, "Gears of War: E-Day", "gears-of-war-e-day--1", "2026-10-01");
            game(KINGDOM, "Kingdom Hearts III", "kingdom-hearts-iii", "2026-10-08");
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
                        .andExpect(jsonPath("$.prompt.version").value("editorial-anticipation@4"))
                        .andExpect(jsonPath("$.lists").isEmpty())
                        .andReturn()
                        .getResponse();
        OVERVIEW.assertJsonResponse(overview, 200, "EditorialAttentionOverview");
        String template =
                JSON.readTree(overview.getContentAsString())
                        .path("prompt")
                        .path("template")
                        .asString();
        assertThat(template)
                .contains(
                        "{{FROM}}",
                        "{{TO}}",
                        "\"schemaVersion\": 1",
                        "At most 30 entries",
                        "specialist indie outlets",
                        "without reserving places")
                // Without an annual list the prompt names none.
                .doesNotContain("{{ANNUAL}}", "The site's annual list");
    }

    @Test
    void aPreviewMatchesBySlugThenTitleAndWarnsWithoutStoringAnything() throws Exception {
        MockHttpServletResponse response =
                mockMvc.perform(preview(FILE).with(operator()).with(csrf().asHeader()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.from").value("2026-10-01"))
                        .andExpect(jsonPath("$.model").value("test-model"))
                        .andExpect(jsonPath("$.entries[0].match.gameId").value(GEARS))
                        .andExpect(jsonPath("$.entries[0].match.matchedBy").value("igdb_slug"))
                        .andExpect(
                                jsonPath("$.entries[0].match.releaseInRange").value("2026-10-01"))
                        .andExpect(
                                jsonPath("$.entries[0].warnings[0]").value("release_date_differs"))
                        // A wrong slug falls back to the exact title.
                        .andExpect(jsonPath("$.entries[1].match.gameId").value(PHANTOM))
                        .andExpect(jsonPath("$.entries[1].match.matchedBy").value("title"))
                        .andExpect(jsonPath("$.entries[1].warnings").isEmpty())
                        .andExpect(jsonPath("$.entries[2].match").doesNotExist())
                        .andExpect(jsonPath("$.entries[2].warnings[0]").value("unmatched"))
                        .andReturn()
                        .getResponse();
        PREVIEW.assertJsonResponse(response, 200, "EditorialAttentionPreview");
        assertThat(lists()).isZero();
    }

    @Test
    void theAnnualListReachesThePeriodPromptAndAContradictingFileIsWarned() throws Exception {
        String year = Year.now(clock).toString();
        annualList(year, PHANTOM, 73);
        String template =
                JSON.readTree(
                                mockMvc.perform(get(ROOT).with(operator()))
                                        .andExpect(status().isOk())
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .path("prompt")
                        .path("template")
                        .asString();
        assertThat(template)
                .contains(
                        "  - " + year + " | 73 | Phantom Blade Zero | ",
                        "Never score a game missing from the list above one of them")
                .doesNotContain("{{ANNUAL}}");

        admin.update("DELETE FROM catalogue.editorial_attention_list");
        annualList("2026", PHANTOM, 10);
        MockHttpServletResponse response =
                mockMvc.perform(preview(FILE).with(operator()).with(csrf().asHeader()))
                        .andExpect(status().isOk())
                        // Gears (100) is not in the annual list and Phantom Blade Zero (96) is.
                        .andExpect(
                                jsonPath("$.entries[0].warnings[1]").value("outranks_annual_game"))
                        .andExpect(jsonPath("$.entries[1].warnings").isEmpty())
                        .andReturn()
                        .getResponse();
        PREVIEW.assertJsonResponse(response, 200, "EditorialAttentionPreview");
        // In the file's own order the listed game leads, so nothing contradicts the annual list.
        mockMvc.perform(
                        preview(FILE.replace("\"score\": 100", "\"score\": 95"))
                                .with(operator())
                                .with(csrf().asHeader()))
                .andExpect(jsonPath("$.entries[0].warnings.length()").value(1));
    }

    private java.util.UUID annualList(String year, String game, int score) {
        var list = java.util.UUID.randomUUID();
        admin.update(
                "INSERT INTO catalogue.editorial_attention_list (list_id, range_from, range_to,"
                        + " prompt_version, loaded_at) VALUES (?, ?::date, ?::date, 'fixture', now())",
                list,
                year + "-01-01",
                year + "-12-31");
        annualEntry(list, 1, game, score);
        return list;
    }

    private void annualEntry(java.util.UUID list, int rank, String game, int score) {
        admin.update(
                "INSERT INTO catalogue.editorial_attention_entry (list_id, game_id, entry_rank,"
                        + " score, file_title) VALUES (?, ?::uuid, ?, ?, 'Fixture')",
                list,
                game,
                rank,
                score);
    }

    @Test
    void aLoadAppliesAssignmentsReplacesItsRangeAndRefusesAnOverlap() throws Exception {
        MockHttpServletResponse loaded =
                mockMvc.perform(
                                load(FILE, List.of(Map.of("rank", 3, "gameId", KINGDOM)))
                                        .with(operator())
                                        .with(csrf().asHeader()))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.list.entryCount").value(3))
                        .andExpect(jsonPath("$.entries[2].gameId").value(KINGDOM))
                        .andExpect(
                                jsonPath("$.entries[2].fileTitle")
                                        .value("KINGDOM HEARTS Collection [I~III]"))
                        .andReturn()
                        .getResponse();
        LOAD.assertJsonResponse(loaded, 201, "EditorialAttentionListDetail");
        String first =
                JSON.readTree(loaded.getContentAsString()).path("list").path("listId").asString();

        // The same range again replaces the whole list; an assignment without a Game drops it.
        String second =
                JSON.readTree(
                                mockMvc.perform(
                                                load(FILE, List.of(Map.of("rank", 1)))
                                                        .with(operator())
                                                        .with(csrf().asHeader()))
                                        .andExpect(status().isCreated())
                                        .andExpect(jsonPath("$.list.entryCount").value(1))
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .path("list")
                        .path("listId")
                        .asString();
        mockMvc.perform(get(ROOT + "/lists/" + first).with(operator()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EDITORIAL_ATTENTION_LIST_NOT_FOUND"));

        String overlapping =
                FILE.replace(
                        "\"from\": \"2026-10-01\", \"to\": \"2026-10-31\"",
                        "\"from\": \"2026-10-15\", \"to\": \"2026-11-14\"");
        mockMvc.perform(load(overlapping, List.of()).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EDITORIAL_ATTENTION_RANGE_CONFLICT"));

        MockHttpServletResponse detail =
                mockMvc.perform(get(ROOT + "/lists/" + second).with(operator()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.entries[0].gameId").value(PHANTOM))
                        .andReturn()
                        .getResponse();
        DETAIL.assertJsonResponse(detail, 200, "EditorialAttentionListDetail");
        mockMvc.perform(delete(ROOT + "/lists/" + second).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        assertThat(lists()).isZero();
    }

    @Test
    void anInvalidFileOrAssignmentIsRejectedWithAPointerAndStoresNothing() throws Exception {
        expectInvalid(preview("not json"), "/content");
        expectInvalid(
                preview(FILE.replace("\"score\": 96", "\"score\": 960")),
                "/content/entries/1/score");
        expectInvalid(
                preview(FILE.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")),
                "/content/schemaVersion");
        expectInvalid(
                load(FILE, List.of(Map.of("rank", 9, "gameId", KINGDOM))), "/assignments/0/rank");
        expectInvalid(
                load(
                        FILE,
                        List.of(
                                Map.of(
                                        "rank",
                                        3,
                                        "gameId",
                                        "30000000-0000-4000-8000-000000000999"))),
                "/assignments/0/gameId");
        assertThat(lists()).isZero();
    }

    @Test
    void annualOverviewAcceptsHistoricalYearsAndRejectsInvalidYears() throws Exception {
        mockMvc.perform(get(ROOT + "?year=2004").with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.annual.window.from").value("2004-01-01"))
                .andExpect(jsonPath("$.annual.window.to").value("2004-12-31"))
                .andExpect(
                        jsonPath("$.annual.prompt.version")
                                .value("editorial-annual-anticipation@4"))
                .andExpect(
                        jsonPath("$.annual.prompt.template")
                                .value(org.hamcrest.Matchers.containsString("actual launches")));
        mockMvc.perform(get(ROOT + "?year=abc").with(operator()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_MALFORMED"));
        for (String year : List.of("0", "10000")) {
            mockMvc.perform(get(ROOT + "?year=" + year).with(operator()))
                    .andExpect(status().isUnprocessableContent());
        }
    }

    @Test
    void annualListBoostsUnreleasedGamesWithoutConflictingWithMonthlyLists() throws Exception {
        var overview =
                JSON.readTree(
                        mockMvc.perform(get(ROOT).with(operator()))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        String from = overview.path("annual").path("window").path("from").stringValue();
        String to = overview.path("annual").path("window").path("to").stringValue();
        String year = from.substring(0, 4);
        String title = "Annual unreleased fixture";
        String gameId = "30000000-0000-4000-8000-000000000084";
        game(gameId, title, "annual-unreleased-fixture", year + "-07-01");
        String file =
                """
                {"schemaVersion":1,"range":{"from":"%s","to":"%s"},
                "generator":{"prompt":"editorial-annual-anticipation@1"},
                "entries":[{"rank":1,"igdbSlug":"annual-unreleased-fixture","title":"%s","score":100}]}
                """
                        .formatted(from, to, title);
        expectInvalid(
                preview(file.replace("\"rank\":1", "\"rank\":26")), "/content/entries/0/rank");
        var tag = java.util.UUID.randomUUID();
        admin.update(
                "INSERT INTO catalogue.genre (genre_id,code,display_name) VALUES (?, 'indie','Indie')",
                tag);
        String missing = "30000000-0000-4000-8000-000000000085";
        game(missing, "Upcoming indie", "upcoming-indie", year + "-08-01");
        for (String id : List.of(gameId, missing)) {
            admin.update(
                    "INSERT INTO catalogue.game_genre(game_id,genre_id) VALUES (?::uuid,?)",
                    id,
                    tag);
            admin.update(
                    "INSERT INTO catalogue.game_featured_evidence(game_id,hypes,eligible_product,source_name,observed_at) VALUES (?::uuid,100,true,'IGDB',now())",
                    id);
        }
        var monthly = file.replace(from, year + "-07-01").replace(to, year + "-07-31");
        mockMvc.perform(load(monthly, List.of()).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isCreated());
        mockMvc.perform(preview(file).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].match.gameId").value(gameId))
                .andExpect(jsonPath("$.conflict").doesNotExist());
        mockMvc.perform(load(file, List.of()).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isCreated());
        mockMvc.perform(get(ROOT).with(operator()))
                .andExpect(jsonPath("$.annual.lists[0].from").value(from))
                .andExpect(jsonPath("$.lists[0].from").value(year + "-07-01"));
        String current = Integer.toString(Integer.parseInt(year) - 1);
        String launched = "30000000-0000-4000-8000-000000000086";
        game(launched, "Already launched", "already-launched", current + "-01-01");
        admin.update(
                "UPDATE catalogue.release_snapshot SET release_status = 'released' WHERE game_id = CAST(? AS uuid)",
                launched);
        String currentFile =
                file.replace(year + "-", current + "-")
                        .replace("annual-unreleased-fixture", "already-launched");
        mockMvc.perform(preview(currentFile).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].match.gameId").value(launched))
                .andExpect(jsonPath("$.entries[0].warnings").isEmpty());
        mockMvc.perform(load(currentFile, List.of()).with(operator()).with(csrf().asHeader()))
                .andExpect(status().isCreated());
        mockMvc.perform(get(ROOT + "?year=" + current).with(operator()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.annual.window.from").value(current + "-01-01"))
                .andExpect(jsonPath("$.annual.lists.length()").value(1))
                .andExpect(jsonPath("$.annual.lists[0].from").value(current + "-01-01"));
        mockMvc.perform(get("/api/v1/featured-releases/current-year"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].gameId").value(launched));
        mockMvc.perform(get("/api/v1/next-year-highlights"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.window.from").value(from))
                .andExpect(jsonPath("$.items[0].gameId").value(gameId));
        mockMvc.perform(get("/api/v1/next-year-highlights?indieOnly=true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].gameId").value(gameId));
        admin.update(
                "UPDATE catalogue.release_snapshot SET release_status = 'released' WHERE game_id = CAST(? AS uuid)",
                gameId);
        mockMvc.perform(get("/api/v1/next-year-highlights"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    /** ATT-009: a second annual list per year, only for the reads of Spanish-developed games. */
    @Test
    void theSpanishListOfAYearLivesBesideTheGeneralOne() throws Exception {
        MockHttpServletResponse overview =
                mockMvc.perform(get(ROOT).accept(MediaType.APPLICATION_JSON).with(operator()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();
        OVERVIEW.assertJsonResponse(overview, 200, "EditorialAttentionOverview");
        var body = JSON.readTree(overview.getContentAsString());
        String year = Year.now(clock).toString();
        // Its year is the current one, the one most of the section shows; the general one is next.
        assertThat(body.path("spanish").path("window").path("from").stringValue())
                .isEqualTo(year + "-01-01");
        assertThat(body.path("annual").path("window").path("from").stringValue())
                .isNotEqualTo(year + "-01-01");
        var prompt = body.path("spanish").path("prompt");
        assertThat(prompt.path("version").stringValue())
                .isEqualTo("editorial-spanish-anticipation@2");
        assertThat(prompt.path("template").stringValue())
                .contains(
                        "{{FROM}}",
                        "{{TO}}",
                        "\"schemaVersion\": 1",
                        "\"prompt\": \"editorial-spanish-anticipation@2\"",
                        "based in Spain",
                        "DeVuego",
                        "up to 25 games")
                .doesNotContain("{{TODAY}}", "{{SCOPE}}", "{{ANNUAL}}", "general annual list");

        String file =
                """
                {"schemaVersion":1,"range":{"from":"2026-01-01","to":"2026-12-31"},
                "generator":{"prompt":"editorial-spanish-anticipation@2"},
                "entries":[
                {"rank":1,"igdbSlug":"phantom-blade-zero","title":"Phantom Blade Zero","score":90},
                {"rank":2,"igdbSlug":"kingdom-hearts-iii","title":"Kingdom Hearts III","score":40}]}
                """;
        String general = file.replace("editorial-spanish-", "editorial-annual-");
        // A file of one section never replaces the list of the other.
        expectInvalid(preview("spanish", general), "/content/generator/prompt");
        expectInvalid(preview("general", file), "/content/generator/prompt");
        expectInvalid(preview(file), "/content/generator/prompt");
        expectInvalid(
                preview(
                        "spanish",
                        FILE.replace("editorial-anticipation@1", "editorial-spanish-x@1")),
                "/content/range");
        expectInvalid(
                preview("spanish", file.replace("\"rank\":2", "\"rank\":26")),
                "/content/entries/1/rank");

        admin.update(
                "INSERT INTO catalogue.game_spanish_origin_exception (game_id, decision,"
                        + " justification, decided_at) VALUES (?::uuid, 'include',"
                        + " 'Prueba', now())",
                PHANTOM);
        try {
            MockHttpServletResponse preview =
                    mockMvc.perform(
                                    preview("spanish", file)
                                            .with(operator())
                                            .with(csrf().asHeader()))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.entries[0].warnings").isEmpty())
                            .andExpect(jsonPath("$.entries[1].warnings[0]").value("not_spanish"))
                            .andReturn()
                            .getResponse();
            PREVIEW.assertJsonResponse(preview, 200, "EditorialAttentionPreview");
            assertThat(lists()).isZero();

            mockMvc.perform(
                            load("general", general, List.of())
                                    .with(operator())
                                    .with(csrf().asHeader()))
                    .andExpect(status().isCreated());
            String first = loadSpanish(file);
            String second = loadSpanish(file);
            assertThat(second).isNotEqualTo(first);
            assertThat(lists()).isEqualTo(2);
            MockHttpServletResponse detail =
                    mockMvc.perform(get(ROOT + "/lists/" + second).with(operator()))
                            .andExpect(status().isOk())
                            // An entry waits in the list until its game is classified.
                            .andExpect(jsonPath("$.entries.length()").value(2))
                            .andExpect(jsonPath("$.entries[0].spanish").value(true))
                            .andExpect(jsonPath("$.entries[1].spanish").value(false))
                            .andReturn()
                            .getResponse();
            DETAIL.assertJsonResponse(detail, 200, "EditorialAttentionListDetail");
            mockMvc.perform(get(ROOT + "?year=2026").with(operator()))
                    .andExpect(jsonPath("$.annual.lists.length()").value(1))
                    .andExpect(
                            jsonPath("$.annual.lists[0].promptVersion")
                                    .value("editorial-annual-anticipation@2"))
                    .andExpect(jsonPath("$.spanish.lists.length()").value(1))
                    .andExpect(jsonPath("$.spanish.lists[0].listId").value(second));
            mockMvc.perform(get(ROOT).with(operator()))
                    .andExpect(jsonPath("$.lists").isEmpty())
                    .andExpect(jsonPath("$.spanish.lists[0].listId").value(second));
        } finally {
            admin.update("DELETE FROM catalogue.game_spanish_origin_exception");
        }
    }

    /** The general annual list informs the Spanish one, which still decides its own order. */
    @Test
    void theGeneralAnnualListReachesTheSpanishPromptAndItsPreview() throws Exception {
        var list = annualList("2026", GEARS, 60);
        annualEntry(list, 2, PHANTOM, 80);
        annualEntry(list, 3, KINGDOM, 90);
        for (String spanish : List.of(PHANTOM, GEARS)) {
            admin.update(
                    "INSERT INTO catalogue.game_spanish_origin_exception (game_id, decision,"
                            + " justification, decided_at) VALUES (?::uuid, 'include',"
                            + " 'Prueba', now())",
                    spanish);
        }
        String file =
                """
                {"schemaVersion":1,"range":{"from":"2026-01-01","to":"2026-12-31"},
                "generator":{"prompt":"editorial-spanish-anticipation@2"},
                "entries":[
                {"rank":1,"igdbSlug":"gears-of-war-e-day--1","title":"Gears","score":90}%s]}
                """;
        try {
            String template =
                    JSON.readTree(
                                    mockMvc.perform(get(ROOT + "?year=2026").with(operator()))
                                            .andExpect(status().isOk())
                                            .andReturn()
                                            .getResponse()
                                            .getContentAsString())
                            .path("spanish")
                            .path("prompt")
                            .path("template")
                            .stringValue();
            assertThat(template)
                    .contains(
                            "  - 2026 | 80 | Phantom Blade Zero | 2026-10-29\n"
                                    + "  - 2026 | 60 | Gears of War: E-Day | 2026-10-01\n",
                            "Include every one of them")
                    .doesNotContain("{{ANNUAL}}", "| Kingdom Hearts III |");

            MockHttpServletResponse missing =
                    mockMvc.perform(
                                    preview("spanish", file.formatted(""))
                                            .with(operator())
                                            .with(csrf().asHeader()))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.entries[0].warnings").isEmpty())
                            .andExpect(jsonPath("$.missingAnnualGames.length()").value(1))
                            .andExpect(jsonPath("$.missingAnnualGames[0].gameId").value(PHANTOM))
                            .andExpect(jsonPath("$.missingAnnualGames[0].score").value(80))
                            .andReturn()
                            .getResponse();
            PREVIEW.assertJsonResponse(missing, 200, "EditorialAttentionPreview");

            String both =
                    ",{\"rank\":2,\"igdbSlug\":\"phantom-blade-zero\",\"title\":\"Phantom\",\"score\":%d}";
            MockHttpServletResponse contradicting =
                    mockMvc.perform(
                                    preview("spanish", file.formatted(both.formatted(70)))
                                            .with(operator())
                                            .with(csrf().asHeader()))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.missingAnnualGames").isEmpty())
                            .andExpect(
                                    jsonPath("$.entries[0].warnings[0]")
                                            .value("contradicts_annual_order"))
                            .andExpect(jsonPath("$.entries[1].warnings").isEmpty())
                            .andReturn()
                            .getResponse();
            PREVIEW.assertJsonResponse(contradicting, 200, "EditorialAttentionPreview");

            mockMvc.perform(
                            preview("spanish", file.formatted(both.formatted(95)))
                                    .with(operator())
                                    .with(csrf().asHeader()))
                    .andExpect(jsonPath("$.entries[0].warnings").isEmpty());
        } finally {
            admin.update("DELETE FROM catalogue.game_spanish_origin_exception");
        }
    }

    private String loadSpanish(String file) throws Exception {
        MockHttpServletResponse loaded =
                mockMvc.perform(
                                load("spanish", file, List.of())
                                        .with(operator())
                                        .with(csrf().asHeader()))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse();
        LOAD.assertJsonResponse(loaded, 201, "EditorialAttentionListDetail");
        return JSON.readTree(loaded.getContentAsString()).path("list").path("listId").stringValue();
    }

    private void expectInvalid(MockHttpServletRequestBuilder request, String pointer)
            throws Exception {
        MockHttpServletResponse response =
                mockMvc.perform(request.with(operator()).with(csrf().asHeader()))
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.code").value("EDITORIAL_ATTENTION_FILE_INVALID"))
                        .andExpect(jsonPath("$.violations[0].pointer").value(pointer))
                        .andReturn()
                        .getResponse();
        PREVIEW.assertJsonResponse(response, 422, "Problem");
    }

    private int lists() {
        return admin.queryForObject(
                "SELECT count(*) FROM catalogue.editorial_attention_list", Integer.class);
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

    private static MockHttpServletRequestBuilder preview(String section, String content) {
        return post(ROOT + "/previews")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("section", section, "content", content)));
    }

    private static MockHttpServletRequestBuilder load(
            String section, String content, List<Map<String, Object>> assignments) {
        return post(ROOT + "/lists")
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                        JSON.writeValueAsString(
                                Map.of(
                                        "section",
                                        section,
                                        "content",
                                        content,
                                        "assignments",
                                        assignments)));
    }

    private static MockHttpServletRequestBuilder load(
            String content, List<Map<String, Object>> assignments) throws Exception {
        return post(ROOT + "/lists")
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
