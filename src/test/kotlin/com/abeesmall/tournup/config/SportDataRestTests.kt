package com.abeesmall.tournup.config

import com.abeesmall.tournup.catalog.TenantDatabaseBinding
import com.zaxxer.hikari.HikariDataSource
import java.net.URI
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when` as whenever
import org.springframework.hateoas.MediaTypes
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.context.TestPropertySource
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@TestPropertySource(properties = ["TOURNUP_SPORT_CATALOGUE=classpath:test-sports.yml"])
class SportDataRestTests : DataRestIntegrationTestSupport() {
    @Test
    fun `data viewer advertises create on collections the caller can write`() {
        fun createActions(role: String) = mapper.readTree(
            mvc.perform(get("/api/apps").with(manager(principal.copy(authorities = setOf("ROLE_$role")))))
                .andExpect(status().isOk).andReturn().response.contentAsString,
        ).path("apps").single { it.path("id").asString() == "tournament-manager" }
            .path("pages").single { it.path("id").asString() == "data-viewer" }
            .at("/regions/main/0/actions").associateBy { it.at("/target/resource").asString() }

        assertTrue(createActions("PLAYER").isEmpty())
        val tournamentManager = createActions("TOURNAMENT_MANAGER")
        assertFalse("sports" in tournamentManager)
        val matches = tournamentManager.getValue("matches")
        assertEquals("create-matches", matches.path("id").asString())
        assertEquals("Create", matches.path("label").asString())
        assertEquals("record-creator", matches.path("presentation").asString())
        assertEquals("collection", matches.at("/target/source").asString())
        assertFalse(matches.has("submit"))
        assertTrue("sports" in createActions("CLUB_MANAGER"))
    }

    @Test
    fun `the API root links to club settings only for authorized users`() {
        mvc.perform(get("/api")).andExpect(status().isUnauthorized)
        val reader = principal.copy(authorities = setOf("ROLE_TOURNAMENT_MANAGER"))
        for (contextPath in listOf("", "/tournup")) {
            mvc.perform(get("$contextPath/api").contextPath(contextPath).accept(MediaTypes.HAL_JSON).with(manager()))
                .andExpect(status().isOk)
                .andExpect(content().contentTypeCompatibleWith(MediaTypes.HAL_JSON))
                .andExpect(jsonPath("$._links.self.href").value("$contextPath/api"))
                .andExpect(jsonPath("$._links.apps.href").value("$contextPath/api/apps"))
                .andExpect(jsonPath("$._links.resources.href").value("$contextPath/api/data"))
                .andExpect(jsonPath("$._links['club-settings'].href").value("$contextPath/api/club/settings"))
            mvc.perform(
                get("$contextPath/api").contextPath(contextPath).accept(MediaTypes.HAL_JSON).with(manager(reader))
            )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$._links.apps.href").value("$contextPath/api/apps"))
                .andExpect(jsonPath("$._links['club-settings']").doesNotExist())
        }
        mvc.perform(get("/api/data").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$._links.tournaments.href").exists())
            .andExpect(jsonPath("$._links.sports.href").exists())
            .andExpect(jsonPath("$._links['club-settings']").doesNotExist())
        mvc.perform(get("/api/club/settings")).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/club/settings").with(manager(reader))).andExpect(status().isForbidden)
        for (role in listOf("CLUB_MANAGER", "SUPER_ADMIN")) {
            val user = principal.copy(authorities = setOf("ROLE_$role"))
            mvc.perform(get("/api/club/settings").with(manager(user))).andExpect(status().isOk)
                .andExpect(jsonPath("$.sports.catalogueHref").value("/api/data/sport-catalogue"))
                .andExpect(jsonPath("$.sports.selectionsHref").value("/api/data/sports"))
                .andExpect(jsonPath("$.sports.settingsHref").value("/api/club/settings/sports"))
                .andExpect(jsonPath("$.sports.profileHref").value("/api/club/settings/profile/sports"))
                .andExpect(jsonPath("$.sports.writeSchemaHref").value("/api/club/settings/write-schema/sports"))
                .andExpect(jsonPath("$.sports.canEdit").value(true))
                .andExpect(jsonPath("$.tournaments").doesNotExist())
        }
        mvc.perform(get("/api/data/sports").with(manager(reader))).andExpect(status().isOk)
    }

    @Test
    fun `the app catalogue describes the available apps and their ordered menus`() {
        mvc.perform(get("/api/apps")).andExpect(status().isUnauthorized)
        val player = principal.copy(authorities = setOf("ROLE_PLAYER"))
        val userSettings = """{"id":"user-settings","title":"User Settings","pages":[],"menu":{"sections":[]}}"""
        val tournamentManager = """
            {
              "id": "tournament-manager",
              "title": "Tournament Manager",
              "pages": [{
                "id": "schedule",
                "label": "Schedule",
                "labelDisplay": "hide",
                "layout": "single-column",
                "regions": {"main":[{"type":"calendar","props":{},
                  "links":{"events":{"href":"/api/tournament-manager/schedule"}}}]}
              }, {
                "id": "data-viewer",
                "label": "Data Viewer",
                "labelDisplay": "show",
                "layout": "single-column",
                "regions": {"main":[{"type":"data-viewer","props":{},"links":{"resources":{"href":"/api/data"}}}]}
              }, {
                "id": "ranking",
                "label": "Ranking",
                "labelDisplay": "show",
                "layout": "single-column",
                "regions": {"main":[{
                  "type": "resource-list",
                  "props": {"labelField":"name"},
                  "links": {"collection":{"resource":"players","href":"/api/data/players?sort=name,asc&sort=username,asc"}}
                }]}
              }, {
                "id": "record-detail",
                "label": "Details",
                "labelFromRecord": "name",
                "labelDisplay": "show",
                "layout": "main-and-side",
                "recordRoute": {},
                "regions": {"main":[{"type":"record-fields","props":{},"links":{}}],"side":[]}
              }, {
                "id": "tournament-detail",
                "label": "Tournament",
                "labelFromRecord": "name",
                "labelDisplay": "show",
                "layout": "main-and-side",
                "recordRoute": {"resource":"tournaments"},
                "regions": {
                  "main": [{
                    "type": "record-fields",
                    "props": {"fieldGroups":[
                      {"id":"overview","label":"Overview","fields":["name","description"]},
                      {"id":"identifier","label":"Identifier","fields":["slug"]}
                    ]},
                    "links": {}
                  }],
                  "side": [{
                    "type": "related-records",
                    "props": {"labelField":"name","label":"Seasons","query":{"nanoId":{"fromRecord":"nanoId"}}},
                    "links": {"collection":{
                      "resource":"seasons",
                      "href":"/api/data/seasons/search/by-tournament?sort=fromYear,asc&sort=name,asc&sort=nanoId,asc"
                    }}
                  }]
                }
              }, {
                "id": "season-detail",
                "label": "Season",
                "labelFromRecord": "name",
                "labelDisplay": "show",
                "layout": "main-and-side",
                "recordRoute": {"resource":"seasons"},
                "links": {
                  "players":{"resource":"players","href":"/api/data/players?sort=name,asc&sort=username,asc"},
                  "enrol":{"href":"/api/tournament-manager/enrolments"}
                },
                "regions": {"main":[{"type":"record-fields","props":{},"links":{}}],"side":[]}
              }],
              "menu": {"sections": [
                {"id":"tournament","label":"Tournament","pageIds":["schedule"]},
                {"id":"players","label":"Players","pageIds":["ranking"]},
                {"id":"system","label":"System","pageIds":["data-viewer"]}
              ]}
            }
        """.trimIndent()
        mvc.perform(get("/api/apps").with(manager(player))).andExpect(status().isOk)
            .andExpect(content().json("""{"apps":[$userSettings, $tournamentManager]}""", JsonCompareMode.STRICT))
        val appsResponse = mvc.perform(get("/tournup/api/apps").contextPath("/tournup").with(manager(player)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.apps[1].pages[0].regions.main[0].links.events.href").value("/tournup/api/tournament-manager/schedule"))
            .andExpect(jsonPath("$.apps[1].pages[1].regions.main[0].links.resources.href").value("/tournup/api/data"))
            .andReturn().response.contentAsString
        val playersHref = mapper.readTree(appsResponse).at("/apps/1/pages/2/regions/main/0/links/collection/href").asString()
        mvc.perform(get(URI.create(playersHref)).contextPath("/tournup").with(manager(player))).andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalElements").isNumber)
        mvc.perform(get("/tournup/api/data").contextPath("/tournup").with(manager(player))).andExpect(status().isOk)
            .andExpect(jsonPath("$._links.matches.href").exists())
            .andExpect(jsonPath("$._links.players.href").exists())
        val managerApps = mapper.readTree(mvc.perform(get("/api/apps").with(manager()))
            .andExpect(status().isOk).andReturn().response.contentAsString)["apps"]
        assertEquals(listOf("user-settings", "club-settings", "tournament-manager"),
            managerApps.asSequence().map { it["id"].asString() }.toList())
        val managerMenu = mapper.readTree("""
            [
              {"id":"tournament","label":"Tournament","pageIds":["schedule","enrolment"]},
              {"id":"players","label":"Players","pageIds":["ranking"]},
              {"id":"system","label":"System","pageIds":["data-viewer"]}
            ]
        """.trimIndent())
        assertEquals(managerMenu, managerApps.at("/2/menu/sections"))
        val clubSettings = mapper.readTree("""
                  {
                    "id": "club-settings",
                    "title": "Club Settings",
                    "pages": [
                      {"id":"sports","label":"Sports","labelDisplay":"show","layout":"single-column",
                       "regions":{"main":[{"type":"settings","props":{},"links":{"settings":{
                         "clubSettingsSection":"sports","href":"/api/club/settings/sports"
                       }}}]}},
                      {"id":"regional","label":"Regional","labelDisplay":"show","layout":"single-column",
                       "regions":{"main":[{"type":"settings","props":{},"links":{"settings":{
                         "clubSettingsSection":"regional","href":"/api/club/settings/regional"
                       }}}]}}
                    ],
                    "menu": {
                      "sections": [
                        {"id":"club","label":"Club","pageIds":["sports"]},
                        {"id":"preferences","label":"Preferences","pageIds":["regional"]}
                      ]
                    }
                  }
        """.trimIndent())
        assertEquals(clubSettings, managerApps[1])
        mvc.perform(get("/api/club/settings").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.sports.profileHref").exists())
            .andExpect(jsonPath("$.regional.profileHref").exists())
    }

    @Test
    fun `the settings endpoint saves an entire selection atomically and can be retried`() {
        val endpoint = "/api/club/settings/sports"
        val selection = """{"enabledCodes":["petanque-doubles","chess"]}"""
        val reader = principal.copy(authorities = setOf("ROLE_TOURNAMENT_MANAGER"))
        mvc.perform(get("/api/club/settings/profile/sports").accept("application/schema+json").with(manager()))
            .andExpect(status().isOk).andExpect(content().contentTypeCompatibleWith("application/schema+json"))
            .andExpect(jsonPath("$.properties.enabledCodes.type").value("array"))
            .andExpect(jsonPath("$.properties.enabledCodes.uniqueItems").value(true))
            .andExpect(jsonPath("$.properties.enabledCodes.items.oneOf[1].enum[0]").value("badminton"))
            .andExpect(jsonPath("$.properties.enabledCodes.items.oneOf[1].title").value("Indoor Badminton"))
        mvc.perform(get("/api/club/settings/write-schema/sports").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.href").value(endpoint))
            .andExpect(jsonPath("$.method").value("PUT"))
        mvc.perform(get(endpoint).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.sports[2].enabled").value(false))
        mvc.perform(
            put(endpoint).with(manager(reader)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(selection)
        )
            .andExpect(status().isForbidden)
        mvc.perform(put(endpoint).with(manager()).contentType(MediaType.APPLICATION_JSON).content(selection))
            .andExpect(status().isForbidden)

        repeat(2) {
            clubWrite(put(endpoint), selection).andExpect(status().isOk)
                .andExpect(jsonPath("$.sports[2].enabled").value(true))
                .andExpect(jsonPath("$.sports[3].enabled").value(true))
                .andExpect(jsonPath("$.enabledCodes[0]").value("petanque-doubles"))
                .andExpect(jsonPath("$.enabledCodes[1]").value("chess"))
        }
        val petanque = "/api/data/sports/petanque-doubles"
        mvc.perform(get(petanque).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.enabled").value(true))
        clubWrite(put(endpoint), """{"enabledCodes":["chess","unknown"]}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.enabledCodes[0]").exists())
        mvc.perform(get(petanque).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.enabled").value(true))

        clubWrite(patch(petanque), """{"enabled":false}""").andExpect(status().isOk)
        mvc.perform(get(endpoint).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.sports[2].enabled").value(false))
            .andExpect(jsonPath("$.sports[3].enabled").value(true))
            .andExpect(jsonPath("$.enabledCodes[0]").value("chess"))
        clubWrite(put(endpoint), """{"enabledCodes":[]}""").andExpect(status().isOk)
            .andExpect(jsonPath("$.sports[3].enabled").value(false))
            .andExpect(jsonPath("$.enabledCodes").isEmpty)
    }

    @Test
    fun `club managers can enable and disable configured sports`() {
        mvc.perform(get("/api/data/sport-catalogue")).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/data/sport-catalogue").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$[0].code").value("pool"))
            .andExpect(jsonPath("$[1].code").value("badminton"))
            .andExpect(jsonPath("$[2].code").value("petanque-doubles"))
        clubWrite(post("/api/data/sports"), """{"code":"table-tennis"}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.code[0]").exists())

        val tournamentManager = principal.copy(authorities = setOf("ROLE_TOURNAMENT_MANAGER"))
        mvc.perform(
            post("/api/data/sports").with(manager(tournamentManager)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""{"code":"badminton"}""")
        )
            .andExpect(status().isForbidden)
        clubWrite(post("/api/data/sports"), """{"code":"badminton","name":"Custom name"}""")
            .andExpect(status().isCreated).andExpect(jsonPath("$.id").value("badminton"))
            .andExpect(jsonPath("$.name").value("Indoor Badminton"))
            .andExpect(jsonPath("$.enabled").value(true))
        clubWrite(post("/api/data/sports"), """{"code":"badminton"}""")
            .andExpect(status().isConflict).andExpect(jsonPath("$.errors.code[0]").exists())

        val sport = "/api/data/sports/badminton"
        clubWrite(patch(sport), """{"code":"pool"}""").andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value("badminton"))
        mvc.perform(
            patch(sport).with(manager(tournamentManager)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""{"enabled":false}""")
        )
            .andExpect(status().isForbidden)
        clubWrite(patch(sport), """{"enabled":false}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.enabled").value(false))
        clubWrite(put(sport), """{"code":"badminton","enabled":true}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.name").value("Indoor Badminton"))
            .andExpect(jsonPath("$.enabled").value(true))
        mvc.perform(delete(sport).with(manager()).with(csrf())).andExpect(status().isMethodNotAllowed)
    }

    @Test
    fun `clubs choose sports independently from the shared catalogue`() {
        val jdbc = JdbcTemplate(dataSource)
        val database = "sport_" + UUID.randomUUID().toString().replace("-", "")
        jdbc.execute("CREATE DATABASE $database")
        try {
            val pool = dataSource.unwrap(HikariDataSource::class.java)
            val source = URI.create(pool.jdbcUrl.removePrefix("jdbc:"))
            val url = "jdbc:" + URI(
                source.scheme,
                source.userInfo,
                source.host,
                source.port,
                "/$database",
                source.query,
                null
            )
            val otherDataSource = DriverManagerDataSource(url, pool.username, pool.password)
            Flyway.configure().dataSource(otherDataSource).locations("classpath:db/migration").load().migrate()
            val other = principal.copy(tenantId = UUID.randomUUID(), tenantSlug = "other-club")
            whenever(catalog.findActiveDatabaseBinding(other.tenantId, "tournup-api")).thenReturn(
                TenantDatabaseBinding(other.tenantId, "tournup-api", "unused", 5432, "unused", "unused", "unused", 1),
            )
            whenever(tenantDataSource.forTenant(other.tenantId)).thenReturn(otherDataSource)

            val sport = "/api/data/sports/pool"
            clubWrite(post("/api/data/sports"), """{"code":"pool"}""").andExpect(status().isCreated)
            mvc.perform(get(sport).with(manager(other))).andExpect(status().isNotFound)
            mvc.perform(get("/api/data/sport-catalogue").with(manager(other))).andExpect(status().isOk)
                .andExpect(jsonPath("$[0].code").value("pool"))
            mvc.perform(
                post("/api/data/sports").with(manager(other)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"code":"pool","enabled":false}""")
            )
                .andExpect(status().isCreated).andExpect(jsonPath("$.enabled").value(false))
            mvc.perform(
                put("/api/club/settings/sports").with(manager(other)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""{"enabledCodes":["petanque-doubles"]}""")
            )
                .andExpect(status().isOk).andExpect(jsonPath("$.sports[0].enabled").value(false))
                .andExpect(jsonPath("$.sports[2].enabled").value(true))
            mvc.perform(get(sport).with(manager())).andExpect(status().isOk)
                .andExpect(jsonPath("$.enabled").value(true))
        } finally {
            jdbc.execute("DROP DATABASE $database WITH (FORCE)")
        }
    }

    private fun clubWrite(request: MockHttpServletRequestBuilder, body: String) =
        mvc.perform(request.with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
}
