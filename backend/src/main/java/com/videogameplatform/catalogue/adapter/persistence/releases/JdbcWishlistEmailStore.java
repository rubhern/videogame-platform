package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.application.wishlist.WishlistEmail;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.BudgetExhausted;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Claim;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Consent;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Delivery;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Game;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.NoLaunch;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.NoWork;
import com.videogameplatform.catalogue.application.wishlist.WishlistEmail.Outcome;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

public final class JdbcWishlistEmailStore implements WishlistEmail.Store {
    private static final String WITHDRAW =
            """
            UPDATE catalogue.wishlist_email_subscription
            SET recipient = NULL, capability = NULL, withdrawn_at = :now
            WHERE recipient IS NOT NULL AND
            """;

    private final NamedParameterJdbcOperations jdbc;
    private final TransactionOperations claims;
    private final TransactionOperations sends;

    public JdbcWishlistEmailStore(
            NamedParameterJdbcOperations jdbc,
            TransactionOperations claims,
            TransactionOperations sends) {
        this.jdbc = jdbc;
        this.claims = claims;
        this.sends = sends;
    }

    @Override
    public Optional<Consent> consent(UUID owner) {
        return jdbc
                .query(
                        """
                SELECT recipient IS NOT NULL AS enabled, accepted_at, withdrawn_at, notice_version
                FROM catalogue.wishlist_email_subscription WHERE user_id = :owner
                """,
                        Map.of("owner", owner),
                        (rs, row) -> {
                            var withdrawn = rs.getObject("withdrawn_at", OffsetDateTime.class);
                            return new Consent(
                                    rs.getBoolean("enabled"),
                                    rs.getObject("accepted_at", OffsetDateTime.class).toInstant(),
                                    withdrawn == null ? null : withdrawn.toInstant(),
                                    rs.getString("notice_version"));
                        })
                .stream()
                .findFirst();
    }

    @Override
    public void enable(UUID owner, String recipient, UUID capability, Instant now, String version) {
        jdbc.update(
                """
                INSERT INTO catalogue.wishlist_email_subscription
                    (user_id, recipient, capability, accepted_at, notice_version)
                VALUES (:owner, :recipient, :capability, :now, :version)
                ON CONFLICT (user_id) DO UPDATE
                SET recipient = EXCLUDED.recipient, capability = EXCLUDED.capability,
                    accepted_at = EXCLUDED.accepted_at, notice_version = EXCLUDED.notice_version,
                    withdrawn_at = NULL, next_scan_at = '-infinity'
                WHERE (wishlist_email_subscription.recipient, wishlist_email_subscription.notice_version)
                    IS DISTINCT FROM (EXCLUDED.recipient, EXCLUDED.notice_version)
                """,
                Map.of(
                        "owner",
                        owner,
                        "recipient",
                        recipient,
                        "capability",
                        capability,
                        "now",
                        at(now),
                        "version",
                        version));
    }

    @Override
    public void disable(UUID owner, Instant now) {
        jdbc.update(WITHDRAW + " user_id = :owner", Map.of("owner", owner, "now", at(now)));
    }

    @Override
    public void unsubscribe(UUID capability, Instant now) {
        jdbc.update(
                WITHDRAW + " capability = :capability",
                Map.of("capability", capability, "now", at(now)));
    }

    @Override
    public Claim claim(
            LocalDate day,
            Instant dayStarts,
            Instant now,
            Instant tomorrow,
            int dailyBudget,
            int gameLimit) {
        return claims.execute(
                status -> {
                    var candidate =
                            jdbc
                                    .query(
                                            """
                    SELECT user_id, capability FROM catalogue.wishlist_email_subscription
                    WHERE recipient IS NOT NULL AND next_scan_at <= :now
                    ORDER BY next_scan_at, user_id
                    LIMIT 1 FOR UPDATE SKIP LOCKED
                    """,
                                            Map.of("now", at(now)),
                                            (rs, row) ->
                                                    new Candidate(
                                                            rs.getObject("user_id", UUID.class),
                                                            rs.getObject("capability", UUID.class)))
                                    .stream()
                                    .findFirst()
                                    .orElse(null);
                    if (candidate == null) return new NoWork();

                    var games =
                            jdbc.query(
                                    """
                    WITH today AS MATERIALIZED (
                        SELECT r.game_id
                        FROM catalogue.release_snapshot r
                        JOIN catalogue.game_library_entry w ON w.user_id = :owner AND w.game_id = r.game_id
                        WHERE r.publication_id = %s AND r.exact_date = :day AND r.date_precision = 'day'
                          AND r.release_stage IN %s AND r.release_status NOT IN ('cancelled', 'delayed')
                          AND w.state = 'wished' AND w.wished_at < :dayStarts
                        GROUP BY r.game_id
                        ORDER BY r.game_id DESC
                        LIMIT :limit
                    )
                    SELECT s.game_id, s.slug, s.canonical_title FROM today t
                    JOIN catalogue.game_snapshot s ON s.game_id = t.game_id AND s.publication_id = %s
                    ORDER BY s.game_id DESC
                    """
                                            .formatted(
                                                    JdbcWishlistNotificationStore
                                                            .CURRENT_PUBLICATION,
                                                    ReleaseAttentionSql.LAUNCH_STAGES,
                                                    JdbcWishlistNotificationStore
                                                            .CURRENT_PUBLICATION),
                                    Map.of(
                                            "owner",
                                            candidate.owner(),
                                            "day",
                                            day,
                                            "dayStarts",
                                            at(dayStarts),
                                            "limit",
                                            gameLimit + 1),
                                    (rs, row) ->
                                            new Game(
                                                    rs.getString("game_id"),
                                                    rs.getString("slug"),
                                                    rs.getString("canonical_title")));
                    if (games.isEmpty()) {
                        // A late catalogue publish can still produce a notice during the sending
                        // window.
                        jdbc.update(
                                """
                        UPDATE catalogue.wishlist_email_subscription SET next_scan_at = :next WHERE user_id = :owner
                        """,
                                Map.of(
                                        "owner",
                                        candidate.owner(),
                                        "next",
                                        at(now.plus(Duration.ofHours(2)))));
                        return new NoLaunch();
                    }
                    // Re-enabling a subscription may reset its scan date. The last durable attempt
                    // still
                    // prevents another SMTP operation for this account and day.
                    int first =
                            jdbc.update(
                                    """
                    UPDATE catalogue.wishlist_email_subscription
                    SET last_attempt_on = :day, next_scan_at = :tomorrow
                    WHERE user_id = :owner AND last_attempt_on < :day
                    """,
                                    Map.of(
                                            "owner",
                                            candidate.owner(),
                                            "day",
                                            day,
                                            "tomorrow",
                                            at(tomorrow)));
                    if (first == 0) {
                        jdbc.update(
                                """
                        UPDATE catalogue.wishlist_email_subscription SET next_scan_at = :next WHERE user_id = :owner
                        """,
                                Map.of("owner", candidate.owner(), "next", at(tomorrow)));
                        return new NoLaunch();
                    }
                    int budget =
                            jdbc.update(
                                    """
                    INSERT INTO catalogue.wishlist_email_budget (day, attempts) VALUES (:day, 1)
                    ON CONFLICT (day) DO UPDATE SET attempts = wishlist_email_budget.attempts + 1
                    WHERE wishlist_email_budget.attempts < :cap
                    """,
                                    Map.of("day", day, "cap", dailyBudget));
                    if (budget == 0) {
                        status.setRollbackOnly();
                        return new BudgetExhausted();
                    }
                    return new Delivery(
                            candidate.owner(),
                            candidate.capability(),
                            day,
                            List.copyOf(games.subList(0, Math.min(games.size(), gameLimit))),
                            games.size() > gameLimit);
                });
    }

    @Override
    public Outcome withRecipient(Delivery delivery, Function<String, Outcome> send) {
        // The global quota and the durable one-attempt fence have already committed. Hold only
        // this subscription row so withdrawal can serialize with an in-flight SMTP operation.
        return sends.execute(
                status ->
                        jdbc
                                .query(
                                        """
                SELECT recipient FROM catalogue.wishlist_email_subscription
                WHERE user_id = :owner AND capability = :capability AND last_attempt_on = :day
                FOR UPDATE
                """,
                                        Map.of(
                                                "owner",
                                                delivery.owner(),
                                                "capability",
                                                delivery.capability(),
                                                "day",
                                                delivery.launchDay()),
                                        (rs, row) -> rs.getString("recipient"))
                                .stream()
                                .findFirst()
                                .map(send)
                                .orElse(Outcome.SUPPRESSED));
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private record Candidate(UUID owner, UUID capability) {}
}
