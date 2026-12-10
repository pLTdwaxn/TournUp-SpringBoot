package com.abeesmall.tournup.repository.season

import com.abeesmall.tournup.model.season.Season
import java.util.UUID
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource

@RepositoryRestResource(path = "seasons", collectionResourceRel = "seasons")
interface SeasonRepository : JpaRepository<Season, UUID> {
    @RestResource(exported = false)
    fun findByNanoId(nanoId: String): Season?

    @RestResource(path = "by-tournament", rel = "by-tournament")
    fun findByTournament_NanoId(@Param("nanoId") nanoId: String, pageable: Pageable): Page<Season>

    @RestResource(path = "by-name", rel = "by-name")
    fun findByNameContainingIgnoreCase(@Param("q") query: String, pageable: Pageable): Page<Season>

    @RestResource(path = "by-tournament-and-name", rel = "by-tournament-and-name")
    fun findByTournament_NanoIdAndNameContainingIgnoreCase(
        @Param("nanoId") nanoId: String, @Param("q") query: String, pageable: Pageable,
    ): Page<Season>

    @RestResource(exported = false)
    override fun deleteById(id: UUID)

    @RestResource(exported = false)
    override fun delete(entity: Season)

    @RestResource(exported = false)
    fun findAllByTournamentIdOrderByFromYearAscNameAsc(tournamentId: UUID): List<Season>

    @RestResource(exported = false)
    @Modifying
    @Query(value = """
        INSERT INTO season_enrolments (season_id, player_id)
        VALUES (:seasonId, :playerId)
        ON CONFLICT (season_id, player_id) DO NOTHING
    """, nativeQuery = true)
    fun addEnrolment(@Param("seasonId") seasonId: UUID, @Param("playerId") playerId: UUID): Int
}
