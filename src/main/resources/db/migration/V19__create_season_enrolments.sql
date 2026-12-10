CREATE TABLE season_enrolments (
    season_id uuid NOT NULL REFERENCES seasons(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    PRIMARY KEY (season_id, player_id)
);

CREATE INDEX season_enrolments_player_id_idx ON season_enrolments(player_id);
