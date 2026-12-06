package com.videogameplatform.api.delivery.catalogue.release;

import static com.videogameplatform.test.RegisteredOidcSession.oidcSession;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.videogameplatform.catalogue.adapter.email.SmtpWishlistEmail;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Game;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Outcome;
import com.videogameplatform.identity.domain.UserId;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(
        properties = {
            "management.server.port=0",
            "wishlist-email.enabled=true",
            "spring.mail.host=localhost",
            "feedback.from=notifications@example.test",
            "platform.clock.fixed-instant=2026-12-03T08:30:00Z"
        })
@AutoConfigureMockMvc
class WishlistEmailIntegrationTest {
    private static final String DB = PostgreSqlTestDatabase.isolatedDatabaseName("wishlist_email");
    private static final String PREF = "/api/v1/me/notifications/preferences";
    private static final String UNSUB = "/api/v1/notifications/wishlist-email/unsubscribe";
    private static final String ISSUER = "https://identity.example/realms/test";
    private static final Instant NOW = Instant.parse("2026-12-03T08:30:00Z");
    private static final String ALICE = "00000000-0000-4000-8000-0000000000a1";
    private static final String BOB = "00000000-0000-4000-8000-0000000000b1";

    @Autowired MockMvc mvc;
    @Autowired WishlistEmail notices;
    private JdbcTemplate admin;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSqlTestDatabase.configureSpringDatabase(registry, DB, true);
    }

    @BeforeEach
    void reset() {
        admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(DB),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        admin.update("DELETE FROM catalogue.wishlist_email_subscription");
        admin.update("DELETE FROM catalogue.wishlist_email_budget");
        admin.update("DELETE FROM catalogue.game_library_entry");
    }

    @Test
    void ownerOnlyOptInAndOneClickWithdrawalAreIndependentOfTheWebInbox() throws Exception {
        mvc.perform(get(PREF)).andExpect(status().isUnauthorized());
        mvc.perform(get(PREF).with(login(ALICE, true)))
                .andExpect(jsonPath("$.emailEnabled").value(false))
                .andExpect(jsonPath("$.canEnableEmail").value(true));
        mvc.perform(
                        put(PREF)
                                .with(login(ALICE, true))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(choice(true)))
                .andExpect(status().isForbidden());
        mvc.perform(
                        put(PREF)
                                .with(login(ALICE, false))
                                .with(csrf().asHeader())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(choice(true)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(
                        put(PREF)
                                .with(login(ALICE, true))
                                .with(csrf().asHeader())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"webEnabled":false,"emailEnabled":false,"noticeVersion":"wishlist-launch-email-v1"}
                                        """))
                .andExpect(status().isUnprocessableContent());
        change(ALICE, true);
        String token = token();
        change(ALICE, true);
        assertThat(token()).isEqualTo(token);
        mvc.perform(get(PREF).with(login(BOB, true)))
                .andExpect(jsonPath("$.emailEnabled").value(false));
        mvc.perform(get("/api/v1/me/data-export").with(login(ALICE, true)))
                .andExpect(
                        jsonPath("$.wishlistEmail.noticeVersion")
                                .value(WishlistEmail.NOTICE_VERSION))
                .andExpect(jsonPath("$.wishlistEmail.enabled").value(true))
                .andExpect(jsonPath("$.wishlistEmail.capability").doesNotExist());
        mvc.perform(get(UNSUB).queryParam("token", token)).andExpect(status().isMethodNotAllowed());
        mvc.perform(
                        multipart(UNSUB)
                                .queryParam("token", token)
                                .part(
                                        new MockPart(
                                                "List-Unsubscribe", "One-Click".getBytes(UTF_8))))
                .andExpect(status().isNoContent());
        unsubscribe(token);
        mvc.perform(get(PREF).with(login(ALICE, true)))
                .andExpect(jsonPath("$.emailEnabled").value(false));
        assertThat(
                        admin.queryForObject(
                                "SELECT recipient FROM catalogue.wishlist_email_subscription",
                                String.class))
                .isNull();
        change(ALICE, true);
        assertThat(token()).isNotEqualTo(token);
        unsubscribe(token);
        mvc.perform(get(PREF).with(login(ALICE, true)))
                .andExpect(jsonPath("$.emailEnabled").value(true));
        change(ALICE, false);
    }

    @Test
    void groupsLaunchesAndClaimsOnceEvenWhenRelayAcceptanceIsUnconfirmed() throws Exception {
        eligible(ALICE);
        eligible(BOB); // no opt-in
        change(ALICE, true);
        mvc.perform(
                        put("/api/v1/me/notifications/releases/{gameId}/2026-12-03/read", game(5))
                                .with(login(ALICE, true))
                                .with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        var attempts = Collections.synchronizedList(new ArrayList<WishlistEmail.Delivery>());
        var outcomes = Collections.synchronizedList(new ArrayList<Outcome>());
        Runnable run =
                () ->
                        notices.sendDue(
                                id -> false,
                                (recipient, delivery) -> {
                                    assertThat(recipient).isEqualTo("alice@example.test");
                                    attempts.add(delivery);
                                    return false;
                                },
                                outcomes::add);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = workers.submit(run);
            var second = workers.submit(run);
            first.get();
            second.get();
        }
        run.run();
        assertThat(outcomes).containsExactly(Outcome.UNCONFIRMED);
        assertThat(attempts).hasSize(1);
        assertThat(attempts.getFirst().games())
                .extracting(Game::gameId)
                .containsExactly(game(5), game(1));

        List<MimeMessage> sent = new ArrayList<>();
        var sender =
                new JavaMailSenderImpl() {
                    @Override
                    public void send(MimeMessage message) {
                        sent.add(message);
                    }
                };
        assertThat(
                        new SmtpWishlistEmail(sender, "https://example.test", "notify@example.test")
                                .send("alice@example.test", attempts.getFirst()))
                .isTrue();
        var message = sent.getFirst();
        assertThat(message.getHeader("List-Unsubscribe-Post", null))
                .isEqualTo("List-Unsubscribe=One-Click");
        assertThat(message.getHeader("List-Unsubscribe", null))
                .contains("https://example.test/api/v1/", token());
        assertThat(message.getHeader("X-Mailjet-TrackOpen", null)).isEqualTo("0");
        assertThat(message.getHeader("X-Mailjet-TrackClick", null)).isEqualTo("0");
        assertThat(message.getSubject()).contains("Hoy salen juegos");
    }

    @Test
    void anExhaustedDailyBudgetDefersAnEligiblePlayerAndDoesNotConsumeTheirClaim()
            throws Exception {
        eligible(ALICE);
        change(ALICE, true);
        admin.update(
                "INSERT INTO catalogue.wishlist_email_budget(day, attempts) VALUES ('2026-12-03', 40)");
        var outcomes = new ArrayList<Outcome>();
        notices.sendDue(
                id -> false,
                (address, delivery) -> {
                    throw new AssertionError("Over-budget delivery");
                },
                outcomes::add);
        assertThat(outcomes).containsExactly(Outcome.BUDGET_EXHAUSTED);
        admin.update("UPDATE catalogue.wishlist_email_budget SET attempts = 39");
        notices.sendDue(id -> false, (address, delivery) -> true, outcomes::add);
        assertThat(outcomes).containsExactly(Outcome.BUDGET_EXHAUSTED, Outcome.ACCEPTED);
        assertThat(
                        admin.queryForObject(
                                "SELECT attempts FROM catalogue.wishlist_email_budget",
                                Integer.class))
                .isEqualTo(40);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "WISHLIST_EMAIL_SMOKE_PORT", matches = "[0-9]{1,5}")
    void deliversLaunchEmailToLocalMailpit() throws Exception {
        eligible(ALICE);
        change(ALICE, true);

        var sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1");
        sender.setPort(Integer.parseInt(System.getenv("WISHLIST_EMAIL_SMOKE_PORT")));
        for (String timeout : List.of("connectiontimeout", "timeout", "writetimeout")) {
            sender.getJavaMailProperties().setProperty("mail.smtp." + timeout, "3000");
        }

        var outcomes = new ArrayList<Outcome>();
        notices.sendDue(
                id -> false,
                new SmtpWishlistEmail(sender, "https://example.test", "notify@example.test"),
                outcomes::add);
        assertThat(outcomes).containsExactly(Outcome.ACCEPTED);
    }

    private void eligible(String subject) {
        UUID owner = UUID.fromString(UserId.fromIssuerAndSubject(ISSUER, subject).value());
        // Multiple platform/region releases on the same day collapse to a single game.
        for (int ordinal : List.of(1, 5, 6, 8)) {
            var game = UUID.fromString(game(ordinal));
            admin.update(
                    """
                    UPDATE catalogue.release_snapshot
                    SET date_precision = 'day', exact_date = '2026-12-03', release_year = NULL,
                        release_month = NULL, release_quarter = NULL, release_stage = 'full_release',
                        release_status = ?
                    WHERE game_id = ?
                    """,
                    ordinal == 6 ? "cancelled" : "scheduled",
                    game);
            admin.update(
                    """
                    INSERT INTO catalogue.game_library_entry
                        (user_id, game_id, state, wished_at, state_changed_at, position_key)
                    VALUES (?, ?, 'wished', ?::timestamptz, ?::timestamptz, ?)
                    """,
                    owner,
                    game,
                    ordinal == 8 ? "2026-12-03T08:00:00Z" : "2026-12-02T18:00:00Z",
                    "2026-12-02T18:00:00Z",
                    ordinal);
        }
    }

    private void unsubscribe(String token) throws Exception {
        mvc.perform(
                        post(UNSUB)
                                .queryParam("token", token)
                                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                                .formField("List-Unsubscribe", "One-Click"))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    private void change(String owner, boolean enabled) throws Exception {
        mvc.perform(
                        put(PREF)
                                .with(login(owner, true))
                                .with(csrf().asHeader())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(choice(enabled)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailEnabled").value(enabled));
    }

    private String token() {
        return admin.queryForObject(
                "SELECT capability::text FROM catalogue.wishlist_email_subscription", String.class);
    }

    private static String choice(boolean enabled) {
        return """
                {"emailEnabled":%s,"noticeVersion":"wishlist-launch-email-v1"}
                """
                .formatted(enabled);
    }

    private static String game(int ordinal) {
        return "30000000-0000-4000-8000-00000000000" + ordinal;
    }

    private static RequestPostProcessor login(String subject, boolean verified) {
        return oidcSession(
                token ->
                        token.issuer(ISSUER)
                                .subject(subject)
                                .issuedAt(NOW)
                                .expiresAt(NOW.plusSeconds(600))
                                .authTime(NOW)
                                .claim(
                                        "email",
                                        subject.equals(ALICE)
                                                ? "alice@example.test"
                                                : "bob@example.test")
                                .claim("email_verified", verified));
    }
}
