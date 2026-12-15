package com.abeesmall.tournup.controller.club

import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.config.DataRestFieldException
import com.abeesmall.tournup.service.club.RegionalSettings
import com.abeesmall.tournup.service.club.availableTimeZones
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.node.ObjectNode

internal const val REGIONAL_SETTINGS_PATH = "$CLUB_SETTINGS_PATH/regional"

@Configuration(proxyBeanMethods = false)
class RegionalSettingsDiscovery {
    @Bean
    fun regionalSettingsSection() = ClubSettingResources.Entry(section = "regional", settingsPath = REGIONAL_SETTINGS_PATH)

    @Bean
    fun regionalSettingsForm() = ClubSettingsForm(
        section = "regional",
        method = HttpMethod.PATCH,
        profile = ClubSettingsForm.Profile(
            title = "Regional",
            properties = mapOf(
                "timeZone" to ClubSettingsForm.Field(
                    title = "Time zone",
                    type = "string",
                    format = "iana-time-zone",
                    enumValues = availableTimeZones.sorted(),
                ),
            ),
            required = listOf("timeZone"),
        ),
    )
}

@RestController
class RegionalSettingsController(private val settings: RegionalSettings) {
    @GetMapping(REGIONAL_SETTINGS_PATH)
    fun current(): RegionalSettings.Values = settings.current()

    @PatchMapping(REGIONAL_SETTINGS_PATH)
    fun update(@RequestBody patch: ObjectNode): RegionalSettings.Values =
        settings.update(patch.setting("locale"), patch.setting("timeZone"))

    private fun ObjectNode.setting(field: String): String? {
        val value = get(field) ?: return null
        if (!value.isString) throw DataRestFieldException(mapOf(field to listOf("Enter a string")))
        return value.asString()
    }
}
