CREATE TABLE catalogue.wishlist_email_subscription (
    user_id uuid PRIMARY KEY,
    recipient varchar(500),
    capability uuid UNIQUE,
    accepted_at timestamptz NOT NULL,
    notice_version varchar(100) NOT NULL,
    withdrawn_at timestamptz,
    next_scan_at timestamptz NOT NULL DEFAULT '-infinity',
    last_attempt_on date NOT NULL DEFAULT '-infinity',
    CHECK ((recipient IS NULL) = (capability IS NULL)),
    CHECK ((recipient IS NULL) = (withdrawn_at IS NOT NULL))
);

CREATE INDEX ix_wishlist_email_due ON catalogue.wishlist_email_subscription (next_scan_at, user_id)
    WHERE recipient IS NOT NULL;

CREATE TABLE catalogue.wishlist_email_budget (
    day date PRIMARY KEY,
    attempts integer NOT NULL CHECK (attempts BETWEEN 1 AND 40)
);

COMMENT ON TABLE catalogue.wishlist_email_budget IS
    'Anonymous aggregate quota for attempted wishlist launch emails by Europe/Madrid day.';
