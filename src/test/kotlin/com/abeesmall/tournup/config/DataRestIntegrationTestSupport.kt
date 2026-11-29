package com.abeesmall.tournup.config

import com.abeesmall.tournup.TestcontainersConfiguration
import com.abeesmall.tournup.auth.AuthenticatedUser
import com.abeesmall.tournup.catalog.TenantCatalog
import com.abeesmall.tournup.catalog.TenantDatabaseBinding
import com.abeesmall.tournup.tenancy.TenantDataSource
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.mockito.Mockito.`when` as whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

@SpringBootTest(properties = ["spring.profiles.active=test", "tournup.auth.provider=stub",
    "spring.jpa.open-in-view=false", "spring.jpa.hibernate.ddl-auto=validate"])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
abstract class DataRestIntegrationTestSupport {
    @Autowired protected lateinit var mvc: MockMvc
    @Autowired protected lateinit var mapper: JsonMapper
    @Autowired protected lateinit var dataSource: DataSource
    @MockitoBean protected lateinit var catalog: TenantCatalog
    @MockitoBean protected lateinit var tenantDataSource: TenantDataSource
    private val tenantId = UUID.randomUUID()
    protected val actorId: UUID = UUID.randomUUID()
    protected val principal = AuthenticatedUser(actorId, "Manager", tenantId, "test-club", setOf("ROLE_CLUB_MANAGER"))

    protected fun manager(user: AuthenticatedUser = principal) = authentication(
        UsernamePasswordAuthenticationToken.authenticated(user, null, user.authorities.map(::SimpleGrantedAuthority)),
    )

    @BeforeEach
    fun bindTestTenant() {
        whenever(catalog.findActiveDatabaseBinding(tenantId, "tournup-api")).thenReturn(
            TenantDatabaseBinding(tenantId, "tournup-api", "unused", 5432, "unused", "unused", "unused", 1),
        )
        whenever(tenantDataSource.forTenant(tenantId)).thenReturn(dataSource)
    }

    protected fun tournament(): JsonNode {
        val slug = "test-${UUID.randomUUID()}"
        return mapper.readTree(mvc.perform(post("/api/data/tournaments").with(manager()).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content("""{"name":"$slug","slug":"$slug"}"""))
            .andExpect(status().isCreated).andReturn().response.contentAsString)
    }

    protected fun season(parent: JsonNode, name: String = "2027 S1", fromYear: Int = 2027): JsonNode = mapper.readTree(
        mvc.perform(post("/api/data/seasons").with(manager()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("""{"name":"$name","slug":"$fromYear-s1","fromYear":$fromYear,"tournament":"${parent["id"].asString()}"}"""))
            .andExpect { assertEquals(201, it.response.status, it.resolvedException?.stackTraceToString()) }
            .andReturn().response.contentAsString,
    )
}
