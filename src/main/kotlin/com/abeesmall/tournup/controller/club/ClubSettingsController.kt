package com.abeesmall.tournup.controller.club

import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.security.canManageClubSettings
import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

internal const val CLUB_SETTINGS_PATH = "/api/club/settings"

@RestController
class ClubSettingsController(private val resources: ClubSettingResources) {
    data class Section(val catalogueHref: String?, val selectionsHref: String?, val settingsHref: String?, val canEdit: Boolean)

    @GetMapping(CLUB_SETTINGS_PATH)
    fun settings(request: HttpServletRequest, authentication: Authentication): Map<String, Section> {
        val canEdit = authentication.canManageClubSettings()
        return resources.entries().associate { entry ->
            entry.section to Section(
                catalogueHref = entry.cataloguePath?.let { request.contextPath + it },
                selectionsHref = entry.selectionsPath?.let { request.contextPath + it },
                settingsHref = entry.settingsPath?.let { request.contextPath + it },
                canEdit = canEdit,
            )
        }
    }
}
