package com.abeesmall.tournup.repository.sport

import com.abeesmall.tournup.controller.sport.CLUB_SPORT_SETTINGS_PATH
import com.abeesmall.tournup.model.sport.Sport
import com.abeesmall.tournup.repository.ClubSetting
import com.abeesmall.tournup.repository.PublicId
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.annotation.RestResource

@RepositoryRestResource(path = "sports", collectionResourceRel = "sports")
@PublicId("code")
@ClubSetting(cataloguePath = "/api/data/sport-catalogue", settingsPath = CLUB_SPORT_SETTINGS_PATH)
interface SportRepository : JpaRepository<Sport, UUID> {
    @RestResource(exported = false)
    fun findByCode(code: String): Sport?

    // Serialize replacing the full set against both other replacements and row writes in this tenant.
    @RestResource(exported = false)
    @Modifying
    @Query(value = "LOCK TABLE sports IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
    fun lockSelectionsForWrite()

    @RestResource(exported = false)
    override fun deleteById(id: UUID)

    @RestResource(exported = false)
    override fun delete(entity: Sport)
}
