package com.videogameplatform.api.delivery.catalogue.release;

import static com.videogameplatform.test.RegisteredOidcSession.oidcSession;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.videogameplatform.api.delivery.OpenApiResponseContract;
import com.videogameplatform.test.PostgreSqlTestDatabase;
import java.sql.Date;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(
        properties = {
            "management.server.port=0",
            // UTC is still the 25th; the Madrid product day is already the 26th.
            "platform.clock.fixed-instant=2026-11-25T23:30:00Z"
        })
@AutoConfigureMockMvc
class NotificationsApiIntegrationTest {
    private static final String DB =
            PostgreSqlTestDatabase.isolatedDatabaseName("notifications_api");
    private static final String PATH = "/api/v1/me/notifications";
    private static final String ALICE = "00000000-0000-4000-8000-0000000000a1";
    private static final String BOB = "00000000-0000-4000-8000-0000000000b1";
    private static final LocalDate TODAY = LocalDate.parse("2026-11-26");

    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSqlTestDatabase.configureSpringDatabase(registry, DB, true);
    }

    @Test
    void loginRevealsOnlyRecentUnreadLaunchesAndTheReadReceiptBelongsToItsOwner() throws Exception {
        var admin =
                new JdbcTemplate(
                        new DriverManagerDataSource(
                                PostgreSqlTestDatabase.adminUrl(DB),
                                PostgreSqlTestDatabase.adminUsername(),
                                PostgreSqlTestDatabase.adminPassword()));
        for (int ordinal = 1; ordinal <= 8; ordinal++) {
            wish(ALICE, game(ordinal));
        }
        // Existing wishes predate the launch. The eighth was added after Madrid midnight.
        admin.update("UPDATE catalogue.game_library_entry SET wished_at = '2026-11-19T12:00:00Z'");
        admin.update(
                "UPDATE catalogue.game_library_entry SET wished_at = '2026-11-25T23:10:00Z' WHERE game_id = ?",
                UUID.fromString(game(8)));

        for (int ordinal = 1; ordinal <= 8; ordinal++) {
            LocalDate day = ordinal == 7 ? TODAY.plusDays(1) : TODAY;
            admin.update(
                    """
                    UPDATE catalogue.release_snapshot
                    SET date_precision = 'day', exact_date = ?, release_year = NULL,
                        release_month = NULL, release_quarter = NULL, release_stage = 'full_release',
                        release_status = 'scheduled'
                    WHERE game_id = ?
                    """,
                    Date.valueOf(day),
                    UUID.fromString(game(ordinal)));
        }
        // One launch that is one day outside the notice window and one within it, for a game
        // that also launches today. Other release rows on the same day must collapse together.
        admin.update(
                """
                UPDATE catalogue.release_snapshot SET exact_date = '2026-11-19'
                WHERE release_id = '40000000-0000-4000-8000-000000000007'
                """);
        admin.update(
                """
                UPDATE catalogue.release_snapshot SET exact_date = '2026-11-20'
                WHERE release_id = '40000000-0000-4000-8000-000000000005'
                """);
        admin.update(
                """
                UPDATE catalogue.release_snapshot SET release_status = 'cancelled'
                WHERE game_id = ? AND exact_date = '2026-11-19'
                """,
                UUID.fromString(game(7)));

        String acknowledgment = acknowledge(game(6), TODAY);
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(put(acknowledgment)).andExpect(status().isUnauthorized());
        mvc.perform(put(acknowledgment).with(login(ALICE))).andExpect(status().isForbidden());
        mvc.perform(get(PATH).with(login(BOB))).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(put(acknowledgment).with(login(BOB)).with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        mvc.perform(get(PATH).with(login(ALICE)).queryParam("userId", BOB))
                .andExpect(status().isUnprocessableContent());

        var first =
                mvc.perform(get(PATH).with(login(ALICE)))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.items.length()").value(5))
                        .andExpect(jsonPath("$.items[0].gameId").value(game(6)))
                        .andExpect(jsonPath("$.items[1].gameId").value(game(5)))
                        .andExpect(jsonPath("$.items[4].gameId").value(game(2)))
                        .andExpect(jsonPath("$.items[0].releaseDay").value(TODAY.toString()))
                        .andReturn();
        OpenApiResponseContract.load("/me/notifications")
                .assertJsonResponse(first.getResponse(), 200, "NotificationInbox");

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(put(acknowledgment).with(login(ALICE)).with(csrf().asHeader()))
                    .andExpect(status().isNoContent())
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
        mvc.perform(get(PATH).with(login(ALICE)))
                .andExpect(jsonPath("$.items[0].gameId").value(game(5)))
                .andExpect(jsonPath("$.items[4].gameId").value(game(1)));

        mvc.perform(put(acknowledge(game(5), TODAY)).with(login(ALICE)).with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        mvc.perform(
                        put(acknowledge(game(5), TODAY.minusDays(6)))
                                .with(login(ALICE))
                                .with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        mvc.perform(get(PATH).with(login(ALICE))).andExpect(jsonPath("$.items.length()").value(4));
        mvc.perform(get("/api/v1/me/data-export").with(login(ALICE)))
                .andExpect(
                        jsonPath("$.library[4].lastReleaseNoticeReadOn").value(TODAY.toString()));

        wish(BOB, game(6));
        mvc.perform(get(PATH).with(login(BOB))).andExpect(jsonPath("$.items").isEmpty());
    }

    private void wish(String user, String game) throws Exception {
        mvc.perform(
                        put("/api/v1/me/wishlist/games/" + game)
                                .with(login(user))
                                .with(csrf().asHeader()))
                .andExpect(status().isNoContent());
    }

    private static String game(int ordinal) {
        return "30000000-0000-4000-8000-00000000000" + ordinal;
    }

    private static String acknowledge(String game, LocalDate day) {
        return PATH + "/releases/" + game + "/" + day + "/read";
    }

    private static RequestPostProcessor login(String subject) {
        return oidcSession(
                token -> token.issuer("https://identity.example/realms/test").subject(subject));
    }
}
