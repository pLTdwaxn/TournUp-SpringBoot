package com.abeesmall.tournup.config

import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.model.season.Season
import com.abeesmall.tournup.model.tournament.HandicapMode
import com.abeesmall.tournup.model.tournament.ParticipantType
import com.abeesmall.tournup.model.tournament.Tournament
import jakarta.validation.Validation
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class ResourceEntityBindingTests {
    private val mapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()

    @Test
    fun `tournament JSON construction generates protected identity and keeps enum defaults`() {
        val entity = mapper.readValue("""{"id":"client-supplied","nanoId":"client-supplied","name":"Open","slug":"open"}""", Tournament::class.java)
        assertEquals(7, entity.id.version())
        assertTrue(entity.nanoId.matches(Regex(ResourceIdentifiers.NANO_ID_PATTERN)))
        assertEquals(ParticipantType.PLAYER, entity.participantType)
        assertEquals(HandicapMode.NO_HANDICAP, entity.handicapMode)
        val json = mapper.readTree(mapper.writeValueAsString(entity))
        assertEquals(entity.locator, json["id"].asString())
        assertFalse(json.has("locator"))
        assertFalse(json.toString().contains(entity.id.toString()))
    }

    @Test
    fun `season output exposes public identity and parent locator without serializing parent object`() {
        val parent = Tournament(slug = "open", name = "Open")
        val entity = Season(tournament = parent, name = "2027 S1", slug = "2027-s1", fromYear = 2027)
        val json = mapper.readTree(mapper.writeValueAsString(entity))
        assertEquals(entity.locator, json["id"].asString())
        assertEquals(parent.locator, json["tournamentId"].asString())
        assertFalse(json.has("tournament"))
        assertFalse(json.toString().contains(entity.id.toString()))
        assertFalse(json.toString().contains(parent.id.toString()))
    }

    @Test
    fun `empty season has required field violations rather than a default year or fake parent`() {
        val entity = Season().apply { name = "2027 S1"; slug = "2027-s1" }
        Validation.buildDefaultValidatorFactory().use { factory ->
            val errors = factory.validator.validate(entity).associate { it.propertyPath.toString() to it.message }
            assertEquals(mapOf("fromYear" to "From year is required", "tournament" to "Tournament is required"), errors)
        }
    }

    @Test
    fun `season year rejects coercion and accepts integer zero as before`() {
        val parent = Tournament(slug = "open", name = "Open")
        fun readYear(json: String): Season = mapper.readerForUpdating(
            Season(tournament = parent, name = "Season", slug = "season", fromYear = 2027),
        ).readValue(json)
        for (year in listOf("2027.5", "\"2027\"", "true", "2147483648")) {
            assertFails { readYear("""{"fromYear":$year}""") }
        }
        assertEquals(0, readYear("""{"fromYear":0}""").fromYear)
    }
}
