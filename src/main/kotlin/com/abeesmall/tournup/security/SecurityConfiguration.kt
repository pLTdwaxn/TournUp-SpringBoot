package com.abeesmall.tournup.security

import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.config.DATA_REST_BASE_PATH
import com.abeesmall.tournup.config.NANO_ID_PATH
import com.abeesmall.tournup.controller.club.CLUB_SETTINGS_PATH
import com.abeesmall.tournup.controller.club.REGIONAL_SETTINGS_PATH
import com.abeesmall.tournup.controller.season.SEASON_ENROLMENTS_PATH
import com.abeesmall.tournup.controller.sport.CLUB_SPORT_SETTINGS_PATH
import jakarta.servlet.DispatcherType
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationManager
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.core.Authentication
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.RequestAuthorizationContext
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.SecurityContextRepository

private val resourceManagerAuthorities = setOf("ROLE_SUPER_ADMIN", "ROLE_CLUB_MANAGER", "ROLE_TOURNAMENT_MANAGER")
private val clubManagerAuthorities = setOf("ROLE_SUPER_ADMIN", "ROLE_CLUB_MANAGER")

internal fun Authentication.canManageResources(): Boolean =
    isAuthenticated && authorities.any { it.authority in resourceManagerAuthorities }

internal fun Authentication.canManageClubSettings(): Boolean =
    isAuthenticated && authorities.any { it.authority in clubManagerAuthorities }

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        securityContextRepository: SecurityContextRepository,
        settings: ObjectProvider<ClubSettingResources>,
        mappings: ObjectProvider<ResourceMappings>,
    ): SecurityFilterChain {
        val clubEntries = settings.ifAvailable?.entries().orEmpty()
        val clubReads = (listOf(CLUB_SETTINGS_PATH) + clubEntries.mapNotNull { it.settingsPath })
            .distinct().flatMap { listOf(it, "$it/**") }.toTypedArray()
        val clubSelections = clubEntries.mapNotNull { it.selectionsPath }.toSet()
        val collections = mappings.ifAvailable?.asSequence()?.filter { it.isExported }
            ?.map { "$DATA_REST_BASE_PATH${it.path}" }?.toList().orEmpty()
        val (clubCollections, resourceCollections) = collections.partition { it in clubSelections }
        val clubAccess = AuthorizationManager<RequestAuthorizationContext> { authentication, _ ->
            AuthorizationDecision(authentication.get().canManageClubSettings())
        }
        val resourceAccess = AuthorizationManager<RequestAuthorizationContext> { authentication, _ ->
            AuthorizationDecision(authentication.get().canManageResources())
        }

        http.securityContext { securityContext ->
            securityContext.securityContextRepository(
                securityContextRepository,
            )
        }

        http.authorizeHttpRequests { requests ->
            requests
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login/").permitAll()
                .requestMatchers(HttpMethod.POST, SEASON_ENROLMENTS_PATH, "$DATA_REST_BASE_PATH$NANO_ID_PATH").access(resourceAccess)
                .requestMatchers(HttpMethod.PUT, CLUB_SPORT_SETTINGS_PATH).access(clubAccess)
                .requestMatchers(HttpMethod.PATCH, REGIONAL_SETTINGS_PATH).access(clubAccess)

            // Repository writes are limited to the standard collection and item routes of exported repositories.
            for ((paths, policy) in listOf(clubCollections to clubAccess, resourceCollections to resourceAccess)) {
                if (paths.isEmpty()) continue
                requests.requestMatchers(HttpMethod.POST, *paths.toTypedArray()).access(policy)
                val items = paths.map { "$it/{id}" }.toTypedArray()
                for (method in listOf(HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)) {
                    requests.requestMatchers(method, *items).access(policy)
                }
            }

            for (method in listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS)) {
                requests.requestMatchers(method, "/api/health/", "/api/auth/config/", "/api/auth/csrf/", "/api/auth/login/").permitAll()
                requests.requestMatchers(method, *clubReads).access(clubAccess)
                requests.requestMatchers(method, "/**").authenticated()
            }
            requests.anyRequest().denyAll()
        }

        http.exceptionHandling { exceptions ->
            exceptions.authenticationEntryPoint(
                HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
            )
        }

        http.logout { logout ->
            logout
                .logoutUrl("/api/auth/logout/")
                .logoutSuccessHandler(
                    HttpStatusReturningLogoutSuccessHandler(
                        HttpStatus.NO_CONTENT,
                    ),
                )
                .invalidateHttpSession(true)
                .clearAuthentication(true)
                .deleteCookies("JSESSIONID")
        }

        return http.build()
    }

    @Bean
    fun securityContextRepository(): SecurityContextRepository =
        HttpSessionSecurityContextRepository()

    @Bean
    fun sessionAuthenticationStrategy(): SessionAuthenticationStrategy =
        ChangeSessionIdAuthenticationStrategy()
}
