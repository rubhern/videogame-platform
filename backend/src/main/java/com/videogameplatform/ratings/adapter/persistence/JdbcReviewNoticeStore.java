package com.videogameplatform.ratings.adapter.persistence;

import com.videogameplatform.ratings.application.reviews.ReviewNotices.Waiting;
import com.videogameplatform.ratings.application.reviews.port.ReviewNoticeStore;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

/** One conditional update claims a notice, whichever instance runs it. */
public final class JdbcReviewNoticeStore implements ReviewNoticeStore {
    private static final int NAMED_GAMES = 10;

    private final NamedParameterJdbcOperations jdbc;
    private final TransactionOperations transaction;

    public JdbcReviewNoticeStore(
            NamedParameterJdbcOperations jdbc, TransactionOperations transaction) {
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    @Override
    public Optional<Waiting> claim(Instant now, Instant notBefore) {
        return transaction.execute(
                status -> {
                    int claimed =
                            jdbc.update(
                                    """
                                    UPDATE ratings.review_moderation
                                    SET notice_due = false, notice_not_before = :next
                                    WHERE notice_due
                                      AND (notice_not_before IS NULL OR notice_not_before <= :now)
                                    """,
                                    Map.of("now", timestamp(now), "next", timestamp(notBefore)));
                    if (claimed == 0) {
                        return Optional.empty();
                    }
                    var waiting = waiting();
                    if (waiting.pending() + waiting.reported() == 0) {
                        // Everything was decided meanwhile: keep the next notice immediate.
                        jdbc.update(
                                "UPDATE ratings.review_moderation SET notice_not_before = NULL",
                                Map.of());
                        return Optional.empty();
                    }
                    return Optional.of(waiting);
                });
    }

    @Override
    public void retry(Instant notBefore) {
        jdbc.update(
                "UPDATE ratings.review_moderation"
                        + " SET notice_due = true, notice_not_before = :next",
                Map.of("next", timestamp(notBefore)));
    }

    private Waiting waiting() {
        var titles =
                jdbc.queryForList(
                        """
                        SELECT g.canonical_title FROM (
                            SELECT game_id, min(attention_since) AS since FROM ratings.game_review
                            WHERE attention_since IS NOT NULL GROUP BY game_id
                            ORDER BY since, game_id LIMIT :games
                        ) waiting JOIN ratings.game_listing g USING (game_id)
                        ORDER BY waiting.since, g.game_id
                        """,
                        Map.of("games", NAMED_GAMES),
                        String.class);
        return jdbc.queryForObject(
                """
                SELECT count(*) FILTER (WHERE NOT draft_rejected) AS pending,
                       count(*) FILTER (WHERE open_reports > 0) AS reported
                FROM ratings.game_review WHERE attention_since IS NOT NULL
                """,
                Map.of(),
                (rs, row) -> new Waiting(rs.getLong("pending"), rs.getLong("reported"), titles));
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
