CREATE TABLE tournament_settings (
    tournament_id uuid PRIMARY KEY REFERENCES tournaments(id) ON DELETE CASCADE,
    handicap_mode varchar(20) NOT NULL DEFAULT 'NO_HANDICAP'
        CHECK (handicap_mode IN ('NO_HANDICAP', 'RESET_EACH_SEASON', 'CARRY_FORWARD')),
    participation_mode varchar(20) NOT NULL DEFAULT 'WALK_IN'
        CHECK (participation_mode IN ('WALK_IN', 'REGISTRATION')),
    participant_type varchar(20) NOT NULL DEFAULT 'PLAYER'
        CHECK (participant_type IN ('PLAYER', 'TEAM'))
);

CREATE TABLE tournament_settings_audit (
    tournament_id uuid NOT NULL,
    rev integer NOT NULL REFERENCES audit_revisions(id),
    revtype smallint,
    handicap_mode varchar(20),
    participation_mode varchar(20),
    participant_type varchar(20),
    PRIMARY KEY (tournament_id, rev)
);

INSERT INTO tournament_settings (tournament_id, handicap_mode, participation_mode, participant_type)
SELECT id, handicap_mode, participation_mode, participant_type
FROM tournaments;

INSERT INTO tournament_settings_audit (tournament_id, rev, revtype, handicap_mode, participation_mode, participant_type)
SELECT id, rev, revtype, handicap_mode, participation_mode, participant_type
FROM tournaments_audit;

ALTER TABLE tournaments
    DROP COLUMN handicap_mode,
    DROP COLUMN participation_mode,
    DROP COLUMN participant_type;

ALTER TABLE tournaments_audit
    DROP COLUMN handicap_mode,
    DROP COLUMN participation_mode,
    DROP COLUMN participant_type;
