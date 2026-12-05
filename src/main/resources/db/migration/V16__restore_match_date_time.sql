ALTER TABLE matches RENAME COLUMN match_date TO match_date_time;

ALTER TABLE matches
    DROP CONSTRAINT matches_match_date_range,
    ALTER COLUMN match_date_time TYPE timestamp(6) without time zone
        USING match_date_time + COALESCE(match_time, TIME '00:00:00'),
    ADD CONSTRAINT matches_match_date_time_range CHECK (
        match_date_time >= TIMESTAMP '0001-01-01 00:00:00'
        AND match_date_time < TIMESTAMP '10000-01-01 00:00:00'
    );

ALTER TABLE matches DROP COLUMN match_time;
