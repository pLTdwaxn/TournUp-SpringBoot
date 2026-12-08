package com.abeesmall.tournup.config

import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import org.flywaydb.core.Flyway
import org.hamcrest.Matchers.endsWith
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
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

class MatchDataRestTests : DataRestIntegrationTestSupport() {
    @Test
    fun `migrations preserve player links and restore match date and time`() {
        val schema = "match_test_${UUID.randomUUID().toString().replace("-", "")}"
        val flyway = Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
        val jdbc = JdbcTemplate(dataSource)
        val first = UUID.fromString("00000000-0000-4000-8000-000000000001")
        val second = UUID.fromString("00000000-0000-4000-8000-000000000002")
        try {
            flyway.target("12").load().migrate()
            jdbc.update("""
                INSERT INTO $schema.players (id, nano_id, name, slug) VALUES
                    (?, 'BCDF', 'Alice', 'alice'), (?, 'GHJK', 'Second Alice', 'alice'),
                    (gen_random_uuid(), 'LMNP', 'Reserved', 'create'),
                    (gen_random_uuid(), 'QRST', 'Existing fallback', 'player-1')
            """.trimIndent(), first, second)
            jdbc.update("""
                WITH tournament AS (
                    INSERT INTO $schema.tournaments (id, nano_id, name, slug)
                    VALUES (gen_random_uuid(), 'BCDF', 'Open', 'open') RETURNING id
                ), season AS (
                    INSERT INTO $schema.seasons (id, nano_id, name, slug, from_year, tournament_id)
                    SELECT gen_random_uuid(), 'BCDF', 'Season', 'season', 2027, id FROM tournament RETURNING id
                ), stage AS (
                    INSERT INTO $schema.stages (id, nano_id, name, slug, season_id)
                    SELECT gen_random_uuid(), 'BCDF', 'Stage', 'stage', id FROM season RETURNING id
                ), round AS (
                    INSERT INTO $schema.rounds (id, nano_id, name, slug, stage_id)
                    SELECT gen_random_uuid(), 'BCDF', 'Round', 'round', id FROM stage RETURNING id
                )
                INSERT INTO $schema.matches (id, nano_id, play_date, round_id, player_one_id, player_two_id)
                SELECT gen_random_uuid(), 'BCDF', DATE '2027-03-06', id, ?, ? FROM round
            """.trimIndent(), first, second)

            flyway.target("14").load().migrate()
            jdbc.update("""
                INSERT INTO $schema.matches (id, nano_id, match_date_time, round_id, player_one_id, player_two_id)
                SELECT gen_random_uuid(), 'GHJK', TIMESTAMP '2027-03-07 14:30:15.123456',
                    round_id, player_one_id, player_two_id FROM $schema.matches WHERE nano_id = 'BCDF'
            """.trimIndent())
            flyway.target("15").load().migrate()
            jdbc.update("""
                INSERT INTO $schema.matches (id, nano_id, match_date, round_id, player_one_id, player_two_id)
                SELECT gen_random_uuid(), 'LMNP', DATE '2027-03-08', round_id, player_one_id, player_two_id
                FROM $schema.matches WHERE nano_id = 'BCDF'
            """.trimIndent())
            flyway.target("16").load().migrate()

            assertEquals(listOf("alice", "player-1", "player-2", "player-3"), jdbc.queryForList(
                "SELECT username FROM $schema.players ORDER BY username", String::class.java,
            ))
            assertEquals("alice", jdbc.queryForObject(
                "SELECT p.username FROM $schema.matches m JOIN $schema.players p ON p.id = m.player_one_id WHERE m.nano_id = 'BCDF'",
                String::class.java,
            ))
            assertEquals(second, jdbc.queryForObject(
                "SELECT player_two_id FROM $schema.matches WHERE nano_id = 'BCDF'", UUID::class.java,
            ))
            assertEquals(
                listOf(
                    LocalDateTime.of(2027, 3, 6, 0, 0),
                    LocalDateTime.of(2027, 3, 7, 14, 30, 15, 123456000),
                    LocalDateTime.of(2027, 3, 8, 0, 0),
                ),
                jdbc.queryForList("SELECT match_date_time FROM $schema.matches ORDER BY nano_id", LocalDateTime::class.java),
            )
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS $schema CASCADE")
        }
    }

    @Test
    fun `player usernames are writable unique and reserve route names`() {
        val player = player("Casey")
        mvc.perform(get("/api/data/write-schema/players").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.requiresNanoId").value(false))
        mvc.perform(get("/api/data/write-schema/matches").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.requiresNanoId").value(true))
        mvc.perform(get("/api/data/profile/players").accept("application/schema+json").with(manager()))
            .andExpect(status().isOk).andExpect(jsonPath("$.properties.username.readOnly").value(false))
            .andExpect(jsonPath("$.properties.nanoId").doesNotExist())
        mvc.perform(get("/api/data/players/$player").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(player)).andExpect(jsonPath("$.username").value(player))
            .andExpect(jsonPath("$.nanoId").doesNotExist()).andExpect(jsonPath("$.slug").doesNotExist())
        write(post("/api/data/players"), """{"name":"Other Casey","username":"$player"}""")
            .andExpect(status().isConflict).andExpect(jsonPath("$.errors.username[0]").exists())
        for (invalid in listOf("create", "search", "Not a username")) {
            write(patch("/api/data/players/$player"), """{"username":"$invalid"}""")
                .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.username[0]").exists())
        }
    }

    @Test
    fun `matches bind two player references and can be listed by round`() {
        val round = round()
        val roundId = round["id"].asString()
        val first = player("Alice")
        val second = player("Bob")

        mvc.perform(get("/api/data").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$._links.matches.href").exists())
            .andExpect(jsonPath("$._links.players.href").exists())
        mvc.perform(get("/api/data/write-schema/matches").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.relationships.round.create.required").value(true))
            .andExpect(jsonPath("$.relationships.round.edit.writable").value(false))
            .andExpect(jsonPath("$.relationships.playerOne.resource").value("players"))
            .andExpect(jsonPath("$.relationships.playerOne.valueField").value("playerOneId"))
            .andExpect(jsonPath("$.relationships.playerTwo.resource").value("players"))
            .andExpect(jsonPath("$.relationships.playerTwo.valueField").value("playerTwoId"))

        val match = read(write(post("/api/data/matches"), matchBody(roundId, first, second))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.matchDateTime").value("2027-03-06T14:30:00"))
            .andExpect(jsonPath("$.slug").value("match-2027-03-06"))
            .andExpect(jsonPath("$.roundId").value(roundId))
            .andExpect(jsonPath("$.playerOneId").value(first))
            .andExpect(jsonPath("$.playerTwoId").value(second))
            .andExpect(jsonPath("$.internalId").doesNotExist())
            .andReturn().response.contentAsString)
        val matchId = match["id"].asString()
        write(patch("/api/data/players/$first"), """{"username":"alice-smith"}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.id").value("alice-smith"))
        mvc.perform(get("/api/data/players/$first").with(manager())).andExpect(status().isNotFound)
        mvc.perform(get("/api/data/matches/$matchId").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.playerOneId").value("alice-smith"))
        val wrongRound = round()["nanoId"].asString()
        mvc.perform(get("/api/data/matches/search/by-round").param("nanoId", wrongRound).with(manager()))
            .andExpect(status().isOk).andExpect(jsonPath("$.page.totalElements").value(0))
        mvc.perform(get("/api/data/matches/search/by-round").param("nanoId", round["nanoId"].asString()).with(manager()))
            .andExpect(status().isOk).andExpect(jsonPath("$._embedded.matches[0].id").value(matchId))

        val oldPath = "/api/data/matches/$matchId"
        val newPath = "/api/data/matches/match-2027-03-07-${match["nanoId"].asString()}"
        write(patch(oldPath), """{"matchDateTime":"2027-03-06T16:45:12.123456"}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.id").value(matchId))
            .andExpect(jsonPath("$.matchDateTime").value("2027-03-06T16:45:12.123456"))
        write(patch(oldPath), """{"matchDateTime":"2027-03-07T17:15:00","slug":"ignored"}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.matchDateTime").value("2027-03-07T17:15:00"))
            .andExpect(jsonPath("$.slug").value("match-2027-03-07"))
        mvc.perform(get(oldPath).with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", endsWith(newPath)))
    }

    @Test
    fun `matches require a date and time and two distinct players and preserve those references`() {
        val roundId = round()["id"].asString()
        val first = player("Alice")
        val second = player("Bob")
        write(post("/api/data/matches"), "{}").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.matchDateTime[0]").value("Match date and time are required"))
            .andExpect(jsonPath("$.errors.round[0]").value("Round is required"))
            .andExpect(jsonPath("$.errors.playerOne[0]").value("First player is required"))
            .andExpect(jsonPath("$.errors.playerTwo[0]").value("Second player is required"))
        write(post("/api/data/matches"), matchBody(roundId, first, first)).andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.differentPlayers[0]").value("A match requires two different players"))
        for (invalid in listOf("2027-03-06", "2027-02-29T14:30:00", "+10000-01-01T14:30:00")) {
            write(post("/api/data/matches"), matchBody(roundId, first, second, invalid))
                .andExpect(status().isBadRequest)
        }

        val match = create("matches", matchBody(roundId, first, second))
        val path = "/api/data/matches/${match["id"].asString()}"
        write(patch(path), """{"playerTwo":"$first"}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.differentPlayers[0]").exists())
        val otherRoundId = round()["id"].asString()
        write(patch(path), """{"round":"$otherRoundId"}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.round[0]").value("Cannot be changed after creation"))
        mvc.perform(delete("/api/data/players/$first").with(manager()).with(csrf())).andExpect(status().isConflict)
        mvc.perform(delete("/api/data/rounds/$roundId").with(manager()).with(csrf())).andExpect(status().isConflict)
        mvc.perform(delete(path).with(manager()).with(csrf())).andExpect(status().isNoContent)
        mvc.perform(delete("/api/data/players/$first").with(manager()).with(csrf())).andExpect(status().isNoContent)
    }

    @Test
    fun `the calendar returns matches in the requested local date range`() {
        val path = "/api/tournament-manager/schedule"
        val viewer = principal.copy(authorities = setOf("ROLE_PLAYER"))
        val roundId = round()["id"].asString()
        val alice = player("Alice")
        val bob = player("Bob")
        val later = create("matches", matchBody(roundId, alice, bob, "2027-08-17T13:45:10.123456"))["id"].asString()
        val first = create("matches", matchBody(roundId, bob, alice, "2027-08-16T00:00:00"))["id"].asString()
        create("matches", matchBody(roundId, bob, alice, "2027-08-15T23:59:59"))
        create("matches", matchBody(roundId, alice, bob, "2027-08-18T00:00:00"))

        val clubTimeZone = read(mvc.perform(get("/api/club/settings/regional").with(manager()))
            .andExpect(status().isOk).andReturn().response.contentAsString)["timeZone"].asString()
        mvc.perform(get(path).param("from", "2027-08-16").param("to", "2027-08-18"))
            .andExpect(status().isUnauthorized)
        mvc.perform(get(path).param("from", "2027-08-16").param("to", "2027-08-18").with(manager(viewer)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.timeZone").value(clubTimeZone))
            .andExpect(jsonPath("$.events.length()").value(2))
            .andExpect(jsonPath("$.events[0].dateTime").value("2027-08-16T00:00:00"))
            .andExpect(jsonPath("$.events[0].title").value("Bob vs Alice"))
            .andExpect(jsonPath("$.events[0].target.resource").value("matches"))
            .andExpect(jsonPath("$.events[0].target.id").value(first))
            .andExpect(jsonPath("$.events[1].dateTime").value("2027-08-17T13:45:10.123456"))
            .andExpect(jsonPath("$.events[1].target.id").value(later))
        mvc.perform(get(path).param("from", "2027-08-18").param("to", "2027-08-18").with(manager(viewer)))
            .andExpect(status().isBadRequest)
        mvc.perform(get(path).param("from", "2027-02-29").param("to", "2027-03-01").with(manager(viewer)))
            .andExpect(status().isBadRequest)
    }

    private fun round(): JsonNode {
        val seasonId = season(tournament())["id"].asString()
        val stageId = create("stages", """{"name":"Main","slug":"main","season":"$seasonId"}""")["id"].asString()
        return create("rounds", """{"name":"Round one","slug":"round-one","stage":"$stageId"}""")
    }

    private fun player(name: String): String =
        create("players", """{"name":"$name","username":"${name.lowercase()}-${UUID.randomUUID()}"}""")["id"].asString()

    private fun matchBody(roundId: String, first: String, second: String, dateTime: String = "2027-03-06T14:30:00") =
        """{"matchDateTime":"$dateTime","round":"$roundId","playerOne":"$first","playerTwo":"$second"}"""

    private fun create(resource: String, body: String): JsonNode = read(
        write(post("/api/data/$resource"), body).andExpect(status().isCreated).andReturn().response.contentAsString,
    )

    private fun read(content: String): JsonNode = mapper.readTree(content)

    private fun write(request: MockHttpServletRequestBuilder, body: String) =
        mvc.perform(request.with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
}
