package com.abeesmall.tournup.repository.player

import com.abeesmall.tournup.model.player.Player
import com.abeesmall.tournup.repository.PublicId
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource

internal const val PLAYERS_RESOURCE = "players"

@RepositoryRestResource(path = PLAYERS_RESOURCE, collectionResourceRel = PLAYERS_RESOURCE)
@PublicId("username")
interface PlayerRepository : JpaRepository<Player, UUID> {
    @RestResource(exported = false)
    fun findByUsername(username: String): Player?
}
