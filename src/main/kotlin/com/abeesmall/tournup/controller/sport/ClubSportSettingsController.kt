package com.abeesmall.tournup.controller.sport

import com.abeesmall.tournup.config.SportCatalogue
import com.abeesmall.tournup.controller.club.CLUB_SETTINGS_PATH
import com.abeesmall.tournup.controller.club.ClubSettingsForm
import com.abeesmall.tournup.service.sport.SportSelections
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

internal const val CLUB_SPORT_SETTINGS_PATH = "$CLUB_SETTINGS_PATH/sports"

@Configuration(proxyBeanMethods = false)
class ClubSportSettingsDiscovery {
    @Bean
    fun sportSettingsForm(catalogue: SportCatalogue): ClubSettingsForm {
        val options = catalogue.entries.map { ClubSettingsForm.Option(it.name, listOf(it.code)) }
        return ClubSettingsForm(
            section = "sports",
            method = HttpMethod.PUT,
            profile = ClubSettingsForm.Profile(
                title = "Sports",
                properties = mapOf(
                    "enabledCodes" to ClubSettingsForm.Field(
                        title = "Enabled sports",
                        type = "array",
                        items = ClubSettingsForm.Items("string", options.takeIf { it.isNotEmpty() }),
                        uniqueItems = true,
                        maxItems = options.size,
                    ),
                ),
                required = listOf("enabledCodes"),
            ),
        )
    }
}

@RestController
class ClubSportSettingsController(private val selections: SportSelections) {
    data class Sports(val sports: List<SportSelections.Choice>) {
        val enabledCodes = sports.filter { it.enabled && it.available }.map(SportSelections.Choice::code)
    }
    data class ReplaceSelection(val enabledCodes: Set<String?>)

    @GetMapping(CLUB_SPORT_SETTINGS_PATH)
    fun sports(): Sports = Sports(selections.choices())

    @PutMapping(CLUB_SPORT_SETTINGS_PATH)
    fun replace(@RequestBody selection: ReplaceSelection): Sports = Sports(selections.replaceEnabled(selection.enabledCodes))
}
