package com.abeesmall.tournup.repository.match

import com.abeesmall.tournup.model.match.Match
import java.time.LocalDateTime
import java.util.UUID
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource

@RepositoryRestResource(path = "matches", collectionResourceRel = "matches")
interface MatchRepository : JpaRepository<Match, UUID> {
    @RestResource(exported = false)
    fun findByNanoId(nanoId: String): Match?

    @RestResource(path = "by-round", rel = "by-round")
    fun findByRound_NanoId(@Param("nanoId") nanoId: String, pageable: Pageable): Page<Match>

    @RestResource(exported = false)
    @EntityGraph(attributePaths = ["playerOne", "playerTwo"])
    @Query("""
        select m from Match m
        where m.matchDateTime >= :rangeStart and m.matchDateTime < :rangeEnd
        order by m.matchDateTime, m.nanoId
    """)
    fun findScheduledMatches(
        @Param("rangeStart") rangeStart: LocalDateTime,
        @Param("rangeEnd") rangeEnd: LocalDateTime,
    ): List<Match>
}
