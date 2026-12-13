package com.videogameplatform.api.delivery.ratings;

import static com.videogameplatform.test.RegisteredOidcSession.oidcSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.videogameplatform.api.delivery.OpenApiResponseContract;
import com.videogameplatform.catalogue.application.releases.port.ExternalPlayerScoresReadPort;
import com.videogameplatform.identity.domain.UserId;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "management.server.port=0")
@AutoConfigureMockMvc
// The private-dev log encoder: failure and completion events must survive ECS rendering.
@ActiveProfiles("structured")
@ExtendWith(OutputCaptureExtension.class)
@Import(PersonalRatingApiIntegrationTest.FixedClock.class)
@Execution(ExecutionMode.SAME_THREAD)
class PersonalRatingApiIntegrationTest {
    private static final String DATABASE =
            PostgreSqlTestDatabase.isolatedDatabaseName("personal_rating_api");
    private static final String ISSUER = "https://identity.example/realms/test";
    private static final String ALICE = "alice-subject";
    private static final String BOB = "bob-subject";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CORRELATION_HEADER = "X-Correlation-ID";
    private static final String COMPLETION_LOGGER =
            "com.videogameplatform.platform.observability.CorrelationIdFilter";
    private static final String FAILURE_LOGGER =
            "com.videogameplatform.api.delivery.ApiExceptionHandler";
    private static final OpenApiResponseContract GET_CONTRACT =
            OpenApiResponseContract.load("/me/ratings/{gameId}");
    private static final OpenApiResponseContract PUT_CONTRACT =
            OpenApiResponseContract.load("/me/ratings/{gameId}", "put");
    private static final OpenApiResponseContract DELETE_CONTRACT =
            OpenApiResponseContract.load("/me/ratings/{gameId}", "delete");
    private static final OpenApiResponseContract GAME_CONTRACT =
            OpenApiResponseContract.load("/games/{gameId}");
    private static final String PS5 = "10000000-0000-4000-8000-000000000001";
    private static final String SWITCH_2 = "10000000-0000-4000-8000-000000000002";
    private static final String XBOX = "10000000-0000-4000-8000-000000000004";

    @Autowired MockMvc mockMvc;
    private JdbcTemplate admin;
    private UUID game;

    @BeforeAll
    @AfterAll
    static void resetLoggingInitialization() {
        // Let Spring Boot configure Logback for this test's structured profile.
        LoggingSystem.get(PersonalRatingApiIntegrationTest.class.getClassLoader()).cleanUp();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSqlTestDatabase.configureSpringDatabase(registry, DATABASE, true);
    }

    @BeforeEach
    void createEligibleGame() {
        admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(DATABASE),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        admin.update("DELETE FROM ratings.rating");
        admin.update("DELETE FROM ratings.platform_label");
        // The projection follows the ratings it summarizes, removed here behind the store's back.
        admin.update("DELETE FROM catalogue.game_community_score");
        game = UUID.randomUUID();
        admin.update("INSERT INTO catalogue.game(game_id, created_at) VALUES (?, now())", game);
        admin.update(
                """
                INSERT INTO catalogue.game_snapshot(
                    publication_id, game_id, canonical_title, slug, cover_reference,
                    cover_source, cover_usage_mode, cover_alternative_text, cover_usage_status)
                SELECT publication_id, ?, 'Rated game', ?, '/assets/covers/fallback.svg',
                    'Product', 'product_owned', 'Cover unavailable', 'approved'
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                game,
                "rated-game-" + game);
        UUID release = UUID.randomUUID();
        admin.update(
                "INSERT INTO catalogue.game_release(release_id, game_id, created_at) VALUES (?, ?, now())",
                release,
                game);
        admin.update(
                """
                INSERT INTO catalogue.release_snapshot(
                    publication_id, release_id, game_id, platform_id, region_id,
                    date_precision, exact_date, release_status, source_kind, source_name,
                    source_entity_type, last_synchronized_at, last_verified_at,
                    verification_level, review_status)
                SELECT publication_id, ?, ?, '10000000-0000-4000-8000-000000000001',
                    '20000000-0000-4000-8000-000000000002', 'day', date '2026-08-13',
                    'released', 'official_source', 'Publisher', 'release', now(), now(),
                    'verified', 'not_required'
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                release,
                game);
    }

    @Test
    void scoredPlatformsCastOneVoteAndPublishSeparatePlatformReadings() throws Exception {
        release(SWITCH_2);
        MvcResult alice =
                write(
                                ALICE,
                                "{\"platforms\":[{\"platformId\":\"%s\",\"value\":9},{\"platformId\":\"%s\",\"value\":8}]}"
                                        .formatted(PS5, SWITCH_2),
                                null)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.personalRating.mode").value("platforms"))
                        .andExpect(jsonPath("$.personalRating.value").isEmpty())
                        .andExpect(jsonPath("$.personalRating.contribution").value(8.5))
                        .andExpect(
                                jsonPath("$.personalRating.platforms[0].platform.name")
                                        .value("Nintendo Switch 2"))
                        .andExpect(jsonPath("$.personalRating.platforms[0].value").value(8))
                        .andExpect(
                                jsonPath("$.personalRating.platforms[1].platform.platformId")
                                        .value(PS5))
                        .andReturn();
        PUT_CONTRACT.assertJsonResponse(alice.getResponse(), 201, "RatingWriteResult");

        MvcResult bob =
                write(BOB, "{\"value\":9}", null)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.personalRating.mode").value("direct"))
                        .andExpect(jsonPath("$.personalRating.contribution").value(9.0))
                        .andExpect(jsonPath("$.personalRating.platforms.length()").value(0))
                        // (8.5 + 9) / 2 voters, never (9 + 8 + 9) / 3 platform scores.
                        .andExpect(jsonPath("$.ratingStatistics.count").value(2))
                        .andExpect(jsonPath("$.ratingStatistics.mean").value(8.8))
                        .andExpect(jsonPath("$.ratingStatistics.distribution['9']").value(2))
                        .andExpect(jsonPath("$.ratingStatistics.platforms.length()").value(2))
                        .andReturn();
        PUT_CONTRACT.assertJsonResponse(bob.getResponse(), 201, "RatingWriteResult");

        MvcResult details =
                mockMvc.perform(get("/api/v1/games/" + game).accept(MediaType.APPLICATION_JSON))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.ratingStatistics.count").value(2))
                        .andExpect(
                                jsonPath("$.ratingStatistics.platforms[0].platform.name")
                                        .value("Nintendo Switch 2"))
                        .andExpect(jsonPath("$.ratingStatistics.platforms[0].mean").value(8.0))
                        .andExpect(jsonPath("$.ratingStatistics.platforms[0].count").value(1))
                        .andExpect(jsonPath("$.ratingStatistics.platforms[1].mean").value(9.0))
                        .andReturn();
        GAME_CONTRACT.assertJsonResponse(details.getResponse(), 200, "GameDetails");
        assertThat(
                        admin.queryForObject(
                                "SELECT rating_count FROM catalogue.game_community_score WHERE game_id = ?",
                                Integer.class,
                                game))
                .isEqualTo(2);
    }

    @Test
    void transitionsBetweenDirectAndPlatformScoresAreExplicitAndKeepPlayedPlatforms()
            throws Exception {
        String tag =
                write(
                                ALICE,
                                "{\"value\":7,\"platforms\":[{\"platformId\":\"%s\"}]}"
                                        .formatted(PS5),
                                null)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.personalRating.mode").value("direct"))
                        .andExpect(jsonPath("$.personalRating.platforms[0].value").isEmpty())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.ETAG);

        // A command with only a value, as every client before #359 sent, keeps saved platforms.
        tag =
                write(ALICE, "{\"value\":9}", tag)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.personalRating.value").value(9))
                        .andExpect(
                                jsonPath("$.personalRating.platforms[0].platform.platformId")
                                        .value(PS5))
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.ETAG);
        tag =
                write(
                                ALICE,
                                "{\"platforms\":[{\"platformId\":\"%s\",\"value\":6}]}"
                                        .formatted(PS5),
                                tag)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.personalRating.mode").value("platforms"))
                        .andExpect(jsonPath("$.personalRating.value").isEmpty())
                        .andExpect(jsonPath("$.personalRating.contribution").value(6.0))
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.ETAG);

        // A direct value never silently replaces platform scores, and removing the last one needs
        // a direct value in the same command.
        write(ALICE, "{\"value\":5}", tag)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RATING_SCORE_SOURCE_INVALID"))
                .andExpect(jsonPath("$.violations[0].pointer").value("/value"));
        write(ALICE, "{\"platforms\":[{\"platformId\":\"%s\"}]}".formatted(PS5), tag)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RATING_SCORE_SOURCE_INVALID"));
        assertThat(
                        admin.queryForObject(
                                "SELECT contribution FROM ratings.rating WHERE game_id = ?",
                                java.math.BigDecimal.class,
                                game))
                .isEqualByComparingTo("6");

        write(ALICE, "{\"value\":5,\"platforms\":[]}", tag)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personalRating.mode").value("direct"))
                .andExpect(jsonPath("$.personalRating.value").value(5))
                .andExpect(jsonPath("$.personalRating.platforms.length()").value(0))
                .andExpect(jsonPath("$.ratingStatistics.platforms.length()").value(0));
        assertThat(
                        admin.queryForObject(
                                "SELECT count(*) FROM ratings.rating_platform", Integer.class))
                .isZero();
    }

    @Test
    void rejectsUnsupportedRepeatedAndOutOfRangePlatformsWithoutChangingState() throws Exception {
        write(ALICE, "{\"value\":7,\"platforms\":[{\"platformId\":\"%s\"}]}".formatted(XBOX), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PLATFORM_NOT_SUPPORTED"))
                .andExpect(jsonPath("$.violations[0].pointer").value("/platforms/0/platformId"));
        write(
                        ALICE,
                        "{\"platforms\":[{\"platformId\":\"%s\",\"value\":9},{\"platformId\":\"%s\",\"value\":7}]}"
                                .formatted(PS5, PS5),
                        null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RATING_PLATFORMS_INVALID"));
        write(
                        ALICE,
                        "{\"platforms\":[{\"platformId\":\"%s\",\"value\":9},{\"platformId\":\"%s\",\"value\":11}]}"
                                .formatted(PS5, SWITCH_2),
                        null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RATING_VALUE_INVALID"))
                .andExpect(jsonPath("$.violations[0].pointer").value("/platforms/1/value"));
        String fiftyOne =
                java.util.stream.IntStream.range(0, 51)
                        .mapToObj(index -> "{\"platformId\":\"p" + index + "\"}")
                        .collect(java.util.stream.Collectors.joining(","));
        write(ALICE, "{\"value\":7,\"platforms\":[" + fiftyOne + "]}", null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RATING_PLATFORMS_INVALID"));
        write(
                        ALICE,
                        "{\"value\":7,\"platforms\":[{\"platformId\":\"%s\",\"score\":1}]}"
                                .formatted(PS5),
                        null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REQUEST_PROPERTY_UNKNOWN"));
        assertThat(admin.queryForObject("SELECT count(*) FROM ratings.rating", Integer.class))
                .isZero();
        assertThat(
                        admin.queryForObject(
                                "SELECT count(*) FROM ratings.platform_label", Integer.class))
                .isZero();
    }

    @Test
    void aSavedPlatformOutlivesItsReleaseWhileANewOneNeedsCurrentEvidence() throws Exception {
        UUID switchRelease = release(SWITCH_2);
        String tag =
                write(
                                ALICE,
                                "{\"platforms\":[{\"platformId\":\"%s\",\"value\":8},{\"platformId\":\"%s\"}]}"
                                        .formatted(SWITCH_2, PS5),
                                null)
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.ETAG);
        admin.update("DELETE FROM catalogue.release_snapshot WHERE release_id = ?", switchRelease);

        tag =
                write(
                                ALICE,
                                "{\"platforms\":[{\"platformId\":\"%s\",\"value\":6},{\"platformId\":\"%s\",\"value\":10}]}"
                                        .formatted(SWITCH_2, PS5),
                                tag)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.personalRating.contribution").value(8.0))
                        .andExpect(
                                jsonPath("$.personalRating.platforms[0].platform.name")
                                        .value("Nintendo Switch 2"))
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.ETAG);
        tag =
                write(
                                ALICE,
                                "{\"platforms\":[{\"platformId\":\"%s\",\"value\":10}]}"
                                        .formatted(PS5),
                                tag)
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.ETAG);
        // Once removed from the rating, the platform needs a current release again.
        write(
                        ALICE,
                        "{\"platforms\":[{\"platformId\":\"%s\",\"value\":10},{\"platformId\":\"%s\",\"value\":6}]}"
                                .formatted(PS5, SWITCH_2),
                        tag)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PLATFORM_NOT_SUPPORTED"))
                .andExpect(jsonPath("$.violations[0].pointer").value("/platforms/1/platformId"));

        mockMvc.perform(
                        delete(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, tag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ratingStatistics.platforms.length()").value(0));
        assertThat(
                        admin.queryForObject(
                                "SELECT count(*) FROM ratings.rating_platform", Integer.class))
                .isZero();
    }

    @Test
    void createAndReadReturnTheSameStrongOpaqueValidatorAndServerDerivedOwner() throws Exception {
        MvcResult create = create(ALICE, 9);
        MockHttpServletResponse created = create.getResponse();
        PUT_CONTRACT.assertJsonResponse(created, 201, "RatingWriteResult");
        assertThat(created.getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/v1/me/ratings/" + game);
        assertThat(created.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        String entityTag = created.getHeader(HttpHeaders.ETAG);
        assertThat(entityTag).matches("^\"[0-9a-f-]{36}\"$");
        JsonNode createdBody = JSON.readTree(created.getContentAsString());
        assertThat(createdBody.path("personalRating").path("entityTag").stringValue())
                .isEqualTo(entityTag);
        assertThat(createdBody.path("ratingStatistics").path("count").intValue()).isEqualTo(1);

        MvcResult read =
                mockMvc.perform(get(path()).with(login(ALICE)).accept(MediaType.APPLICATION_JSON))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.ETAG, entityTag))
                        .andReturn();
        GET_CONTRACT.assertJsonResponse(read.getResponse(), 200, "PersonalRating");
        assertThat(
                        JSON.readTree(read.getResponse().getContentAsString())
                                .path("entityTag")
                                .stringValue())
                .isEqualTo(entityTag);

        UUID expectedOwner = UUID.fromString(UserId.fromIssuerAndSubject(ISSUER, ALICE).value());
        assertThat(
                        admin.queryForObject(
                                "SELECT user_id FROM ratings.rating WHERE game_id = ?",
                                UUID.class,
                                game))
                .isEqualTo(expectedOwner);
    }

    @Test
    void createAndUpdateHonorExclusiveIntentPreconditionsAndPreserveTheWinner() throws Exception {
        String createdTag = create(ALICE, 6).getResponse().getHeader(HttpHeaders.ETAG);

        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7}"))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .header(HttpHeaders.IF_MATCH, createdTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7}"))
                .andExpect(status().isPreconditionRequired());
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7}"))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("RATING_ALREADY_EXISTS"));

        MvcResult update = update(ALICE, 8, createdTag);
        PUT_CONTRACT.assertJsonResponse(update.getResponse(), 200, "RatingWriteResult");
        String winningTag = update.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(winningTag).isNotEqualTo(createdTag);

        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, createdTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":2}"))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("RATING_WRITE_CONFLICT"));
        assertThat(
                        admin.queryForObject(
                                "SELECT value FROM ratings.rating WHERE game_id = ?",
                                Integer.class,
                                game))
                .isEqualTo(8);
    }

    @Test
    void createAndUpdateReevaluateEligibilityButDeleteDoesNot() throws Exception {
        admin.update(
                "UPDATE catalogue.release_snapshot SET exact_date = date '2026-08-14' WHERE game_id = ?",
                game);
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RATING_NOT_ELIGIBLE"))
                .andExpect(jsonPath("$.eligibilityReason").value("RELEASE_NOT_OCCURRED"));

        admin.update(
                "UPDATE catalogue.release_snapshot SET exact_date = date '2026-08-13' WHERE game_id = ?",
                game);
        String tag = create(ALICE, 7).getResponse().getHeader(HttpHeaders.ETAG);
        admin.update(
                "UPDATE catalogue.release_snapshot SET exact_date = date '2026-08-14' WHERE game_id = ?",
                game);

        MvcResult deleted =
                mockMvc.perform(
                                delete(path())
                                        .with(login(ALICE))
                                        .with(csrf().asHeader())
                                        .header(HttpHeaders.IF_MATCH, tag)
                                        .accept(MediaType.APPLICATION_JSON))
                        .andExpect(status().isOk())
                        .andReturn();
        DELETE_CONTRACT.assertJsonResponse(deleted.getResponse(), 200, "RatingDeleteResult");
        JsonNode body = JSON.readTree(deleted.getResponse().getContentAsString());
        assertThat(body.path("personalRating").isNull()).isTrue();
        assertThat(body.path("ratingStatistics").path("count").intValue()).isZero();
    }

    @Test
    void ownershipMakesAnotherUsersStateIndistinguishableFromAbsence() throws Exception {
        String ownerTag = create(ALICE, 10).getResponse().getHeader(HttpHeaders.ETAG);

        mockMvc.perform(get(path()).with(login(BOB)).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RATING_NOT_FOUND"));
        mockMvc.perform(
                        put(path())
                                .with(login(BOB))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, ownerTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RATING_NOT_FOUND"));
        mockMvc.perform(
                        delete(path())
                                .with(login(BOB))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, ownerTag))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RATING_NOT_FOUND"));
        assertThat(
                        admin.queryForObject(
                                "SELECT value FROM ratings.rating WHERE game_id = ?",
                                Integer.class,
                                game))
                .isEqualTo(10);
    }

    @Test
    void rejectsUnauthenticatedAndNonCsrfOrCrossOriginMutationsBeforeApplicationWork(
            CapturedOutput output) throws Exception {
        mockMvc.perform(
                        get(path())
                                .accept(MediaType.APPLICATION_JSON)
                                .header(CORRELATION_HEADER, "rating-unauthenticated"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mockMvc.perform(
                        put(path())
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .header(CORRELATION_HEADER, "rating-csrf-missing")
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_VALIDATION_FAILED"));
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.ORIGIN, "https://attacker.example")
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_VALIDATION_FAILED"));
        assertThat(
                        admin.queryForObject(
                                "SELECT count(*) FROM ratings.rating WHERE game_id = ?",
                                Integer.class,
                                game))
                .isZero();

        // Rejected before MVC, yet each completion names its registered route and stable code.
        JsonNode unauthenticated = logEvent(output, COMPLETION_LOGGER, "rating-unauthenticated");
        assertThat(unauthenticated.path("log").path("level").stringValue()).isEqualTo("INFO");
        assertThat(unauthenticated.path("http").path("route").stringValue())
                .isEqualTo("/api/v1/me/ratings/{gameId}");
        assertThat(unauthenticated.path("http").path("status_code").asInt()).isEqualTo(401);
        assertThat(unauthenticated.path("error").path("code").stringValue())
                .isEqualTo("AUTHENTICATION_REQUIRED");
        assertThat(unauthenticated.path("message").stringValue())
                .contains("GET /api/v1/me/ratings/{gameId}", "401", "AUTHENTICATION_REQUIRED");
        JsonNode csrf = logEvent(output, COMPLETION_LOGGER, "rating-csrf-missing");
        assertThat(csrf.path("http").path("method").stringValue()).isEqualTo("PUT");
        assertThat(csrf.path("http").path("status_code").asInt()).isEqualTo(403);
        assertThat(csrf.path("error").path("code").stringValue())
                .isEqualTo("CSRF_VALIDATION_FAILED");
        assertThat(unauthenticated.toString() + csrf)
                .doesNotContain(game.toString(), ALICE, "SESSION", "XSRF");
    }

    @Test
    void validatesBodyAndStrongDeletePreconditionsAgainstTheReviewedErrors() throws Exception {
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":11}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RATING_VALUE_INVALID"));
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":7,\"userId\":\"attacker\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REQUEST_PROPERTY_UNKNOWN"));

        String tag = create(ALICE, 7).getResponse().getHeader(HttpHeaders.ETAG);
        String currentTag = update(ALICE, 8, tag).getResponse().getHeader(HttpHeaders.ETAG);
        mockMvc.perform(delete(path()).with(login(ALICE)).with(csrf().asHeader()))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
        mockMvc.perform(
                        delete(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, "W/" + tag))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_MALFORMED"))
                .andExpect(jsonPath("$.violations[0].pointer").value("/headers/If-Match"));
        mockMvc.perform(
                        put(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, tag.substring(1, tag.length() - 1))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"value\":8}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_MALFORMED"))
                .andExpect(jsonPath("$.violations[0].pointer").value("/headers/If-Match"));
        mockMvc.perform(
                        delete(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, tag))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("RATING_WRITE_CONFLICT"));
        mockMvc.perform(get(path()).with(login(ALICE)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, currentTag))
                .andExpect(jsonPath("$.value").value(8));
    }

    @Test
    void listingIsPrivateEmptyAndContainsOnlyThePrincipalsActiveRatings() throws Exception {
        mockMvc.perform(get("/api/v1/me/ratings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.page.totalItems").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
        String tag = create(BOB, 8).getResponse().getHeader(HttpHeaders.ETAG);
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("q", "Rated"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalItems").value(0));
        var response =
                mockMvc.perform(get("/api/v1/me/ratings").with(login(BOB)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.page.totalItems").value(1))
                        .andExpect(jsonPath("$.items[0].game.gameId").value(game.toString()))
                        .andExpect(jsonPath("$.items[0].game.canonicalTitle").value("Rated game"))
                        .andExpect(jsonPath("$.items[0].personalRating.value").value(8))
                        .andExpect(jsonPath("$.items[0].personalRating.entityTag").value(tag))
                        .andReturn();
        OpenApiResponseContract.load("/me/ratings")
                .assertJsonResponse(response.getResponse(), 200, "PersonalRatingPage");
        mockMvc.perform(
                        delete(path())
                                .with(login(BOB))
                                .with(csrf().asHeader())
                                .header("If-Match", tag))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/me/ratings").with(login(BOB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @MockitoSpyBean ExternalPlayerScoresReadPort externalScores;

    @Test
    void listingAddsOnlyThePagesOwnExternalPlayerScoresInOneBatch() throws Exception {
        create(ALICE, 7);
        UUID second = addListedGame("Second rated game", 4);
        UUID unrated = UUID.randomUUID();
        admin.update("INSERT INTO catalogue.game(game_id,created_at) VALUES (?,now())", unrated);
        externalScore(game, "87.5", 1L);
        externalScore(second, null, null);
        externalScore(unrated, "100", 50L);
        clearInvocations(externalScores);
        var response =
                mockMvc.perform(
                                get("/api/v1/me/ratings")
                                        .with(login(ALICE))
                                        .param("sort", "canonicalTitle")
                                        .param("direction", "desc"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.items.length()").value(2))
                        .andExpect(jsonPath("$.items[0].game.gameId").value(second.toString()))
                        .andExpect(jsonPath("$.items[0].externalScore").doesNotExist())
                        .andExpect(jsonPath("$.items[1].game.gameId").value(game.toString()))
                        .andExpect(jsonPath("$.items[1].personalRating.value").value(7))
                        .andExpect(jsonPath("$.items[1].ratingSummary.mean").value(7.0))
                        .andExpect(jsonPath("$.items[1].ratingSummary.count").value(1))
                        .andExpect(jsonPath("$.items[1].externalScore.source").value("igdb"))
                        .andExpect(jsonPath("$.items[1].externalScore.kind").value("player"))
                        .andExpect(jsonPath("$.items[1].externalScore.value").value(8.8))
                        .andExpect(jsonPath("$.items[1].externalScore.scale").value(10))
                        .andExpect(jsonPath("$.items[1].externalScore.count").value(1))
                        .andExpect(
                                jsonPath("$.items[1].externalScore.attribution.label")
                                        .value("Jugadores IGDB"))
                        .andExpect(
                                jsonPath("$.items[1].externalScore.attribution.sourceUrl")
                                        .value("https://www.igdb.com/games/rated-" + game))
                        .andReturn();
        OpenApiResponseContract.load("/me/ratings")
                .assertJsonResponse(response.getResponse(), 200, "PersonalRatingPage");
        // One batch for exactly the user-scoped page, never the unrated Game's score.
        verify(externalScores, times(1)).read(anySet());
        verify(externalScores).read(Set.of(game.toString(), second.toString()));
        mockMvc.perform(get("/api/v1/me/ratings").with(login(BOB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    private void externalScore(UUID target, String score, Long count) {
        admin.update(
                """
                INSERT INTO catalogue.game_external_score(game_id, source_name, score_kind, score,
                    score_count, source_url, observed_at, changed_at)
                VALUES (?, 'IGDB', 'player', ?::numeric, ?, ?, now(), now())
                """,
                target,
                score,
                count,
                "https://www.igdb.com/games/rated-" + target);
    }

    @Autowired com.videogameplatform.ratings.adapter.persistence.CommunityScoreBackfill backfill;

    @Test
    void projectsEveryRatingWriteIntoTheCatalogueScoreTheReleaseOrderReads() throws Exception {
        String aliceTag = create(ALICE, 6).getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(projectedScore()).containsExactly("6.0", "6.000000000000000000", "1");
        String bobTag = create(BOB, 9).getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(projectedScore()).containsExactly("7.5", "7.500000000000000000", "2");
        update(ALICE, 7, aliceTag);
        assertThat(projectedScore()).containsExactly("8.0", "8.000000000000000000", "2");

        // The rated game leads the rating order of its day; an unrated game never counts as zero.
        var page =
                JSON.readTree(
                        mockMvc.perform(
                                        get(
                                                "/api/v1/releases?from=2026-08-13&to=2026-08-13&sort=rating"))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        assertThat(page.path("items").get(0).path("gameId").stringValue())
                .isEqualTo(game.toString());

        mockMvc.perform(
                        delete(path())
                                .with(login(BOB))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, bobTag))
                .andExpect(status().isOk());
        assertThat(projectedScore()).containsExactly("7.0", "7.000000000000000000", "1");
        String currentAlice =
                admin.queryForObject(
                        "SELECT version_token::text FROM ratings.rating WHERE game_id = ?",
                        String.class,
                        game);
        mockMvc.perform(
                        delete(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, "\"" + currentAlice + "\""))
                .andExpect(status().isOk());
        // Without ratings the game has no score, never a zero one.
        assertThat(projectedScore()).isEmpty();
    }

    @Test
    void backfillsOnlyGamesRatedBeforeTheProjectionExisted() throws Exception {
        create(ALICE, 8);
        // A rating stored before the projection existed: no write ever projected it.
        admin.update(
                "INSERT INTO ratings.rating(user_id, game_id, value) VALUES (?, ?, 4)",
                UUID.randomUUID(),
                game);
        admin.update("DELETE FROM catalogue.game_community_score WHERE game_id = ?", game);

        backfill.run(null);
        assertThat(projectedScore()).containsExactly("6.0", "6.000000000000000000", "2");

        // A projected game is left as its writes keep it, so a later startup only reads batches.
        admin.update(
                "UPDATE catalogue.game_community_score SET rating_count = 99 WHERE game_id = ?",
                game);
        backfill.run(null);
        assertThat(projectedScore()).containsExactly("6.0", "6.000000000000000000", "99");

        // A row projected before TOPómetro has no unrounded mean, so it is projected again.
        admin.update(
                "UPDATE catalogue.game_community_score SET exact_mean = NULL WHERE game_id = ?",
                game);
        backfill.run(null);
        assertThat(projectedScore()).containsExactly("6.0", "6.000000000000000000", "2");
    }

    @Test
    void projectsTheUnroundedMeanThatRanksGamesShowingTheSameDecimal() throws Exception {
        create(ALICE, 8);
        create(BOB, 8);
        admin.update(
                "INSERT INTO ratings.rating(user_id, game_id, value) VALUES (?, ?, 9)",
                UUID.randomUUID(),
                game);
        admin.update("DELETE FROM catalogue.game_community_score WHERE game_id = ?", game);
        backfill.run(null);

        // Two eights and a nine show 8.3 and rank by 8.333…, not by the rounded value.
        assertThat(projectedScore()).containsExactly("8.3", "8.333333333333333333", "3");
    }

    private java.util.List<String> projectedScore() {
        return admin
                .query(
                        "SELECT mean::text, exact_mean::text, rating_count::text FROM catalogue.game_community_score WHERE game_id = ?",
                        (row, index) ->
                                java.util.List.of(
                                        row.getString(1), row.getString(2), row.getString(3)),
                        game)
                .stream()
                .flatMap(java.util.List::stream)
                .toList();
    }

    @Autowired RatingApiMapper mapper;

    @Test
    void servesTwoLocalizedGenresAndCompactCommunityWithoutChangingOwnerScopedDiscovery()
            throws Exception {
        // Public discovery also contains other methods' fixtures, unlike owner-scoped ratings.
        UUID otherGame = addListedGame("Rated competitor", 8);
        admin.update("DELETE FROM ratings.rating WHERE game_id=?", otherGame);
        UUID discoveryPlatform = UUID.randomUUID();
        admin.update(
                "INSERT INTO catalogue.platform(platform_id,code,display_name) VALUES (?,?,?)",
                discoveryPlatform,
                "genre-discovery-" + discoveryPlatform,
                "Genre discovery");
        admin.update(
                "UPDATE catalogue.release_snapshot SET platform_id=? WHERE game_id=?",
                discoveryPlatform,
                game);
        admin.update(
                "UPDATE catalogue.game_snapshot SET canonical_title=? WHERE game_id=?",
                "Rated game " + game,
                game);
        var codes = List.of("test-a-" + game, "test-b-" + game, "test-c-" + game);
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        for (int index = 0; index < 3; index++) {
            admin.update(
                    "INSERT INTO catalogue.genre(genre_id,code,display_name) VALUES (?,?,?)",
                    ids.get(index),
                    codes.get(index),
                    List.of("Acción", "Rol", "Zeta").get(index));
            admin.update(
                    "INSERT INTO catalogue.game_genre(game_id,genre_id) VALUES (?,?)",
                    game,
                    ids.get(index));
        }
        create(ALICE, 6);
        create(BOB, 10);
        var response =
                mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.page.totalItems").value(1))
                        .andExpect(jsonPath("$.items[0].personalRating.value").value(6))
                        .andExpect(jsonPath("$.items[0].game.genres.length()").value(2))
                        .andExpect(jsonPath("$.items[0].game.genres[0].name").value("Acción"))
                        .andExpect(jsonPath("$.items[0].game.genres[1].name").value("Rol"))
                        .andExpect(jsonPath("$.items[0].ratingSummary.mean").value(8.0))
                        .andExpect(jsonPath("$.items[0].ratingSummary.count").value(2))
                        .andExpect(jsonPath("$.items[0].ratingSummary.distribution").doesNotExist())
                        .andExpect(jsonPath("$.items[0].game.releases").doesNotExist())
                        .andExpect(jsonPath("$.items[0].game.summary").doesNotExist())
                        .andReturn();
        OpenApiResponseContract.load("/me/ratings")
                .assertJsonResponse(response.getResponse(), 200, "PersonalRatingPage");
        UUID upcoming = UUID.randomUUID();
        admin.update(
                "INSERT INTO catalogue.game_release(release_id,game_id,created_at) VALUES (?,?,now())",
                upcoming,
                game);
        admin.update(
                """
            INSERT INTO catalogue.release_snapshot(publication_id,release_id,game_id,platform_id,region_id,date_precision,exact_date,release_status,source_kind,source_name,source_entity_type,last_synchronized_at,verification_level,review_status)
            SELECT publication_id,?,game_id,platform_id,region_id,'day',date '2026-08-14','announced',source_kind,source_name,source_entity_type,now(),verification_level,review_status
            FROM catalogue.release_snapshot WHERE game_id=? LIMIT 1
            """,
                upcoming,
                game);
        for (String url :
                List.of(
                        "/api/v1/releases?from=2026-08-13&to=2026-08-13&platformIds="
                                + discoveryPlatform,
                        "/api/v1/releases?from=2026-08-14&to=2026-08-14&platformIds="
                                + discoveryPlatform,
                        "/api/v1/games?q=" + game)) {
            var publicResponse =
                    mockMvc.perform(get(url))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.page.totalItems").value(1))
                            .andReturn()
                            .getResponse();
            OpenApiResponseContract.load(url.contains("releases") ? "/releases" : "/games")
                    .assertJsonResponse(
                            publicResponse,
                            200,
                            url.contains("releases") ? "ReleasePage" : "GameSearchPage");
            var body = JSON.readTree(publicResponse.getContentAsString());
            var item =
                    java.util.stream.StreamSupport.stream(body.path("items").spliterator(), false)
                            .filter(row -> row.path("gameId").stringValue().equals(game.toString()))
                            .findFirst()
                            .orElseThrow();
            assertThat(item.path("genres")).hasSize(2);
            assertThat(item.path("genres").get(0).path("name").stringValue()).isEqualTo("Acción");
            for (String absent : List.of("summary", "developers", "publishers", "gameModes"))
                assertThat(item.has(absent)).isFalse();
        }
        // Existing links need not be re-acquired or resolved per game when a label is localized.
        var staleListing = games.getListing(game.toString());
        admin.update(
                "UPDATE catalogue.genre SET source_label='Adventure',label_origin='source' WHERE genre_id=?",
                ids.get(2));
        String fingerprint =
                admin.queryForObject(
                        "SELECT catalogue.spanish_source_fingerprint('Adventure')", String.class);
        admin.update(
                "INSERT INTO catalogue.content_translation(fingerprint,source_text,translated_text,runtime_revision,translated_at) VALUES (?,'Adventure','Aventura','fixture',now()) ON CONFLICT(fingerprint) DO NOTHING",
                fingerprint);
        var localization =
                new com.videogameplatform.catalogue.adapter.persistence.localization
                        .JdbcLocalizationStore(
                        new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(
                                dataSource),
                        new org.springframework.transaction.support.TransactionTemplate(
                                transactionManager),
                        term ->
                                events.publishEvent(
                                        new com.videogameplatform.catalogue.application.details
                                                .GenreLabelChanged(term)));
        assertThat(
                        localization.publish(
                                new com.videogameplatform.catalogue.application.localization.port
                                        .LocalizationStore.Target(
                                        com.videogameplatform.catalogue.application.localization
                                                .port.LocalizationStore.Kind.GENRE,
                                        ids.get(2),
                                        "Adventure",
                                        fingerprint,
                                        false)))
                .isTrue();
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)))
                .andExpect(jsonPath("$.items[0].game.genres[1].name").value("Aventura"));
        // A rebuild that read its listing before publication cannot overwrite the newer label.
        new com.videogameplatform.ratings.adapter.persistence.JdbcGameListingProjection(
                        new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(
                                dataSource),
                        new org.springframework.transaction.support.TransactionTemplate(
                                transactionManager),
                        ignored -> staleListing)
                .refresh(game.toString());
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)))
                .andExpect(jsonPath("$.items[0].game.genres[1].name").value("Aventura"));
        admin.update(
                "UPDATE ratings.game_listing SET genres_projected=false WHERE game_id=?", game);
        admin.update("DELETE FROM ratings.game_listing_genre WHERE game_id=?", game);
        projection.run(new org.springframework.boot.DefaultApplicationArguments());
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)))
                .andExpect(jsonPath("$.items[0].game.genres.length()").value(2));
    }

    @Test
    void collectionEnrichmentUsesThreeQueriesForAPageRatherThanOneLookupPerGame() throws Exception {
        create(ALICE, 7);
        for (int index = 0; index < 4; index++) addListedGame("Additional rated game " + index, 6);
        var jdbc =
                org.mockito.Mockito.spy(
                        new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(
                                dataSource));
        var transaction =
                new org.springframework.transaction.support.TransactionTemplate(
                        new org.springframework.jdbc.support.JdbcTransactionManager(dataSource));
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var adapter =
                new com.videogameplatform.ratings.adapter.persistence
                        .JdbcPersonalRatingsReadAdapter(jdbc, transaction);
        var page =
                adapter.read(
                        UserId.fromIssuerAndSubject(ISSUER, ALICE).value(),
                        new com.videogameplatform.ratings.application.port.PersonalRatingsReadPort
                                .Criteria(
                                List.of(),
                                com.videogameplatform.ratings.application.port
                                        .PersonalRatingsReadPort.Sort.UPDATED,
                                true,
                                1,
                                10));
        assertThat(page.items()).hasSize(5);
        assertThat(page.items()).allSatisfy(item -> assertThat(item.ratingSummary()).isPresent());
        // Played platforms, genres and community summaries: one bounded query each.
        org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.times(3))
                .query(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.<String, Object>anyMap(),
                        org.mockito.ArgumentMatchers.any(
                                org.springframework.jdbc.core.RowCallbackHandler.class));
    }

    @Test
    void isolatedAggregateFailurePreservesThePrivatePageAndRecoversItsTransaction()
            throws Exception {
        create(ALICE, 7);
        var jdbc =
                org.mockito.Mockito.spy(
                        new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(
                                dataSource));
        org.mockito.Mockito.doAnswer(
                        invocation -> {
                            jdbc.getJdbcTemplate().execute("SELECT 1/0");
                            return null;
                        })
                .when(jdbc)
                .query(
                        org.mockito.ArgumentMatchers.contains("unnest(CAST(:gameIds AS uuid[]))"),
                        org.mockito.ArgumentMatchers.<String, Object>anyMap(),
                        org.mockito.ArgumentMatchers.any(
                                org.springframework.jdbc.core.RowCallbackHandler.class));
        var transaction =
                new org.springframework.transaction.support.TransactionTemplate(
                        new org.springframework.jdbc.support.JdbcTransactionManager(dataSource));
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(
                org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var adapter =
                new com.videogameplatform.ratings.adapter.persistence
                        .JdbcPersonalRatingsReadAdapter(jdbc, transaction);
        var page =
                adapter.read(
                        UserId.fromIssuerAndSubject(ISSUER, ALICE).value(),
                        new com.videogameplatform.ratings.application.port.PersonalRatingsReadPort
                                .Criteria(
                                List.of(),
                                com.videogameplatform.ratings.application.port
                                        .PersonalRatingsReadPort.Sort.UPDATED,
                                true,
                                1,
                                10));
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().getFirst().rating().value()).isEqualTo(7);
        assertThat(page.items().getFirst().ratingSummary()).isEmpty();
        var json = JSON.valueToTree(mapper.toResponse(page));
        assertThat(json.at("/items/0/ratingSummary/status").stringValue()).isEqualTo("unavailable");
        assertThat(json.at("/items/0/ratingSummary/mean").isMissingNode()).isTrue();
        assertThat(
                        new org.springframework.jdbc.core.JdbcTemplate(dataSource)
                                .queryForObject("SELECT 1", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void listingSearchUsesCanonicalAndApprovedAliasWordPrefixesWithinOwnerScope() throws Exception {
        admin.update(
                "UPDATE catalogue.game_snapshot SET canonical_title='Élite Dangerous' WHERE game_id=?",
                game);
        admin.update(
                """
                INSERT INTO catalogue.game_alias(publication_id,game_id,alias,alias_kind,approval_status,source_kind,source_name)
                SELECT publication_id,game_id,'Space Odyssey','alternative','approved','product_curated','Test'
                FROM catalogue.game_snapshot WHERE game_id=?
                """,
                game);
        admin.update(
                """
                INSERT INTO catalogue.game_alias(publication_id,game_id,alias,alias_kind,approval_status,source_kind,source_name)
                SELECT publication_id,game_id,'Secret Alias','alternative','pending','product_curated','Test'
                FROM catalogue.game_snapshot WHERE game_id=?
                """,
                game);
        create(ALICE, 8);
        for (String query : List.of("elite", "ÉLITE dang", "spa ody")) {
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("q", query))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.totalItems").value(1));
            mockMvc.perform(get("/api/v1/me/ratings").with(login(BOB)).param("q", query))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.totalItems").value(0));
        }
        for (String query : List.of("lite", "secret", "elite odyssey", "unmatched")) {
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("q", query))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.totalItems").value(0));
        }
    }

    @Test
    void listingSortsAndCountsBeforePagingWithGameIdAsTheFinalTieBreaker() throws Exception {
        create(ALICE, 7);
        UUID second = addListedGame("Beta", 9);
        UUID third = addListedGame("Alpha", 7);
        List<String> ids =
                java.util.stream.Stream.of(game, second, third)
                        .map(UUID::toString)
                        .sorted()
                        .toList();
        // Every update timestamp is the fixed clock instant.
        for (int page = 1; page <= 3; page++) {
            mockMvc.perform(
                            get("/api/v1/me/ratings")
                                    .with(login(ALICE))
                                    .param("pageSize", "1")
                                    .param("page", Integer.toString(page)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.totalItems").value(3))
                    .andExpect(jsonPath("$.page.totalPages").value(3))
                    .andExpect(jsonPath("$.items[0].game.gameId").value(ids.get(page - 1)));
        }
        mockMvc.perform(
                        get("/api/v1/me/ratings")
                                .with(login(ALICE))
                                .param("sort", "canonicalTitle")
                                .param("pageSize", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].game.gameId").value(third.toString()));
        mockMvc.perform(
                        get("/api/v1/me/ratings")
                                .with(login(ALICE))
                                .param("sort", "ratingValue")
                                .param("direction", "desc")
                                .param("pageSize", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].game.gameId").value(second.toString()));
        // Tie every earlier key, including title and value, across page boundaries.
        admin.update("UPDATE ratings.game_listing SET normalized_title='same'");
        admin.update("UPDATE ratings.rating SET value=7");
        for (String sort : List.of("updatedAt", "canonicalTitle", "ratingValue")) {
            for (String direction : List.of("asc", "desc")) {
                mockMvc.perform(
                                get("/api/v1/me/ratings")
                                        .with(login(ALICE))
                                        .param("sort", sort)
                                        .param("direction", direction)
                                        .param("pageSize", "1")
                                        .param("page", "2"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items[0].game.gameId").value(ids.get(1)));
            }
        }
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("page", "2147483647"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page.totalItems").value(3));
    }

    @Test
    void listingRestrictsToTheRequestedGamesBeforeCountingAndPaging() throws Exception {
        create(ALICE, 7);
        UUID second = addListedGame("Beta", 9);
        UUID unrated = UUID.randomUUID();
        mockMvc.perform(
                        get("/api/v1/me/ratings")
                                .with(login(ALICE))
                                .param("gameIds", second.toString(), unrated.toString(), "game_x")
                                .param("pageSize", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalItems").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].game.gameId").value(second.toString()))
                .andExpect(jsonPath("$.items[0].personalRating.value").value(9));
        // Another user's ratings of the same Games stay invisible.
        mockMvc.perform(
                        get("/api/v1/me/ratings")
                                .with(login(BOB))
                                .param("gameIds", game.toString(), second.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalItems").value(0));
        // An identifier that cannot name a stored Game matches nothing, without a query error.
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("gameIds", "game_x"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page.totalItems").value(0));
        String[] tooMany =
                java.util.stream.IntStream.range(0, 101)
                        .mapToObj(index -> UUID.randomUUID().toString())
                        .toArray(String[]::new);
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("gameIds", tooMany))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void listingRejectsInvalidUnknownAndRepeatedParameters() throws Exception {
        for (String q : List.of("", " ", "...", "a".repeat(101))) {
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("q", q))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("SEARCH_QUERY_INVALID"));
        }
        for (String name : List.of("sort", "direction")) {
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param(name, ""))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("SORT_INVALID"));
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param(name, "invalid"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("SORT_INVALID"));
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param(name, "asc", "desc"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("SORT_INVALID"));
        }
        for (String name : List.of("page", "pageSize")) {
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param(name, ""))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("PAGINATION_INVALID"));
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param(name, "0"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("PAGINATION_INVALID"));
            mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param(name, "x"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("REQUEST_MALFORMED"));
        }
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("pageSize", "101"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PAGINATION_INVALID"));
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("userId", "bob"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REQUEST_PARAMETER_UNKNOWN"));
    }

    @Test
    void listingValidatorSupportsDirectMaintenanceAndRejectsAnOldVersion() throws Exception {
        create(ALICE, 7);
        var list = mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE))).andReturn();
        String tag =
                JSON.readTree(list.getResponse().getContentAsString())
                        .path("items")
                        .get(0)
                        .path("personalRating")
                        .path("entityTag")
                        .stringValue();
        String next = update(ALICE, 9, tag).getResponse().getHeader("ETag");
        mockMvc.perform(
                        delete(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header("If-Match", tag))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("RATING_WRITE_CONFLICT"));
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)))
                .andExpect(jsonPath("$.items[0].personalRating.entityTag").value(next))
                .andExpect(jsonPath("$.items[0].personalRating.value").value(9));
        mockMvc.perform(
                        delete(path())
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header("If-Match", next))
                .andExpect(status().isOk());
    }

    @Autowired org.springframework.context.ApplicationEventPublisher events;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Test
    void publicListingRefreshCommitsAndRollsBackWithCataloguePublication() throws Exception {
        create(ALICE, 7);
        var tx =
                new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        // Use the application's connection so the event sees the exact uncommitted catalogue state.
        var jdbc = new JdbcTemplate(dataSource);
        tx.executeWithoutResult(
                status -> {
                    jdbc.update(
                            "UPDATE catalogue.game_snapshot SET canonical_title='Renamed game' WHERE game_id=?",
                            game);
                    events.publishEvent(
                            new com.videogameplatform.catalogue.application.details
                                    .GameListingChanged(game.toString()));
                });
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("q", "renamed"))
                .andExpect(jsonPath("$.items[0].game.canonicalTitle").value("Renamed game"));
        tx.executeWithoutResult(
                status -> {
                    jdbc.update(
                            "UPDATE catalogue.game_snapshot SET canonical_title='Rolled back game' WHERE game_id=?",
                            game);
                    events.publishEvent(
                            new com.videogameplatform.catalogue.application.details
                                    .GameListingChanged(game.toString()));
                    status.setRollbackOnly();
                });
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("q", "renamed"))
                .andExpect(jsonPath("$.page.totalItems").value(1));
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)).param("q", "rolled"))
                .andExpect(jsonPath("$.page.totalItems").value(0));
    }

    @Autowired javax.sql.DataSource dataSource;

    private UUID addListedGame(String title, int value) throws Exception {
        UUID original = game;
        UUID added = UUID.randomUUID();
        admin.update("INSERT INTO catalogue.game(game_id,created_at) VALUES (?,now())", added);
        admin.update(
                """
                INSERT INTO catalogue.game_snapshot(publication_id,game_id,canonical_title,slug,
                    cover_reference,cover_source,cover_usage_mode,cover_alternative_text,cover_usage_status)
                SELECT publication_id,?,?,?,'/assets/covers/fallback.svg','Product','product_owned','Cover unavailable','approved'
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                added,
                title,
                "listed-" + added);
        UUID release = UUID.randomUUID();
        admin.update(
                "INSERT INTO catalogue.game_release(release_id,game_id,created_at) VALUES (?,?,now())",
                release,
                added);
        admin.update(
                """
                INSERT INTO catalogue.release_snapshot(publication_id,release_id,game_id,platform_id,region_id,
                    date_precision,exact_date,release_status,source_kind,source_name,source_entity_type,
                    last_synchronized_at,last_verified_at,verification_level,review_status)
                SELECT publication_id,?,?,'10000000-0000-4000-8000-000000000001','20000000-0000-4000-8000-000000000002',
                    'day',date '2026-08-13','released','official_source','Publisher','release',now(),now(),'verified','not_required'
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                release,
                added);
        game = added;
        try {
            create(ALICE, value);
        } finally {
            game = original;
        }
        return added;
    }

    @Autowired
    com.videogameplatform.ratings.adapter.persistence.JdbcGameListingProjection projection;

    @Autowired com.videogameplatform.catalogue.application.details.GetGameListingUseCase games;

    @Test
    void missingPublicContextIsBackfilledThroughCatalogueBeforeServingLegacyRatings()
            throws Exception {
        admin.update(
                """
                INSERT INTO ratings.rating(user_id,game_id,value)
                VALUES (?,?,8)
                """,
                UUID.fromString(UserId.fromIssuerAndSubject(ISSUER, ALICE).value()),
                game);
        projection.run(new org.springframework.boot.DefaultApplicationArguments());
        mockMvc.perform(get("/api/v1/me/ratings").with(login(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].game.canonicalTitle").value("Rated game"));
    }

    @Test
    void collectionDatabaseFailuresReturnTheStablePrivateError(CapturedOutput output)
            throws Exception {
        create(ALICE, 7);
        admin.execute("ALTER TABLE ratings.game_listing RENAME TO game_listing_unavailable");
        try {
            var result =
                    mockMvc.perform(
                                    get("/api/v1/me/ratings")
                                            .with(login(ALICE))
                                            .header(CORRELATION_HEADER, "rating-read-failure"))
                            .andExpect(status().isInternalServerError())
                            .andExpect(header().string("Cache-Control", "no-store"))
                            .andExpect(jsonPath("$.code").value("PERSONAL_RATINGS_READ_FAILED"))
                            .andReturn();
            assertThat(result.getResponse().getContentAsString())
                    .doesNotContain("SELECT", "game_listing", "SQLException");

            // OB-01: the ECS encoder must write the technical-failure event, with bounded types.
            assertThat(output.getAll()).doesNotContain("failed to append");
            JsonNode failure = logEvent(output, FAILURE_LOGGER, "rating-read-failure");
            assertThat(failure.path("log").path("level").stringValue()).isEqualTo("ERROR");
            assertThat(failure.path("error").path("code").stringValue())
                    .isEqualTo("PERSONAL_RATINGS_READ_FAILED");
            assertThat(failure.path("error").path("root_cause_type").stringValue())
                    .isEqualTo("org.postgresql.util.PSQLException");
            assertThat(failure.path("error").path("sql_state").stringValue()).isEqualTo("42P01");
            assertThat(failure.toString())
                    .doesNotContain("SELECT", "game_listing", "stack_trace", ALICE);
            JsonNode completion = logEvent(output, COMPLETION_LOGGER, "rating-read-failure");
            assertThat(completion.path("log").path("level").stringValue()).isEqualTo("WARN");
            assertThat(completion.path("http").path("route").stringValue())
                    .isEqualTo("/api/v1/me/ratings");
            assertThat(completion.path("error").path("code").stringValue())
                    .isEqualTo("PERSONAL_RATINGS_READ_FAILED");
        } finally {
            admin.execute("ALTER TABLE ratings.game_listing_unavailable RENAME TO game_listing");
        }
    }

    private MvcResult create(String subject, int value) throws Exception {
        return mockMvc.perform(
                        put(path())
                                .with(login(subject))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_NONE_MATCH, "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.APPLICATION_JSON)
                                .content("{\"value\":" + value + "}"))
                .andExpect(status().isCreated())
                .andReturn();
    }

    /** A raw rating command: create without an entity tag, update with one. */
    private org.springframework.test.web.servlet.ResultActions write(
            String subject, String body, String entityTag) throws Exception {
        var request =
                put(path())
                        .with(login(subject))
                        .with(csrf().asHeader())
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(body);
        return mockMvc.perform(
                entityTag == null
                        ? request.header(HttpHeaders.IF_NONE_MATCH, "*")
                        : request.header(HttpHeaders.IF_MATCH, entityTag));
    }

    /** Adds a released, verified release of the game on {@code platformId}. */
    private UUID release(String platformId) {
        UUID release = UUID.randomUUID();
        admin.update(
                "INSERT INTO catalogue.game_release(release_id, game_id, created_at) VALUES (?, ?, now())",
                release,
                game);
        admin.update(
                """
                INSERT INTO catalogue.release_snapshot(
                    publication_id, release_id, game_id, platform_id, region_id,
                    date_precision, exact_date, release_status, source_kind, source_name,
                    source_entity_type, last_synchronized_at, last_verified_at,
                    verification_level, review_status)
                SELECT publication_id, ?, ?, ?::uuid,
                    '20000000-0000-4000-8000-000000000002', 'day', date '2026-08-13',
                    'released', 'official_source', 'Publisher', 'release', now(), now(),
                    'verified', 'not_required'
                FROM catalogue.catalogue_publication WHERE is_current
                """,
                release,
                game,
                platformId);
        return release;
    }

    private MvcResult update(String subject, int value, String entityTag) throws Exception {
        return mockMvc.perform(
                        put(path())
                                .with(login(subject))
                                .with(csrf().asHeader())
                                .header(HttpHeaders.IF_MATCH, entityTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.APPLICATION_JSON)
                                .content("{\"value\":" + value + "}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private static JsonNode logEvent(CapturedOutput output, String logger, String correlationId) {
        return output.getAll()
                .lines()
                .filter(line -> line.startsWith("{") && line.contains(correlationId))
                .map(JSON::readTree)
                .filter(event -> logger.equals(event.path("log").path("logger").stringValue()))
                .filter(event -> correlationId.equals(event.path("correlationId").stringValue()))
                .reduce((first, second) -> second)
                .orElseThrow(
                        () -> new AssertionError("No " + logger + " event for " + correlationId));
    }

    private String path() {
        return "/api/v1/me/ratings/" + game;
    }

    private static RequestPostProcessor login(String subject) {
        return oidcSession(
                token -> token.issuer(ISSUER).subject(subject).audience(List.of("test-bff")));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-08-13T10:00:00Z"), ZoneOffset.UTC);
        }
    }
}
