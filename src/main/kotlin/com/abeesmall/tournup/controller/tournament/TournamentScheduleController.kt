package com.abeesmall.tournup.controller.tournament

import com.abeesmall.tournup.repository.match.MatchRepository
import com.abeesmall.tournup.service.club.RegionalSettings
import java.time.LocalDate
import java.time.LocalDateTime
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

internal const val TOURNAMENT_SCHEDULE_PATH = "/api/tournament-manager/schedule"

@RestController
class TournamentScheduleController(private val matches: MatchRepository, private val regionalSettings: RegionalSettings) {
    data class Calendar(val timeZone: String, val events: List<Event>)
    data class Event(val dateTime: LocalDateTime, val title: String, val target: ResourceReference)
    data class ResourceReference(val resource: String, val id: String)

    @GetMapping(TOURNAMENT_SCHEDULE_PATH)
    fun schedule(
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
    ): Calendar {
        if (!from.isBefore(to) || from.year < 1 || to.isAfter(LocalDate.of(10000, 1, 1))) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an ordered date range within years 0001 to 9999")
        }

        val events = matches.findScheduledMatches(from.atStartOfDay(), to.atStartOfDay()).map { match ->
            val playerOne = checkNotNull(match.playerOne)
            val playerTwo = checkNotNull(match.playerTwo)
            Event(
                dateTime = checkNotNull(match.matchDateTime),
                title = "${playerOne.name} vs ${playerTwo.name}",
                target = ResourceReference("matches", match.id),
            )
        }
        return Calendar(timeZone = regionalSettings.current().timeZone, events = events)
    }
}
