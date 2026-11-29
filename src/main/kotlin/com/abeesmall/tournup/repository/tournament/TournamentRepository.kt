package com.abeesmall.tournup.repository.tournament

import com.abeesmall.tournup.model.tournament.Tournament
import java.util.UUID
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.query.Param
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource

@RepositoryRestResource(path = "tournaments", collectionResourceRel = "tournaments")
interface TournamentRepository : JpaRepository<Tournament, UUID> {
    @RestResource(exported = false)
    fun findByNanoId(nanoId: String): Tournament?

    @RestResource(path = "by-name", rel = "by-name")
    fun findByNameContainingIgnoreCase(@Param("q") query: String, pageable: Pageable): Page<Tournament>

    @RestResource(exported = false)
    override fun deleteById(id: UUID)

    @RestResource(exported = false)
    override fun delete(entity: Tournament)
}
