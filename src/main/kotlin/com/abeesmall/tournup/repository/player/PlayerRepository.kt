package com.abeesmall.tournup.repository.player

import com.abeesmall.tournup.model.player.Player
import com.abeesmall.tournup.repository.PublicId
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource

@RepositoryRestResource(path = "players", collectionResourceRel = "players")
@PublicId("username")
interface PlayerRepository : JpaRepository<Player, UUID> {
    @RestResource(exported = false)
    fun findByUsername(username: String): Player?

    @RestResource(exported = false)
    fun findAllByUsernameIn(usernames: Set<String>): List<Player>
}
