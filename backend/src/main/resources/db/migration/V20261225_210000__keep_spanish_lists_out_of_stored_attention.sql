-- The stored attention is the general interest of a game (ATT-010, ADR-0056). An editorial list of
-- Spanish-developed games orders only their own views (ATT-009, ADR-0055), so it never counts here.
-- The body is the one of V20261225_100000 with that single condition added.
CREATE OR REPLACE FUNCTION catalogue.game_presentations(game_ids uuid[], whole_catalogue boolean)
RETURNS SETOF catalogue.platform_game_presentation
LANGUAGE sql STABLE
SET search_path = pg_catalog, public
AS $$
    -- Static precedence follows ReleasePresentationOrder. The best rank among
    -- already occurred releases can only improve as more dates come into effect.
    WITH source_releases AS (
        SELECT * FROM catalogue.release_snapshot WHERE game_ids IS NULL
        UNION ALL
        SELECT * FROM catalogue.release_snapshot WHERE game_id = ANY(game_ids)
    ), candidates AS (
        SELECT rs.publication_id, rs.platform_id, rs.game_id, rs.release_id,
               CASE WHEN whole_catalogue THEN NULL ELSE rs.platform_id END AS scope_id,
               rs.period_start, rs.period_end,
               extract(year FROM rs.period_start)::integer AS known_year,
               rs.release_stage IN ('full_release', 'unknown') AS full_launch,
               region.code AS region_code,
               ARRAY[
                   CASE rs.release_status WHEN 'delayed' THEN 1 ELSE 0 END,
                   CASE rs.release_stage WHEN 'full_release' THEN 0 ELSE 1 END,
                   CASE rs.review_status WHEN 'required' THEN 1 ELSE 0 END,
                   CASE rs.verification_level WHEN 'verified' THEN 0 ELSE 1 END,
                   CASE rs.date_precision WHEN 'day' THEN 1 WHEN 'month' THEN 2
                       WHEN 'quarter' THEN 3 WHEN 'year' THEN 4 ELSE 5 END,
                   CASE region.code WHEN 'worldwide' THEN 0 WHEN 'unknown' THEN 2 ELSE 1 END
               ]::smallint[] AS precedence,
               CASE
                   WHEN rs.release_status = 'delayed' THEN NULL
                   WHEN rs.date_precision = 'day' THEN rs.exact_date
                   WHEN rs.date_precision <> 'unknown' THEN rs.period_end + 1
                   WHEN rs.release_status = 'released' THEN '-infinity'::date
               END AS occurs_on
        FROM source_releases rs
        JOIN catalogue.region region ON region.region_id = rs.region_id
        WHERE rs.release_status <> 'cancelled'
    ), ranked AS MATERIALIZED (
        SELECT *, row_number() OVER (
            PARTITION BY publication_id, game_id, scope_id
            ORDER BY precedence, period_end, region_code, release_id
        ) AS rank
        FROM candidates
    ), initial AS (
        SELECT DISTINCT ON (publication_id, game_id, scope_id)
               publication_id, game_id, scope_id, '-infinity'::date AS starts_on,
               rank, (CASE WHEN occurs_on IS NULL THEN 2 ELSE 1 END)::smallint AS occurrence
        FROM ranked
        ORDER BY publication_id, game_id, scope_id,
                 CASE WHEN occurs_on = '-infinity' THEN 0 WHEN occurs_on IS NULL THEN 2 ELSE 1 END,
                 rank
    ), occurrences AS (
        SELECT publication_id, game_id, scope_id, occurs_on AS starts_on, min(rank) AS rank
        FROM ranked
        WHERE occurs_on IS NOT NULL
        GROUP BY publication_id, game_id, scope_id, occurs_on
    ), winners AS (
        SELECT publication_id, game_id, scope_id, starts_on,
               min(rank) OVER (
                   PARTITION BY publication_id, game_id, scope_id ORDER BY starts_on
                   ROWS UNBOUNDED PRECEDING
               ) AS rank,
               0::smallint AS occurrence
        FROM occurrences
        UNION ALL
        SELECT i.*
        FROM initial i
        WHERE NOT EXISTS (
            SELECT 1 FROM occurrences o
            WHERE (o.publication_id, o.game_id) = (i.publication_id, i.game_id)
              AND o.scope_id IS NOT DISTINCT FROM i.scope_id
              AND o.starts_on = '-infinity'
        )
    ), changes AS (
        SELECT *, lag(rank) OVER timeline AS previous_rank,
               lag(occurrence) OVER timeline AS previous_occurrence
        FROM winners
        WINDOW timeline AS (PARTITION BY publication_id, game_id, scope_id ORDER BY starts_on)
    ), intervals AS (
        SELECT *, lead(starts_on) OVER (
            PARTITION BY publication_id, game_id, scope_id ORDER BY starts_on
        ) AS ends_on
        FROM changes
        WHERE (rank, occurrence) IS DISTINCT FROM (previous_rank, previous_occurrence)
    ), presented AS (
        SELECT r.*, i.occurrence,
               i.starts_on AS valid_from, coalesce(i.ends_on, 'infinity'::date) AS valid_until
        FROM intervals i
        JOIN ranked r
          ON (r.publication_id, r.game_id, r.rank) = (i.publication_id, i.game_id, i.rank)
         AND r.scope_id IS NOT DISTINCT FROM i.scope_id
    )
    SELECT p.publication_id, p.platform_id, p.game_id,
           daterange(nullif(p.valid_from, '-infinity'), nullif(p.valid_until, 'infinity'), '[)'),
           p.release_id, p.occurrence,
           p.precedence, p.region_code, p.period_end, p.precedence[5], p.known_year,
           gs.normalized_title,
           ARRAY(SELECT gg.genre_id FROM catalogue.game_genre gg
                 WHERE gg.game_id = p.game_id ORDER BY gg.genre_id),
           cs.mean, cs.rating_count, round(es.score / 10, 1), es.score_count,
           -- ReleaseAttentionSql is the same policy over a request's candidates.
           CASE WHEN p.full_launch
                     AND (signal.hype > 0 OR signal.want > 0 OR signal.visit > 0
                          OR editorial.score IS NOT NULL)
           THEN round(((1 - scale.editorial_weight) * 100 * (
                    scale.hype_weight * coalesce(ln(1 + signal.hype) / nullif(scale.hype_level, 0), 0)
                  + scale.want_weight
                    * coalesce(ln(1 + 1000000 * signal.want) / nullif(scale.want_level, 0), 0)
                  + scale.visit_weight
                    * coalesce(ln(1 + 1000000 * signal.visit) / nullif(scale.visit_level, 0), 0)
                ) / (scale.hype_weight + scale.want_weight + scale.visit_weight)
                + scale.editorial_weight * coalesce(editorial.score, 0))::numeric, 4)
           END,
           p.valid_from, p.valid_until
    FROM presented p
    CROSS JOIN catalogue.attention_scale scale
    JOIN catalogue.game_snapshot gs USING (publication_id, game_id)
    LEFT JOIN catalogue.game_community_score cs ON cs.game_id = p.game_id
    LEFT JOIN catalogue.game_external_score es
        ON es.game_id = p.game_id AND es.source_name = 'IGDB'
       AND es.score_kind = 'player' AND es.score IS NOT NULL
    LEFT JOIN catalogue.game_featured_evidence hype ON hype.game_id = p.game_id
    LEFT JOIN catalogue.game_attention_evidence share ON share.game_id = p.game_id
    CROSS JOIN LATERAL (
        SELECT EXISTS (
            SELECT 1
            FROM catalogue.release_snapshot launch
            WHERE launch.publication_id = p.publication_id
              AND launch.game_id = p.game_id
              AND launch.period_start < p.period_start
              AND launch.period_end < p.period_start
              AND launch.release_stage IN ('full_release', 'unknown')
              AND launch.release_status NOT IN ('cancelled', 'delayed')
        ) AS launched
        OFFSET 0
    ) earlier
    CROSS JOIN LATERAL (
        SELECT coalesce(CASE WHEN earlier.launched THEN hype.hypes * scale.re_release_share
                   ELSE greatest(hype.hypes, share.parent_hypes * scale.inherited_share) END, 0) AS hype,
               coalesce(CASE WHEN earlier.launched THEN share.want_to_play * scale.re_release_share
                   ELSE greatest(share.want_to_play,
                                 share.parent_want_to_play * scale.inherited_share) END, 0) AS want,
               coalesce(CASE WHEN earlier.launched THEN share.visits * scale.re_release_share
                   ELSE greatest(share.visits, share.parent_visits * scale.inherited_share) END, 0) AS visit
        OFFSET 0
    ) signal
    LEFT JOIN LATERAL (
        SELECT coalesce(max(entry.score) FILTER (WHERE list.annual),
                        max(entry.score) FILTER (WHERE NOT list.annual)) AS score
        FROM catalogue.editorial_attention_entry entry
        JOIN catalogue.editorial_attention_list list ON list.list_id = entry.list_id
        WHERE entry.game_id = p.game_id
          AND NOT list.spanish
          AND (NOT list.annual OR NOT earlier.launched)
          AND p.period_start IS NOT NULL
          AND daterange(list.range_from, list.range_to, '[]')
              && daterange(p.period_start, p.period_end, '[]')
    ) editorial ON true
$$;

-- Score again the games such a list already names.
UPDATE catalogue.platform_game_presentation_revision
    SET scale_revision = 0
    WHERE game_id IN (
        SELECT entry.game_id
        FROM catalogue.editorial_attention_entry entry
        JOIN catalogue.editorial_attention_list list ON list.list_id = entry.list_id
        WHERE list.spanish);
