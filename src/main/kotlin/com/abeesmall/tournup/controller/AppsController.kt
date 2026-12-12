package com.abeesmall.tournup.controller

import com.abeesmall.tournup.config.AppCatalogue
import com.abeesmall.tournup.config.AppCatalogue.Access
import com.abeesmall.tournup.config.AppCatalogue.ActionSource
import com.abeesmall.tournup.config.AppCatalogue.App
import com.abeesmall.tournup.config.AppCatalogue.Component
import com.abeesmall.tournup.config.AppCatalogue.Link
import com.abeesmall.tournup.config.AppCatalogue.Page
import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.controller.club.ClubSettingsForm
import com.abeesmall.tournup.security.canManageClubSettings
import com.abeesmall.tournup.security.canManageResources
import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.hateoas.LinkRelation
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.util.UriComponentsBuilder

internal const val APPS_PATH = "/api/apps"

@RestController
class AppsController(
    catalogue: AppCatalogue,
    settings: ClubSettingResources,
    rest: RepositoryRestConfiguration,
    mappings: ResourceMappings,
    forms: List<ClubSettingsForm>,
) {
    data class Catalogue(val apps: List<App>)

    private val resourcesHref = rest.basePath.toString()
    private val settingsSections = forms.map(ClubSettingsForm::section).toSet()
    private val settingsPaths = settings.entries().filter { it.section in settingsSections }.mapNotNull { entry ->
        entry.settingsPath?.let { entry.section to it }
    }.toMap()
    private val resources = mappings.asSequence().filter { it.isExported }.associateBy { it.rel.value() }
    private val apps = catalogue.apps.map { app ->
        for (page in app.pages) {
            val declared = listOfNotNull(page.recordRoute?.resource, page.resource) +
                page.regions.values.flatten().mapNotNull(Component::resource)
            for (resource in declared) {
                require(resource in resources) { "Page '${app.id}/${page.id}' references unknown resource '$resource'" }
            }
        }
        app.mapLinks { name, link -> resolveLink(app, name, link) }
    }

    private fun resolveLink(app: App, name: String, link: Link): Link {
        val description = "Link '$name' in app '${app.id}'"
        val sources = listOf(link.href != null, link.resource != null, link.clubSettingsSection != null, link.resourceIndex)
        require(sources.count { it } == 1) { "$description needs exactly one link source" }
        require(link.sort.isEmpty() || link.resource != null) { "$description needs a resource to specify sort order" }
        require(link.search == null || link.resource != null) { "$description needs a resource to specify a search" }
        val href = when {
            link.href != null -> {
                require(link.href == "/api" || link.href.startsWith("/api/")) { "$description needs a local /api path" }
                link.href
            }
            link.resource != null -> {
                val resource = requireNotNull(resources[link.resource]) {
                    "$description references unknown resource '${link.resource}'"
                }
                val searchPath = link.search?.let { name ->
                    val mappings = resource.searchResourceMappings
                    val search = requireNotNull(mappings.getExportedMethodMappingForRel(LinkRelation.of(name))) {
                        "$description references unknown search '$name' on '${link.resource}'"
                    }
                    "${mappings.path}${search.path}"
                }.orEmpty()
                UriComponentsBuilder.fromPath("$resourcesHref${resource.path}$searchPath").apply {
                    link.sort.forEach { queryParam("sort", it) }
                }.build().encode().toUriString()
            }
            link.clubSettingsSection != null -> {
                require(app.access == Access.MANAGE_CLUB_SETTINGS) { "$description needs the manage-club-settings access policy" }
                requireNotNull(settingsPaths[link.clubSettingsSection]) {
                    "$description references unavailable club settings section '${link.clubSettingsSection}'"
                }
            }
            else -> resourcesHref
        }
        return link.copy(href = href)
    }

    @GetMapping(APPS_PATH)
    fun apps(authentication: Authentication, request: HttpServletRequest): Catalogue {
        val visibleApps = apps.filter { it.access.allows(authentication) }.map { it.visiblePages(authentication) }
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
                regions = page.regions.mapValues { (_, components) -> components.map { it.visibleActions(authentication) } },
            )
        }
        if (visible.size == pages.size) return copy(pages = visible)
        val pageIds = visible.map(Page::id).toSet()
        val sections = menu.sections.map { section ->
            section.copy(pageIds = section.pageIds.filter { it in pageIds })
        }.filter { it.pageIds.isNotEmpty() }
        return copy(pages = visible, menu = menu.copy(sections = sections))
    }

    private fun Component.visibleActions(authentication: Authentication): Component {
        if (actions.isEmpty()) return this
        val visible = actions.filter { it.access.allows(authentication) }
        if (type != "resource-list" || actions.none { it.target.source == ActionSource.SELECTION }) {
            return copy(actions = visible)
        }
        // Older Web clients still read selection actions from the table props.
        val toolbar = visible.filter { it.target.source == ActionSource.SELECTION }.map { action ->
            mapOf(
                "id" to action.id,
                "label" to action.label,
                "presentation" to action.presentation,
                "requiresSelection" to action.requiresSelection,
                "fields" to action.fields,
                "submit" to action.submit,
            )
        }
        return copy(actions = visible, props = props + ("toolbarActions" to toolbar))
    }

    private fun App.mapLinks(transform: (String, Link) -> Link): App = copy(
        pages = pages.map { page ->
            page.copy(
                links = page.links.mapValues { (name, link) -> transform(name, link) },
                regions = page.regions.mapValues { (_, components) ->
                    components.map { component ->
                        component.copy(links = component.links.mapValues { (name, link) -> transform(name, link) })
                    }
                },
            )
        },
    )
}
