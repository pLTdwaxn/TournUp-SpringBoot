package com.abeesmall.tournup.controller.season

import com.abeesmall.tournup.dto.season.SeasonNamingContext
import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.repository.season.SeasonRepository
import com.abeesmall.tournup.repository.tournament.TournamentRepository
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
class SeasonNamingContextController(
    private val tournaments: TournamentRepository,
    private val seasons: SeasonRepository,
) {
    @GetMapping("/api/seasons/naming-context/")
    fun namingContext(@RequestParam tournamentId: String): SeasonNamingContext {
        val nanoId = ResourceIdentifiers.nanoId(tournamentId)
            ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid season data").apply {
                body.setProperty("errors", mapOf("tournamentId" to listOf("Expected a slug-nanoID resource identifier")))
            }
        val tournament = tournaments.findByNanoId(nanoId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Tournament not found")
        val namesByYear = seasons.findAllByTournamentIdOrderByFromYearAscNameAsc(tournament.id)
            .groupBy({ requireNotNull(it.fromYear) }, { it.name })
        return SeasonNamingContext(tournament.locator, namesByYear)
    }

    @ExceptionHandler(ResponseStatusException::class)
    fun problem(failure: ResponseStatusException): ProblemDetail = failure.body
}
