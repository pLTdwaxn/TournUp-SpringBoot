package com.abeesmall.tournup.controller.sport

import com.abeesmall.tournup.controller.club.CLUB_SETTINGS_PATH
import com.abeesmall.tournup.service.sport.SportSelections
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

internal const val CLUB_SPORT_SETTINGS_PATH = "$CLUB_SETTINGS_PATH/sports"

@RestController
class ClubSportSettingsController(private val selections: SportSelections) {
    data class Sports(val sports: List<SportSelections.Choice>)
    data class ReplaceSelection(val enabledCodes: Set<String?>)

    @GetMapping(CLUB_SPORT_SETTINGS_PATH)
    fun sports(): Sports = Sports(selections.choices())

    @PutMapping(CLUB_SPORT_SETTINGS_PATH)
    fun replace(@RequestBody selection: ReplaceSelection): Sports = Sports(selections.replaceEnabled(selection.enabledCodes))
}
