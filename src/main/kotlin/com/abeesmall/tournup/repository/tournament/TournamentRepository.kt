package com.abeesmall.tournup.repository.tournament

import com.abeesmall.tournup.dto.ui.LookupItem
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.data.domain.Pageable

import com.abeesmall.tournup.model.tournament.Tournament
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.domain.Page
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource

@RepositoryRestResource(path = "tournaments", collectionResourceRel = "tournaments")
interface TournamentRepository : JpaRepository<Tournament, UUID> {
    @RestResource(exported = false)
    fun findByNanoId(nanoId: String): Tournament?

    @RestResource(exported = false)
    fun findBySlug(slug: String): Tournament?

    @RestResource(path = "by-name", rel = "by-name")
    fun findByNameContainingIgnoreCase(@Param("q") query: String, pageable: Pageable): Page<Tournament>

    // Preserve the old API's operation set while both paths are available.
    @RestResource(exported = false)
    override fun deleteById(id: UUID)

    @RestResource(exported = false)
    override fun delete(entity: Tournament)

    @RestResource(exported = false)
    @Query("""
        select new com.abeesmall.tournup.dto.ui.LookupItem(concat(r.slug, '-', r.nanoId), r.name)
        from Tournament r
        where lower(r.name) like :pattern escape '!'
          and (:afterName is null or r.name > :afterName or (r.name = :afterName and r.nanoId > :afterId))
        order by r.name, r.nanoId
    """)
    fun lookup(
        @Param("pattern") pattern: String, @Param("afterName") afterName: String?, @Param("afterId") afterId: String?,
        pageable: Pageable,
    ): List<LookupItem>
}
