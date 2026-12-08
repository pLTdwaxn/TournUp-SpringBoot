package com.abeesmall.tournup.controller

import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.controller.club.ClubSettingsForm
import com.abeesmall.tournup.controller.tournament.TOURNAMENT_SCHEDULE_PATH
import com.abeesmall.tournup.repository.player.PLAYERS_RESOURCE
import com.abeesmall.tournup.security.canManageClubSettings
import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

internal const val APPS_PATH = "/api/apps"

@RestController
class AppsController(
    private val settings: ClubSettingResources,
    private val rest: RepositoryRestConfiguration,
    forms: List<ClubSettingsForm>,
) {
    data class Catalogue(val apps: List<App>)
    data class App(val id: String, val title: String, val pages: List<Page>, val menu: Menu)
    sealed interface Page {
        val id: String
        val label: String
        val type: String
    }

    data class SettingsPage(override val id: String, override val label: String, val section: String) : Page {
        override val type = "settings"
    }

    data class CalendarPage(override val id: String, override val label: String, val eventsHref: String) : Page {
        override val type = "calendar"
    }

    data class DataViewerPage(override val id: String, override val label: String, val resourcesHref: String) : Page {
        override val type = "data-viewer"
    }

    data class ResourceListPage(
        override val id: String,
        override val label: String,
        val resource: String,
        val collectionHref: String,
        val labelField: String,
    ) : Page {
        override val type = "resource-list"
    }

    data class Menu(val sections: List<MenuSection>)
    data class MenuSection(val id: String, val label: String, val pageIds: List<String>)

    private val settingsForms = forms.associateBy(ClubSettingsForm::section)
    private val userSettings = App(id = "user-settings", title = "User Settings", pages = emptyList(), menu = Menu(emptyList()))
    private val clubSettingsMenu = listOf(
        MenuSection("club", "Club", listOf("sports")),
        MenuSection("preferences", "Preferences", listOf("regional")),
    )

    @GetMapping(APPS_PATH)
    fun apps(authentication: Authentication, request: HttpServletRequest): Catalogue = Catalogue(buildList {
        add(userSettings)
        if (authentication.canManageClubSettings()) add(clubSettings())
        val resourcesHref = "${request.contextPath}${rest.basePath}"
        val pages = listOf(
            CalendarPage("schedule", "Schedule", request.contextPath + TOURNAMENT_SCHEDULE_PATH),
            DataViewerPage("data-viewer", "Data Viewer", resourcesHref),
            ResourceListPage(
                id = "player-ranking",
                label = "Player Ranking",
                resource = PLAYERS_RESOURCE,
                collectionHref = "$resourcesHref/$PLAYERS_RESOURCE?sort=name,asc&sort=username,asc",
                labelField = "name",
            ),
        )
        add(App(
            id = "tournament-manager",
            title = "Tournament Manager",
            pages = pages,
            menu = Menu(listOf(MenuSection("management", "Management", pages.map(Page::id)))),
        ))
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
            SettingsPage(id = form.section, label = form.profile.title, section = form.section)
        }
        return App(id = "club-settings", title = "Club Settings", pages = pages, menu = menu)
    }
}
