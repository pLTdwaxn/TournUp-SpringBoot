package com.abeesmall.tournup.model.match

import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.model.player.Player
import com.abeesmall.tournup.model.round.Round
import com.fasterxml.jackson.annotation.JsonFormat
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.OptBoolean
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import java.time.LocalDateTime
import java.util.UUID

@Entity
@Table(name = "matches")
@JsonIgnoreProperties(value = ["nanoId"], allowGetters = true)
class Match {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    @get:JsonIgnore
    var internalId: UUID = ResourceIdentifiers.uuidV7()
        protected set

    @field:Pattern(regexp = ResourceIdentifiers.NANO_ID_PATTERN)
    @Column(name = "nano_id", nullable = false, unique = true, updatable = false, length = 4)
    var nanoId: String = ResourceIdentifiers.nanoId()
        protected set

    @field:NotNull(message = "Match date and time are required")
    @Column(name = "match_date_time", nullable = false)
    @get:JsonFormat(shape = JsonFormat.Shape.STRING, lenient = OptBoolean.FALSE)
    var matchDateTime: LocalDateTime? = null

    @field:NotNull(message = "Round is required")
    @ManyToOne(optional = false)
    @JoinColumn(name = "round_id", nullable = false, updatable = false)
    @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    var round: Round? = null

    @field:NotNull(message = "First player is required")
    @ManyToOne(optional = false)
    @JoinColumn(name = "player_one_id", nullable = false)
    @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    var playerOne: Player? = null

    @field:NotNull(message = "Second player is required")
    @ManyToOne(optional = false)
    @JoinColumn(name = "player_two_id", nullable = false)
    @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    var playerTwo: Player? = null

    @get:AssertTrue(message = "A match requires two different players")
    @get:JsonIgnore
    val differentPlayers: Boolean
        get() {
            val first = playerOne?.internalId ?: return true
            val second = playerTwo?.internalId ?: return true
            return first != second
        }

    @get:AssertTrue(message = "Match date and time must have a year between 0001 and 9999")
    @get:JsonIgnore
    val supportedMatchDateTime: Boolean get() = matchDateTime?.year?.let { it in 1..9999 } ?: true

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val slug: String get() = matchDateTime?.let { "match-${it.toLocalDate()}" } ?: "match"

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val id: String get() = ResourceIdentifiers.locator(slug, nanoId)

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val roundId: String? get() = round?.id

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val playerOneId: String? get() = playerOne?.id

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val playerTwoId: String? get() = playerTwo?.id
}
