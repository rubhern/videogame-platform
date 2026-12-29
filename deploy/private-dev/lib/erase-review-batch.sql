-- One bounded batch of an account's reviews (#541). Their reports cascade; the moderation log keeps
-- no account identifier, so its rows for these reviews go in the same statement. The author record
-- goes with the last batch.
WITH doomed AS (
    SELECT review_id FROM ratings.game_review
    WHERE user_id = :'user_id'
    ORDER BY review_id LIMIT 100
), decisions AS (
    DELETE FROM ratings.review_decision d USING doomed WHERE d.review_id = doomed.review_id
), deleted AS (
    DELETE FROM ratings.game_review r USING doomed WHERE r.review_id = doomed.review_id
    RETURNING 1
), author AS (
    DELETE FROM ratings.review_author
    WHERE user_id = :'user_id' AND (SELECT count(*) FROM doomed) < 100
)
SELECT count(*) FROM deleted;
