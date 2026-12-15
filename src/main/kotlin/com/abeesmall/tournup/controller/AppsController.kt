package com.abeesmall.tournup.controller

import com.abeesmall.tournup.security.canManageClubSettings
import com.abeesmall.tournup.security.canManageResources
import com.abeesmall.tournup.ui.AppCatalogue
import com.abeesmall.tournup.ui.AppCatalogue.Access
import com.abeesmall.tournup.ui.AppCatalogue.App
import com.abeesmall.tournup.ui.AppCatalogue.Page
import com.abeesmall.tournup.ui.mapLinks
import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

internal const val APPS_PATH = "/api/apps"

@RestController
class AppsController(private val catalogue: AppCatalogue) {
    data class Catalogue(val apps: List<App>)

    @GetMapping(APPS_PATH)
    fun apps(authentication: Authentication, request: HttpServletRequest): Catalogue {
        val visibleApps = catalogue.apps.filter { it.access.allows(authentication) }.map { it.visiblePages(authentication) }
        val contextPath = request.contextPath
        if (contextPath.isEmpty()) return Catalogue(visibleApps)
        return Catalogue(visibleApps.map { app ->
            app.mapLinks { _, link -> link.copy(href = contextPath + checkNotNull(link.href)) }
        })
    }

    private fun Access.allows(authentication: Authentication): Boolean = when (this) {
        Access.AUTHENTICATED -> authentication.isAuthenticated
        Access.MANAGE_CLUB_SETTINGS -> authentication.canManageClubSettings()
        Access.MANAGE_RESOURCES -> authentication.canManageResources()
    }

    private fun App.visiblePages(authentication: Authentication): App {
        val visible = pages.filter { it.access.allows(authentication) }.map { page ->
            page.copy(
                actions = page.actions.filter { it.access.allows(authentication) },
                regions = page.regions.mapValues { (_, components) ->
                    components.map { component ->
                        component.copy(actions = component.actions.filter { it.access.allows(authentication) })
                    }
                },
            )
        }
        if (visible.size == pages.size) return copy(pages = visible)
        val pageIds = visible.map(Page::id).toSet()
        val sections = menu.sections.map { section ->
            section.copy(pageIds = section.pageIds.filter { it in pageIds })
        }.filter { it.pageIds.isNotEmpty() }
        return copy(pages = visible, menu = menu.copy(sections = sections))
    }
}
