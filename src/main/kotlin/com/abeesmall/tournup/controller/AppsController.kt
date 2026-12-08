package com.abeesmall.tournup.controller

import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.controller.club.ClubSettingsForm
import com.abeesmall.tournup.security.canManageClubSettings
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

internal const val APPS_PATH = "/api/apps"

@RestController
class AppsController(private val settings: ClubSettingResources, forms: List<ClubSettingsForm>) {
    data class Catalogue(val apps: List<App>)
    data class App(val id: String, val title: String, val pages: List<Page>, val menu: Menu)
    data class Page(val id: String, val label: String, val type: String, val section: String)
    data class Menu(val sections: List<MenuSection>)
    data class MenuSection(val id: String, val label: String, val pageIds: List<String>)

    private val settingsForms = forms.associateBy(ClubSettingsForm::section)
    private val userSettings = App(id = "user-settings", title = "User Settings", pages = emptyList(), menu = Menu(emptyList()))
    private val clubSettingsMenu = listOf(
        MenuSection("club", "Club", listOf("sports")),
        MenuSection("preferences", "Preferences", listOf("regional")),
    )

    @GetMapping(APPS_PATH)
    fun apps(authentication: Authentication): Catalogue = Catalogue(buildList {
        add(userSettings)
        if (authentication.canManageClubSettings()) add(clubSettings())
    })

    private fun clubSettings(): App {
        val availableSections = settings.entries()
            .filter { it.settingsPath != null && it.section in settingsForms }
            .map { it.section }
            .toSet()
        val menu = Menu(clubSettingsMenu.map { section ->
            section.copy(pageIds = section.pageIds.filter { it in availableSections })
        }.filter { it.pageIds.isNotEmpty() })
        val pages = menu.sections.flatMap(MenuSection::pageIds).distinct().map { pageId ->
            val form = settingsForms.getValue(pageId)
            Page(id = form.section, label = form.profile.title, type = "settings", section = form.section)
        }
        return App(id = "club-settings", title = "Club Settings", pages = pages, menu = menu)
    }
}
