package com.abeesmall.tournup.controller.club

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.http.HttpMethod

data class ClubSettingsForm(val section: String, val method: HttpMethod, val profile: Profile) {
    data class Profile(
        val title: String,
        val properties: Map<String, Field>,
        val required: List<String>,
        val type: String = "object",
    )

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class Field(
        val title: String,
        val type: String,
        val format: String? = null,
        @get:JsonProperty("enum") val enumValues: List<String>? = null,
        val items: Items? = null,
        val uniqueItems: Boolean? = null,
        val maxItems: Int? = null,
        val readOnly: Boolean = false,
    )

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class Items(val type: String, val oneOf: List<Option>? = null)

    data class Option(val title: String, @get:JsonProperty("enum") val values: List<String>)
}
