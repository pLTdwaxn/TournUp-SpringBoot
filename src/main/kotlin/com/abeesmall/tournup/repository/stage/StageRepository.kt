package com.abeesmall.tournup.repository.stage

import com.abeesmall.tournup.model.stage.Stage
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.query.Param
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource
import java.util.UUID

@RepositoryRestResource(path = "stages", collectionResourceRel = "stages")
interface StageRepository : JpaRepository<Stage, UUID> {
    @RestResource(exported = false)
    fun findByNanoId(nanoId: String): Stage?

    @RestResource(path = "by-season", rel = "by-season")
    fun findBySeason_NanoId(@Param("nanoId") nanoId: String, pageable: Pageable): Page<Stage>
}
