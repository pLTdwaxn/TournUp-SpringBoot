package com.abeesmall.tournup.config

import com.abeesmall.tournup.model.ResourceIdentifiers
import java.util.UUID
import kotlin.test.assertEquals
import org.hamcrest.Matchers.endsWith
import org.hamcrest.Matchers.matchesPattern
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import tools.jackson.databind.JsonNode

class StageDataRestTests : DataRestIntegrationTestSupport() {
    private val stages = "/api/data/stages"

    @Test
    fun `creation persists the preview NanoID and exposes the season by public locator`() {
        val season = season(tournament())
        val seasonId = season["id"].asString()
        val staleSeasonId = "old-season-${season["nanoId"].asString()}"
        mvc.perform(get("/api/data/seasons/$staleSeasonId").with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", "/api/data/seasons/$seasonId"))
        val candidate = mvc.perform(post("/api/data/nano-id").with(manager()).with(csrf()))
            .andExpect(status().isOk).andReturn().response.contentAsString
        val nanoId = mapper.readTree(candidate)["nanoId"].asString()
        val stageId = "knockout-$nanoId"

        write(post(stages).queryParam("nanoId", nanoId), stageBody(staleSeasonId))
            .andExpect(status().isCreated)
            .andExpect(header().string("Location", endsWith("$stages/$stageId")))
            .andExpect(jsonPath("$.id").value(stageId))
            .andExpect(jsonPath("$.nanoId").value(nanoId))
            .andExpect(jsonPath("$.seasonId").value(seasonId))
            .andExpect(jsonPath("$.season").doesNotExist())
            .andExpect(jsonPath("$.internalId").doesNotExist())

        mvc.perform(get("$stages/$stageId").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(stageId))
            .andExpect(jsonPath("$.seasonId").value(seasonId))

        write(post(stages).queryParam("nanoId", nanoId), """{"name":"Finals","slug":"finals","season":"$seasonId"}""")
            .andExpect(status().isConflict).andExpect(jsonPath("$.errors.nanoId[0]").exists())
    }

    @Test
    fun `the season search returns only stages belonging to that season`() {
        val tournament = tournament()
        val firstSeason = season(tournament)
        val secondSeason = season(tournament, "2027 S2")
        val firstStage = stage(firstSeason["id"].asString())
        val secondStage = stage(secondSeason["id"].asString())

        mvc.perform(get("/api/data").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$._links.stages.href").exists())

        for ((parent, child) in listOf(firstSeason to firstStage, secondSeason to secondStage)) {
            mvc.perform(get("$stages/search/by-season").param("nanoId", parent["nanoId"].asString()).with(manager()))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$._embedded.stages[0].id").value(child["id"].asString()))
        }
    }

    @Test
    fun `PUT and PATCH can edit name and slug while preserving both IDs and the season`() {
        val seasonId = season(tournament())["id"].asString()
        val original = stage(seasonId)
        val nanoId = original["nanoId"].asString()
        val newId = "playoffs-$nanoId"
        val jdbc = JdbcTemplate(dataSource)
        val originalInternalId = jdbc.queryForObject("SELECT id FROM stages WHERE nano_id = ?", UUID::class.java, nanoId)

        write(
            put("$stages/${original["id"].asString()}"),
            """{"name":"Playoffs","slug":"playoffs","internalId":"${UUID.randomUUID()}","nanoId":"ignored","season":"$seasonId"}""",
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(newId))
            .andExpect(jsonPath("$.seasonId").value(seasonId))

        write(patch("$stages/$newId"), """{"name":"Championship playoffs"}""")
            .andExpect(status().isOk)
        mvc.perform(get("$stages/${original["id"].asString()}").with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", "$stages/$newId"))
        mvc.perform(get("$stages/$newId").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Championship playoffs"))
            .andExpect(jsonPath("$.nanoId").value(nanoId))
            .andExpect(jsonPath("$.seasonId").value(seasonId))
        assertEquals(7, originalInternalId?.version())
        assertEquals(originalInternalId, jdbc.queryForObject("SELECT id FROM stages WHERE nano_id = ?", UUID::class.java, nanoId))
    }

    @Test
    fun `a stage cannot move to another season`() {
        val tournament = tournament()
        val seasonId = season(tournament)["id"].asString()
        val otherSeasonId = season(tournament, "2027 S2")["id"].asString()
        val stageId = stage(seasonId)["id"].asString()

        write(patch("$stages/$stageId"), """{"season":"$otherSeasonId","name":"Should not persist"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.season[0]").value("Cannot be changed after creation"))
        mvc.perform(get("$stages/$stageId").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.seasonId").value(seasonId))
            .andExpect(jsonPath("$.name").value("Knockout"))
    }

    @Test
    fun `creation validates the name slug and required season`() {
        write(post(stages), """{"name":" ","slug":"NOT_A_SLUG"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.name[0]").exists())
            .andExpect(jsonPath("$.errors.slug[0]").exists())
            .andExpect(jsonPath("$.errors.season[0]").value("Season is required"))
    }

    @Test
    fun `deleting a stage removes it from the API and preserves its season`() {
        val seasonId = season(tournament())["id"].asString()
        val stageId = stage(seasonId)["id"].asString()
        val url = "$stages/$stageId"

        mvc.perform(delete(url).with(manager()).with(csrf())).andExpect(status().isNoContent)
        mvc.perform(get(url).with(manager())).andExpect(status().isNotFound)
        mvc.perform(get("/api/data/seasons/$seasonId").with(manager())).andExpect(status().isOk)
    }

    private fun stage(seasonId: String): JsonNode = mapper.readTree(
        write(post(stages), stageBody(seasonId)).andExpect(status().isCreated)
            .andExpect(jsonPath("$.nanoId").value(matchesPattern(ResourceIdentifiers.NANO_ID_PATTERN)))
            .andReturn().response.contentAsString,
    )

    private fun stageBody(seasonId: String) = """{"name":"Knockout","slug":"knockout","season":"$seasonId"}"""

    private fun write(request: MockHttpServletRequestBuilder, body: String) =
        mvc.perform(request.with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
}
