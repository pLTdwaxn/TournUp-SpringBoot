package com.abeesmall.tournup.config

import com.abeesmall.tournup.auth.AuthenticatedUser
import com.abeesmall.tournup.security.SecurityConfiguration
import java.util.UUID
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.boot.test.context.TestComponent
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig
import org.springframework.test.context.web.WebAppConfiguration
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc

@SpringJUnitConfig(DataRestSecurityTests.WebConfiguration::class)
@WebAppConfiguration
class DataRestSecurityTests {
    @Autowired private lateinit var context: WebApplicationContext
    private lateinit var mvc: MockMvc
    private val writes = listOf(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)

    @BeforeEach
    fun setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    @Test
    fun `discovery reads and writes require authentication`() {
        for (path in listOf("/api/data", "/api/data/examples")) {
            for (method in listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS) + writes) {
                mvc.perform(request(method, path).with(csrf())).andExpect(status().isUnauthorized)
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["PLAYER", "COACH"])
    fun `readers can discover and read resources but cannot write even with CSRF`(role: String) {
        for (method in listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS)) {
            mvc.perform(request(method, "/api/data/examples").with(user("reader").roles(role)))
                .andExpect(status().isOk)
        }
        for (method in writes) {
            mvc.perform(request(method, "/api/data/examples").with(user("reader").roles(role)).with(csrf()))
                .andExpect(status().isForbidden)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["SUPER_ADMIN", "CLUB_MANAGER", "TOURNAMENT_MANAGER"])
    fun `each manager role can write only with valid CSRF`(role: String) {
        for (method in writes) {
            val path = "/api/data/examples/example-BCDF"
            mvc.perform(request(method, path).with(user("manager").roles(role)).with(csrf()))
                .andExpect(status().isOk)
            mvc.perform(request(method, path).with(user("manager").roles(role)))
                .andExpect(status().isForbidden)
            mvc.perform(request(method, path).with(user("manager").roles(role)).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden)
        }
    }

    @Test
    fun `the HTTP firewall rejects TRACE even for managers`() {
        mvc.perform(request(HttpMethod.valueOf("TRACE"), "/api/data/examples")
            .with(user("manager").roles("SUPER_ADMIN")).with(csrf())).andExpect(status().isBadRequest)
    }

    @Test
    fun `existing session preserves the authenticated tenant principal`() {
        val tenantId = UUID.randomUUID()
        val principal = AuthenticatedUser(UUID.randomUUID(), "Manager", tenantId, "example-club", setOf("ROLE_CLUB_MANAGER"))
        val security = SecurityContextHolder.createEmptyContext().apply {
            authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null,
                listOf(SimpleGrantedAuthority("ROLE_CLUB_MANAGER")))
        }
        val session = MockHttpSession().apply {
            setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, security)
        }
        mvc.perform(request(HttpMethod.GET, "/api/data/examples").session(session))
            .andExpect(status().isOk).andExpect(jsonPath("$.tenantId").value(tenantId.toString()))
        mvc.perform(request(HttpMethod.POST, "/api/data/examples").session(session).with(csrf()))
            .andExpect(status().isOk).andExpect(jsonPath("$.tenantId").value(tenantId.toString()))
    }

    @Test
    fun `registered resource and settings paths enforce the same write policy`() {
        for (path in listOf("/api/data/sports/pool", "/api/club/sports-probe")) {
            mvc.perform(request(HttpMethod.PUT, path).with(user("manager").roles("TOURNAMENT_MANAGER")).with(csrf()))
                .andExpect(status().isForbidden)
            mvc.perform(request(HttpMethod.PUT, path).with(user("manager").roles("CLUB_MANAGER")).with(csrf()))
                .andExpect(status().isOk)
        }
    }

    @Test
    fun `repository rules do not replace the legacy security chain`() {
        mvc.perform(request(HttpMethod.GET, "/api/health/")).andExpect(status().isOk)
        mvc.perform(request(HttpMethod.POST, "/legacy-probe").with(user("reader").roles("PLAYER")).with(csrf()))
            .andExpect(status().isOk)
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import(DataRestConfiguration::class, SecurityConfiguration::class)
    class WebConfiguration {
        @Bean fun probeController() = ProbeController()

        @Bean
        fun clubSettingResources(): ClubSettingResources = mock(ClubSettingResources::class.java).also {
            whenever(it.entries()).thenReturn(listOf(
                ClubSettingResources.Entry("sports", "/api/data/sports", null, "/api/club/sports-probe"),
            ))
        }
    }

    @RestController
    @TestComponent
    class ProbeController {
        @RequestMapping("/api/data", "/api/data/{*path}", "/api/club/sports-probe", "/api/health/", "/legacy-probe")
        fun probe(authentication: Authentication?) =
            mapOf("tenantId" to (authentication?.principal as? AuthenticatedUser)?.tenantId?.toString())
    }
}
