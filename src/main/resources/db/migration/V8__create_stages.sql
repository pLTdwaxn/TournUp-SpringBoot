CREATE TABLE stages (
    id uuid PRIMARY KEY,
    nano_id varchar(4) NOT NULL UNIQUE,
    name varchar(255) NOT NULL,
    slug varchar(255) NOT NULL,
    season_id uuid NOT NULL REFERENCES seasons(id)
);
