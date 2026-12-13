ALTER TABLE catalogue.game_featured_evidence ADD COLUMN original_work boolean;

COMMENT ON COLUMN catalogue.game_featured_evidence.original_work IS
    'Whether the normalized work can establish its own original commercial launch. Null until observed by synchronization.';
