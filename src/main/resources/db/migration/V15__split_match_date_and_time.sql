ALTER TABLE matches ADD COLUMN match_time time(6) without time zone;

UPDATE matches SET match_time = match_date_time::time;

ALTER TABLE matches RENAME COLUMN match_date_time TO match_date;

ALTER TABLE matches
    DROP CONSTRAINT matches_match_date_time_range,
    ALTER COLUMN match_date TYPE date USING match_date::date,
    ADD CONSTRAINT matches_match_date_range CHECK (
        match_date BETWEEN DATE '0001-01-01' AND DATE '9999-12-31'
    );
