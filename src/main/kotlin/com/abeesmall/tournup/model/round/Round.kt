package com.abeesmall.tournup.model.round

import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.model.stage.Stage
import com.abeesmall.tournup.validation.ResourceName
import com.abeesmall.tournup.validation.ResourceSlug
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import java.util.UUID

@Entity
@Table(name = "rounds")
@JsonIgnoreProperties(value = ["nanoId"], allowGetters = true)
class Round {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    @get:JsonIgnore
    var internalId: UUID = ResourceIdentifiers.uuidV7()
        protected set

    @field:Pattern(regexp = ResourceIdentifiers.NANO_ID_PATTERN)
    @Column(name = "nano_id", nullable = false, unique = true, updatable = false, length = 4)
    var nanoId: String = ResourceIdentifiers.nanoId()
        protected set

    @field:ResourceName
    @Column(nullable = false, length = 255)
    var name: String = ""

    @field:ResourceSlug
    @Column(nullable = false, length = 255)
    var slug: String = ""

    @field:NotNull(message = "Stage is required")
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "stage_id", nullable = false, updatable = false)
    @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    var stage: Stage? = null

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val id: String get() = ResourceIdentifiers.locator(slug, nanoId)

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val stageId: String? get() = stage?.id
}
