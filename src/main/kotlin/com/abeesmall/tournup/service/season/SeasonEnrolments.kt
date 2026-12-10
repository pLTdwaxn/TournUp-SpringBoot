package com.abeesmall.tournup.service.season

import com.abeesmall.tournup.config.DataRestFieldException
import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.model.player.Player
import com.abeesmall.tournup.repository.player.PlayerRepository
import com.abeesmall.tournup.repository.season.SeasonRepository
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException

@Service
class SeasonEnrolments(private val seasons: SeasonRepository, private val players: PlayerRepository) {
    data class Result(val added: Int, val alreadyEnrolled: Int)

    @Transactional
    fun enrol(seasonId: String, playerIds: Set<String>): Result {
        val nanoId = ResourceIdentifiers.nanoId(seasonId)
            ?: throw DataRestFieldException(mapOf("seasonId" to listOf("Enter a valid season ID")))
        val season = seasons.findByNanoId(nanoId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Season not found")
        val selected = players.findAllByUsernameIn(playerIds)
        if (selected.size != playerIds.size) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "One or more players were not found")
        }

        val added = selected.sortedBy(Player::internalId).sumOf { seasons.addEnrolment(season.id, it.internalId) }
        return Result(added = added, alreadyEnrolled = selected.size - added)
    }
}
