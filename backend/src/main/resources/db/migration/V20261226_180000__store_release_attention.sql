-- One editorial order for every general read (ADR-0057): the annual list, then the period list, then
-- provider interest. Each launch release stores its attention, so a date range only looks it up, and
-- Explorar catálogo reads the same value for the release that presents each game.

-- Fence the sources before reading them, as the earlier projections did.
LOCK TABLE catalogue.game_snapshot, catalogue.region, catalogue.release_snapshot,
    catalogue.game_genre, catalogue.game_community_score, catalogue.game_external_score,
    catalogue.game_featured_evidence, catalogue.game_attention_evidence,
    catalogue.editorial_attention_list, catalogue.editorial_attention_entry
    IN SHARE ROW EXCLUSIVE MODE;

-- Only launch releases with a signal or an editorial score have a row.
CREATE TABLE catalogue.release_attention (
    publication_id uuid NOT NULL,
    release_id uuid NOT NULL,
    game_id uuid NOT NULL,
    interest numeric(7, 4) NOT NULL CHECK (interest BETWEEN 0 AND 100),
    attention numeric(7, 4) NOT NULL CHECK (attention BETWEEN 0 AND 301),
    PRIMARY KEY (publication_id, release_id),
    FOREIGN KEY (publication_id, release_id)
        REFERENCES catalogue.release_snapshot (publication_id, release_id) ON DELETE CASCADE
);

COMMENT ON TABLE catalogue.release_attention IS
    'Release attention of each launch release (ATT-010). Orders, never shown.';
COMMENT ON COLUMN catalogue.release_attention.interest IS
    'Provider interest alone, 0-100 on the catalogue-wide scale.';
COMMENT ON COLUMN catalogue.release_attention.attention IS
    '200 + annual score, else 100 + period score, each with a fraction of the interest that breaks ties; else the interest.';

-- game_ids NULL reads every game.
CREATE FUNCTION catalogue.release_attentions(game_ids uuid[])
RETURNS SETOF catalogue.release_attention
LANGUAGE sql STABLE
SET search_path = pg_catalog, public
AS $$
    WITH source_releases AS (
        SELECT * FROM catalogue.release_snapshot WHERE game_ids IS NULL
        UNION ALL
        SELECT * FROM catalogue.release_snapshot WHERE game_id = ANY(game_ids)
    ), scored AS (
        SELECT rs.publication_id, rs.release_id, rs.game_id, editorial.annual, editorial.period,
               -- A fresh signal may pass the stored strongest one until the scale is replaced.
               least(100, 100 * (
                    scale.hype_weight * coalesce(ln(1 + signal.hype) / nullif(scale.hype_level, 0), 0)
                  + scale.want_weight
                    * coalesce(ln(1 + 1000000 * signal.want) / nullif(scale.want_level, 0), 0)
                  + scale.visit_weight
                    * coalesce(ln(1 + 1000000 * signal.visit) / nullif(scale.visit_level, 0), 0)
               ) / (scale.hype_weight + scale.want_weight + scale.visit_weight))::numeric AS interest
        FROM source_releases rs
        CROSS JOIN catalogue.attention_scale scale
        LEFT JOIN catalogue.game_featured_evidence hype ON hype.game_id = rs.game_id
        LEFT JOIN catalogue.game_attention_evidence share ON share.game_id = rs.game_id
        -- A launch staggered over platforms or regions within one calendar month is one launch.
        CROSS JOIN LATERAL (
            SELECT EXISTS (
                SELECT 1
                FROM catalogue.release_snapshot launch
                WHERE launch.publication_id = rs.publication_id
                  AND launch.game_id = rs.game_id
                  AND launch.period_end < date_trunc('month', rs.period_start)::date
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
            SELECT max(entry.score) FILTER (WHERE list.annual AND NOT earlier.launched) AS annual,
                   max(entry.score) FILTER (WHERE NOT list.annual) AS period
            FROM catalogue.editorial_attention_entry entry
            JOIN catalogue.editorial_attention_list list ON list.list_id = entry.list_id
            WHERE entry.game_id = rs.game_id
              AND NOT list.spanish
              AND rs.period_start IS NOT NULL
              AND daterange(list.range_from, list.range_to, '[]')
                  && daterange(rs.period_start, rs.period_end, '[]')
        ) editorial ON true
        WHERE rs.release_stage IN ('full_release', 'unknown')
          AND rs.release_status <> 'cancelled'
          AND (signal.hype > 0 OR signal.want > 0 OR signal.visit > 0
               OR coalesce(editorial.annual, editorial.period) IS NOT NULL)
    )
    SELECT publication_id, release_id, game_id, round(interest, 4),
           round(CASE WHEN annual IS NOT NULL THEN 200 + annual + interest / 200
                      WHEN period IS NOT NULL THEN 100 + period + interest / 200
                      ELSE interest END, 4)
    FROM scored
$$;

INSERT INTO catalogue.release_attention SELECT * FROM catalogue.release_attentions(NULL);
CREATE INDEX ix_release_attention_game ON catalogue.release_attention (game_id);
ANALYZE catalogue.release_attention;

-- The body is the one of V20261225_210000 with the stored attention of the presenting release.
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
           stored.attention,
           p.valid_from, p.valid_until
    FROM presented p
    JOIN catalogue.game_snapshot gs USING (publication_id, game_id)
    LEFT JOIN catalogue.game_community_score cs ON cs.game_id = p.game_id
    LEFT JOIN catalogue.game_external_score es
        ON es.game_id = p.game_id AND es.source_name = 'IGDB'
       AND es.score_kind = 'player' AND es.score IS NOT NULL
    LEFT JOIN catalogue.release_attention stored
        ON stored.publication_id = p.publication_id AND stored.release_id = p.release_id;
$$;

CREATE OR REPLACE FUNCTION catalogue.refresh_platform_game_presentations(game_ids uuid[])
RETURNS void LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    -- Read first: a change after this point leaves the games stale instead of falsely current.
    scored_on bigint := (SELECT revision FROM catalogue.attention_scale);
BEGIN
    INSERT INTO catalogue.platform_game_presentation_revision AS stored (game_id, scale_revision)
        SELECT game_id, scored_on
        FROM catalogue.game WHERE game_id = ANY(game_ids) ORDER BY game_id
        ON CONFLICT (game_id) DO UPDATE
            SET revision = NOT stored.revision, scale_revision = EXCLUDED.scale_revision;

    DELETE FROM catalogue.release_attention WHERE game_id = ANY(game_ids);
    INSERT INTO catalogue.release_attention SELECT * FROM catalogue.release_attentions(game_ids);

    DELETE FROM catalogue.platform_game_presentation WHERE game_id = ANY(game_ids);
    DELETE FROM catalogue.catalogue_game_presentation WHERE game_id = ANY(game_ids);
    INSERT INTO catalogue.platform_game_presentation
        SELECT * FROM catalogue.game_presentations(game_ids, false);
    INSERT INTO catalogue.catalogue_game_presentation
        SELECT * FROM catalogue.game_presentations(game_ids, true);
END;
$$;

-- The body is the one of V20261225_100000 with the stored release attention as its evidence.
CREATE OR REPLACE FUNCTION catalogue.rescore_stale_presentations(batch_size integer)
RETURNS integer LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    scored_on bigint := (SELECT revision FROM catalogue.attention_scale);
    batch uuid[];
    signalled uuid[];
BEGIN
    SELECT array_agg(game_id) INTO batch
    FROM (
        SELECT game_id
        FROM catalogue.platform_game_presentation_revision
        WHERE scale_revision < scored_on
        ORDER BY scale_revision
        LIMIT batch_size
        FOR UPDATE SKIP LOCKED
    ) stale;
    IF batch IS NULL THEN
        RETURN 0;
    END IF;

    SELECT array_agg(game_id) INTO signalled
    FROM unnest(batch) stale(game_id)
    WHERE EXISTS (SELECT 1 FROM catalogue.game_featured_evidence evidence
                  WHERE evidence.game_id = stale.game_id AND evidence.hypes > 0)
       OR EXISTS (SELECT 1 FROM catalogue.game_attention_evidence evidence
                  WHERE evidence.game_id = stale.game_id)
       OR EXISTS (SELECT 1 FROM catalogue.editorial_attention_entry entry
                  WHERE entry.game_id = stale.game_id)
       OR EXISTS (SELECT 1 FROM catalogue.release_attention scored
                  WHERE scored.game_id = stale.game_id);

    UPDATE catalogue.platform_game_presentation_revision
        SET scale_revision = scored_on
        WHERE game_id = ANY(batch) AND game_id <> ALL(coalesce(signalled, '{}'));
    IF signalled IS NOT NULL THEN
        PERFORM catalogue.refresh_platform_game_presentations(signalled);
    END IF;
    RETURN cardinality(batch);
END;
$$;

-- Rows without attention before and after are left alone.
UPDATE catalogue.platform_game_presentation presentation
    SET attention = (SELECT stored.attention FROM catalogue.release_attention stored
                     WHERE stored.publication_id = presentation.publication_id
                       AND stored.release_id = presentation.release_id)
    WHERE presentation.attention IS NOT NULL
       OR EXISTS (SELECT 1 FROM catalogue.release_attention stored
                  WHERE stored.publication_id = presentation.publication_id
                    AND stored.release_id = presentation.release_id);
UPDATE catalogue.catalogue_game_presentation presentation
    SET attention = (SELECT stored.attention FROM catalogue.release_attention stored
                     WHERE stored.publication_id = presentation.publication_id
                       AND stored.release_id = presentation.release_id)
    WHERE presentation.attention IS NOT NULL
       OR EXISTS (SELECT 1 FROM catalogue.release_attention stored
                  WHERE stored.publication_id = presentation.publication_id
                    AND stored.release_id = presentation.release_id);
