package com.abeesmall.tournup.security

import com.abeesmall.tournup.controller.season.SEASON_ENROLMENTS_PATH
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.core.Authentication
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.SecurityContextRepository

internal val resourceManagerRoles = arrayOf("SUPER_ADMIN", "CLUB_MANAGER", "TOURNAMENT_MANAGER")
private val resourceManagerAuthorities = resourceManagerRoles.map { "ROLE_$it" }.toSet()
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
    ): SecurityFilterChain {
        http.securityContext { securityContext ->
            securityContext.securityContextRepository(
                securityContextRepository,
            )
        }

        http.authorizeHttpRequests { requests ->
            requests
                .requestMatchers(
                    "/api/health/",
                    "/api/auth/config/",
                    "/api/auth/csrf/",
                    "/api/auth/login/",
                ).permitAll()
                .requestMatchers("/api/seasons/naming-context/").hasAnyRole(*resourceManagerRoles)
                .requestMatchers(HttpMethod.POST, SEASON_ENROLMENTS_PATH).hasAnyRole(*resourceManagerRoles)
                .anyRequest().authenticated()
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
