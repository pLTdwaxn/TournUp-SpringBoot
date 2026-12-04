package com.abeesmall.tournup.config

import org.hamcrest.Matchers.endsWith
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.JsonNode

class RoundDataRestTests : DataRestIntegrationTestSupport() {
    private val rounds = "/api/data/rounds"

    @Test
    fun `rounds are discoverable and can be created with a preview NanoID and listed by stage`() {
        val seasonId = season(tournament())["id"].asString()
        val group = stage(seasonId, "group-stage")
        val playoffs = stage(seasonId, "playoffs")
        val groupId = group["id"].asString()
        val groupNanoId = group["nanoId"].asString()

        mvc.perform(get("/api/data").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$._links.rounds.href").exists())
        mvc.perform(get("/api/data/write-schema/rounds").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.relationships.stage.resource").value("stages"))
            .andExpect(jsonPath("$.relationships.stage.valueField").value("stageId"))
            .andExpect(jsonPath("$.relationships.stage.create.required").value(true))
            .andExpect(jsonPath("$.relationships.stage.edit.writable").value(false))

        val candidate = mvc.perform(post("/api/data/nano-id").with(manager()).with(csrf()))
            .andExpect(status().isOk).andReturn().response.contentAsString
        val nanoId = mapper.readTree(candidate)["nanoId"].asString()
        val roundId = "round-one-$nanoId"
        write(post(rounds).queryParam("nanoId", nanoId), roundBody("old-group-$groupNanoId"))
            .andExpect(status().isCreated)
            .andExpect(header().string("Location", endsWith("$rounds/$roundId")))
            .andExpect(jsonPath("$.id").value(roundId))
            .andExpect(jsonPath("$.stageId").value(groupId))
            .andExpect(jsonPath("$.internalId").doesNotExist())
        write(post(rounds), roundBody(playoffs["id"].asString())).andExpect(status().isCreated)

        mvc.perform(get("$rounds/search/by-stage").param("nanoId", groupNanoId).with(manager()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.page.totalElements").value(1))
            .andExpect(jsonPath("$._embedded.rounds[0].id").value(roundId))
    }

    @Test
    fun `the stage stays fixed during edits and can only be deleted after its rounds`() {
        val seasonId = season(tournament())["id"].asString()
        val stageId = stage(seasonId, "group-stage")["id"].asString()
        val otherStageId = stage(seasonId, "playoffs")["id"].asString()
        val created = write(post(rounds), roundBody(stageId)).andExpect(status().isCreated)
            .andReturn().response.contentAsString
        val round = mapper.readTree(created)
        val initialPath = "$rounds/${round["id"].asString()}"
        val newPath = "$rounds/opening-round-${round["nanoId"].asString()}"

        write(patch(initialPath), """{"stage":"$otherStageId"}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.stage[0]").value("Cannot be changed after creation"))
        write(patch(initialPath), """{"name":"Opening round","slug":"opening-round"}""").andExpect(status().isOk)
            .andExpect(jsonPath("$.stageId").value(stageId))
        mvc.perform(get(initialPath).with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", newPath))

        val stagePath = "/api/data/stages/$stageId"
        mvc.perform(delete(stagePath).with(manager()).with(csrf())).andExpect(status().isConflict)
        mvc.perform(delete(newPath).with(manager()).with(csrf())).andExpect(status().isNoContent)
        mvc.perform(get(newPath).with(manager())).andExpect(status().isNotFound)
        mvc.perform(delete(stagePath).with(manager()).with(csrf())).andExpect(status().isNoContent)
    }

    @Test
    fun `round creation requires a valid name slug and stage`() {
        write(post(rounds), """{"name":" ","slug":"BAD_SLUG"}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.name[0]").exists())
            .andExpect(jsonPath("$.errors.slug[0]").exists())
            .andExpect(jsonPath("$.errors.stage[0]").value("Stage is required"))
    }

    private fun stage(seasonId: String, slug: String): JsonNode = mapper.readTree(
        write(post("/api/data/stages"), """{"name":"$slug","slug":"$slug","season":"$seasonId"}""")
            .andExpect(status().isCreated).andReturn().response.contentAsString,
    )

    private fun roundBody(stageId: String) = """{"name":"Round one","slug":"round-one","stage":"$stageId"}"""

    private fun write(request: MockHttpServletRequestBuilder, body: String) =
        mvc.perform(request.with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
}
