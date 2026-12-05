CREATE TABLE players (
    id uuid PRIMARY KEY,
    nano_id varchar(4) NOT NULL UNIQUE,
    name varchar(255) NOT NULL,
    slug varchar(255) NOT NULL
);

CREATE TABLE matches (
    id uuid PRIMARY KEY,
    nano_id varchar(4) NOT NULL UNIQUE,
    play_date date NOT NULL,
    round_id uuid NOT NULL REFERENCES rounds(id),
    player_one_id uuid NOT NULL REFERENCES players(id),
    player_two_id uuid NOT NULL REFERENCES players(id),
    CONSTRAINT matches_different_players CHECK (player_one_id <> player_two_id)
);

CREATE INDEX matches_round_id_idx ON matches(round_id);
CREATE INDEX matches_player_one_id_idx ON matches(player_one_id);
CREATE INDEX matches_player_two_id_idx ON matches(player_two_id);
