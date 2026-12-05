package com.abeesmall.tournup.model.player

import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.validation.ResourceName
import com.abeesmall.tournup.validation.RESOURCE_SLUG_PATTERN
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.util.UUID

@Entity
@Table(name = "players")
class Player {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    @get:JsonIgnore
    var internalId: UUID = ResourceIdentifiers.uuidV7()
        protected set

    @field:ResourceName
    @Column(nullable = false, length = 255)
    var name: String = ""

    @field:NotBlank(message = "Username is required")
    @field:Size(max = 255, message = "Username must be at most {max} characters")
    @field:Pattern.List(
        Pattern(regexp = RESOURCE_SLUG_PATTERN, message = "Use lowercase letters and digits separated by single hyphens"),
        Pattern(regexp = "(?!(?:create|search)$).*", message = "This username is reserved"),
    )
    @Column(nullable = false, unique = true, length = 255)
    var username: String = ""

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val id: String get() = username
}
