package com.abeesmall.tournup.controller.season

import com.abeesmall.tournup.config.DataRestFieldException
import com.abeesmall.tournup.service.season.SeasonEnrolments
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.node.ObjectNode

internal const val SEASON_ENROLMENTS_PATH = "/api/tournament-manager/enrolments"

@RestController
class SeasonEnrolmentController(private val enrolments: SeasonEnrolments) {
    @PostMapping(SEASON_ENROLMENTS_PATH)
    fun enrol(@RequestBody request: ObjectNode): SeasonEnrolments.Result {
        val season = request.get("seasonId")
        if (season == null || !season.isString || season.asString().isBlank()) {
            throw DataRestFieldException(mapOf("seasonId" to listOf("Select exactly one season")))
        }
        val players = request.get("playerIds")
        if (players == null || !players.isArray || players.isEmpty || players.any { !it.isString || it.asString().isBlank() }) {
            throw DataRestFieldException(mapOf("playerIds" to listOf("Select one or more players")))
        }
        return enrolments.enrol(season.asString(), players.asSequence().map { it.asString() }.toSet())
    }
}
