package com.abeesmall.tournup.model.tournament

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.util.UUID
import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.validation.ResourceName
import com.abeesmall.tournup.validation.ResourceSlug
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.validation.constraints.Pattern
import org.hibernate.envers.Audited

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
@Table(name = "tournaments")
@Audited
@JsonIgnoreProperties(value = ["nanoId"], allowGetters = true)
class Tournament {
    @Id
    @get:JsonIgnore
    var id: UUID = ResourceIdentifiers.uuidV7()
        protected set

    @field:ResourceSlug
    @Column(nullable = false, unique = true, length = 255)
    var slug: String = ""

    @field:ResourceName
    @Column(nullable = false, length = 255)
    var name: String = ""

    @Column(columnDefinition = "text")
    var description: String? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "handicap_mode", nullable = false, length = 20)
    var handicapMode: HandicapMode = HandicapMode.NO_HANDICAP

    @Enumerated(EnumType.STRING)
    @Column(name = "participation_mode", nullable = false, length = 20)
    var participationMode: ParticipationMode = ParticipationMode.WALK_IN

    @Enumerated(EnumType.STRING)
    @Column(name = "participant_type", nullable = false, length = 20)
    var participantType: ParticipantType = ParticipantType.PLAYER
    @field:Pattern(regexp = ResourceIdentifiers.NANO_ID_PATTERN)
    @Column(name = "nano_id", nullable = false, unique = true, updatable = false, length = 4)
    var nanoId: String = ResourceIdentifiers.nanoId()
        protected set

    // Keep the existing Kotlin construction API; Jackson uses the explicit no-argument constructor.
    @JsonCreator(mode = JsonCreator.Mode.DISABLED)
    constructor(
        id: UUID = ResourceIdentifiers.uuidV7(),
        slug: String,
        name: String,
        description: String? = null,
        handicapMode: HandicapMode = HandicapMode.NO_HANDICAP,
        participationMode: ParticipationMode = ParticipationMode.WALK_IN,
        participantType: ParticipantType = ParticipantType.PLAYER,
        nanoId: String = ResourceIdentifiers.nanoId(),
    ) {
        this.id = id
        this.slug = slug
        this.name = name
        this.description = description
        this.handicapMode = handicapMode
        this.participationMode = participationMode
        this.participantType = participantType
        this.nanoId = nanoId
    }

    @JsonCreator
    constructor()

    @get:JsonProperty(value = "id", access = JsonProperty.Access.READ_ONLY)
    val locator: String get() = ResourceIdentifiers.locator(slug, nanoId)
}
