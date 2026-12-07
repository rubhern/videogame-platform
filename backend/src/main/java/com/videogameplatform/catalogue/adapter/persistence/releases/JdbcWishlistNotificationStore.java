package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.adapter.persistence.CatalogueCoverReferenceRowMapper;
import com.videogameplatform.catalogue.adapter.persistence.CatalogueReadTransaction;
import com.videogameplatform.catalogue.application.wishlist.port.WishlistNotificationStore;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.transaction.support.TransactionOperations;

public final class JdbcWishlistNotificationStore implements WishlistNotificationStore {
    static final String CURRENT_PUBLICATION =
            "(SELECT publication_id FROM catalogue.catalogue_publication WHERE is_current)";

    private static final String RELEASE_ELIGIBILITY =
            """
                    r.publication_id = %s
                    AND r.date_precision = 'day'
                    AND r.release_status NOT IN ('cancelled', 'delayed')
                    AND r.release_stage IN %s
                    AND w.wished_at < (CAST(r.exact_date AS timestamp) AT TIME ZONE :zone)
            """
                    .formatted(CURRENT_PUBLICATION, ReleaseAttentionSql.LAUNCH_STAGES);

    private static final String UNREAD =
            """
            WITH pending AS MATERIALIZED (
                SELECT r.exact_date, r.game_id
                FROM catalogue.release_snapshot r
                JOIN catalogue.game_library_entry w
                  ON w.user_id = :owner AND w.game_id = r.game_id AND w.state = 'wished'
                WHERE r.exact_date BETWEEN :from AND :to
                  AND (w.last_release_notice_read_on IS NULL OR w.last_release_notice_read_on < r.exact_date)
                  AND %s
                GROUP BY r.exact_date, r.game_id
                ORDER BY r.exact_date DESC, r.game_id DESC
                LIMIT :limit
            )
            SELECT p.exact_date, p.game_id::text, gs.slug, gs.canonical_title, gs.cover_alternative_text,
                   gs.cover_usage_mode, gs.cover_reference, gs.cover_source, gs.cover_source_url
            FROM pending p
            JOIN catalogue.game_snapshot gs ON gs.publication_id = %s AND gs.game_id = p.game_id
            ORDER BY p.exact_date DESC, p.game_id DESC
            """
                    .formatted(RELEASE_ELIGIBILITY, CURRENT_PUBLICATION);

    private static final String MARK_READ =
            """
            UPDATE catalogue.game_library_entry w
            SET last_release_notice_read_on = :day
            WHERE w.user_id = :owner AND w.game_id = :game AND w.state = 'wished'
              AND (w.last_release_notice_read_on IS NULL OR w.last_release_notice_read_on < :day)
              AND EXISTS (
                  SELECT 1 FROM catalogue.release_snapshot r
                  WHERE r.game_id = w.game_id AND r.exact_date = :day AND %s
              )
            """
                    .formatted(RELEASE_ELIGIBILITY);

    private final NamedParameterJdbcOperations jdbc;
    private final TransactionOperations reads;

    public JdbcWishlistNotificationStore(
            NamedParameterJdbcOperations jdbc, TransactionOperations reads) {
        this.jdbc = jdbc;
        this.reads = reads;
    }

    @Override
    public List<ReleaseRow> unread(
            UUID owner, LocalDate from, LocalDate to, ZoneId zone, int limit) {
        return CatalogueReadTransaction.execute(
                reads,
                status ->
                        jdbc.query(
                                UNREAD,
                                Map.of(
                                        "owner",
                                        owner,
                                        "from",
                                        from,
                                        "to",
                                        to,
                                        "zone",
                                        zone.getId(),
                                        "limit",
                                        limit),
                                (rs, row) ->
                                        new ReleaseRow(
                                                rs.getString("game_id"),
                                                rs.getString("slug"),
                                                rs.getString("canonical_title"),
                                                CatalogueCoverReferenceRowMapper.map(rs),
                                                rs.getObject("exact_date", LocalDate.class))));
    }

    @Override
    public void markRead(UUID owner, UUID game, LocalDate day, ZoneId zone) {
        jdbc.update(
                MARK_READ, Map.of("owner", owner, "game", game, "day", day, "zone", zone.getId()));
    }
}
