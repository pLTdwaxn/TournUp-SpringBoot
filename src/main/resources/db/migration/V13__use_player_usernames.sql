ALTER TABLE players RENAME COLUMN slug TO username;

-- Preserve valid usernames where possible. Give duplicate and reserved names an unused fallback.
DO $$
DECLARE
    player record;
    candidate text;
    next_number bigint := 1;
BEGIN
    FOR player IN
        SELECT id FROM (
            SELECT id, username, row_number() OVER (PARTITION BY username ORDER BY id) AS occurrence
            FROM players
        ) AS existing
        WHERE occurrence > 1 OR username IN ('create', 'search')
            OR username !~ '^[a-z0-9]+(-[a-z0-9]+)*$'
        ORDER BY id
    LOOP
        LOOP
            candidate := 'player-' || next_number;
            next_number := next_number + 1;
            EXIT WHEN NOT EXISTS (SELECT 1 FROM players WHERE username = candidate);
        END LOOP;
        UPDATE players SET username = candidate WHERE id = player.id;
    END LOOP;
END $$;

ALTER TABLE players
    ADD CONSTRAINT players_username_key UNIQUE (username),
    ADD CONSTRAINT players_username_format CHECK (
        username ~ '^[a-z0-9]+(-[a-z0-9]+)*$' AND username NOT IN ('create', 'search')
    ),
    DROP COLUMN nano_id;
