package com.abeesmall.tournup.config

import com.abeesmall.tournup.catalog.TenantDatabaseBinding
import com.zaxxer.hikari.HikariDataSource
import java.net.URI
import java.util.UUID
import org.flywaydb.core.Flyway
import org.hamcrest.Matchers.hasItems
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when` as whenever
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class RegionalSettingsDataRestTests : DataRestIntegrationTestSupport() {
    private val regional = "/api/club/settings/regional"

    @Test
    fun `regional settings are discovered as a club section and validated on partial updates`() {
        mvc.perform(get(regional)).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/club/settings").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.regional.settingsHref").value(regional))
            .andExpect(jsonPath("$.regional.profileHref").value("/api/club/settings/profile/regional"))
            .andExpect(jsonPath("$.regional.writeSchemaHref").value("/api/club/settings/write-schema/regional"))
            .andExpect(jsonPath("$.regional.canEdit").value(true))
            .andExpect(jsonPath("$.regional.selectionsHref").doesNotExist())
            .andExpect(jsonPath("$.sports.settingsHref").exists())
        mvc.perform(get("/api/data").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$._links.regional").doesNotExist())
            .andExpect(jsonPath("$._links['club-preferences']").doesNotExist())

        val reader = principal.copy(authorities = setOf("ROLE_TOURNAMENT_MANAGER"))
        for (path in listOf(regional, "/api/club/settings/profile/regional", "/api/club/settings/write-schema/regional")) {
            mvc.perform(get(path).with(manager(reader))).andExpect(status().isForbidden)
        }
        mvc.perform(get("/api/club/settings/profile/regional").accept("application/schema+json").with(manager()))
            .andExpect(status().isOk).andExpect(content().contentTypeCompatibleWith("application/schema+json"))
            .andExpect(jsonPath("$.properties.locale").doesNotExist())
            .andExpect(jsonPath("$.required[0]").value("timeZone"))
            .andExpect(jsonPath("$.properties.timeZone.type").value("string"))
            .andExpect(jsonPath("$.properties.timeZone.format").value("iana-time-zone"))
            .andExpect(jsonPath("$.properties.timeZone.enum", hasItems("Australia/Adelaide", "UTC")))
            .andExpect(jsonPath("$.properties.timeZone.readOnly").value(false))
        mvc.perform(get("/api/club/settings/write-schema/regional").with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.href").value(regional))
            .andExpect(jsonPath("$.method").value("PATCH"))
            .andExpect(jsonPath("$.requiresNanoId").value(false))
            .andExpect(jsonPath("$.relationships").isEmpty)
        mvc.perform(get(regional).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.locale").value("en"))
            .andExpect(jsonPath("$.timeZone").value("UTC"))
        mvc.perform(patch(regional).with(manager(reader)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"locale":"en-AU"}""")).andExpect(status().isForbidden)
        mvc.perform(patch(regional).with(manager()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"locale":"en-AU"}""")).andExpect(status().isForbidden)

        update("""{"locale":"en-au"}""").andExpect(status().isOk)
            .andExpect(jsonPath("$.locale").value("en-AU"))
            .andExpect(jsonPath("$.timeZone").value("UTC"))
        update("""{"timeZone":"Australia/Adelaide"}""").andExpect(status().isOk)
            .andExpect(jsonPath("$.locale").value("en-AU"))
            .andExpect(jsonPath("$.timeZone").value("Australia/Adelaide"))

        update("""{"locale":"fr-FR","timeZone":"+09:30"}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.timeZone[0]").exists())
        update("""{"locale":"en_AU"}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.locale[0]").exists())
        update("""{"timeZone":null}""").andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors.timeZone[0]").exists())
        mvc.perform(get(regional).with(manager())).andExpect(status().isOk)
            .andExpect(jsonPath("$.locale").value("en-AU"))
            .andExpect(jsonPath("$.timeZone").value("Australia/Adelaide"))
    }

    @Test
    fun `each club has its own regional preferences`() {
        val original = mvc.perform(get(regional).with(manager())).andExpect(status().isOk).andReturn().response.contentAsString
        val jdbc = JdbcTemplate(dataSource)
        val database = "region_" + UUID.randomUUID().toString().replace("-", "")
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

            mvc.perform(patch(regional).with(manager(other)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""{"locale":"en-GB","timeZone":"Europe/London"}""")).andExpect(status().isOk)
            mvc.perform(get(regional).with(manager(other))).andExpect(status().isOk)
                .andExpect(jsonPath("$.locale").value("en-GB"))
                .andExpect(jsonPath("$.timeZone").value("Europe/London"))
            mvc.perform(get(regional).with(manager())).andExpect(status().isOk).andExpect(content().json(original))
        } finally {
            jdbc.execute("DROP DATABASE $database WITH (FORCE)")
        }
    }

    private fun update(body: String) = mvc.perform(
        patch(regional).with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body),
    )
}
