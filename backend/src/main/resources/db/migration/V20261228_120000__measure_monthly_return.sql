-- A NULL week means that two different weeks have already been observed.
CREATE TABLE catalogue.monthly_return (
    user_id uuid NOT NULL,
    month_start date NOT NULL CHECK (extract(day FROM month_start) = 1),
    first_week date,
    PRIMARY KEY (user_id, month_start),
    CHECK (extract(isodow FROM first_week) = 1 AND first_week + 6 >= month_start
           AND first_week < month_start + interval '1 month')
);
CREATE INDEX monthly_return_expiry ON catalogue.monthly_return (month_start, user_id);
CREATE INDEX monthly_return_totals ON catalogue.monthly_return (month_start) WHERE first_week IS NULL;

CREATE TABLE catalogue.return_coverage (
    singleton boolean PRIMARY KEY CHECK (singleton),
    started_at timestamptz NOT NULL
);
REVOKE INSERT, UPDATE, DELETE ON catalogue.return_coverage FROM videogame_app;

CREATE FUNCTION catalogue.record_monthly_activity(player uuid,
    local_day date DEFAULT (statement_timestamp() AT TIME ZONE 'Europe/Madrid')::date)
RETURNS void LANGUAGE sql AS $$
    INSERT INTO catalogue.monthly_return AS previous (user_id, month_start, first_week)
    VALUES (player, date_trunc('month', local_day::timestamp)::date,
            date_trunc('week', local_day::timestamp)::date)
    ON CONFLICT (user_id, month_start) DO UPDATE SET first_week = NULL
    WHERE previous.first_week <> excluded.first_week;
$$;

-- Only interactive library writes. Operator erasure and restore use a separate role.
CREATE FUNCTION catalogue.record_library_activity() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.state IS NOT DISTINCT FROM OLD.state
                         AND NEW.position_key IS NOT DISTINCT FROM OLD.position_key THEN
        RETURN NULL;
    END IF;
    PERFORM catalogue.record_monthly_activity(coalesce(NEW.user_id, OLD.user_id));
    RETURN NULL;
END $$;

CREATE TRIGGER record_library_activity
    AFTER INSERT OR DELETE OR UPDATE OF state, position_key ON catalogue.game_library_entry
    FOR EACH ROW WHEN (current_user = 'videogame_app')
    EXECUTE FUNCTION catalogue.record_library_activity();

-- Begin one day early to allow bounded catch-up before the seven-day limit.
CREATE FUNCTION catalogue.prune_monthly_return() RETURNS void LANGUAGE sql AS $$
    DELETE FROM catalogue.monthly_return r USING (
        SELECT user_id, month_start FROM catalogue.monthly_return
        WHERE month_start < date_trunc('month',
            (statement_timestamp() AT TIME ZONE 'Europe/Madrid') - interval '6 days')::date
        ORDER BY month_start, user_id LIMIT 5000 FOR UPDATE SKIP LOCKED
    ) expired WHERE (r.user_id, r.month_start) = (expired.user_id, expired.month_start);
$$;

INSERT INTO catalogue.return_coverage VALUES (true, clock_timestamp());
