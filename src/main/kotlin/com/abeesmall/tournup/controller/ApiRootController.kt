package com.abeesmall.tournup.controller

import com.abeesmall.tournup.controller.club.CLUB_SETTINGS_PATH
import com.abeesmall.tournup.security.canManageClubSettings
import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.hateoas.Link
import org.springframework.hateoas.MediaTypes
import org.springframework.hateoas.RepresentationModel
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

private const val API_ROOT_PATH = "/api"

@RestController
class ApiRootController(private val rest: RepositoryRestConfiguration) {
    class Index : RepresentationModel<Index>()

    @GetMapping(API_ROOT_PATH, produces = [MediaTypes.HAL_JSON_VALUE])
    fun index(request: HttpServletRequest, authentication: Authentication): Index {
        val contextPath = request.contextPath
        return Index()
            .add(Link.of(contextPath + API_ROOT_PATH).withSelfRel())
            .add(Link.of(contextPath + APPS_PATH, "apps"))
            .add(Link.of("${contextPath}${rest.basePath}", "resources"))
            .apply {
                if (authentication.canManageClubSettings()) add(Link.of(contextPath + CLUB_SETTINGS_PATH, "club-settings"))
            }
    }
}
