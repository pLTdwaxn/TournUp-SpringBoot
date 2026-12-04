CREATE TABLE rounds (
    id uuid PRIMARY KEY,
    nano_id varchar(4) NOT NULL UNIQUE,
    name varchar(255) NOT NULL,
    slug varchar(255) NOT NULL,
    stage_id uuid NOT NULL REFERENCES stages(id)
);

CREATE INDEX rounds_stage_id_idx ON rounds(stage_id);
