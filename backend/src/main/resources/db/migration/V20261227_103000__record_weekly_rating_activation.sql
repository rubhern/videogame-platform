-- No backfill: a surviving rating cannot establish the first insertion.
CREATE TABLE ratings.activation_coverage (
    singleton boolean PRIMARY KEY CHECK (singleton),
    started_at timestamptz NOT NULL
);
REVOKE INSERT, UPDATE, DELETE ON ratings.activation_coverage FROM videogame_app;

CREATE TABLE ratings.weekly_first_rating (
    user_id uuid NOT NULL,
    first_at timestamptz NOT NULL,
    week_start date GENERATED ALWAYS AS
        (date_trunc('week', first_at AT TIME ZONE 'Europe/Madrid')::date) STORED,
    PRIMARY KEY (user_id, week_start)
);
CREATE INDEX weekly_first_rating_expiry ON ratings.weekly_first_rating (first_at, user_id);

CREATE FUNCTION ratings.record_weekly_first_rating() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO ratings.weekly_first_rating AS existing (user_id, first_at)
    VALUES (NEW.user_id, NEW.created_at)
    ON CONFLICT (user_id, week_start) DO UPDATE SET first_at = EXCLUDED.first_at
    WHERE EXCLUDED.first_at < existing.first_at;
    RETURN NULL;
END $$;

CREATE TRIGGER record_weekly_first_rating AFTER INSERT ON ratings.rating
    FOR EACH ROW EXECUTE FUNCTION ratings.record_weekly_first_rating();
INSERT INTO ratings.activation_coverage VALUES (true, clock_timestamp());

-- Leave one day of headroom for scheduling delays and bounded catch-up.
CREATE FUNCTION ratings.prune_weekly_first_ratings() RETURNS void
LANGUAGE sql AS $$
    DELETE FROM ratings.weekly_first_rating w USING (
        SELECT user_id, week_start FROM ratings.weekly_first_rating
        WHERE first_at <= statement_timestamp() - interval '648 hours'
        ORDER BY first_at, user_id LIMIT 5000 FOR UPDATE SKIP LOCKED
    ) expired WHERE (w.user_id, w.week_start) = (expired.user_id, expired.week_start);
$$;
