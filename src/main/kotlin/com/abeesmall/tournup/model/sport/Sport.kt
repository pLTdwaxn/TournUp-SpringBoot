package com.abeesmall.tournup.model.sport

import com.abeesmall.tournup.model.ResourceIdentifiers
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.util.UUID

@Entity
@Table(name = "sports")
class Sport {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    @get:JsonIgnore
    var internalId: UUID = ResourceIdentifiers.uuidV7()
        protected set

    @Column(nullable = false, unique = true, updatable = false, length = 255)
    var code: String = ""

    @Column(nullable = false, updatable = false, length = 255)
    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    var name: String = ""
        internal set

    @Column(nullable = false)
    var enabled: Boolean = true

    @get:JsonProperty(access = JsonProperty.Access.READ_ONLY)
    val id: String get() = code
}
