package com.abeesmall.tournup.config

import com.abeesmall.tournup.catalog.TenantDatabaseBinding
import com.abeesmall.tournup.model.ResourceIdentifiers
import com.zaxxer.hikari.HikariDataSource
import java.net.URI
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.flywaydb.core.Flyway
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.endsWith
import org.hamcrest.Matchers.matchesPattern
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when` as whenever
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*

class TournamentSeasonDataRestTests : DataRestIntegrationTestSupport() {
    @Test
    fun `write schema advertises fixed required parents for exported resources`() {
        val base = "/api/data/write-schema"
        mvc.perform(get("$base/seasons")).andExpect(status().isUnauthorized)
        for ((resource, field, parent) in listOf(
            Triple("seasons", "tournament", "tournaments"), Triple("stages", "season", "seasons"),
        )) {
            val relationship = "$.relationships.$field"
            mvc.perform(get("$base/$resource").with(manager())).andExpect(status().isOk)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$relationship.resource").value(parent))
                .andExpect(jsonPath("$relationship.valueField").value("${field}Id"))
                .andExpect(jsonPath("$relationship.create.required").value(true))
                .andExpect(jsonPath("$relationship.edit.writable").value(false))
        }
        mvc.perform(get("$base/tournaments").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.relationships").isEmpty)
        mvc.perform(get("$base/unknown").with(manager())).andExpect(status().isNotFound)
    }

    @Test
    fun `root discovers both repositories but internal queries and DELETE stay private`() {
        mvc.perform(get("/api/data").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$._links.tournaments.href").exists()).andExpect(jsonPath("$._links.seasons.href").exists())
        for (resource in listOf("tournaments", "seasons")) {
            mvc.perform(get("/api/data/$resource/search").with(manager())).andExpect(status().isOk)
                .andExpect(jsonPath("$._links.findByNanoId").doesNotExist())
                .andExpect(jsonPath("$._links.lookup").doesNotExist())
                .andExpect(jsonPath("$._links.findAllByTournamentId").doesNotExist())
        }
        val parent = tournament()
        val child = season(parent)
        for ((resource, entity) in listOf("tournaments" to parent, "seasons" to child)) {
            mvc.perform(delete("/api/data/$resource/${entity["id"].asString()}").with(manager()).with(csrf()))
                .andExpect(status().isMethodNotAllowed)
        }
    }

    @Test
    fun `issuing a candidate requires manager access and CSRF and does not use tenant storage`() {
        val endpoint = "/api/data/nano-id"
        mvc.perform(post(endpoint).with(csrf())).andExpect(status().isUnauthorized)
        mvc.perform(post(endpoint).with(manager())).andExpect(status().isForbidden)
        val player = principal.copy(authorities = setOf("ROLE_PLAYER"))
        mvc.perform(post(endpoint).with(manager(player)).with(csrf())).andExpect(status().isForbidden)
        mvc.perform(post(endpoint).with(manager()).with(csrf())).andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.nanoId").value(matchesPattern(ResourceIdentifiers.NANO_ID_PATTERN)))
        verifyNoInteractions(tenantDataSource)
    }

    @Test
    fun `a candidate becomes the public ID and reuse in the same resource returns a conflict`() {
        val issued = mvc.perform(post("/api/data/nano-id").with(manager()).with(csrf()))
            .andExpect(status().isOk).andReturn().response.contentAsString
        val nanoId = mapper.readTree(issued)["nanoId"].asString()
        val slug = "preview-${UUID.randomUUID()}"
        val locator = "$slug-$nanoId"
        val created = mvc.perform(post("/api/data/tournaments").queryParam("nanoId", nanoId).with(manager()).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("""{"name":"Preview","slug":"$slug","nanoId":"ignored"}"""))
            .andExpect(status().isCreated)
            .andExpect(header().string("Location", endsWith("/api/data/tournaments/$locator")))
            .andExpect(jsonPath("$.id").value(locator))
            .andExpect(jsonPath("$.nanoId").value(nanoId)).andReturn().response.contentAsString
        mvc.perform(get("/api/data/tournaments/$locator").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.nanoId").value(nanoId))

        val otherSlug = "conflict-${UUID.randomUUID()}"
        mvc.perform(post("/api/data/tournaments").queryParam("nanoId", nanoId).with(manager()).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("""{"name":"Duplicate","slug":"$otherSlug"}"""))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.errors.nanoId[0]").value("NanoID is already in use. Try again with a new NanoID."))
        val parent = mapper.readTree(created)["id"].asString()
        mvc.perform(post("/api/data/seasons").queryParam("nanoId", nanoId).with(manager()).with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"Preview","slug":"preview","fromYear":2027,"tournament":"$parent"}"""))
            .andExpect(status().isCreated).andExpect(jsonPath("$.id").value("preview-$nanoId"))
    }

    @Test
    fun `blank malformed and repeated NanoID query values return a field error`() {
        for (values in listOf(arrayOf(""), arrayOf("bcdf"), arrayOf("BCDF", "GHJK"))) {
            mvc.perform(post("/api/data/tournaments").queryParam("nanoId", *values).with(manager()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""{"name":"Preview","slug":"preview"}"""))
                .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.nanoId[0]").exists())
        }
    }

    @Test
    fun `tournament create protects identity validates input and omits extension fields`() {
        val slug = "test-${UUID.randomUUID()}"
        mvc.perform(post("/api/data/tournaments").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"id":"client-supplied","nanoId":"client-supplied","name":"Open","slug":"$slug"}"""))
            .andExpect(status().isCreated).andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.startsWith("$slug-")))
            .andExpect(jsonPath("$.nanoId").value(org.hamcrest.Matchers.matchesPattern("[23456789BCDFGHJKLMNPQRSTVWXYZ]{4}")))
            .andExpect(jsonPath("$.participantType").doesNotExist())
            .andExpect(jsonPath("$.participationMode").doesNotExist())
            .andExpect(jsonPath("$.handicapMode").doesNotExist())
        mvc.perform(post("/api/data/tournaments").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":" ","slug":"INVALID"}"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.name").exists()).andExpect(jsonPath("$.errors.slug").exists())
    }

    @Test
    fun `tournament stale reads redirect while writes keep resolving by NanoID`() {
        val entity = tournament()
        val oldId = entity["id"].asString()
        val nanoId = entity["nanoId"].asString()
        val newSlug = "renamed-${UUID.randomUUID()}"
        mvc.perform(put("/api/data/tournaments/$oldId").queryParam("nanoId", "ignored").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"Renamed","slug":"$newSlug","nanoId":"client-supplied","id":"client-supplied"}"""))
            .andExpect(status().isOk).andExpect(jsonPath("$.id").value("$newSlug-$nanoId"))
            .andExpect(jsonPath("$.nanoId").value(nanoId))
        mvc.perform(patch("/api/data/tournaments/$oldId").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"description":"Updated"}"""))
            .andExpect(status().isOk).andExpect(jsonPath("$.id").value("$newSlug-$nanoId"))
        val oldPath = "/api/data/tournaments/$oldId"
        val canonicalPath = "/api/data/tournaments/$newSlug-$nanoId"
        val query = "projection=summary&tag=a%2Bb&tag=c%20d"
        mvc.perform(get(oldPath)).andExpect(status().isUnauthorized).andExpect(header().doesNotExist("Location"))
        mvc.perform(get(URI.create("$oldPath?$query")).with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", "$canonicalPath?$query"))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(content().string(""))
        mvc.perform(head(oldPath).with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", canonicalPath)).andExpect(content().string(""))
        mvc.perform(get("/club$oldPath").contextPath("/club").with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", "/club$canonicalPath"))
        mvc.perform(get(canonicalPath).with(manager())).andExpect(status().isOk)
            .andExpect(header().doesNotExist("Location"))
            .andExpect(jsonPath("$.description").value("Updated"))
    }

    @Test
    fun `season binds a public parent and can be searched by tournament and name`() {
        val parent = tournament()
        val child = season(parent)
        assertEquals(parent["id"].asString(), child["tournamentId"].asString())
        assertTrue(!child.has("tournament"))
        mvc.perform(get("/api/data/seasons/${child["id"].asString()}").with(manager()))
            .andExpect(status().isOk).andExpect(jsonPath("$.fromYear").value(2027))
        val manifest = mapper.readTree(mvc.perform(get("/club/api/apps").contextPath("/club").with(manager()))
            .andExpect(status().isOk).andReturn().response.contentAsString)
        val tournamentApp = manifest["apps"].first { it["id"].asString() == "tournament-manager" }
        val tournamentDetail = tournamentApp["pages"].first { it["id"].asString() == "tournament-detail" }
        val relatedSeasons = tournamentDetail.at("/regions/side/0")
        val sourceField = relatedSeasons.at("/props/query/nanoId/fromRecord").asString()
        val currentRecord = mapper.readTree(mvc.perform(get("/api/data/tournaments/${parent["id"].asString()}").with(manager()))
            .andExpect(status().isOk).andReturn().response.contentAsString)
        assertEquals(parent["name"].asString(), currentRecord[tournamentDetail["labelFromRecord"].asString()].asString())
        val relatedHref = URI.create(relatedSeasons.at("/links/collection/href").asString())
        mvc.perform(get(relatedHref).contextPath("/club").param("nanoId", currentRecord[sourceField].asString()).with(manager()))
            .andExpect(status().isOk).andExpect(jsonPath("$._embedded.seasons[0].id").value(child["id"].asString()))
        mvc.perform(get("/api/data/seasons/search/by-tournament-and-name")
            .param("nanoId", parent["nanoId"].asString()).param("q", "2027").with(manager()))
            .andExpect(status().isOk).andExpect(jsonPath("$._embedded.seasons[0].id").value(child["id"].asString()))
    }

    @Test
    fun `detail pages inherit a record editor for writers while readers can still view records`() {
        val reader = principal.copy(authorities = setOf("ROLE_PLAYER"))
        val writer = principal.copy(authorities = setOf("ROLE_TOURNAMENT_MANAGER"))
        val writerApps = mvc.perform(get("/api/apps").with(manager(writer))).andExpect(status().isOk)
            .andReturn().response.contentAsString
        val readerApps = mvc.perform(get("/api/apps").with(manager(reader))).andExpect(status().isOk)
            .andReturn().response.contentAsString
        fun pages(response: String) = mapper.readTree(response).path("apps")
            .single { it.path("id").asString() == "tournament-manager" }.path("pages")
            .associateBy { it.path("id").asString() }

        val writerPages = pages(writerApps)
        val readerPages = pages(readerApps)
        for (page in writerPages.values) {
            val edits = page.path("actions").filter { it.path("id").asString() == "edit" }
            val id = page.path("id").asString()
            if (page.has("recordRoute")) {
                val edit = edits.single()
                assertEquals("record-editor", edit.path("presentation").asString())
                assertEquals("record", edit.at("/target/source").asString())
                assertEquals(page.at("/recordRoute/resource"), edit.at("/target/resource"))
                assertTrue(!edit.has("submit"))
                assertTrue(!readerPages.getValue(id).has("actions"))
            } else {
                assertTrue(edits.isEmpty(), "$id should only have its own page actions")
            }
        }
        assertTrue(writerPages.getValue("season-detail").path("actions").any { it.path("id").asString() == "enrol" })

        val record = tournament()
        val path = "/api/data/tournaments/${record.path("id").asString()}"
        mvc.perform(get(path).with(manager(reader))).andExpect(status().isOk)
        val update = """{"description":"Updated"}"""
        mvc.perform(patch(path).with(manager(reader)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update))
            .andExpect(status().isForbidden)
        mvc.perform(patch(path).with(manager(writer)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(update))
            .andExpect(status().isOk).andExpect(jsonPath("$.description").value("Updated"))
    }

    @Test
    fun `legacy CRUD form lookup and catalogue routes are retired`() {
        val tournament = tournament()
        val season = season(tournament)
        val tournamentPath = "/api/tournaments/${tournament["id"].asString()}/"
        for (path in listOf("/api/tournaments/", tournamentPath, "${tournamentPath}seasons/", "/api/tournaments/lookup/",
            "/api/seasons/", "/api/seasons/${season["id"].asString()}/edit/", "/api/seasons/create/", "/api/ui/resources/")) {
            mvc.perform(get(path).with(manager())).andExpect(status().isNotFound)
        }
        mvc.perform(post("/api/seasons/").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `managers can still get season naming context for the selected tournament`() {
        val parent = tournament()
        season(parent, "2027 S3")
        season(parent, "2027 S1")
        season(parent, "2028 S1", fromYear = 2028)
        season(tournament(), "2027 S2")
        val path = "/api/seasons/naming-context/"
        val staleLocator = "old-tournament-${parent["nanoId"].asString()}"
        for (role in listOf("ROLE_SUPER_ADMIN", "ROLE_CLUB_MANAGER", "ROLE_TOURNAMENT_MANAGER")) {
            mvc.perform(get(path).param("tournamentId", staleLocator).with(manager(principal.copy(authorities = setOf(role)))))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.tournamentId").value(parent["id"].asString()))
                .andExpect(jsonPath("$.existingNamesByYear.2027").value(contains("2027 S1", "2027 S3")))
                .andExpect(jsonPath("$.existingNamesByYear.2028").value(contains("2028 S1")))
        }
        val reader = manager(principal.copy(authorities = setOf("ROLE_PLAYER")))
        mvc.perform(get(path).param("tournamentId", staleLocator).with(reader)).andExpect(status().isForbidden)
        mvc.perform(head(path).param("tournamentId", staleLocator).with(reader)).andExpect(status().isForbidden)
        mvc.perform(get(path).with(manager())).andExpect(status().isBadRequest)
        mvc.perform(get(path).param("tournamentId", "invalid").with(manager())).andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.tournamentId[0]").value("Expected a slug-nanoID resource identifier"))
    }

    @Test
    fun `season PUT preserves identity and rejects parent changes including omitted parents`() {
        val parent = tournament()
        val other = tournament()
        val child = season(parent)
        val url = "/api/data/seasons/${child["id"].asString()}"
        mvc.perform(put(url).with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"Updated","slug":"updated","fromYear":2028,"tournament":"${parent["id"].asString()}"}"""))
            .andExpect(status().isOk).andExpect(jsonPath("$.nanoId").value(child["nanoId"].asString()))
        mvc.perform(patch(url).with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"tournament":"${other["id"].asString()}"}"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.errors.tournament").exists())
        mvc.perform(put(url).with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"Changed","slug":"changed","fromYear":2028}"""))
            .andExpect(status().isBadRequest)
        val canonicalUrl = "/api/data/seasons/updated-${child["nanoId"].asString()}"
        mvc.perform(get(url).with(manager())).andExpect(status().isMovedPermanently)
            .andExpect(header().string("Location", canonicalUrl))
        mvc.perform(get(canonicalUrl).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Updated")).andExpect(jsonPath("$.tournamentId").value(parent["id"].asString()))
    }

    @Test
    fun `season required parent and year are enforced and year coercion is rejected`() {
        mvc.perform(post("/api/data/seasons").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"Season","slug":"season"}"""))
            .andExpect(status().isBadRequest)
        val parent = tournament()
        for (year in listOf("2027.5", "\"2027\"", "true", "null")) {
            mvc.perform(post("/api/data/seasons").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Season","slug":"season","fromYear":$year,"tournament":"${parent["id"].asString()}"}"""))
                .andExpect(status().isBadRequest)
        }
        mvc.perform(post("/api/data/seasons").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"Season","slug":"season","fromYear":2027,"tournament":"missing-BCDF"}"""))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `database uniqueness rules return field conflicts for both resources`() {
        val parent = tournament()
        mvc.perform(post("/api/data/tournaments").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"Duplicate","slug":"${parent["slug"].asString()}"}"""))
            .andExpect(status().isConflict)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.errors.slug[0]").value("A tournament with this slug already exists"))
        val first = season(parent)
        mvc.perform(post("/api/data/seasons").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"2027 S1","slug":"different","fromYear":2027,"tournament":"${parent["id"].asString()}"}"""))
            .andExpect(status().isConflict)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.errors.name[0]").value("A season with this name already exists in this tournament"))
        season(tournament()) // The same name is still allowed in another tournament.

        val other = tournament()
        mvc.perform(patch("/api/data/tournaments/${other["id"].asString()}").with(manager()).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("""{"slug":"${parent["slug"].asString()}"}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.errors.slug[0]").exists())
        val second = season(parent, "2027 S2")
        val secondPath = "/api/data/seasons/${second["id"].asString()}"
        mvc.perform(patch(secondPath).with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"${first["name"].asString()}"}"""))
            .andExpect(status().isConflict).andExpect(jsonPath("$.errors.name[0]").exists())
        mvc.perform(get(secondPath).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("2027 S2"))
    }

    @Test
    fun `new API writes retain audit records and actor attribution`() {
        val parent = tournament()
        val child = season(parent)
        val jdbc = JdbcTemplate(dataSource)
        for ((table, entity) in listOf("tournaments" to parent, "seasons" to child)) {
            val actor = jdbc.queryForObject("SELECT r.actor_id FROM audit_revisions r JOIN ${table}_audit a ON a.rev = r.id " +
                "JOIN $table e ON e.id = a.id WHERE e.nano_id = ? ORDER BY r.id DESC LIMIT 1", UUID::class.java,
                entity["nanoId"].asString())
            assertEquals(actorId, actor)
        }
    }

    @Test
    fun `public lookups and relationship binding stay inside the authenticated tenant database`() {
        val first = tournament()
        val jdbc = JdbcTemplate(dataSource)
        val database = "tenant_" + UUID.randomUUID().toString().replace("-", "")
        // Both databases belong to this test's disposable PostgreSQL container.
        jdbc.execute("CREATE DATABASE $database")
        try {
            val pool = dataSource.unwrap(HikariDataSource::class.java)
            val source = URI.create(pool.jdbcUrl.removePrefix("jdbc:"))
            val url = "jdbc:" + URI(source.scheme, source.userInfo, source.host, source.port, "/$database", source.query, null)
            val otherDataSource = DriverManagerDataSource(url, pool.username, pool.password)
            Flyway.configure().dataSource(otherDataSource).locations("classpath:db/migration").load().migrate()
            val other = principal.copy(tenantId = UUID.randomUUID(), tenantSlug = "other-club")
            whenever(catalog.findActiveDatabaseBinding(other.tenantId, "tournup-api")).thenReturn(
                TenantDatabaseBinding(other.tenantId, "tournup-api", "unused", 5432, "unused", "unused", "unused", 1),
            )
            whenever(tenantDataSource.forTenant(other.tenantId)).thenReturn(otherDataSource)
            val locator = first["id"].asString()
            mvc.perform(get("/api/data/tournaments/$locator").with(manager(other))).andExpect(status().isNotFound)
            mvc.perform(get("/api/seasons/naming-context/").param("tournamentId", locator).with(manager(other)))
                .andExpect(status().isNotFound).andExpect(jsonPath("$.detail").value("Tournament not found"))
            mvc.perform(get("/api/data/tournaments/old-${first["nanoId"].asString()}").with(manager(other)))
                .andExpect(status().isNotFound).andExpect(header().doesNotExist("Location"))
            mvc.perform(post("/api/data/seasons").with(manager(other)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Season","slug":"season","fromYear":2027,"tournament":"$locator"}"""))
                .andExpect(status().isNotFound)
            val created = mapper.readTree(mvc.perform(post("/api/data/tournaments").with(manager(other)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""{"name":"Other tenant","slug":"${first["slug"].asString()}"}"""))
                .andExpect(status().isCreated).andReturn().response.contentAsString)
            // Identical public IDs can exist in separate tenants without returning the other tenant's record.
            JdbcTemplate(otherDataSource).update("UPDATE tournaments SET nano_id = ? WHERE nano_id = ?",
                first["nanoId"].asString(), created["nanoId"].asString())
            mvc.perform(get("/api/data/tournaments/$locator").with(manager(other))).andExpect(status().isOk)
                .andExpect(jsonPath("$.name").value("Other tenant"))
            mvc.perform(get("/api/data/tournaments/$locator").with(manager())).andExpect(status().isOk)
                .andExpect(jsonPath("$.name").value(first["name"].asString()))
        } finally {
            jdbc.execute("DROP DATABASE $database WITH (FORCE)")
        }
    }
}
