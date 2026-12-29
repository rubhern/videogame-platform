-- Written game reviews (ADR-0062, UC-032 and UC-033). Independent of ratings.rating: no review
-- row takes part in a score, a count or a distribution.
CREATE TABLE ratings.game_review (
    review_id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    game_id uuid NOT NULL,
    -- The text visitors read while the review is not hidden.
    published_text text CHECK (char_length(published_text) BETWEEN 50 AND 2000),
    published_spoilers boolean,
    published_at timestamptz,
    published_edited_at timestamptz,
    -- The author's later text, waiting for the operator or refused.
    draft_text text CHECK (char_length(draft_text) BETWEEN 50 AND 2000),
    draft_spoilers boolean,
    draft_rejected boolean,
    draft_submitted_at timestamptz,
    hold_reasons text[] NOT NULL DEFAULT '{}'
        CHECK (hold_reasons <@ ARRAY['new_author', 'link', 'email', 'phone', 'held_term', 'hidden']),
    hidden boolean NOT NULL DEFAULT false,
    show_score boolean NOT NULL,
    moderation_reason text
        CHECK (moderation_reason IN ('insults', 'spam', 'spoilers', 'illegal_content', 'other')),
    moderation_note text CHECK (char_length(moderation_note) BETWEEN 1 AND 500),
    moderated_at timestamptz,
    approval_counted boolean NOT NULL DEFAULT false,
    open_reports smallint NOT NULL DEFAULT 0 CHECK (open_reports BETWEEN 0 AND 20),
    first_reported_at timestamptz,
    -- LEAST ignores the absent one; NULL means nothing waits for the operator.
    attention_since timestamptz GENERATED ALWAYS AS (
        LEAST(CASE WHEN draft_rejected = false THEN draft_submitted_at END, first_reported_at)
    ) STORED,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    version_token uuid NOT NULL,
    UNIQUE (user_id, game_id),
    CHECK (num_nonnulls(published_text, published_spoilers, published_at) IN (0, 3)),
    CHECK (published_edited_at IS NULL OR published_text IS NOT NULL),
    CHECK (num_nonnulls(draft_text, draft_spoilers, draft_rejected, draft_submitted_at) IN (0, 4)),
    CHECK (published_text IS NOT NULL OR draft_text IS NOT NULL),
    CHECK (NOT hidden OR published_text IS NOT NULL),
    CHECK ((moderation_reason IS NULL) = (moderated_at IS NULL)),
    CHECK (moderation_note IS NULL OR moderation_reason IS NOT NULL),
    CHECK ((NOT hidden AND draft_rejected IS NOT TRUE) OR moderation_reason IS NOT NULL),
    CHECK ((open_reports = 0) = (first_reported_at IS NULL))
);
CREATE INDEX game_review_public ON ratings.game_review (game_id, published_at DESC, review_id DESC)
    WHERE published_text IS NOT NULL AND NOT hidden;
CREATE INDEX game_review_attention ON ratings.game_review (attention_since, review_id)
    WHERE attention_since IS NOT NULL;
CREATE INDEX game_review_visible_changes ON ratings.game_review (updated_at DESC, review_id DESC)
    WHERE published_text IS NOT NULL AND NOT hidden;
CREATE INDEX game_review_withdrawn_changes ON ratings.game_review (updated_at DESC, review_id DESC)
    WHERE hidden OR draft_rejected;

-- Survives the deletion of a review, so deleting and writing again resets neither the approvals
-- nor the daily count.
CREATE TABLE ratings.review_author (
    user_id uuid PRIMARY KEY,
    approved_reviews smallint NOT NULL DEFAULT 0 CHECK (approved_reviews BETWEEN 0 AND 2),
    created_on date NOT NULL,
    created_count smallint NOT NULL DEFAULT 0 CHECK (created_count BETWEEN 0 AND 5)
);

-- Anonymous by design: nothing about the person who reports is stored.
CREATE TABLE ratings.review_report (
    report_id uuid PRIMARY KEY,
    review_id uuid NOT NULL REFERENCES ratings.game_review ON DELETE CASCADE,
    reason text NOT NULL
        CHECK (reason IN ('insults', 'spam', 'spoilers', 'illegal_content', 'other')),
    details text CHECK (char_length(details) BETWEEN 1 AND 500),
    reported_at timestamptz NOT NULL,
    resolved_at timestamptz
);
CREATE INDEX review_report_review ON ratings.review_report (review_id, reported_at, report_id);
CREATE INDEX review_report_expiry ON ratings.review_report (resolved_at)
    WHERE resolved_at IS NOT NULL;

-- Names no user and copies no review text. No foreign key: a decision outlives a review its
-- author deletes; account erasure removes the entries of that account's reviews.
CREATE TABLE ratings.review_decision (
    decision_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    review_id uuid NOT NULL,
    game_id uuid NOT NULL,
    action text NOT NULL
        CHECK (action IN ('approve', 'reject', 'hide', 'restore', 'dismiss_reports')),
    reason text CHECK (reason IN ('insults', 'spam', 'spoilers', 'illegal_content', 'other')),
    note text CHECK (char_length(note) BETWEEN 1 AND 500),
    decided_at timestamptz NOT NULL
);
CREATE INDEX review_decision_review ON ratings.review_decision (review_id);
CREATE INDEX review_decision_expiry ON ratings.review_decision (decided_at);

-- The operator's held terms and the state that groups the owner's notices.
CREATE TABLE ratings.review_moderation (
    singleton boolean PRIMARY KEY CHECK (singleton),
    held_terms text[] NOT NULL DEFAULT '{}' CHECK (cardinality(held_terms) <= 300),
    terms_revision bigint NOT NULL DEFAULT 0,
    notice_due boolean NOT NULL DEFAULT false,
    notice_not_before timestamptz
);
INSERT INTO ratings.review_moderation (singleton) VALUES (true);
REVOKE INSERT, DELETE ON ratings.review_moderation FROM videogame_app;

-- Twelve months after a report is resolved or a decision taken, in bounded batches.
CREATE FUNCTION ratings.prune_review_moderation() RETURNS void
LANGUAGE sql AS $$
    DELETE FROM ratings.review_report r USING (
        SELECT report_id FROM ratings.review_report
        WHERE resolved_at <= statement_timestamp() - interval '12 months'
        ORDER BY resolved_at LIMIT 1000 FOR UPDATE SKIP LOCKED
    ) expired WHERE r.report_id = expired.report_id;
    DELETE FROM ratings.review_decision d USING (
        SELECT decision_id FROM ratings.review_decision
        WHERE decided_at <= statement_timestamp() - interval '12 months'
        ORDER BY decided_at LIMIT 1000 FOR UPDATE SKIP LOCKED
    ) expired WHERE d.decision_id = expired.decision_id;
$$;
REVOKE ALL ON FUNCTION ratings.prune_review_moderation() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION ratings.prune_review_moderation() TO videogame_app;
