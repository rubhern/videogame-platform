package com.videogameplatform.api.delivery.catalogue.release;

import static org.assertj.core.api.Assertions.assertThat;

import com.videogameplatform.api.delivery.OpenApiResponseContract;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** HTTP evidence for UC-010 against the deterministic seed on the pinned browser-gate clock. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.server.port=0")
@Import(FeaturedReleaseApiIntegrationTest.FixedClockConfiguration.class)
@Execution(ExecutionMode.SAME_THREAD)
class FeaturedReleaseApiIntegrationTest {

    private static final String DATABASE_NAME =
            PostgreSqlTestDatabase.isolatedDatabaseName("featured_api");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final OpenApiResponseContract OPENAPI =
            OpenApiResponseContract.load("/featured-releases");

    @LocalServerPort private int port;

    @Autowired
    private com.videogameplatform.catalogue.application.attention.ReconcileStoredAttentionUseCase
            storedAttention;

    @Autowired private MeterRegistry meterRegistry;

    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.videogameplatform.catalogue.application.synchronization.port.CatalogueProviderPort
            provider;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.videogameplatform.catalogue.application.localization.port.CatalogueTranslationPort
            translator;

    @org.junit.jupiter.api.AfterEach
    void publicReadsNeverAcquireProviderData() {
        org.mockito.Mockito.verify(translator, org.mockito.Mockito.never())
                .translate(org.mockito.ArgumentMatchers.anyString());
        org.mockito.Mockito.verify(provider, org.mockito.Mockito.never())
                .fetchWorks(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(provider, org.mockito.Mockito.never())
                .logos(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(provider, org.mockito.Mockito.never())
                .releaseGames(
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyLong(),
                                org.mockito.ArgumentMatchers.anyInt());
    }

    @DynamicPropertySource
    static void configurePostgreSql(DynamicPropertyRegistry registry) {
        PostgreSqlTestDatabase.configureSpringDatabase(registry, DATABASE_NAME, true);
    }

    @Test
    void servesTheWholeCurrentMadridYearWithThePeriodFiltersAndValidator() throws Exception {
        String path = "/api/v1/featured-releases/current-year";
        var contract = OpenApiResponseContract.load("/featured-releases/current-year");
        var response = get(path);
        contract.assertJsonResponse(response, 200, "CurrentYearFeaturedReleases");
        var body = json(response);
        assertThat(body.path("window").path("from").stringValue()).isEqualTo("2026-01-01");
        assertThat(body.path("window").path("to").stringValue()).isEqualTo("2026-12-31");
        assertThat(ids(body.path("items"), "gameId")).hasSizeBetween(1, 6).doesNotHaveDuplicates();
        assertThat(response.headers().firstValue("Cache-Control")).contains("public, no-cache");
        String etag = response.headers().firstValue("ETag").orElseThrow();
        contract.assertEmptyResponse(get(path, "If-None-Match", etag), 304);
        var platform =
                body.path("items")
                        .get(0)
                        .path("releases")
                        .get(0)
                        .path("platform")
                        .path("platformId")
                        .stringValue();
        var restricted = get(path + "?platformIds=" + platform + "&indieOnly=true");
        contract.assertJsonResponse(restricted, 200, "CurrentYearFeaturedReleases");
        var scoped = json(get(path + "?platformIds=" + platform)).path("items");
        assertThat(scoped).isNotEmpty();
        for (var item : scoped) {
            assertThat(item.path("releases")).hasSize(1);
            assertThat(
                            item.path("releases")
                                    .get(0)
                                    .path("platform")
                                    .path("platformId")
                                    .stringValue())
                    .isEqualTo(platform);
        }
        assertThat(get(path + "?platformIds=missing").statusCode()).isEqualTo(422);
        assertThat(get(path + "?year=2027").statusCode()).isEqualTo(422);
    }

    @Test
    void servesTheNextMadridYearPubliclyWithItsOwnContractAndValidator() throws Exception {
        var contract = OpenApiResponseContract.load("/next-year-highlights");
        var response = get("/api/v1/next-year-highlights");
        contract.assertJsonResponse(response, 200, "NextYearHighlights");
        var body = json(response);
        assertThat(body.path("evaluatedOn").stringValue()).isEqualTo("2026-08-13");
        assertThat(body.path("window").path("from").stringValue()).isEqualTo("2027-01-01");
        assertThat(body.path("window").path("to").stringValue()).isEqualTo("2027-12-31");
        assertThat(body.path("items").size()).isLessThanOrEqualTo(15);
        assertThat(response.headers().firstValue("Cache-Control")).contains("public, no-cache");
        String etag = response.headers().firstValue("ETag").orElseThrow();
        contract.assertEmptyResponse(
                get("/api/v1/next-year-highlights", "If-None-Match", etag), 304);
    }

    @Test
    void featuresTheCurrentMadridMonthByDefaultWithContractHeadersAndConditionalRead()
            throws Exception {
        HttpResponse<String> response = get("/api/v1/featured-releases");
        JsonNode body = OBJECT_MAPPER.readTree(response.body());

        OPENAPI.assertJsonResponse(response, 200, "FeaturedReleases");
        // Without parameters the month stays the default, as before weeks existed.
        assertThat(body.path("granularity").stringValue()).isEqualTo("month");
        assertThat(body.path("month").stringValue()).isEqualTo("2026-08");
        assertThat(body.has("week")).isFalse();
        assertThat(body.path("evaluatedOn").stringValue()).isEqualTo("2026-08-13");
        assertThat(body.path("window").path("from").stringValue()).isEqualTo("2026-08-01");
        assertThat(body.path("window").path("to").stringValue()).isEqualTo("2026-08-31");
        assertThat(body.path("navigation").path("previous").stringValue()).isEqualTo("2026-07");
        assertThat(body.path("navigation").path("next").stringValue()).isEqualTo("2026-09");
        assertThat(json(get("/api/v1/featured-releases?granularity=month"))).isEqualTo(body);
        // The seed holds no qualifying release in August: an explicit state, not an error.
        assertThat(body.path("selection").path("status").stringValue())
                .isEqualTo("no_qualifying_releases");
        assertThat(body.path("selection").has("popularityFreshness")).isFalse();
        assertThat(body.path("items")).isEmpty();
        assertThat(response.headers().firstValue("Cache-Control")).contains("public, no-cache");
        String entityTag = response.headers().firstValue("ETag").orElseThrow();
        assertThat(entityTag).matches("\"[0-9a-f]{64}\"");

        HttpResponse<String> notModified =
                get("/api/v1/featured-releases", "If-None-Match", entityTag);
        OPENAPI.assertEmptyResponse(notModified, 304);
        assertThat(get("/api/v1/featured-releases?month=2026-10").headers().firstValue("ETag"))
                .isNotEqualTo(java.util.Optional.of(entityTag));
        assertThat(get("/api/v1/featured-releases?granularity=week").headers().firstValue("ETag"))
                .isNotEqualTo(java.util.Optional.of(entityTag));
    }

    @Test
    void featuresTheCurrentMadridIsoWeekFromMondayToSunday() throws Exception {
        // Thursday 13 August 2026 belongs to ISO week 33, Monday 10 to Sunday 16 August.
        HttpResponse<String> response = get("/api/v1/featured-releases?granularity=week");
        JsonNode body = OBJECT_MAPPER.readTree(response.body());

        OPENAPI.assertJsonResponse(response, 200, "FeaturedReleases");
        assertThat(body.path("granularity").stringValue()).isEqualTo("week");
        assertThat(body.path("week").stringValue()).isEqualTo("2026-W33");
        assertThat(body.has("month")).isFalse();
        assertThat(body.path("evaluatedOn").stringValue()).isEqualTo("2026-08-13");
        assertThat(body.path("window").path("from").stringValue()).isEqualTo("2026-08-10");
        assertThat(body.path("window").path("to").stringValue()).isEqualTo("2026-08-16");
        assertThat(body.path("navigation").path("previous").stringValue()).isEqualTo("2026-W32");
        assertThat(body.path("navigation").path("next").stringValue()).isEqualTo("2026-W34");
        assertThat(body.path("selection").path("status").stringValue())
                .isEqualTo("no_qualifying_releases");
        assertThat(response.headers().firstValue("Cache-Control")).contains("public, no-cache");
        String entityTag = response.headers().firstValue("ETag").orElseThrow();
        OPENAPI.assertEmptyResponse(
                get("/api/v1/featured-releases?granularity=week", "If-None-Match", entityTag), 304);
        // Naming the current week is the same representation.
        assertThat(json(get("/api/v1/featured-releases?week=2026-W33"))).isEqualTo(body);
        assertThat(json(get("/api/v1/featured-releases?granularity=week&week=2026-W33")))
                .isEqualTo(body);
    }

    @Test
    void aWeekRanksItsExactDaysWhateverTheGamesFirstRelease() throws Exception {
        // The seed dates Wolverine's first release on 15 September and its only release on Friday
        // 25 September: that week features it, as the explorer lists it there.
        HttpResponse<String> response = get("/api/v1/featured-releases?week=2026-W39");
        JsonNode body = OBJECT_MAPPER.readTree(response.body());

        OPENAPI.assertJsonResponse(response, 200, "FeaturedReleases");
        assertThat(body.path("window").path("from").stringValue()).isEqualTo("2026-09-21");
        assertThat(body.path("window").path("to").stringValue()).isEqualTo("2026-09-27");
        assertThat(body.path("selection").path("status").stringValue()).isEqualTo("ranked");
        assertThat(ids(body.path("items"), "canonicalTitle")).containsExactly("Marvel's Wolverine");
        JsonNode date = body.path("items").get(0).path("releases").get(0).path("releaseDate");
        assertThat(date.path("precision").stringValue()).isEqualTo("day");
        assertThat(date.path("value").stringValue()).isEqualTo("2026-09-25");
        // Crimson Desert's October is month precision and still open: no week of October claims it.
        for (String week : List.of("2026-W40", "2026-W41", "2026-W42", "2026-W43", "2026-W44")) {
            assertThat(json(get("/api/v1/featured-releases?week=" + week)).path("items")).isEmpty();
        }
    }

    @Test
    void matchesTheExplorerProviderOrderWhenNoEditorialScoresApply() throws Exception {
        for (String platforms : List.of("", "&platformIds=10000000-0000-4000-8000-000000000001")) {
            for (String[] period :
                    List.of(
                            new String[] {"month=2026-09", "2026-09-01", "2026-09-30"},
                            new String[] {"month=2026-10", "2026-10-01", "2026-10-31"},
                            new String[] {"week=2026-W39", "2026-09-21", "2026-09-27"})) {
                JsonNode featured = json(get("/api/v1/featured-releases?" + period[0] + platforms));
                JsonNode explorer =
                        json(
                                get(
                                        "/api/v1/releases?sort=hype&from="
                                                + period[1]
                                                + "&to="
                                                + period[2]
                                                + platforms));
                for (int i = 0; i < featured.path("items").size(); i++) {
                    JsonNode expected = explorer.path("items").get(i);
                    JsonNode actual = featured.path("items").get(i);
                    assertThat(actual.path("gameId")).isEqualTo(expected.path("gameId"));
                    assertThat(actual.path("releases")).isEqualTo(expected.path("releases"));
                }
            }
        }
    }

    @Test
    void ranksOnlyLocalIndieGamesInTheMadridWeekAndPlatformScope() throws Exception {
        String path = "/api/v1/featured-releases?week=2026-W33";
        String ps5 = "10000000-0000-4000-8000-000000000001";
        String other = "10000000-0000-4000-8000-000000000002";
        String noIndies = "10000000-0000-4000-8000-000000000003";
        String noAttention = "10000000-0000-4000-8000-000000000004";
        var genreId = java.util.UUID.randomUUID();
        var listId = java.util.UUID.randomUUID();
        try {
            // A changed weight replaces the scale, so that it covers this fixture's own signals.
            jdbc.update(
                    """
                    INSERT INTO catalogue.product_setting
                        (setting_key, setting_value, revision, changed_at, changed_by)
                    VALUES ('attention.inherited-share', 0.25, 1, now(), ?)
                    """,
                    listId);
            jdbc.update("UPDATE catalogue.product_setting_revision SET revision = 1");
            jdbc.update(
                    "INSERT INTO catalogue.genre (genre_id, code, display_name) VALUES (?, 'indie', 'Indie')",
                    genreId);
            for (int i = 1; i <= 8; i++) {
                String id = indieFixtureId(i);
                jdbc.update(
                        "INSERT INTO catalogue.game (game_id, created_at) VALUES (?::uuid, now())",
                        id);
                jdbc.update(
                        """
                        INSERT INTO catalogue.game_snapshot (publication_id, game_id, canonical_title, slug,
                            cover_reference, cover_source, cover_usage_mode, cover_alternative_text, cover_usage_status)
                        SELECT publication_id, ?::uuid, ?, ?, '/assets/covers/fallback.svg', 'VideoGame Platform',
                            'product_owned', 'Indie fixture cover', 'approved'
                        FROM catalogue.catalogue_publication WHERE is_current
                        """,
                        id,
                        i <= 2 ? "Indie tie" : "Indie fixture " + i,
                        "featured-indie-" + i);
                if (i != 4) {
                    jdbc.update(
                            "INSERT INTO catalogue.game_genre (game_id, genre_id) VALUES (?::uuid, ?)",
                            id,
                            genreId);
                }
                if (i != 3 && i != 8) {
                    jdbc.update(
                            """
                            INSERT INTO catalogue.game_featured_evidence (game_id, hypes, eligible_product, source_name, observed_at)
                            VALUES (?::uuid, ?, true, 'IGDB', '2026-08-13T05:00:00Z')
                            """,
                            id,
                            i == 4 ? 10_000 : 15);
                }
            }
            jdbc.update(
                    """
                    INSERT INTO catalogue.game_attention_evidence (game_id, want_to_play, source_name, observed_at)
                    VALUES (?::uuid, 0.00001, 'IGDB', '2026-08-13T05:00:00Z')
                    """,
                    indieFixtureId(3));

            indieFixtureRelease(1, 1, ps5, "2026-08-10", "full_release");
            indieFixtureRelease(1, 9, other, "2026-08-11", "full_release");
            indieFixtureRelease(2, 2, ps5, "2026-08-10", "full_release");
            indieFixtureRelease(3, 3, other, "2026-08-16", "full_release");
            indieFixtureRelease(4, 4, noIndies, "2026-08-12", "full_release");
            indieFixtureRelease(5, 5, ps5, "2026-08-09", "full_release");
            indieFixtureRelease(6, 6, ps5, "2026-08-17", "full_release");
            indieFixtureRelease(7, 7, ps5, "2026-08-14", "early_access");
            indieFixtureRelease(8, 8, noAttention, "2026-08-15", "full_release");

            var general = json(get(path));
            assertThat(ids(general.path("items"), "gameId"))
                    .containsExactly(
                            indieFixtureId(4),
                            indieFixtureId(3),
                            indieFixtureId(1),
                            indieFixtureId(2));
            assertThat(json(get(path + "&indieOnly=false"))).isEqualTo(general);

            var response = get(path + "&indieOnly=true");
            OPENAPI.assertJsonResponse(response, 200, "FeaturedReleases");
            var indie = json(response);
            assertThat(indie.path("window")).isEqualTo(general.path("window"));
            // The scale is the catalogue's, so the filter keeps the general order (ATT-010).
            // The identical Monday games sort by GameId.
            assertThat(ids(indie.path("items"), "gameId"))
                    .containsExactly(indieFixtureId(3), indieFixtureId(1), indieFixtureId(2));
            assertThat(indie.path("items").get(1).path("releases")).hasSize(2);
            assertThat(indie.path("items").get(0).has("summary")).isTrue();
            assertThat(indie.path("items").get(1).has("summary")).isFalse();
            assertThat(indie.path("items").get(0).path("featuredImage").path("kind").stringValue())
                    .isEqualTo("fallback");
            assertThat(
                            indie.path("items")
                                    .get(1)
                                    .path("releases")
                                    .get(0)
                                    .path("releaseDate")
                                    .path("value")
                                    .stringValue())
                    .isEqualTo("2026-08-10");
            assertThat(
                            indie.path("items")
                                    .get(0)
                                    .path("releases")
                                    .get(0)
                                    .path("releaseDate")
                                    .path("value")
                                    .stringValue())
                    .isEqualTo("2026-08-16");

            var month =
                    get(
                            "/api/v1/featured-releases?month=2026-08&indieOnly=true&platformIds="
                                    + ps5);
            OPENAPI.assertJsonResponse(month, 200, "FeaturedReleases");
            assertThat(ids(json(month).path("items"), "gameId"))
                    .containsExactly(
                            indieFixtureId(5),
                            indieFixtureId(1),
                            indieFixtureId(2),
                            indieFixtureId(6));
            var scoped = json(get(path + "&indieOnly=true&platformIds=" + ps5));
            assertThat(ids(scoped.path("items"), "gameId"))
                    .containsExactly(indieFixtureId(1), indieFixtureId(2));
            scoped.path("items")
                    .forEach(
                            game -> {
                                assertThat(game.path("releases")).hasSize(1);
                                assertThat(
                                                game.path("releases")
                                                        .get(0)
                                                        .path("platform")
                                                        .path("platformId")
                                                        .stringValue())
                                        .isEqualTo(ps5);
                            });
            var empty = json(get(path + "&indieOnly=true&platformIds=" + noIndies));
            assertThat(empty.path("items")).isEmpty();
            assertThat(empty.path("selection").path("status").stringValue())
                    .isEqualTo("no_qualifying_releases");
            var unranked = json(get(path + "&indieOnly=true&platformIds=" + noAttention));
            assertThat(unranked.path("items")).isEmpty();
            assertThat(unranked.path("selection").path("status").stringValue())
                    .isEqualTo("popularity_unavailable");

            var tag = response.headers().firstValue("ETag").orElseThrow();
            OPENAPI.assertEmptyResponse(get(path + "&indieOnly=true", "If-None-Match", tag), 304);
            OPENAPI.assertJsonResponse(get(path, "If-None-Match", tag), 200, "FeaturedReleases");

            // One period list mixes indie and untagged games. Even a low positive note
            // outranks the strongest provider score.
            jdbc.update(
                    """
                    INSERT INTO catalogue.editorial_attention_list
                        (list_id, range_from, range_to, prompt_version, loaded_at)
                    VALUES (?, DATE '2026-08-01', DATE '2026-08-31', 'editorial-anticipation@3', now())
                    """,
                    listId);
            jdbc.update(
                    """
                    INSERT INTO catalogue.editorial_attention_entry (list_id, game_id, entry_rank, score, file_title)
                    VALUES (?, ?::uuid, 1, 55, 'Indie tie'), (?, ?::uuid, 2, 1, 'Indie fixture 4')
                    """,
                    listId,
                    indieFixtureId(2),
                    listId,
                    indieFixtureId(4));
            assertThat(ids(json(get(path)).path("items"), "gameId"))
                    .containsExactly(
                            indieFixtureId(2),
                            indieFixtureId(4),
                            indieFixtureId(3),
                            indieFixtureId(1));
            assertThat(ids(json(get(path + "&indieOnly=true")).path("items"), "gameId"))
                    .containsExactly(indieFixtureId(2), indieFixtureId(3), indieFixtureId(1));
            assertThat(
                            ids(
                                    json(get(
                                                    "/api/v1/featured-releases?month=2026-08&indieOnly=true&platformIds="
                                                            + ps5))
                                            .path("items"),
                                    "gameId"))
                    .containsExactly(
                            indieFixtureId(2),
                            indieFixtureId(5),
                            indieFixtureId(1),
                            indieFixtureId(6));
            jdbc.update("DELETE FROM catalogue.editorial_attention_list WHERE list_id = ?", listId);
            assertThat(ids(json(get(path + "&indieOnly=true")).path("items"), "gameId"))
                    .containsExactly(indieFixtureId(3), indieFixtureId(1), indieFixtureId(2));

        } finally {
            jdbc.update("DELETE FROM catalogue.editorial_attention_list WHERE list_id = ?", listId);
            jdbc.update(
                    "DELETE FROM catalogue.product_setting WHERE setting_key = 'attention.inherited-share'");
            jdbc.update("UPDATE catalogue.product_setting_revision SET revision = 0");
            for (String table :
                    List.of(
                            "release_snapshot",
                            "game_release",
                            "game_genre",
                            "game_featured_evidence",
                            "game_attention_evidence",
                            "game_snapshot",
                            "game")) {
                jdbc.update(
                        "DELETE FROM catalogue."
                                + table
                                + " WHERE game_id::text LIKE '63000000-0000-4000-8000-0000000613%'");
            }
            jdbc.update("DELETE FROM catalogue.genre WHERE genre_id = ?", genreId);
        }
    }

    @Test
    void indieFilterAcceptsWeekAndMonthAndRequiresCanonicalBoolean() throws Exception {
        String path = "/api/v1/featured-releases?";
        assertThat(json(get(path + "indieOnly=true")).path("month").stringValue())
                .isEqualTo("2026-08");
        assertThat(json(get(path + "granularity=month&indieOnly=true")))
                .isEqualTo(json(get(path + "indieOnly=true")));
        assertPointer(get(path + "granularity=week&indieOnly=yes"), "/query/indieOnly");
        assertPointer(get(path + "week=2026-W50&indieOnly=true"), "/query/week");
        assertThat(json(get(path + "granularity=week&indieOnly=true")).path("week").stringValue())
                .isEqualTo("2026-W33");
    }

    private static String indieFixtureId(int number) {
        return "63000000-0000-4000-8000-0000000613%02d".formatted(number);
    }

    private void indieFixtureRelease(
            int game, int number, String platform, String day, String stage) {
        String release = "64000000-0000-4000-8000-0000000613%02d".formatted(number);
        jdbc.update(
                "INSERT INTO catalogue.game_release (release_id, game_id, created_at) VALUES (?::uuid, ?::uuid, now())",
                release,
                indieFixtureId(game));
        jdbc.update(
                """
                INSERT INTO catalogue.release_snapshot (publication_id, release_id, game_id, platform_id,
                    region_id, date_precision, exact_date, release_status, source_kind, source_name,
                    source_entity_type, last_synchronized_at, verification_level, review_status, release_stage)
                SELECT publication_id, ?::uuid, ?::uuid, ?::uuid, '20000000-0000-4000-8000-000000000001',
                    'day', ?::date, 'announced', 'external_provider', 'IGDB', 'release_date', now(),
                    'provider_only', 'not_required', ?
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                release,
                indieFixtureId(game),
                platform,
                day,
                stage);
    }

    @Test
    void navigatesSixteenWeeksAndTenMonthsBackAndTheAcquisitionHorizonForward() throws Exception {
        // 13 August plus the default 180-day horizon is 9 February 2027: January is the last month
        // wholly inside it.
        JsonNode firstWeek = json(get("/api/v1/featured-releases?week=2026-W17"));
        assertThat(firstWeek.path("navigation").has("previous")).isFalse();
        assertThat(firstWeek.path("navigation").path("next").stringValue()).isEqualTo("2026-W18");
        JsonNode lastWeek = json(get("/api/v1/featured-releases?week=2026-W49"));
        assertThat(lastWeek.path("window").path("to").stringValue()).isEqualTo("2026-12-06");
        assertThat(lastWeek.path("navigation").path("previous").stringValue())
                .isEqualTo("2026-W48");
        assertThat(lastWeek.path("navigation").has("next")).isFalse();
        JsonNode firstMonth = json(get("/api/v1/featured-releases?month=2025-10"));
        assertThat(firstMonth.path("navigation").has("previous")).isFalse();
        assertThat(firstMonth.path("navigation").path("next").stringValue()).isEqualTo("2025-11");
        JsonNode lastMonth = json(get("/api/v1/featured-releases?month=2027-01"));
        assertThat(lastMonth.path("navigation").path("previous").stringValue())
                .isEqualTo("2026-12");
        assertThat(lastMonth.path("navigation").has("next")).isFalse();
        OPENAPI.assertJsonResponse(
                get("/api/v1/featured-releases?month=2027-01"), 200, "FeaturedReleases");

        for (String outside : List.of("week=2026-W16", "week=2026-W50", "week=2019-W10")) {
            assertPointer(get("/api/v1/featured-releases?" + outside), "/query/week");
        }
        for (String outside : List.of("month=2025-09", "month=2027-02")) {
            assertPointer(get("/api/v1/featured-releases?" + outside), "/query/month");
        }
    }

    @Test
    void ranksAnotherMonthFromLocalPopularityAndPresentsItsQualifyingReleases() throws Exception {
        HttpResponse<String> september = get("/api/v1/featured-releases?month=2026-09");
        JsonNode body = OBJECT_MAPPER.readTree(september.body());

        OPENAPI.assertJsonResponse(september, 200, "FeaturedReleases");
        assertThat(body.path("month").stringValue()).isEqualTo("2026-09");
        assertThat(body.path("evaluatedOn").stringValue()).isEqualTo("2026-08-13");
        assertThat(body.path("selection").path("status").stringValue()).isEqualTo("ranked");
        assertThat(body.path("selection").path("popularityFreshness").stringValue())
                .isEqualTo("fresh");
        assertThat(body.path("selection").path("popularityObservedAt").stringValue())
                .isEqualTo("2026-08-09T10:00:00Z");
        assertThat(ids(body.path("items"), "canonicalTitle")).containsExactly("Marvel's Wolverine");
        JsonNode releases = body.path("items").get(0).path("releases");
        assertThat(releases).isNotEmpty();
        releases.forEach(
                release -> {
                    assertThat(release.path("releaseDate").path("precision").stringValue())
                            .isEqualTo("day");
                    assertThat(release.path("releaseDate").path("value").stringValue())
                            .isEqualTo("2026-09-25");
                    assertThat(release.path("stage").stringValue()).isEqualTo("full_release");
                });
        // The signal value itself never reaches the browser.
        assertThat(september.body())
                .doesNotContain("visits", "hypes", "version_parent", "first_release_date");
        // The seed stores no provider media and only a product cover: the product-owned landscape
        // fallback fills the frame, and the canonical title stays without a logo.
        JsonNode image = body.path("items").get(0).path("featuredImage");
        assertThat(image.path("kind").stringValue()).isEqualTo("fallback");
        assertThat(image.path("presentation").stringValue()).isEqualTo("fill");
        assertThat(image.path("url").stringValue()).isEqualTo("/assets/featured/fallback.svg");
        assertThat(image.path("attribution").isNull()).isTrue();
        assertThat(body.path("items").get(0).has("logo")).isFalse();

        // Crimson Desert has Hypes, but October is known only to the month and has not ended: the
        // explorer's default leaves it out, so it is not a qualifying release yet.
        JsonNode october = json(get("/api/v1/featured-releases?month=2026-10"));
        assertThat(october.path("selection").path("status").stringValue())
                .isEqualTo("no_qualifying_releases");
        assertThat(october.path("items")).isEmpty();
        // Both ends of the current year are selectable; December has no qualifying seed release.
        OPENAPI.assertJsonResponse(
                get("/api/v1/featured-releases?month=2026-01"), 200, "FeaturedReleases");
        JsonNode december = json(get("/api/v1/featured-releases?month=2026-12"));
        assertThat(december.path("selection").path("status").stringValue())
                .isEqualTo("no_qualifying_releases");
        assertThat(december.path("items")).isEmpty();
    }

    @Test
    void restrictsTheRankingToExplicitPlatformsWithoutAnySessionInput() throws Exception {
        JsonNode september = json(get("/api/v1/featured-releases?month=2026-09"));
        List<String> presented = new java.util.ArrayList<>();
        september
                .path("items")
                .get(0)
                .path("releases")
                .forEach(
                        release ->
                                presented.add(
                                        release.path("platform").path("platformId").stringValue()));
        String other =
                List.of(
                                "10000000-0000-4000-8000-000000000001",
                                "10000000-0000-4000-8000-000000000002",
                                "10000000-0000-4000-8000-000000000003",
                                "10000000-0000-4000-8000-000000000004")
                        .stream()
                        .filter(platform -> !presented.contains(platform))
                        .findFirst()
                        .orElseThrow();

        HttpResponse<String> matching =
                get("/api/v1/featured-releases?month=2026-09&platformIds=" + presented.getFirst());
        OPENAPI.assertJsonResponse(matching, 200, "FeaturedReleases");
        JsonNode restricted = json(matching);
        assertThat(ids(restricted.path("items"), "canonicalTitle"))
                .containsExactly("Marvel's Wolverine");
        restricted
                .path("items")
                .get(0)
                .path("releases")
                .forEach(
                        release ->
                                assertThat(
                                                release.path("platform")
                                                        .path("platformId")
                                                        .stringValue())
                                        .isEqualTo(presented.getFirst()));

        HttpResponse<String> withoutMatch =
                get("/api/v1/featured-releases?month=2026-09&platformIds=" + other);
        assertThat(withoutMatch.headers().firstValue("ETag"))
                .isNotEqualTo(matching.headers().firstValue("ETag"));
        JsonNode none = json(withoutMatch);
        assertThat(none.path("selection").path("status").stringValue())
                .isEqualTo("no_qualifying_releases");
        assertThat(none.path("items")).isEmpty();

        HttpResponse<String> unknown =
                get(
                        "/api/v1/featured-releases?month=2026-09&platformIds="
                                + presented.getFirst()
                                + "&platformIds=platform_unknown");
        assertProblem(unknown, 422, "PLATFORM_NOT_SUPPORTED");
        assertThat(
                        OBJECT_MAPPER
                                .readTree(unknown.body())
                                .path("violations")
                                .get(0)
                                .path("pointer")
                                .stringValue())
                .isEqualTo("/query/platformIds");
    }

    @Test
    void servesOnlyDiscoveryMetadataWithLocalizedSummaryFallbackAndChangingValidators()
            throws Exception {
        var game = java.util.UUID.fromString("30000000-0000-4000-8000-00000000000c");
        var original =
                jdbc.queryForMap(
                        "SELECT summary_kind,summary_text,summary_language,summary_source_kind,summary_source_name,summary_source_entity_type FROM catalogue.game_snapshot WHERE game_id=?",
                        game);
        var genreIds =
                List.of(
                        java.util.UUID.randomUUID(),
                        java.util.UUID.randomUUID(),
                        java.util.UUID.randomUUID());
        try {
            for (int i = 0; i < genreIds.size(); i++) {
                jdbc.update(
                        "INSERT INTO catalogue.genre(genre_id,code,display_name) VALUES(?,?,?)",
                        genreIds.get(i),
                        "featured-test-" + i,
                        List.of("Rol (RPG)", "Aventura", "Estrategia").get(i));
                jdbc.update(
                        "INSERT INTO catalogue.game_genre(game_id,genre_id) VALUES(?,?)",
                        game,
                        genreIds.get(i));
            }
            jdbc.update(
                    "UPDATE catalogue.game_snapshot SET summary_kind='sourced',summary_text='Featured original source.',summary_language='en',summary_source_kind='external_provider',summary_source_name='IGDB',summary_source_entity_type='game_summary' WHERE game_id=?",
                    game);
            var fallback = get("/api/v1/featured-releases?month=2026-09");
            OPENAPI.assertJsonResponse(fallback, 200, "FeaturedReleases");
            var first = json(fallback).path("items").get(0);
            assertThat(ids(first.path("genres"), "name")).containsExactly("Aventura", "Estrategia");
            assertThat(first.path("summary").path("text").asString())
                    .isEqualTo("Featured original source.");
            assertThat(first.path("summary").path("language").asString()).isEqualTo("en");
            assertThat(first.path("summary").has("translation")).isFalse();
            assertThat(
                            first.has("developers")
                                    || first.has("publishers")
                                    || first.has("gameModes")
                                    || first.has("shortSummary"))
                    .isFalse();
            jdbc.update(
                    "INSERT INTO catalogue.content_translation(fingerprint,source_text,translated_text,runtime_revision,translated_at) VALUES(catalogue.spanish_source_fingerprint('Featured original source.'),'Featured original source.','Resumen destacado en español.','fixture-v1',clock_timestamp()) ON CONFLICT DO NOTHING");
            jdbc.update(
                    "INSERT INTO catalogue.game_summary_translation(game_id,fingerprint) VALUES(?,catalogue.spanish_source_fingerprint('Featured original source.'))",
                    game);
            var translated =
                    get(
                            "/api/v1/featured-releases?month=2026-09",
                            "If-None-Match",
                            fallback.headers().firstValue("ETag").orElseThrow());
            OPENAPI.assertJsonResponse(translated, 200, "FeaturedReleases");
            var summary = json(translated).path("items").get(0).path("summary");
            assertThat(summary.path("text").asString()).isEqualTo("Resumen destacado en español.");
            assertThat(summary.path("language").asString()).isEqualTo("es");
            assertThat(summary.path("provenance").path("sourceName").asString()).isEqualTo("IGDB");
            assertThat(summary.path("translation").path("current").asBoolean()).isTrue();
            jdbc.update(
                    "UPDATE catalogue.game_snapshot SET summary_text='Changed featured source.' WHERE game_id=?",
                    game);
            var stale = get("/api/v1/featured-releases?month=2026-09");
            OPENAPI.assertJsonResponse(stale, 200, "FeaturedReleases");
            var oldSummary = json(stale).path("items").get(0).path("summary");
            assertThat(oldSummary.path("text").asString())
                    .isEqualTo("Resumen destacado en español.");
            assertThat(oldSummary.path("translation").path("current").asBoolean()).isFalse();
            assertThat(stale.headers().firstValue("ETag"))
                    .isNotEqualTo(translated.headers().firstValue("ETag"));
            assertThat(stale.body())
                    .doesNotContain("OPUS", "CTranslate", "runtime_revision", "fingerprint");
        } finally {
            jdbc.update("DELETE FROM catalogue.game_summary_translation WHERE game_id=?", game);
            jdbc.update(
                    "DELETE FROM catalogue.content_translation WHERE fingerprint=catalogue.spanish_source_fingerprint('Featured original source.')");
            for (var genre : genreIds) {
                jdbc.update(
                        "DELETE FROM catalogue.game_genre WHERE game_id=? AND genre_id=?",
                        game,
                        genre);
                jdbc.update("DELETE FROM catalogue.genre WHERE genre_id=?", genre);
            }
            jdbc.update(
                    "UPDATE catalogue.game_snapshot SET summary_kind=?,summary_text=?,summary_language=?,summary_source_kind=?,summary_source_name=?,summary_source_entity_type=? WHERE game_id=?",
                    original.get("summary_kind"),
                    original.get("summary_text"),
                    original.get("summary_language"),
                    original.get("summary_source_kind"),
                    original.get("summary_source_name"),
                    original.get("summary_source_entity_type"),
                    game);
        }
    }

    @Test
    void presentsStoredProviderMediaAsApprovedCdnRenditionsWithAttribution() throws Exception {
        String wolverine = "30000000-0000-4000-8000-00000000000c";
        String insert =
                "INSERT INTO catalogue.game_featured_media (game_id, media_role, media_kind,"
                        + " image_reference, width, height, transparent, source_name, source_url,"
                        + " observed_at) VALUES (CAST(? AS uuid), ?, ?, ?, ?, ?, ?, 'IGDB',"
                        + " 'https://www.igdb.com/games/wolverine', now())";
        try {
            jdbc.update(insert, wolverine, "image", "artwork", "arwolverine", 2560, 1440, false);
            jdbc.update(insert, wolverine, "logo", "logo", "lowolverine", 900, 320, true);

            HttpResponse<String> september = get("/api/v1/featured-releases?month=2026-09");
            OPENAPI.assertJsonResponse(september, 200, "FeaturedReleases");
            JsonNode item = OBJECT_MAPPER.readTree(september.body()).path("items").get(0);

            JsonNode image = item.path("featuredImage");
            assertThat(image.path("kind").stringValue()).isEqualTo("artwork");
            assertThat(image.path("presentation").stringValue()).isEqualTo("fill");
            assertThat(image.path("url").stringValue())
                    .isEqualTo(
                            "https://images.igdb.com/igdb/image/upload/t_1080p/arwolverine.webp");
            assertThat(image.path("compactUrl").stringValue())
                    .isEqualTo("https://images.igdb.com/igdb/image/upload/t_720p/arwolverine.webp");
            assertThat(image.path("alternativeText").stringValue())
                    .isEqualTo("Arte de Marvel's Wolverine");
            assertThat(image.path("attribution").path("sourceUrl").stringValue())
                    .isEqualTo("https://www.igdb.com/games/wolverine");
            JsonNode logo = item.path("logo");
            assertThat(logo.path("url").stringValue())
                    .isEqualTo("https://images.igdb.com/igdb/image/upload/t_720p/lowolverine.png");
            assertThat(logo.path("alternativeText").stringValue()).isEqualTo("Marvel's Wolverine");
            assertThat(
                            meterRegistry
                                    .find("catalogue.featured.selection")
                                    .tags("status", "ranked", "lead_image", "artwork")
                                    .counter())
                    .isNotNull();
        } finally {
            jdbc.update(
                    "DELETE FROM catalogue.game_featured_media WHERE game_id = CAST(? AS uuid)",
                    wolverine);
        }
    }

    @Test
    void rejectsMalformedMonthsAndUnknownParametersWithStableProblems() throws Exception {
        // A well-formed month outside the navigation bounds fails the same filter validation.
        for (String month :
                List.of(
                        "2026-13",
                        "0000-01",
                        "2026-1",
                        "26-10",
                        "",
                        "2026-10-01",
                        "2025-09",
                        "2027-02",
                        "2019-03")) {
            HttpResponse<String> response = get("/api/v1/featured-releases?month=" + month);
            assertProblem(response, 422, "FILTER_INVALID");
            assertThat(
                            OBJECT_MAPPER
                                    .readTree(response.body())
                                    .path("violations")
                                    .get(0)
                                    .path("pointer")
                                    .stringValue())
                    .isEqualTo("/query/month");
        }
        assertProblem(
                get("/api/v1/featured-releases?month=2026-10&month=2026-11"),
                422,
                "FILTER_INVALID");
        assertProblem(
                get("/api/v1/featured-releases?view=featured"), 422, "REQUEST_PARAMETER_UNKNOWN");
    }

    @Test
    void rejectsMalformedWeeksAndConflictingGranularitiesWithStableProblems() throws Exception {
        // 2025 has 52 ISO weeks, so its week 53 does not exist.
        for (String week :
                List.of("2026-W54", "2026-W00", "2026-W5", "2026W33", "2026-33", "", "2025-W53")) {
            assertPointer(get("/api/v1/featured-releases?week=" + week), "/query/week");
        }
        assertPointer(get("/api/v1/featured-releases?week=2026-W33&month=2026-08"), "/query/week");
        assertPointer(
                get("/api/v1/featured-releases?granularity=month&week=2026-W33"), "/query/week");
        assertPointer(
                get("/api/v1/featured-releases?granularity=week&month=2026-08"), "/query/month");
        assertPointer(get("/api/v1/featured-releases?granularity=day"), "/query/granularity");
        assertProblem(
                get("/api/v1/featured-releases?week=2026-W33&week=2026-W34"),
                422,
                "FILTER_INVALID");
    }

    @Test
    void measuresOnlyBoundedSelectionDimensions() throws Exception {
        get("/api/v1/featured-releases?month=2026-09");
        get("/api/v1/featured-releases?granularity=week");

        Counter ranked =
                meterRegistry
                        .find("catalogue.featured.selection")
                        .tags(
                                "status",
                                "ranked",
                                "freshness",
                                "fresh",
                                "granularity",
                                "month",
                                "period",
                                "requested")
                        .counter();
        assertThat(ranked).isNotNull();
        assertThat(ranked.count()).isPositive();
        Counter currentWeek =
                meterRegistry
                        .find("catalogue.featured.selection")
                        .tags("granularity", "week", "period", "current")
                        .counter();
        assertThat(currentWeek).isNotNull();
        assertThat(currentWeek.count()).isPositive();
        meterRegistry
                .find("catalogue.featured.selection")
                .meters()
                .forEach(
                        meter ->
                                assertThat(meter.getId().getTags())
                                        .extracting(tag -> tag.getKey())
                                        .containsExactlyInAnyOrder(
                                                "status",
                                                "freshness",
                                                "granularity",
                                                "period",
                                                "lead_image"));
    }

    private void assertPointer(HttpResponse<String> response, String pointer) {
        assertProblem(response, 422, "FILTER_INVALID");
        assertThat(
                        OBJECT_MAPPER
                                .readTree(response.body())
                                .path("violations")
                                .get(0)
                                .path("pointer")
                                .stringValue())
                .isEqualTo(pointer);
    }

    private void assertProblem(HttpResponse<String> response, int status, String code) {
        JsonNode body = OBJECT_MAPPER.readTree(response.body());
        OPENAPI.assertJsonResponse(response, status, "Problem");
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(body.path("code").stringValue()).isEqualTo(code);
        assertThat(body.path("violations")).hasSize(1);
    }

    private JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(200);
        return OBJECT_MAPPER.readTree(response.body());
    }

    private static List<String> ids(JsonNode array, String key) {
        List<String> result = new ArrayList<>();
        array.forEach(node -> result.add(node.path(key).stringValue()));
        return result;
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        storedAttention.reconcile();
        return get(path, null, null);
    }

    private HttpResponse<String> get(String path, String header, String value)
            throws IOException, InterruptedException {
        HttpRequest.Builder request =
                HttpRequest.newBuilder()
                        .uri(URI.create("http://localhost:%d%s".formatted(port, path)))
                        .header("Accept", "application/json")
                        .GET();
        if (header != null) {
            request.header(header, value);
        }
        return HttpClient.newHttpClient()
                .send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfiguration {
        @Bean
        @Primary
        Clock fixedApplicationClock() {
            return Clock.fixed(Instant.parse("2026-08-13T10:00:00Z"), ZoneId.of("Europe/Madrid"));
        }
    }
}
