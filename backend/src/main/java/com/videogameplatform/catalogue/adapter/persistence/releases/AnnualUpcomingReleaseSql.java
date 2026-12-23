package com.videogameplatform.catalogue.adapter.persistence.releases;

/** Qualifying evidence shared by annual discovery and the editorial file preview. */
public final class AnnualUpcomingReleaseSql {
    private static final String IN_YEAR =
            """
            rs.period_start IS NOT NULL AND rs.period_end IS NOT NULL
            AND daterange(rs.period_start, rs.period_end, '[]')
                && daterange(CAST(:rangeFrom AS date), CAST(:rangeTo AS date), '[]')
            AND rs.period_start >= CAST(:rangeFrom AS date)
            AND rs.period_end <= CAST(:rangeTo AS date)
            AND rs.date_precision IN ('day', 'month', 'quarter', 'year')
            AND rs.release_status NOT IN ('cancelled', 'delayed')
            AND rs.review_status <> 'required'
            AND rs.release_stage IN %1$s
            """
                    .formatted(ReleaseAttentionSql.LAUNCH_STAGES);

    /** A past launch in the selected year counts. A launch before that year makes it a re-release. */
    public static final String FIRST_IN_YEAR =
            IN_YEAR
                    + """
            AND NOT EXISTS (
                SELECT 1 FROM catalogue.release_snapshot launched
                WHERE launched.publication_id = rs.publication_id
                  AND launched.game_id = rs.game_id
                  AND launched.release_stage IN %1$s
                  AND launched.release_status NOT IN ('cancelled', 'delayed')
                  AND launched.period_end < CAST(:rangeFrom AS date)
            )
            """
                            .formatted(ReleaseAttentionSql.LAUNCH_STAGES);

    public static final String PREDICATE =
            FIRST_IN_YEAR
                    + """
            AND NOT EXISTS (
                SELECT 1
                FROM catalogue.release_snapshot launched
                WHERE launched.publication_id = rs.publication_id
                  AND launched.game_id = rs.game_id
                  AND launched.release_stage IN %1$s
                  AND launched.release_status NOT IN ('cancelled', 'delayed')
                  AND launched.review_status <> 'required'
                  AND (
                      launched.release_status = 'released'
                      OR (launched.date_precision = 'day'
                          AND launched.period_end <= CAST(:evaluatedOn AS date))
                      OR (launched.date_precision IN ('month', 'quarter', 'year')
                          AND launched.period_end < CAST(:evaluatedOn AS date))
                  )
                OFFSET 0
            )
            """
                            .formatted(ReleaseAttentionSql.LAUNCH_STAGES);

    private AnnualUpcomingReleaseSql() {}
}
