package com.abeesmall.tournup.config

import com.abeesmall.tournup.model.sport.Sport
import com.abeesmall.tournup.service.sport.SportSelections
import org.springframework.data.rest.core.annotation.HandleBeforeCreate
import org.springframework.data.rest.core.annotation.HandleBeforeSave
import org.springframework.data.rest.core.annotation.RepositoryEventHandler
import org.springframework.stereotype.Component

@Component
@RepositoryEventHandler
class SportWrites(private val selections: SportSelections) {
    @HandleBeforeCreate
    fun setCatalogueName(sport: Sport) {
        sport.name = selections.requireCatalogueEntry(sport.code).name
    }

    @HandleBeforeSave
    fun validateEnabledSport(sport: Sport) {
        if (sport.enabled) selections.requireCatalogueEntry(sport.code)
    }
}
