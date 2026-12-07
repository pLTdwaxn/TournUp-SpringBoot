CREATE TABLE club_preferences (
    id boolean PRIMARY KEY CHECK (id),
    locale varchar(255) NOT NULL,
    time_zone varchar(255) NOT NULL
);

INSERT INTO club_preferences (id, locale, time_zone) VALUES (true, 'en', 'UTC');
