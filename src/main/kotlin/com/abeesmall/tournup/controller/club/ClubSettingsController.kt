package com.abeesmall.tournup.controller.club

import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.config.DataRestWriteSchema
import com.abeesmall.tournup.security.canManageClubSettings
import com.fasterxml.jackson.annotation.JsonInclude
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

internal const val CLUB_SETTINGS_PATH = "/api/club/settings"
private const val PROFILE_PATH = "$CLUB_SETTINGS_PATH/profile"
private const val WRITE_SCHEMA_PATH = "$CLUB_SETTINGS_PATH/write-schema"

@RestController
class ClubSettingsController(private val resources: ClubSettingResources, forms: List<ClubSettingsForm>) {
    private val formsBySection = forms.associateBy(ClubSettingsForm::section)

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class Section(
        val catalogueHref: String?,
        val selectionsHref: String?,
        val settingsHref: String?,
        val profileHref: String?,
        val writeSchemaHref: String?,
        val canEdit: Boolean,
    )

    data class WriteSchema(
        val href: String,
        val method: String,
        val relationships: Map<String, DataRestWriteSchema.Relationship> = emptyMap(),
        val requiresNanoId: Boolean = false,
    )

    @GetMapping(CLUB_SETTINGS_PATH)
    fun settings(request: HttpServletRequest, authentication: Authentication): Map<String, Section> {
        val canEdit = authentication.canManageClubSettings()
        return resources.entries().associate { entry ->
            val hasForm = entry.settingsPath != null && entry.section in formsBySection
            entry.section to Section(
                catalogueHref = entry.cataloguePath?.let { request.contextPath + it },
                selectionsHref = entry.selectionsPath?.let { request.contextPath + it },
                settingsHref = entry.settingsPath?.let { request.contextPath + it },
                profileHref = if (hasForm) "${request.contextPath}$PROFILE_PATH/${entry.section}" else null,
                writeSchemaHref = if (hasForm) "${request.contextPath}$WRITE_SCHEMA_PATH/${entry.section}" else null,
                canEdit = canEdit,
            )
        }
    }

    @GetMapping("$PROFILE_PATH/{section}", produces = ["application/schema+json", MediaType.APPLICATION_JSON_VALUE])
    fun profile(@PathVariable section: String): ClubSettingsForm.Profile = formContract(section).first.profile

    @GetMapping("$WRITE_SCHEMA_PATH/{section}")
    fun writeSchema(@PathVariable section: String, request: HttpServletRequest): WriteSchema {
        val (form, settingsPath) = formContract(section)
        return WriteSchema(href = request.contextPath + settingsPath, method = form.method.name())
    }

    private fun formContract(section: String): Pair<ClubSettingsForm, String> {
        val form = formsBySection[section] ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val path = resources.entries().firstOrNull { it.section == section }?.settingsPath
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return form to path
    }
}
