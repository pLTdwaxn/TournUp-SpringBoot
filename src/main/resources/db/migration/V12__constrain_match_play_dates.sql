ALTER TABLE matches
    ADD CONSTRAINT matches_play_date_range
    CHECK (play_date BETWEEN DATE '0001-01-01' AND DATE '9999-12-31');
