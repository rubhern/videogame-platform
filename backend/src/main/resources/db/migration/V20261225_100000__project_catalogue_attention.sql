-- Explorar catálogo scored every game of its scope on each request. Each presentation now stores
-- its release attention on one catalogue-wide scale, and the whole catalogue has a projection of
-- its own, so a page is an index prefix whatever the catalogue holds (ADR-0056).

-- Fence the sources before reading them, as the first projection did.
LOCK TABLE catalogue.game_snapshot, catalogue.region, catalogue.release_snapshot,
    catalogue.game_genre, catalogue.game_community_score, catalogue.game_external_score,
    catalogue.game_featured_evidence, catalogue.game_attention_evidence,
    catalogue.editorial_attention_list, catalogue.editorial_attention_entry
    IN SHARE ROW EXCLUSIVE MODE;

-- The strongest signals and the operator weights the stored attention was computed with. A
-- presentation is stale while its game names an older revision.
CREATE TABLE catalogue.attention_scale (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    revision bigint NOT NULL CHECK (revision > 0),
    hype_level double precision NOT NULL CHECK (hype_level >= 0),
    want_level double precision NOT NULL CHECK (want_level >= 0),
    visit_level double precision NOT NULL CHECK (visit_level >= 0),
    hype_weight double precision NOT NULL CHECK (hype_weight >= 0),
    want_weight double precision NOT NULL CHECK (want_weight >= 0),
    visit_weight double precision NOT NULL CHECK (visit_weight >= 0),
    editorial_weight double precision NOT NULL CHECK (editorial_weight BETWEEN 0 AND 1),
    inherited_share double precision NOT NULL CHECK (inherited_share BETWEEN 0 AND 1),
    re_release_share double precision NOT NULL CHECK (re_release_share BETWEEN 0 AND 1),
    -- The end of the last synchronization the strongest signals were compared after.
    signals_checked_at timestamptz,
    CHECK (hype_weight + want_weight + visit_weight > 0)
);

COMMENT ON TABLE catalogue.attention_scale IS
    'Catalogue-wide scale and weights of the stored release attention (ATT-010).';

-- The strongest level each signal reaches, a parent's one after the share a derived game keeps.
CREATE FUNCTION catalogue.strongest_attention_levels(
    inherited_share double precision,
    OUT hype_level double precision,
    OUT want_level double precision,
    OUT visit_level double precision)
LANGUAGE sql STABLE
SET search_path = pg_catalog, public
AS $$
    SELECT ln(1 + coalesce(greatest(own.hypes, parent.hypes * inherited_share), 0)),
           ln(1 + 1000000 * coalesce(greatest(parent.own_want, parent.want * inherited_share), 0)),
           ln(1 + 1000000 * coalesce(greatest(parent.own_visits, parent.visits * inherited_share), 0))
    FROM (SELECT max(hypes)::double precision AS hypes FROM catalogue.game_featured_evidence) own
    CROSS JOIN (
        SELECT max(want_to_play) AS own_want, max(visits) AS own_visits,
               max(parent_hypes)::double precision AS hypes,
               max(parent_want_to_play) AS want, max(parent_visits) AS visits
        FROM catalogue.game_attention_evidence
    ) parent
$$;

-- Start from the operator's current weights, so the first reconciliation finds nothing to redo.
INSERT INTO catalogue.attention_scale
    (revision, hype_level, want_level, visit_level, hype_weight, want_weight, visit_weight,
     editorial_weight, inherited_share, re_release_share)
SELECT 1, strongest.hype_level, strongest.want_level, strongest.visit_level,
       weights.hype, weights.want, weights.visit,
       weights.editorial, weights.inherited, weights.re_release
FROM (
    SELECT coalesce(max(setting_value) FILTER (WHERE setting_key = 'attention.hypes-weight'), 1) AS hype,
           coalesce(max(setting_value) FILTER (WHERE setting_key = 'attention.want-to-play-weight'), 1) AS want,
           coalesce(max(setting_value) FILTER (WHERE setting_key = 'attention.visits-weight'), 1) AS visit,
           coalesce(max(setting_value) FILTER (WHERE setting_key = 'attention.editorial-weight'), 0.5) AS editorial,
           coalesce(max(setting_value) FILTER (WHERE setting_key = 'attention.inherited-share'), 0.5) AS inherited,
           coalesce(max(setting_value) FILTER (WHERE setting_key = 'attention.re-release-share'), 0.5) AS re_release
    FROM catalogue.product_setting
) weights
CROSS JOIN LATERAL catalogue.strongest_attention_levels(weights.inherited::double precision) strongest;

-- Refill the projection instead of updating every row, which would leave a dead copy of each.
DROP INDEX catalogue.ix_platform_game_presented_latest;
DROP INDEX catalogue.ix_platform_game_presented_earliest;
DROP INDEX catalogue.ix_platform_game_presented_title_asc;
DROP INDEX catalogue.ix_platform_game_presented_title_desc;
DROP INDEX catalogue.ix_platform_game_presented_community;
DROP INDEX catalogue.ix_platform_game_presented_player;
DROP INDEX catalogue.ix_platform_game_presented_genres;
TRUNCATE catalogue.platform_game_presentation;
ALTER TABLE catalogue.platform_game_presentation
    ADD COLUMN attention numeric(7, 4),
    -- The bounds of valid_on as plain dates: a count compares every game of its scope with the
    -- evaluation date, and unpacking the range costs several times more than comparing two dates.
    ADD COLUMN valid_from date NOT NULL,
    ADD COLUMN valid_until date NOT NULL,
    ADD CONSTRAINT ck_platform_game_presentation_validity CHECK (
        valid_on = daterange(nullif(valid_from, '-infinity'), nullif(valid_until, 'infinity'), '[)'));

COMMENT ON COLUMN catalogue.platform_game_presentation.attention IS
    'Release attention on the catalogue-wide scale; NULL without any signal. Orders, never shown.';

-- The winner across every platform. platform_id names the platform of the winning release.
CREATE TABLE catalogue.catalogue_game_presentation (
    LIKE catalogue.platform_game_presentation INCLUDING COMMENTS INCLUDING CONSTRAINTS,
    PRIMARY KEY (game_id, publication_id, valid_on WITHOUT OVERLAPS),
    FOREIGN KEY (publication_id, game_id)
        REFERENCES catalogue.game_snapshot (publication_id, game_id) ON DELETE CASCADE
);

COMMENT ON TABLE catalogue.catalogue_game_presentation IS
    'The release that presents each game across all platforms, with its validity and order keys.';

DROP FUNCTION catalogue.platform_game_presentations(uuid[]);

-- game_ids NULL reads every game. whole_catalogue chooses one winner per game instead of one per
-- game and platform.
CREATE FUNCTION catalogue.game_presentations(game_ids uuid[], whole_catalogue boolean)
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
          AND (NOT list.annual OR NOT earlier.launched)
          AND p.period_start IS NOT NULL
          AND daterange(list.range_from, list.range_to, '[]')
              && daterange(p.period_start, p.period_end, '[]')
    ) editorial ON true
$$;

-- The scale each game was last scored on; 0 once its signals change. Every refresh of a game still
-- serializes on its row.
ALTER TABLE catalogue.platform_game_presentation_revision
    ADD COLUMN scale_revision bigint NOT NULL DEFAULT 0;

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

    DELETE FROM catalogue.platform_game_presentation WHERE game_id = ANY(game_ids);
    DELETE FROM catalogue.catalogue_game_presentation WHERE game_id = ANY(game_ids);
    INSERT INTO catalogue.platform_game_presentation
        SELECT * FROM catalogue.game_presentations(game_ids, false);
    INSERT INTO catalogue.catalogue_game_presentation
        SELECT * FROM catalogue.game_presentations(game_ids, true);
END;
$$;

-- Scores again a bounded batch of the stale games, those with changed signals first, and answers
-- how many it settled. A game another writer holds is skipped and stays stale for a later batch, so
-- this never waits for one. A game without signals has no attention on any scale.
CREATE FUNCTION catalogue.rescore_stale_presentations(batch_size integer)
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
       OR EXISTS (SELECT 1 FROM catalogue.catalogue_game_presentation scored
                  WHERE scored.game_id = stale.game_id AND scored.attention IS NOT NULL)
       OR EXISTS (SELECT 1 FROM catalogue.platform_game_presentation scored
                  WHERE scored.game_id = stale.game_id AND scored.attention IS NOT NULL);

    UPDATE catalogue.platform_game_presentation_revision
        SET scale_revision = scored_on
        WHERE game_id = ANY(batch) AND game_id <> ALL(coalesce(signalled, '{}'));
    IF signalled IS NOT NULL THEN
        PERFORM catalogue.refresh_platform_game_presentations(signalled);
    END IF;
    RETURN cardinality(batch);
END;
$$;

-- Each platform's rows start together, because a scope of several platforms reads the table.
INSERT INTO catalogue.platform_game_presentation
    SELECT * FROM catalogue.game_presentations(NULL, false)
    ORDER BY publication_id, platform_id, known_year;
INSERT INTO catalogue.catalogue_game_presentation
    SELECT * FROM catalogue.game_presentations(NULL, true);
INSERT INTO catalogue.platform_game_presentation_revision (game_id, scale_revision)
    SELECT game_id, 1 FROM catalogue.game
    ON CONFLICT (game_id) DO UPDATE SET scale_revision = 1;

CREATE INDEX ix_game_presentation_stale
    ON catalogue.platform_game_presentation_revision (scale_revision);

-- One prefix per order. Each ends in the game, so the page never sorts its scope, and carries the
-- validity, so the games before the page are skipped without reading the table.
CREATE INDEX ix_platform_game_presented_attention ON catalogue.platform_game_presentation
    (publication_id, platform_id, attention DESC NULLS LAST,
     period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_platform_game_presented_latest ON catalogue.platform_game_presentation
    (publication_id, platform_id, period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_platform_game_presented_earliest ON catalogue.platform_game_presentation
    (publication_id, platform_id, period_end, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_platform_game_presented_title_asc ON catalogue.platform_game_presentation
    (publication_id, platform_id, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_platform_game_presented_title_desc ON catalogue.platform_game_presentation
    (publication_id, platform_id, normalized_title DESC, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_platform_game_presented_community ON catalogue.platform_game_presentation
    (publication_id, platform_id, community_mean DESC NULLS LAST, community_rating_count DESC NULLS LAST,
     period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_platform_game_presented_player ON catalogue.platform_game_presentation
    (publication_id, platform_id, player_score DESC NULLS LAST, player_score_count DESC NULLS LAST,
     period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_platform_game_presented_genres ON catalogue.platform_game_presentation
    USING gin (genre_ids);
-- Counts a scope and finds its first and last year without reading the table. Every key repeats
-- across thousands of games, so deduplication keeps it a fraction of the other indexes.
CREATE INDEX ix_platform_game_presented_year ON catalogue.platform_game_presentation
    (publication_id, platform_id, known_year, occurrence, valid_from, valid_until);
-- Answers every filter and any order without reading the table, at the cost of its count.
CREATE INDEX ix_platform_game_presented_filters ON catalogue.platform_game_presentation
    (publication_id, platform_id, known_year, occurrence)
    INCLUDE (valid_from, valid_until, genre_ids, game_id, attention, period_end, precision_rank,
             normalized_title, community_mean, community_rating_count, player_score,
             player_score_count);

CREATE INDEX ix_catalogue_game_presented_attention ON catalogue.catalogue_game_presentation
    (publication_id, attention DESC NULLS LAST,
     period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_latest ON catalogue.catalogue_game_presentation
    (publication_id, period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_earliest ON catalogue.catalogue_game_presentation
    (publication_id, period_end, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_title_asc ON catalogue.catalogue_game_presentation
    (publication_id, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_title_desc ON catalogue.catalogue_game_presentation
    (publication_id, normalized_title DESC, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_community ON catalogue.catalogue_game_presentation
    (publication_id, community_mean DESC NULLS LAST, community_rating_count DESC NULLS LAST,
     period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_player ON catalogue.catalogue_game_presentation
    (publication_id, player_score DESC NULLS LAST, player_score_count DESC NULLS LAST,
     period_end DESC NULLS LAST, precision_rank, normalized_title, game_id)
    INCLUDE (valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_genres ON catalogue.catalogue_game_presentation
    USING gin (genre_ids);
CREATE INDEX ix_catalogue_game_presented_year ON catalogue.catalogue_game_presentation
    (publication_id, known_year, occurrence, valid_from, valid_until);
CREATE INDEX ix_catalogue_game_presented_filters ON catalogue.catalogue_game_presentation
    (publication_id, known_year, occurrence)
    INCLUDE (valid_from, valid_until, genre_ids, game_id, attention, period_end, precision_rank,
             normalized_title, community_mean, community_rating_count, player_score,
             player_score_count);

-- An index-only count needs recently vacuumed pages; the default waits for a fifth of the table.
ALTER TABLE catalogue.platform_game_presentation SET
    (autovacuum_vacuum_scale_factor = 0.02, autovacuum_vacuum_insert_scale_factor = 0.02);
ALTER TABLE catalogue.catalogue_game_presentation SET
    (autovacuum_vacuum_scale_factor = 0.02, autovacuum_vacuum_insert_scale_factor = 0.02);

CREATE OR REPLACE FUNCTION catalogue.refresh_platform_game_presentations_after_write()
RETURNS trigger LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    affected_sql text;
    batch uuid[];
BEGIN
    IF TG_TABLE_NAME = 'game_snapshot' THEN
        -- Release snapshots reference an existing game snapshot. Only title edits
        -- can invalidate the projection without also writing a release snapshot.
        affected_sql := '
            SELECT n.game_id FROM new_rows n JOIN old_rows o USING (publication_id, game_id)
            WHERE n.normalized_title IS DISTINCT FROM o.normalized_title';
    ELSIF TG_TABLE_NAME = 'region' THEN
        affected_sql := '
            SELECT DISTINCT rs.game_id FROM new_rows n JOIN old_rows o USING (region_id)
            JOIN catalogue.release_snapshot rs USING (region_id)
            WHERE n.code IS DISTINCT FROM o.code';
    ELSIF TG_TABLE_NAME = 'game_external_score' AND TG_OP = 'UPDATE' THEN
        -- Every synchronization observes the score again; most observations repeat the last one.
        affected_sql := '
            SELECT n.game_id FROM new_rows n JOIN old_rows o USING (game_id, source_name, score_kind)
            WHERE (n.score, n.score_count) IS DISTINCT FROM (o.score, o.score_count)';
    ELSIF TG_OP = 'INSERT' THEN
        affected_sql := 'SELECT DISTINCT game_id FROM new_rows';
    ELSIF TG_OP = 'DELETE' THEN
        affected_sql := 'SELECT DISTINCT game_id FROM old_rows';
    ELSE
        affected_sql := 'SELECT game_id FROM old_rows UNION SELECT game_id FROM new_rows';
    END IF;

    FOR batch IN EXECUTE
        'SELECT array_agg(game_id ORDER BY game_id) FROM (
             SELECT game_id, (row_number() OVER (ORDER BY game_id) - 1) / 256 AS batch
             FROM (' || affected_sql || ') affected
         ) numbered GROUP BY batch ORDER BY batch'
    LOOP
        PERFORM catalogue.refresh_platform_game_presentations(batch);
    END LOOP;
    RETURN NULL;
END;
$$;

-- A signal orders games and is never shown, so its writer only marks the game: the background
-- rescoring settles it once, whatever the number of signals that changed.
CREATE FUNCTION catalogue.mark_presentation_attention_stale()
RETURNS trigger LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    affected_sql text;
BEGIN
    IF TG_TABLE_NAME = 'editorial_attention_list' THEN
        affected_sql := '
            SELECT entry.game_id FROM new_rows n JOIN old_rows o USING (list_id)
            JOIN catalogue.editorial_attention_entry entry USING (list_id)
            WHERE (n.range_from, n.range_to) IS DISTINCT FROM (o.range_from, o.range_to)';
    ELSIF TG_OP = 'INSERT' THEN
        affected_sql := 'SELECT game_id FROM new_rows';
    ELSIF TG_OP = 'DELETE' THEN
        affected_sql := 'SELECT game_id FROM old_rows';
    ELSIF TG_TABLE_NAME = 'game_featured_evidence' THEN
        affected_sql := '
            SELECT n.game_id FROM new_rows n JOIN old_rows o USING (game_id)
            WHERE n.hypes IS DISTINCT FROM o.hypes';
    ELSIF TG_TABLE_NAME = 'game_attention_evidence' THEN
        affected_sql := '
            SELECT n.game_id FROM new_rows n JOIN old_rows o USING (game_id)
            WHERE (n.want_to_play, n.visits, n.parent_hypes, n.parent_want_to_play, n.parent_visits)
                  IS DISTINCT FROM
                  (o.want_to_play, o.visits, o.parent_hypes, o.parent_want_to_play, o.parent_visits)';
    ELSE
        affected_sql := 'SELECT game_id FROM old_rows UNION SELECT game_id FROM new_rows';
    END IF;

    EXECUTE '
        INSERT INTO catalogue.platform_game_presentation_revision AS stored (game_id)
            SELECT game.game_id FROM catalogue.game game
            WHERE game.game_id IN (' || affected_sql || ') ORDER BY game.game_id
            ON CONFLICT (game_id) DO UPDATE SET scale_revision = 0 WHERE stored.scale_revision <> 0';
    RETURN NULL;
END;
$$;

DO $$
DECLARE
    source text;
BEGIN
    FOREACH source IN ARRAY ARRAY[
        'game_featured_evidence', 'game_attention_evidence', 'editorial_attention_entry'
    ] LOOP
        EXECUTE format(
            'CREATE TRIGGER mark_presentation_attention_insert AFTER INSERT ON catalogue.%I
             REFERENCING NEW TABLE AS new_rows FOR EACH STATEMENT
             EXECUTE FUNCTION catalogue.mark_presentation_attention_stale()', source);
        EXECUTE format(
            'CREATE TRIGGER mark_presentation_attention_delete AFTER DELETE ON catalogue.%I
             REFERENCING OLD TABLE AS old_rows FOR EACH STATEMENT
             EXECUTE FUNCTION catalogue.mark_presentation_attention_stale()', source);
        EXECUTE format(
            'CREATE TRIGGER mark_presentation_attention_update AFTER UPDATE ON catalogue.%I
             REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows FOR EACH STATEMENT
             EXECUTE FUNCTION catalogue.mark_presentation_attention_stale()', source);
    END LOOP;
END;
$$;

CREATE TRIGGER mark_presentation_attention_range AFTER UPDATE ON catalogue.editorial_attention_list
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows FOR EACH STATEMENT
    EXECUTE FUNCTION catalogue.mark_presentation_attention_stale();

ANALYZE catalogue.platform_game_presentation;
ANALYZE catalogue.catalogue_game_presentation;
ANALYZE catalogue.platform_game_presentation_revision;
