package com.abeesmall.tournup.model.tournament

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.MapsId
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import java.util.UUID
import org.hibernate.envers.Audited
import org.hibernate.envers.NotAudited

enum class HandicapMode {
    NO_HANDICAP,
    RESET_EACH_SEASON,
    CARRY_FORWARD,
}

enum class ParticipationMode {
    WALK_IN,
    REGISTRATION,
}

enum class ParticipantType {
    PLAYER,
    TEAM,
}

@Entity
@Table(name = "tournament_settings")
@Audited
class TournamentSettings(tournament: Tournament) {
    @Id
    @Column(name = "tournament_id")
    var tournamentId: UUID = tournament.id
        protected set

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tournament_id", nullable = false, updatable = false)
    @NotAudited // The primary key already identifies the tournament in audit rows.
    var tournament: Tournament = tournament
        protected set

    @Enumerated(EnumType.STRING)
    @Column(name = "handicap_mode", nullable = false, length = 20)
    var handicapMode: HandicapMode = HandicapMode.NO_HANDICAP

    @Enumerated(EnumType.STRING)
    @Column(name = "participation_mode", nullable = false, length = 20)
    var participationMode: ParticipationMode = ParticipationMode.WALK_IN

    @Enumerated(EnumType.STRING)
    @Column(name = "participant_type", nullable = false, length = 20)
    var participantType: ParticipantType = ParticipantType.PLAYER
}
