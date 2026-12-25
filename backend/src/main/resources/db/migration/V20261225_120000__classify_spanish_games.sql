-- Spanish-developed games (#614, ADR-0055): the country evidence of every company, the operator's
-- corrections of it, the operator's exceptions per Game, and the classification every public read
-- filters by. Spain is ISO 3166-1 numeric 724.

-- Provider evidence. A country is a fact the provider reports about a company; it is NULL while
-- the provider reports none. origin_observed_at is the last valid provider answer about the
-- company's country and stays NULL until the first one, so a bounded catch-up can resume from the
-- stored state alone.
ALTER TABLE catalogue.company
    ADD COLUMN provider_country smallint
        CONSTRAINT ck_company_provider_country CHECK (provider_country BETWEEN 1 AND 999),
    ADD COLUMN origin_observed_at timestamptz,
    ADD COLUMN name_search_vector tsvector GENERATED ALWAYS AS (
        to_tsvector('simple'::regconfig, catalogue.normalize_search_text(display_name::text))
    ) STORED;

COMMENT ON COLUMN catalogue.company.provider_country IS
    'ISO 3166-1 numeric country the provider reports; an answer without one keeps the last valid value.';
COMMENT ON COLUMN catalogue.company.origin_observed_at IS
    'Last valid provider answer about the company country; NULL until the first one.';

CREATE INDEX ix_company_origin_observation
    ON catalogue.company (origin_observed_at NULLS FIRST, company_id);
CREATE INDEX ix_company_name_search ON catalogue.company USING gin (name_search_vector);
-- From a company to its Games: the refresh after a country change and the operator's studio view.
CREATE INDEX ix_game_company_company
    ON catalogue.game_company (company_id, company_role, game_id);

-- Editorial data, never written by synchronization. Removing a row restores the provider evidence.
CREATE TABLE catalogue.company_country_correction (
    company_id uuid PRIMARY KEY REFERENCES catalogue.company (company_id),
    country smallint NOT NULL CHECK (country BETWEEN 1 AND 999),
    justification varchar(1000) NOT NULL CHECK (btrim(justification) <> ''),
    evidence_url varchar(500) CHECK (evidence_url LIKE 'https://_%'),
    corrected_at timestamptz NOT NULL
);

CREATE TABLE catalogue.game_spanish_origin_exception (
    game_id uuid PRIMARY KEY REFERENCES catalogue.game (game_id),
    decision varchar(8) NOT NULL CHECK (decision IN ('include', 'exclude')),
    justification varchar(1000) NOT NULL CHECK (btrim(justification) <> ''),
    evidence_url varchar(500) CHECK (evidence_url LIKE 'https://_%'),
    decided_at timestamptz NOT NULL
);

CREATE INDEX ix_game_spanish_origin_exception_recent
    ON catalogue.game_spanish_origin_exception (decided_at DESC, game_id);

-- Rebuildable projection: exactly the Games classified as Spanish-developed. Public reads probe it
-- by key instead of evaluating credits, countries and exceptions per candidate.
CREATE TABLE catalogue.spanish_game (
    game_id uuid PRIMARY KEY REFERENCES catalogue.game (game_id) ON DELETE CASCADE
);

COMMENT ON TABLE catalogue.company_country_correction IS
    'Operator correction of a company country; it prevails over the provider country until removed.';
COMMENT ON TABLE catalogue.game_spanish_origin_exception IS
    'Operator decision that includes or excludes one Game as Spanish-developed, over its developers.';
COMMENT ON TABLE catalogue.spanish_game IS
    'Projection of the Games classified as Spanish-developed, maintained by refresh_spanish_games.';

-- The classification (ORI-001 to ORI-003): the Game's exception, else whether any credited
-- developer has Spain as its effective country, its correction before its provider country. Every
-- writer of these tables holds the publication row lock, so one refresh never reads around another.
CREATE FUNCTION catalogue.refresh_spanish_games(affected uuid[]) RETURNS void
LANGUAGE sql VOLATILE SET search_path = pg_catalog
AS $$
    WITH classified AS (
        SELECT game.game_id,
               coalesce(
                   (SELECT exception.decision = 'include'
                    FROM catalogue.game_spanish_origin_exception exception
                    WHERE exception.game_id = game.game_id),
                   EXISTS (
                       SELECT 1
                       FROM catalogue.game_company credit
                       JOIN catalogue.company company USING (company_id)
                       LEFT JOIN catalogue.company_country_correction correction USING (company_id)
                       WHERE credit.game_id = game.game_id
                         AND credit.company_role = 'developer'
                         AND coalesce(correction.country, company.provider_country) = 724)
               ) AS spanish
        FROM catalogue.game game
        WHERE game.game_id = ANY (affected)
    ), withdrawn AS (
        DELETE FROM catalogue.spanish_game stored
        USING classified
        WHERE stored.game_id = classified.game_id AND NOT classified.spanish
    )
    INSERT INTO catalogue.spanish_game (game_id)
    SELECT game_id FROM classified WHERE spanish
    ON CONFLICT DO NOTHING;
$$;

CREATE FUNCTION catalogue.refresh_spanish_games_after_write() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog
AS $$
DECLARE
    affected uuid[];
BEGIN
    IF TG_TABLE_NAME = 'company' THEN
        SELECT array_agg(DISTINCT credit.game_id) INTO affected
        FROM new_rows
        JOIN old_rows USING (company_id)
        JOIN catalogue.game_company credit USING (company_id)
        WHERE new_rows.provider_country IS DISTINCT FROM old_rows.provider_country
          AND credit.company_role = 'developer';
    ELSIF TG_TABLE_NAME = 'company_country_correction' THEN
        SELECT array_agg(DISTINCT credit.game_id) INTO affected
        FROM changed_rows
        JOIN catalogue.game_company credit USING (company_id)
        WHERE credit.company_role = 'developer';
    ELSIF TG_TABLE_NAME = 'game_company' THEN
        SELECT array_agg(DISTINCT game_id) INTO affected
        FROM changed_rows WHERE company_role = 'developer';
    ELSE
        SELECT array_agg(DISTINCT game_id) INTO affected FROM changed_rows;
    END IF;
    IF affected IS NOT NULL THEN
        PERFORM catalogue.refresh_spanish_games(affected);
    END IF;
    RETURN NULL;
END;
$$;

-- Credits, corrections and exceptions keep their key on update, so the new rows name every change.
CREATE TRIGGER refresh_spanish_games_country AFTER UPDATE ON catalogue.company
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_insert AFTER INSERT ON catalogue.game_company
    REFERENCING NEW TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_delete AFTER DELETE ON catalogue.game_company
    REFERENCING OLD TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_insert AFTER INSERT ON catalogue.company_country_correction
    REFERENCING NEW TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_update AFTER UPDATE ON catalogue.company_country_correction
    REFERENCING NEW TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_delete AFTER DELETE ON catalogue.company_country_correction
    REFERENCING OLD TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_insert AFTER INSERT ON catalogue.game_spanish_origin_exception
    REFERENCING NEW TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_update AFTER UPDATE ON catalogue.game_spanish_origin_exception
    REFERENCING NEW TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
CREATE TRIGGER refresh_spanish_games_delete AFTER DELETE ON catalogue.game_spanish_origin_exception
    REFERENCING OLD TABLE AS changed_rows
    FOR EACH STATEMENT EXECUTE FUNCTION catalogue.refresh_spanish_games_after_write();
