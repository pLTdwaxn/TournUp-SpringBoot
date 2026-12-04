package com.abeesmall.tournup.repository.round

import com.abeesmall.tournup.model.round.Round
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.query.Param
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource
import java.util.UUID

@RepositoryRestResource(path = "rounds", collectionResourceRel = "rounds")
interface RoundRepository : JpaRepository<Round, UUID> {
    @RestResource(exported = false)
    fun findByNanoId(nanoId: String): Round?

    @RestResource(path = "by-stage", rel = "by-stage")
    fun findByStage_NanoId(@Param("nanoId") nanoId: String, pageable: Pageable): Page<Round>
}
