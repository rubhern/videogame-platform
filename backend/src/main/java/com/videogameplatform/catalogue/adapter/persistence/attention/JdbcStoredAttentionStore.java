package com.videogameplatform.catalogue.adapter.persistence.attention;

import com.videogameplatform.catalogue.application.attention.port.StoredAttentionStore;
import com.videogameplatform.catalogue.domain.AttentionLevels;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;

/**
 * PostgreSQL store of the catalogue-wide attention scale. The attention itself is computed by the
 * migration's {@code game_presentations}, the same function every presentation refresh uses, so
 * scoring again never disagrees with writing. Each method is one statement and one transaction.
 */
public final class JdbcStoredAttentionStore implements StoredAttentionStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(JdbcStoredAttentionStore.class);

    private final NamedParameterJdbcOperations jdbc;

    public JdbcStoredAttentionStore(NamedParameterJdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Scale scale() {
        return jdbc.queryForObject(
                """
                SELECT scale.*, last.synchronized_at,
                       scale.signals_checked_at IS NULL
                           OR last.synchronized_at > scale.signals_checked_at AS signals_due
                FROM catalogue.attention_scale scale
                CROSS JOIN (
                    SELECT coalesce(max(completed_at), 'epoch'::timestamptz) AS synchronized_at
                    FROM catalogue.synchronization_run
                ) last
                """,
                Map.of(),
                (rs, row) ->
                        new Scale(
                                rs.getLong("revision"),
                                new AttentionWeights(
                                        rs.getDouble("hype_weight"),
                                        rs.getDouble("want_weight"),
                                        rs.getDouble("visit_weight"),
                                        rs.getDouble("editorial_weight"),
                                        rs.getDouble("inherited_share"),
                                        rs.getDouble("re_release_share")),
                                new AttentionLevels(
                                        rs.getDouble("hype_level"),
                                        rs.getDouble("want_level"),
                                        rs.getDouble("visit_level")),
                                rs.getObject("synchronized_at", OffsetDateTime.class).toInstant(),
                                rs.getBoolean("signals_due")));
    }

    @Override
    public AttentionLevels strongestLevels(double inheritedShare) {
        return jdbc.queryForObject(
                "SELECT * FROM catalogue.strongest_attention_levels(:inheritedShare)",
                Map.of("inheritedShare", inheritedShare),
                (rs, row) ->
                        new AttentionLevels(
                                rs.getDouble("hype_level"),
                                rs.getDouble("want_level"),
                                rs.getDouble("visit_level")));
    }

    @Override
    public void replace(Scale replaced, AttentionWeights weights, AttentionLevels levels) {
        int rows =
                jdbc.update(
                        """
                        UPDATE catalogue.attention_scale SET revision = revision + 1,
                            hype_level = :hypeLevel, want_level = :wantLevel,
                            visit_level = :visitLevel, hype_weight = :hypeWeight,
                            want_weight = :wantWeight, visit_weight = :visitWeight,
                            editorial_weight = :editorialWeight,
                            inherited_share = :inheritedShare,
                            re_release_share = :reReleaseShare,
                            signals_checked_at = :synchronizedAt
                        WHERE revision = :revision
                        """,
                        compared(replaced)
                                .addValue("hypeLevel", levels.hypes())
                                .addValue("wantLevel", levels.wantToPlay())
                                .addValue("visitLevel", levels.visits())
                                .addValue("hypeWeight", weights.hypes())
                                .addValue("wantWeight", weights.wantToPlay())
                                .addValue("visitWeight", weights.visits())
                                .addValue("editorialWeight", weights.editorial())
                                .addValue("inheritedShare", weights.inheritedShare())
                                .addValue("reReleaseShare", weights.reReleaseShare()));
        if (rows == 1) {
            LOGGER.info(
                    "Release attention scale replaced by revision {}: scoring the catalogue again",
                    replaced.revision() + 1);
        }
    }

    @Override
    public void confirm(Scale compared) {
        jdbc.update(
                """
                UPDATE catalogue.attention_scale SET signals_checked_at = :synchronizedAt
                WHERE revision = :revision
                """,
                compared(compared));
    }

    @Override
    public int rescore(int games) {
        return jdbc.queryForObject(
                "SELECT catalogue.rescore_stale_presentations(:games)",
                Map.of("games", games),
                Integer.class);
    }

    private static MapSqlParameterSource compared(Scale scale) {
        return new MapSqlParameterSource()
                .addValue("revision", scale.revision())
                .addValue("synchronizedAt", scale.synchronizedAt().atOffset(ZoneOffset.UTC));
    }
}
