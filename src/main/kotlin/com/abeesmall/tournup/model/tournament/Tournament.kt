package com.abeesmall.tournup.model.tournament

import jakarta.persistence.Column
import jakarta.persistence.Entity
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

    @field:Pattern(regexp = ResourceIdentifiers.NANO_ID_PATTERN)
    @Column(name = "nano_id", nullable = false, unique = true, updatable = false, length = 4)
    var nanoId: String = ResourceIdentifiers.nanoId()
        protected set

    // Jackson uses the no-argument constructor to keep generated IDs server-controlled.
    @JsonCreator(mode = JsonCreator.Mode.DISABLED)
    constructor(
        id: UUID = ResourceIdentifiers.uuidV7(),
        slug: String,
        name: String,
        description: String? = null,
        nanoId: String = ResourceIdentifiers.nanoId(),
    ) {
        this.id = id
        this.slug = slug
        this.name = name
        this.description = description
        this.nanoId = nanoId
    }

    @JsonCreator
    constructor()

    @get:JsonProperty(value = "id", access = JsonProperty.Access.READ_ONLY)
    val locator: String get() = ResourceIdentifiers.locator(slug, nanoId)
}
