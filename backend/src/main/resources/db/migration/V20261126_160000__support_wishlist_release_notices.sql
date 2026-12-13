ALTER TABLE catalogue.game_library_entry ADD COLUMN last_release_notice_read_on date;

COMMENT ON COLUMN catalogue.game_library_entry.last_release_notice_read_on IS
    'Latest local launch day the library owner marked read for this game.';

CREATE INDEX ix_release_wishlist_notice_recent
    ON catalogue.release_snapshot (publication_id, exact_date DESC, game_id DESC)
    WHERE date_precision = 'day'
      AND release_status NOT IN ('cancelled', 'delayed')
      AND release_stage IN ('full_release', 'unknown');
