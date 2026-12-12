package com.abeesmall.tournup.config

import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class SeasonEnrolmentTests : DataRestIntegrationTestSupport() {
    private val path = "/api/tournament-manager/enrolments"
    private val tournamentManager = principal.copy(authorities = setOf("ROLE_TOURNAMENT_MANAGER"))

    @Test
    fun `enrolment advertises a toolbar modal that requires one season and picks multiple players`() {
        val page = "$.apps[1].pages[3]"
        val list = "$page.regions.main[0]"
        val action = "$list.actions[0]"
        val response = mvc.perform(get("/tournup/api/apps").contextPath("/tournup").with(manager(tournamentManager)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.apps[1].menu.sections[0].id").value("tournament"))
            .andExpect(jsonPath("$.apps[1].menu.sections[0].pageIds[1]").value("enrolment"))
            .andExpect(jsonPath("$list.props.view").value("table"))
            .andExpect(jsonPath("$list.props.selection.mode").value("multiple"))
            .andExpect(jsonPath("$list.props.toolbarActions").doesNotExist())
            .andExpect(jsonPath("$list.links.collection.resource").value("seasons"))
            .andExpect(jsonPath("$list.links.players.resource").value("players"))
            .andExpect(jsonPath("$list.links.enrol.href").value("/tournup$path"))
            .andExpect(jsonPath("$action.id").value("enrol"))
            .andExpect(jsonPath("$action.label").value("Enrol players"))
            .andExpect(jsonPath("$action.presentation").value("modal"))
            .andExpect(jsonPath("$action.requiresSelection.min").value(1))
            .andExpect(jsonPath("$action.requiresSelection.max").value(1))
            .andExpect(jsonPath("$action.fields[0].selection").value("multiple"))
            .andExpect(jsonPath("$action.fields[0].id").value("playerIds"))
            .andExpect(jsonPath("$action.fields[0].label").value("Players"))
            .andExpect(jsonPath("$action.fields[0].collectionLink").value("players"))
            .andExpect(jsonPath("$action.submit.method").value("POST"))
            .andExpect(jsonPath("$action.submit.link").value("enrol"))
            .andExpect(jsonPath("$action.submit.body.seasonId.fromSelection").value("id"))
            .andExpect(jsonPath("$action.submit.body.playerIds.fromField").value("playerIds"))
            .andExpect(jsonPath("$action.target.resource").value("seasons"))
            .andExpect(jsonPath("$action.target.source").value("selection"))
            .andReturn().response.contentAsString

        val detail = mapper.readTree(response).at("/apps/1/pages").single { it.path("id").asString() == "season-detail" }
        val titleAction = detail.path("actions").single { it.path("id").asString() == "enrol" }
        assertEquals("/tournup$path", detail.at("/links/enrol/href").asString())
        assertEquals("/tournup/api/data/players?sort=name,asc&sort=username,asc", detail.at("/links/players/href").asString())
        assertEquals("record", titleAction.at("/target/source").asString())
        assertEquals("id", titleAction.at("/submit/body/seasonId/fromRecord").asString())
    }

    @Test
    fun `enrolling a batch is atomic and safe to retry`() {
        val seasonId = season(tournament())["id"].asString()
        val alice = player("Alice")
        val bob = player("Bob")

        enrol("""{"seasonId":"$seasonId","playerIds":["$alice","missing-${UUID.randomUUID()}"]}""")
            .andExpect(status().isNotFound)

        val selection = """{"seasonId":"$seasonId","playerIds":["$alice","$bob","$alice"]}"""
        enrol(selection).andExpect(status().isOk)
            .andExpect(jsonPath("$.added").value(2))
            .andExpect(jsonPath("$.alreadyEnrolled").value(0))
        enrol(selection).andExpect(status().isOk)
            .andExpect(jsonPath("$.added").value(0))
            .andExpect(jsonPath("$.alreadyEnrolled").value(2))
    }

    @Test
    fun `the write requires a manager with CSRF and a single season with players`() {
        val playerRole = principal.copy(authorities = setOf("ROLE_PLAYER"))
        mvc.perform(post(path).with(manager(playerRole)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden)
        mvc.perform(post(path).with(manager(tournamentManager)).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden)
        enrol("""{"seasonId":["first-BCDF","second-GHJK"],"playerIds":["alice"]}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.seasonId[0]").value("Select exactly one season"))
        enrol("""{"seasonId":"first-BCDF","playerIds":[]}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.playerIds[0]").value("Select one or more players"))
    }

    private fun enrol(body: String) = mvc.perform(
        post(path).with(manager(tournamentManager)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body),
    )

    private fun player(name: String): String {
        val username = "${name.lowercase()}-${UUID.randomUUID()}"
        mvc.perform(post("/api/data/players").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"$name","username":"$username"}"""))
            .andExpect(status().isCreated)
        return username
    }
}
