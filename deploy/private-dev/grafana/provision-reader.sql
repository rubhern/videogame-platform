-- Run as the database administrator after application migrations. Password arrives via stdin.
BEGIN;
SELECT format('CREATE ROLE videogame_grafana LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION CONNECTION LIMIT 2', :'reader_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'videogame_grafana') \gexec
SELECT format('ALTER ROLE videogame_grafana PASSWORD %L', :'reader_password') \gexec
ALTER ROLE videogame_grafana NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION CONNECTION LIMIT 2;
DO $$ BEGIN
    IF EXISTS (SELECT FROM pg_auth_members WHERE member = 'videogame_grafana'::regrole) THEN
        RAISE EXCEPTION 'Grafana reader must have no role memberships';
    END IF;
END $$;
REVOKE ALL ON DATABASE videogame_platform FROM videogame_grafana;
REVOKE ALL ON SCHEMA catalogue, ratings, public FROM videogame_grafana;
REVOKE ALL ON ALL TABLES IN SCHEMA catalogue, ratings, public FROM videogame_grafana;
ALTER ROLE videogame_grafana SET default_transaction_read_only = on;
ALTER ROLE videogame_grafana SET statement_timeout = '3s';
ALTER ROLE videogame_grafana SET lock_timeout = '500ms';
ALTER ROLE videogame_grafana SET idle_in_transaction_session_timeout = '5s';
-- PostgreSQL has one CPU here: JIT and parallel workers only add contention, and two dashboard
-- panels querying the coverage view at once exceeded the statement limit with them.
ALTER ROLE videogame_grafana SET jit = off;
ALTER ROLE videogame_grafana SET max_parallel_workers_per_gather = 0;
GRANT CONNECT ON DATABASE videogame_platform TO videogame_grafana;
GRANT USAGE ON SCHEMA catalogue, ratings, public TO videogame_grafana;
GRANT SELECT ON catalogue.observability_inventory, catalogue.observability_release_quality,
    catalogue.observability_runs, catalogue.observability_player_scores,
    catalogue.observability_localization_coverage, ratings.observability_summary,
    ratings.observability_score_distribution, ratings.observability_game_rankings,
    public.observability_database TO videogame_grafana;
COMMIT;

-- Registered accounts (#519). The reader gets one aggregate from the identity database and no table:
-- the function runs with its owner's rights, which are Keycloak's own role and never a superuser.
-- PL/pgSQL binds late, so it neither needs Keycloak's schema to exist yet nor blocks its upgrades.
\connect videogame_keycloak
BEGIN;
REVOKE ALL ON DATABASE videogame_keycloak FROM videogame_grafana;
GRANT CONNECT ON DATABASE videogame_keycloak TO videogame_grafana;
SET LOCAL ROLE videogame_keycloak;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM videogame_grafana;
CREATE SCHEMA IF NOT EXISTS observability;
-- An unknown realm returns no row, so a wrong name reads as missing data and never as zero accounts.
CREATE OR REPLACE FUNCTION observability.registered_accounts(realm_name text)
    RETURNS TABLE (registered bigint, verified bigint, unverified bigint)
    LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$ BEGIN
    RETURN QUERY
    SELECT count(u.id), count(u.id) FILTER (WHERE u.email_verified), count(u.id) FILTER (WHERE NOT u.email_verified)
    FROM public.realm r
    LEFT JOIN public.user_entity u ON u.realm_id = r.id AND u.service_account_client_link IS NULL
    WHERE r.name = realm_name
    GROUP BY r.id;
END $$;
REVOKE ALL ON FUNCTION observability.registered_accounts(text) FROM PUBLIC;
GRANT USAGE ON SCHEMA observability TO videogame_grafana;
GRANT EXECUTE ON FUNCTION observability.registered_accounts(text) TO videogame_grafana;
COMMIT;
