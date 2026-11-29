package com.abeesmall.tournup.model.season

import com.abeesmall.tournup.model.tournament.Tournament

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.util.UUID
import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.dto.season.SeasonYearDeserializer
import com.abeesmall.tournup.validation.ResourceName
import com.abeesmall.tournup.validation.ResourceSlug
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import tools.jackson.databind.annotation.JsonDeserialize
import org.hibernate.envers.Audited

@Entity
@Table(
    name = "seasons",
    uniqueConstraints = [
        UniqueConstraint(
            name = "seasons_tournament_name_unique",
            columnNames = ["tournament_id", "name"],
        ),
    ],
)
@Audited
@JsonIgnoreProperties(value = ["nanoId"], allowGetters = true)
class Season {
    @Id
    @get:JsonIgnore
    var id: UUID = ResourceIdentifiers.uuidV7()
        protected set

    @field:NotNull(message = "Tournament is required")
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(
        name = "tournament_id",
        nullable = false,
        updatable = false,
        foreignKey = ForeignKey(name = "seasons_tournament_fk"),
    )
    @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    lateinit var tournament: Tournament

    @field:ResourceName
    @Column(nullable = false, length = 255)
    var name: String = ""

    @field:ResourceSlug
    @Column(nullable = false, length = 255)
    var slug: String = ""

    @field:NotNull(message = "From year is required")
    // TODO: Move this reusable deserializer out of the legacy DTO package when retiring that contract.
    @field:JsonDeserialize(using = SeasonYearDeserializer::class)
    @Column(name = "from_year", nullable = false)
    var fromYear: Int? = null
    @field:Pattern(regexp = ResourceIdentifiers.NANO_ID_PATTERN)
    @Column(name = "nano_id", nullable = false, unique = true, updatable = false, length = 4)
    var nanoId: String = ResourceIdentifiers.nanoId()
        protected set

    @JsonCreator(mode = JsonCreator.Mode.DISABLED)
    constructor(
        id: UUID = ResourceIdentifiers.uuidV7(),
        tournament: Tournament,
        name: String,
        slug: String,
        fromYear: Int,
        nanoId: String = ResourceIdentifiers.nanoId(),
    ) {
        this.id = id
        this.tournament = tournament
        this.name = name
        this.slug = slug
        this.fromYear = fromYear
        this.nanoId = nanoId
    }

    @JsonCreator
    constructor()

    @get:JsonProperty(value = "id", access = JsonProperty.Access.READ_ONLY)
    val locator: String get() = ResourceIdentifiers.locator(slug, nanoId)

    // Keep the Kotlin name distinct from derived queries ending in TournamentId (the parent's UUID).
    @get:JsonProperty(value = "tournamentId", access = JsonProperty.Access.READ_ONLY)
    val tournamentLocator: String? get() = if (this::tournament.isInitialized) tournament.locator else null
}
