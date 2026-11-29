package com.abeesmall.tournup.repository.season

import com.abeesmall.tournup.dto.ui.LookupItem
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.data.domain.Pageable

import com.abeesmall.tournup.model.season.Season
import java.util.UUID
import org.springframework.data.domain.Page
import org.springframework.data.jpa.repository.JpaRepository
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
    fun findAllByTournamentId(tournamentId: UUID, pageable: Pageable): Page<Season>

    @RestResource(exported = false)
    fun findAllByTournamentIdOrderByFromYearAscNameAsc(tournamentId: UUID): List<Season>

    @RestResource(exported = false)
    fun existsByTournamentIdAndName(tournamentId: UUID, name: String): Boolean

    @RestResource(exported = false)
    fun existsByTournamentIdAndNameAndIdNot(tournamentId: UUID, name: String, id: UUID): Boolean

    @RestResource(exported = false)
    @Query("""
        select new com.abeesmall.tournup.dto.ui.LookupItem(concat(r.slug, '-', r.nanoId), r.name)
        from Season r
        where lower(r.name) like :pattern escape '!'
          and (:afterName is null or r.name > :afterName or (r.name = :afterName and r.nanoId > :afterId))
          and (:tournamentId is null or r.tournament.id = :tournamentId)
        order by r.name, r.nanoId
    """)
    fun lookup(
        @Param("pattern") pattern: String, @Param("afterName") afterName: String?, @Param("afterId") afterId: String?,
        @Param("tournamentId") tournamentId: UUID?,
        pageable: Pageable,
    ): List<LookupItem>
}
