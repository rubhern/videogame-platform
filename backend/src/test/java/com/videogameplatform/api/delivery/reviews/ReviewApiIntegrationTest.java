package com.videogameplatform.api.delivery.reviews;

import static com.videogameplatform.test.RegisteredOidcSession.oidcSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.videogameplatform.api.delivery.OpenApiResponseContract;
import com.videogameplatform.identity.adapter.web.ProductRoleAuthorities;
import com.videogameplatform.identity.application.DeletionExecutorAvailability;
import com.videogameplatform.identity.domain.UserId;
import com.videogameplatform.ratings.adapter.persistence.JdbcReviewNoticeStore;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** UC-032 and UC-033 behind the real security chain and PostgreSQL. */
@SpringBootTest(properties = "management.server.port=0")
@AutoConfigureMockMvc
@Execution(ExecutionMode.SAME_THREAD)
class ReviewApiIntegrationTest {
    private static final String DB = PostgreSqlTestDatabase.isolatedDatabaseName("reviews_api");
    private static final String ISSUER = "https://identity.example/realms/test";
    private static final String ALICE = "00000000-0000-4000-8000-0000000000a1";
    private static final String BOB = "00000000-0000-4000-8000-0000000000b1";
    private static final String TEXT =
            "Una aventura que respeta tu tiempo: explorar siempre tiene premio.";
    private static final String QUEUE = "/api/v1/admin/catalogue/reviews";
    private static final String TERMS = "/api/v1/admin/catalogue/review-held-terms";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager transactions;
    @Autowired javax.sql.DataSource dataSource;
    @MockitoBean DeletionExecutorAvailability erasure;

    private JdbcTemplate admin;
    private List<String> games;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSqlTestDatabase.configureSpringDatabase(registry, DB, true);
    }

    @BeforeEach
    void resetData() {
        admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(DB),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        admin.update("DELETE FROM identity.account_deletion");
        admin.update("DELETE FROM identity.player_alias");
        admin.update("DELETE FROM ratings.rating");
        admin.update("DELETE FROM ratings.game_review");
        admin.update("DELETE FROM ratings.review_author");
        admin.update("DELETE FROM ratings.review_decision");
        admin.update(
                "UPDATE ratings.review_moderation SET held_terms = '{}', terms_revision = 0,"
                        + " notice_due = false, notice_not_before = NULL");
        when(erasure.available()).thenReturn(true);
        alias(ALICE, "luna", false);
        alias(BOB, "bruno", true);
        games =
                admin.queryForList(
                        """
                        SELECT DISTINCT game_id::text FROM catalogue.game
                        ORDER BY 1
                        """,
                        String.class);
    }

    @Test
    void theFirstTwoReviewsWaitAndLaterOnesArePublicUnlessTheyAreHeld() throws Exception {
        var eligible = eligible(4);
        var first = create(ALICE, eligible.get(0), TEXT);
        first.andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/me/reviews/" + eligible.get(0)))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.publiclyVisible").value(false));
        OpenApiResponseContract.load("/me/reviews/{gameId}", "put")
                .assertJsonResponse(first.andReturn().getResponse(), 201, "PersonalReview");
        list(eligible.get(0)).andExpect(jsonPath("$.items").isEmpty());

        var queue =
                queue("attention")
                        .andExpect(jsonPath("$.items[0].holdReasons[0]").value("new_author"));
        OpenApiResponseContract.load("/admin/catalogue/reviews")
                .assertJsonResponse(queue.andReturn().getResponse(), 200, "ModeratedReviewPage");
        decideFirst("approve", null).andExpect(status().isOk());
        var page =
                list(eligible.get(0)).andExpect(jsonPath("$.items[0].author.alias").value("luna"));
        page.andExpect(jsonPath("$.items[0].author.profilePublic").value(false))
                .andExpect(jsonPath("$.items[0].score").doesNotExist())
                .andExpect(content().string(not(containsString(owner(ALICE)))));
        OpenApiResponseContract.load("/games/{gameId}/reviews")
                .assertJsonResponse(page.andReturn().getResponse(), 200, "GameReviewPage");

        create(ALICE, eligible.get(1), TEXT).andExpect(jsonPath("$.status").value("pending"));
        decideFirst("approve", null).andExpect(status().isOk());
        create(ALICE, eligible.get(2), TEXT).andExpect(jsonPath("$.status").value("published"));
        create(ALICE, eligible.get(3), TEXT + " Ver https://ejemplo.test/x")
                .andExpect(jsonPath("$.status").value("pending"));
        queue("attention").andExpect(jsonPath("$.items[0].holdReasons[0]").value("link"));

        // One refusal returns the author to prior approval, for edits as well.
        decideFirst("reject", "spam").andExpect(jsonPath("$.status").value("rejected"));
        mvc.perform(get(mine(eligible.get(3))).with(login(ALICE)))
                .andExpect(jsonPath("$.status").value("rejected"))
                .andExpect(jsonPath("$.moderation.reason").value("spam"));
        edit(ALICE, eligible.get(2), TEXT + " Editada.", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.publiclyVisible").value(true));
        list(eligible.get(2)).andExpect(jsonPath("$.items[0].text").value(TEXT));
    }

    @Test
    void theAuthorChoosesWhetherTheCurrentScoreIsShownAndReviewsNeverChangeIt() throws Exception {
        String game = eligible(1).getFirst();
        trust(ALICE);
        create(ALICE, game, TEXT, false, true).andExpect(status().isCreated());
        list(game).andExpect(jsonPath("$.items[0].score").doesNotExist());
        admin.update(
                """
                INSERT INTO ratings.rating(user_id, game_id, value, created_at, updated_at, version_token)
                VALUES (?::uuid, ?::uuid, 9, now(), now(), gen_random_uuid())
                """,
                owner(ALICE),
                game);
        list(game).andExpect(jsonPath("$.items[0].score").value(9));
        edit(ALICE, game, TEXT, false).andExpect(jsonPath("$.status").value("published"));
        list(game).andExpect(jsonPath("$.items[0].score").doesNotExist());
        mvc.perform(get("/api/v1/games/" + game))
                .andExpect(jsonPath("$.ratingStatistics.count").value(1));
        admin.update("DELETE FROM ratings.rating");
        edit(ALICE, game, TEXT, true);
        list(game).andExpect(jsonPath("$.items[0].score").doesNotExist());
    }

    @Test
    void preconditionsPreventDuplicatesAndLostEdits() throws Exception {
        String game = eligible(1).getFirst();
        trust(ALICE);
        String stale = etag(create(ALICE, game, TEXT));
        create(ALICE, game, TEXT)
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("REVIEW_ALREADY_EXISTS"));
        edit(ALICE, game, TEXT + " Uno.", false).andExpect(status().isOk());
        mvc.perform(write(ALICE, game, TEXT + " Dos.", false, false).header("If-Match", stale))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("REVIEW_WRITE_CONFLICT"));
        mvc.perform(write(ALICE, game, TEXT, false, false))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(write(ALICE, game, TEXT, false, false).header("If-Match", "W/\"x\""))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        delete(mine(game))
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header("If-Match", stale))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(get(mine(game)).with(login(BOB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REVIEW_NOT_FOUND"));
        mvc.perform(
                        delete(mine(game))
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header("If-Match", currentTag(ALICE, game)))
                .andExpect(status().isNoContent());
        list(game).andExpect(jsonPath("$.page.totalItems").value(0));
    }

    @Test
    void concurrentCreationsLeaveOneReview() throws Exception {
        String game = eligible(1).getFirst();
        Callable<Integer> attempt =
                () -> create(ALICE, game, TEXT).andReturn().getResponse().getStatus();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var statuses =
                    pool.invokeAll(List.of(attempt, attempt)).stream()
                            .map(ReviewApiIntegrationTest::result)
                            .toList();
            assertThat(statuses).containsExactlyInAnyOrder(201, 412);
        }
        assertThat(
                        admin.queryForObject(
                                "SELECT created_count FROM ratings.review_author", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void authoringNeedsASessionProofAliasReleaseAndDailyRoom() throws Exception {
        var eligible = eligible(6);
        String game = eligible.getFirst();
        mvc.perform(get(mine(game))).andExpect(status().isUnauthorized());
        mvc.perform(
                        put(mine(game))
                                .with(login(ALICE))
                                .header("If-None-Match", "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(TEXT, false, false)))
                .andExpect(status().isForbidden());
        for (String invalid :
                List.of("Corta.", " ".repeat(90), "a".repeat(2001), "a".repeat(4001))) {
            create(ALICE, game, invalid)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("REVIEW_TEXT_INVALID"));
        }
        mvc.perform(
                        put(mine(game))
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header("If-None-Match", "*")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("\"" + "a".repeat(33 * 1024) + "\""))
                .andExpect(status().isContentTooLarge());
        String unreleased = games.stream().filter(id -> !eligibleNow(id)).findFirst().orElseThrow();
        create(ALICE, unreleased, TEXT)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.eligibilityReason").exists());
        create(ALICE, UUID.randomUUID().toString(), TEXT)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GAME_NOT_FOUND"));

        admin.update("DELETE FROM identity.player_alias WHERE alias = 'luna'");
        create(ALICE, game, TEXT)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REVIEW_ALIAS_REQUIRED"));
        alias(ALICE, "luna", false);
        for (int index = 0; index < 5; index++) {
            create(ALICE, eligible.get(index), TEXT).andExpect(status().isCreated());
        }
        // Deleting does not give the room back.
        mvc.perform(
                        delete(mine(game))
                                .with(login(ALICE))
                                .with(csrf().asHeader())
                                .header("If-Match", currentTag(ALICE, game)))
                .andExpect(status().isNoContent());
        create(ALICE, eligible.get(5), TEXT)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REVIEW_DAILY_LIMIT_REACHED"));
        admin.update("UPDATE ratings.review_author SET created_on = created_on - 1");
        create(ALICE, eligible.get(5), TEXT).andExpect(status().isCreated());
    }

    @Test
    void theOwnerStillEditsAndDeletesWhenTheGameStopsBeingEligible() throws Exception {
        String unreleased = games.stream().filter(id -> !eligibleNow(id)).findFirst().orElseThrow();
        listing(unreleased);
        insertPublished(BOB, unreleased, Instant.parse("2026-12-01T10:00:00Z"));
        edit(BOB, unreleased, TEXT + " Editada.", false).andExpect(status().isOk());
        mvc.perform(
                        delete(mine(unreleased))
                                .with(login(BOB))
                                .with(csrf().asHeader())
                                .header("If-Match", currentTag(BOB, unreleased)))
                .andExpect(status().isNoContent());
    }

    @Test
    void pagesAreNewestFirstWithAUniqueTieBreakerAndClosedParameters() throws Exception {
        String game = eligible(1).getFirst();
        listing(game);
        var same = Instant.parse("2026-12-01T10:00:00Z");
        for (int index = 0; index < 3; index++) {
            insertPublished(UUID.randomUUID().toString(), game, same);
        }
        insertPublished(BOB, game, same.plusSeconds(1));
        mvc.perform(get(reviews(game)).param("pageSize", "1"))
                .andExpect(jsonPath("$.items[0].author.alias").value("bruno"))
                .andExpect(jsonPath("$.items[0].author.profilePublic").value(true));
        var seen = new java.util.HashSet<String>();
        for (int page = 1; page <= 4; page++) {
            var response =
                    mvc.perform(
                                    get(reviews(game))
                                            .param("page", String.valueOf(page))
                                            .param("pageSize", "1"))
                            .andExpect(jsonPath("$.page.totalPages").value(4))
                            .andReturn()
                            .getResponse();
            seen.add(
                    json.readTree(response.getContentAsString())
                            .at("/items/0/reviewId")
                            .asString());
        }
        assertThat(seen).hasSize(4);
        mvc.perform(get(reviews(game)).param("page", "9")).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get(reviews(game)).param("pageSize", "101"))
                .andExpect(jsonPath("$.code").value("PAGINATION_INVALID"));
        mvc.perform(get(reviews(game)).param("sort", "score"))
                .andExpect(jsonPath("$.code").value("REQUEST_PARAMETER_UNKNOWN"));
        mvc.perform(get(reviews("no-es-un-juego")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        admin.update(
                """
                INSERT INTO identity.account_deletion
                    (user_id,subject,request_id,receipt_hash,receipt_expires_at,requested_at,state,next_attempt_at)
                VALUES (?::uuid, gen_random_uuid(), gen_random_uuid(), repeat('a',64),
                        now() + interval '1 day', now(), 'pending', now())
                """,
                owner(BOB));
        list(game).andExpect(jsonPath("$.items.length()").value(3));
    }

    @Test
    void anonymousReportsReachTheOperatorWithoutHidingAnything() throws Exception {
        String game = eligible(1).getFirst();
        listing(game);
        String review = insertPublished(BOB, game, Instant.parse("2026-12-01T10:00:00Z"));
        mvc.perform(report(review, "{\"reason\":\"spoilers\",\"details\":\" Cuenta el final. \"}"))
                .andExpect(status().isNoContent());
        mvc.perform(
                        report(review, "{\"reason\":\"spam\"}")
                                .header("Origin", "https://otro.example"))
                .andExpect(status().isForbidden());
        mvc.perform(report(review, "{\"reason\":\"spam\",\"email\":\"a@b.test\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(report(review, "{}"))
                .andExpect(jsonPath("$.code").value("REVIEW_REPORT_INVALID"));
        mvc.perform(report(UUID.randomUUID().toString(), "{\"reason\":\"spam\"}"))
                .andExpect(status().isNotFound());
        list(game).andExpect(jsonPath("$.items.length()").value(1));
        queue("attention")
                .andExpect(jsonPath("$.items[0].openReports[0].details").value("Cuenta el final."))
                .andExpect(jsonPath("$.items[0].status").value("published"));

        for (int index = 0; index < 25; index++) {
            mvc.perform(report(review, "{\"reason\":\"other\"}")).andExpect(status().isNoContent());
        }
        assertThat(count("ratings.review_report")).isEqualTo(20);

        decideFirst("dismiss_reports", null).andExpect(jsonPath("$.openReports").isEmpty());
        list(game).andExpect(jsonPath("$.items.length()").value(1));
        queue("attention").andExpect(jsonPath("$.items").isEmpty());

        mvc.perform(report(review, "{\"reason\":\"insults\"}"));
        decideFirst("hide", "insults").andExpect(jsonPath("$.hidden").value(true));
        list(game).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(report(review, "{\"reason\":\"insults\"}")).andExpect(status().isNotFound());
        mvc.perform(get(mine(game)).with(login(BOB)))
                .andExpect(jsonPath("$.status").value("hidden"))
                .andExpect(jsonPath("$.moderation.note").value("Nota para el autor."));
        String hidden = withdrawnTag();
        mvc.perform(decision(review, "restore", null, hidden)).andExpect(status().isOk());
        list(game).andExpect(jsonPath("$.items.length()").value(1));
        assertThat(
                        admin.queryForList(
                                "SELECT action FROM ratings.review_decision ORDER BY decision_id",
                                String.class))
                .containsExactly("dismiss_reports", "hide", "restore");
    }

    @Test
    void onlyTheOperatorModeratesAndNeverATextChangedMeanwhile() throws Exception {
        String game = eligible(1).getFirst();
        create(ALICE, game, TEXT);
        mvc.perform(get(QUEUE)).andExpect(status().isUnauthorized());
        mvc.perform(get(QUEUE).with(login(ALICE)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        var item = json.readTree(queue("attention").andReturn().getResponse().getContentAsString());
        String review = item.at("/items/0/reviewId").asString();
        String seen = item.at("/items/0/entityTag").asString();
        edit(ALICE, game, TEXT + " Cambiada.", false);
        mvc.perform(decision(review, "approve", null, seen))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("REVIEW_WRITE_CONFLICT"));
        String current = currentTag(ALICE, game);
        for (var refused :
                List.of(
                        decision(review, "reject", null, current),
                        decision(review, "approve", "spam", current),
                        decision(review, "hide", "spam", current),
                        decision(review, "restore", null, current),
                        decision(review, "dismiss_reports", null, current))) {
            mvc.perform(refused)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("REVIEW_DECISION_INVALID"));
        }
        mvc.perform(get(QUEUE).param("view", "otra").with(operator()))
                .andExpect(jsonPath("$.code").value("FILTER_INVALID"));
    }

    @Test
    void theOperatorMaintainsTheHeldTerms() throws Exception {
        trust(ALICE);
        var saved =
                mvc.perform(
                                terms(
                                        "{\"terms\":[\"  Tímo \",\"timo\",\"mala idea\"],\"revision\":0}"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.terms", containsInAnyOrder("timo", "mala idea")))
                        .andExpect(jsonPath("$.revision").value(1));
        OpenApiResponseContract.load("/admin/catalogue/review-held-terms", "put")
                .assertJsonResponse(saved.andReturn().getResponse(), 200, "ReviewHeldTerms");
        mvc.perform(terms("{\"terms\":[],\"revision\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVIEW_HELD_TERMS_CONFLICT"));
        mvc.perform(terms("{\"terms\":[\"--\"],\"revision\":1}"))
                .andExpect(jsonPath("$.code").value("REVIEW_HELD_TERMS_INVALID"));
        mvc.perform(get(TERMS).with(login(ALICE))).andExpect(status().isForbidden());
        create(ALICE, eligible(1).getFirst(), TEXT + " Es un TIMO.")
                .andExpect(jsonPath("$.status").value("pending"));
        queue("attention").andExpect(jsonPath("$.items[0].holdReasons[0]").value("held_term"));
    }

    @Test
    void noticesAreGroupedByTheHourAndNameOnlyGames() throws Exception {
        var notices =
                new JdbcReviewNoticeStore(
                        new NamedParameterJdbcTemplate(dataSource),
                        new TransactionTemplate(transactions));
        var now = Instant.parse("2026-12-28T10:00:00Z");
        var eligible = eligible(3);
        assertThat(notices.claim(now, now.plusSeconds(3600))).isEmpty();
        create(ALICE, eligible.get(0), TEXT);
        assertThat(notices.claim(now, now.plusSeconds(3600)))
                .hasValueSatisfying(
                        waiting -> {
                            assertThat(waiting.pending()).isEqualTo(1);
                            assertThat(waiting.titles()).hasSize(1);
                        });
        create(ALICE, eligible.get(1), TEXT);
        assertThat(notices.claim(now.plusSeconds(3599), now.plusSeconds(9999))).isEmpty();
        assertThat(notices.claim(now.plusSeconds(3600), now.plusSeconds(7200)))
                .hasValueSatisfying(waiting -> assertThat(waiting.pending()).isEqualTo(2));
        // Decided before the next hour: nothing to say, and the next one goes at once.
        create(ALICE, eligible.get(2), TEXT);
        admin.update("DELETE FROM ratings.game_review");
        assertThat(notices.claim(now.plusSeconds(7200), now.plusSeconds(10800))).isEmpty();
        create(BOB, eligible.get(0), TEXT);
        assertThat(notices.claim(now.plusSeconds(7201), now.plusSeconds(10801))).isPresent();
    }

    @Test
    void exportCarriesTheAuthorsReviewsAndRetentionPrunesOnlyExpiredModeration() throws Exception {
        String game = eligible(1).getFirst();
        create(ALICE, game, TEXT);
        create(BOB, game, TEXT + " De Bruno.");
        mvc.perform(get("/api/v1/me/data-export").with(login(ALICE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews.length()").value(1))
                .andExpect(jsonPath("$.reviews[0].latestText").value(TEXT))
                .andExpect(jsonPath("$.reviews[0].status").value("pending"));

        String review =
                admin.queryForList("SELECT review_id::text FROM ratings.game_review", String.class)
                        .getFirst();
        for (String age : List.of("13 months", "11 months")) {
            admin.update(
                    "INSERT INTO ratings.review_report VALUES"
                            + " (gen_random_uuid(), ?::uuid, 'spam', NULL, now(), now() - ?::interval)",
                    review,
                    age);
            admin.update(
                    "INSERT INTO ratings.review_decision(review_id, game_id, action, decided_at)"
                            + " VALUES (?::uuid, ?::uuid, 'approve', now() - ?::interval)",
                    review,
                    game,
                    age);
        }
        new JdbcTemplate(dataSource).execute("SELECT ratings.prune_review_moderation()");
        assertThat(count("ratings.review_report")).isEqualTo(1);
        assertThat(count("ratings.review_decision")).isEqualTo(1);
    }

    private ResultActions create(String subject, String game, String text) throws Exception {
        return create(subject, game, text, false, false);
    }

    private ResultActions create(
            String subject, String game, String text, boolean spoilers, boolean score)
            throws Exception {
        return mvc.perform(
                write(subject, game, text, spoilers, score).header("If-None-Match", "*"));
    }

    private ResultActions edit(String subject, String game, String text, boolean score)
            throws Exception {
        return mvc.perform(
                write(subject, game, text, false, score)
                        .header("If-Match", currentTag(subject, game)));
    }

    private MockHttpServletRequestBuilder write(
            String subject, String game, String text, boolean spoilers, boolean score) {
        return put(mine(game))
                .with(login(subject))
                .with(csrf().asHeader())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(text, spoilers, score));
    }

    private String body(String text, boolean spoilers, boolean score) {
        return json.writeValueAsString(
                Map.of("text", text, "containsSpoilers", spoilers, "showScore", score));
    }

    private ResultActions list(String game) throws Exception {
        return mvc.perform(get(reviews(game)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    private ResultActions queue(String view) throws Exception {
        return mvc.perform(get(QUEUE).param("view", view).with(operator()))
                .andExpect(status().isOk());
    }

    private ResultActions decideFirst(String action, String reason) throws Exception {
        var item =
                json.readTree(queue("attention").andReturn().getResponse().getContentAsString())
                        .at("/items/0");
        return mvc.perform(
                decision(
                        item.at("/reviewId").asString(),
                        action,
                        reason,
                        item.at("/entityTag").asString()));
    }

    private MockHttpServletRequestBuilder decision(
            String review, String action, String reason, String tag) {
        var command = new HashMap<String, Object>();
        command.put("action", action);
        if (reason != null) {
            command.put("reason", reason);
            command.put("note", "Nota para el autor.");
        }
        return post(QUEUE + "/" + review + "/decisions")
                .with(operator())
                .with(csrf().asHeader())
                .header("If-Match", tag)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(command));
    }

    private String withdrawnTag() throws Exception {
        return json.readTree(queue("withdrawn").andReturn().getResponse().getContentAsString())
                .at("/items/0/entityTag")
                .asString();
    }

    private static MockHttpServletRequestBuilder terms(String body) {
        return put(TERMS)
                .with(operator())
                .with(csrf().asHeader())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static MockHttpServletRequestBuilder report(String review, String body) {
        return post("/api/v1/reviews/" + review + "/reports")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private String currentTag(String subject, String game) throws Exception {
        return etag(mvc.perform(get(mine(game)).with(login(subject))));
    }

    private static String etag(ResultActions result) {
        MockHttpServletResponse response = result.andReturn().getResponse();
        return response.getHeader("ETag");
    }

    private static String mine(String game) {
        return "/api/v1/me/reviews/" + game;
    }

    private static String reviews(String game) {
        return "/api/v1/games/" + game + "/reviews";
    }

    private static Integer result(java.util.concurrent.Future<Integer> future) {
        try {
            return future.get();
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private long count(String table) {
        return admin.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private List<String> eligible(int amount) {
        var found = games.stream().filter(this::eligibleNow).limit(amount).toList();
        assertThat(found).hasSize(amount);
        return found;
    }

    private boolean eligibleNow(String game) {
        try {
            return mvc.perform(get("/api/v1/games/" + game))
                    .andReturn()
                    .getResponse()
                    .getContentAsString()
                    .contains("ELIGIBLE_RELEASE_FOUND");
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private void trust(String subject) {
        admin.update(
                "INSERT INTO ratings.review_author(user_id, approved_reviews, created_on)"
                        + " VALUES (?::uuid, 2, DATE '2026-01-01')",
                owner(subject));
    }

    private void alias(String subject, String alias, boolean published) {
        admin.update(
                """
                INSERT INTO identity.player_alias
                    (alias, user_id, chosen_at, revision, ever_published, published,
                     share_ratings, share_wishlist)
                VALUES (?, ?::uuid, now(), gen_random_uuid(), ?, ?, ?, false)
                """,
                alias,
                owner(subject),
                published,
                published,
                published);
    }

    private void listing(String game) {
        admin.update(
                """
                INSERT INTO ratings.game_listing (game_id, slug, canonical_title, normalized_title, cover_kind)
                VALUES (?::uuid, 'juego', 'Juego', 'juego', 'unavailable') ON CONFLICT DO NOTHING
                """,
                game);
    }

    private String insertPublished(String subject, String game, Instant at) {
        String id = UUID.randomUUID().toString();
        admin.update(
                """
                INSERT INTO ratings.game_review(review_id, user_id, game_id, published_text,
                    published_spoilers, published_at, show_score, created_at, updated_at, version_token)
                VALUES (?::uuid, ?::uuid, ?::uuid, ?, false, ?::timestamptz, false,
                        ?::timestamptz, ?::timestamptz, gen_random_uuid())
                """,
                id,
                owner(subject),
                game,
                TEXT,
                at.toString(),
                at.toString(),
                at.toString());
        return id;
    }

    private static RequestPostProcessor login(String subject) {
        return oidcSession(token -> token.issuer(ISSUER).subject(subject));
    }

    private static RequestPostProcessor operator() {
        return oidcSession(
                token ->
                        token.issuer(ISSUER)
                                .subject("00000000-0000-4000-8000-0000000000c1")
                                .claim(
                                        ProductRoleAuthorities.ROLE_CLAIM,
                                        List.of("catalogue-operator")),
                new ProductRoleAuthorities());
    }

    private static String owner(String subject) {
        return UserId.fromIssuerAndSubject(ISSUER, subject).value();
    }
}
