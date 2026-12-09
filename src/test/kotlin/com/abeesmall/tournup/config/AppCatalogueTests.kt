package com.abeesmall.tournup.config

import com.abeesmall.tournup.controller.AppsController
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever
import org.springframework.core.io.FileSystemResource
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.data.rest.core.mapping.ResourceMetadata
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class AppCatalogueTests {
    private val mapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()
    private val user = UsernamePasswordAuthenticationToken.authenticated("tester", null, emptyList())

    @Test
    fun `an unregistered component renders its configured props and resolved links`(@TempDir directory: Path) {
        val catalogue = load(directory, "href: /api/health/")
        val request = MockHttpServletRequest().apply { contextPath = "/tournup" }
        val component = controller(catalogue).apps(user, request).apps.single().pages.single().regions.getValue("main").single()

        assertEquals("status-card", component.type)
        assertEquals(mapOf("display" to listOf(mapOf("compact" to true, "limit" to 3))), component.props)
        assertEquals("/tournup/api/health/", component.links.getValue("source").href)
    }

    @Test
    fun `club permission follows the reference regardless of component type`(@TempDir directory: Path) {
        val failure = assertFailsWith<IllegalArgumentException> {
            controller(load(directory, "clubSettingsSection: regional"))
        }
        assertTrue(failure.message.orEmpty().contains("manage-club-settings access policy"))
    }

    @Test
    fun `pages layouts and components resolve relative to an external catalogue`(@TempDir directory: Path) {
        val file = directory.resolve("apps.yml")
        file.writeText(
            """
            tournup:
              apps:
                - id: custom
                  title: Custom
                  pages:
                    - ref: status-overview
                  menu:
                    sections:
                      - id: overview
                        label: Overview
                        pageIds: [status]
                - id: another-app
                  title: Another app
                  pages:
                    - ref: status-overview
            """.trimIndent(),
        )
        val source = FileSystemResource(file)
        val loader = AppCatalogueConfiguration()
        val missingPage = assertFailsWith<IllegalArgumentException> { loader.appCatalogue(source, mapper) }
        assertTrue(missingPage.message.orEmpty().contains("Definition 'pages/status-overview.yml' not found"))

        directory.resolve("pages").createDirectories().resolve("status-overview.yml").writeText(
            """
            id: status
            label: Status
            layout: status-layout
            regions:
              main:
                - ref: status-card
                  props:
                    compact: false
                  links:
                    source:
                      resource: rounds
              side:
                - ref: status-card
            """.trimIndent(),
        )
        val layoutFile = directory.resolve("layouts").createDirectories().resolve("status-layout.yml")
        layoutFile.writeText("type: split-view\nregions: [main]\n")
        val wrongRegions = assertFailsWith<IllegalArgumentException> { loader.appCatalogue(source, mapper) }
        assertTrue(wrongRegions.message.orEmpty().contains("with layout 'status-layout' needs regions [main]"))

        layoutFile.writeText("type: split-view\nregions: [main, side]\n")
        val missing = assertFailsWith<IllegalArgumentException> { loader.appCatalogue(source, mapper) }
        assertTrue(missing.message.orEmpty().contains("Definition 'components/status-card.yml' not found"))

        directory.resolve("components").createDirectories().resolve("status-card.yml").writeText(
            """
            type: status-card
            props:
              compact: true
              limit: 3
            links:
              source:
                href: /api/health/
            """.trimIndent(),
        )
        val catalogue = loader.appCatalogue(source, mapper)
        val page = catalogue.apps.first().pages.single()
        val component = page.regions.getValue("main").single()
        val defaults = page.regions.getValue("side").single()
        assertEquals("status", page.id)
        assertEquals("split-view", page.layout)
        assertEquals("status-card", component.type)
        assertEquals(mapOf("compact" to false, "limit" to 3), component.props)
        assertEquals(AppCatalogue.Link(resource = "rounds"), component.links.getValue("source"))
        assertEquals(mapOf("compact" to true, "limit" to 3), defaults.props)
        assertEquals("/api/health/", defaults.links.getValue("source").href)
        assertEquals(page, catalogue.apps.last().pages.single())
    }

    private fun load(directory: Path, link: String): AppCatalogue {
        directory.resolve("layouts").createDirectories().resolve("single-column.yml")
            .writeText("type: single-column\nregions: [main]\n")
        val file = directory.resolve("apps.yml")
        file.writeText(
            """
            tournup:
              apps:
                - id: custom
                  title: Custom
                  pages:
                    - id: status
                      label: Status
                      layout: single-column
                      regions:
                        main:
                          - type: status-card
                            props:
                              display:
                                - compact: true
                                  limit: 3
                            links:
                              source:
                                $link
            """.trimIndent(),
        )
        return AppCatalogueConfiguration().appCatalogue(FileSystemResource(file), mapper)
    }

    private fun controller(catalogue: AppCatalogue): AppsController {
        val settings = mock(ClubSettingResources::class.java)
        val mappings = mock(ResourceMappings::class.java)
        whenever(settings.entries()).thenReturn(emptyList())
        whenever(mappings.iterator()).thenReturn(mutableListOf<ResourceMetadata>().iterator())
        val rest = restConfiguration().apply { setBasePath("/api/data") }
        return AppsController(catalogue, settings, rest, mappings, emptyList())
    }
}
