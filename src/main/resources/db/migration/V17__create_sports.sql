CREATE TABLE sports (
    id uuid PRIMARY KEY,
    code varchar(255) NOT NULL UNIQUE,
    name varchar(255) NOT NULL,
    enabled boolean NOT NULL DEFAULT true
);
