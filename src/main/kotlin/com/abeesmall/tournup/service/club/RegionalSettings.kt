package com.abeesmall.tournup.service.club

import com.abeesmall.tournup.config.DataRestFieldException
import com.abeesmall.tournup.model.club.ClubPreferences
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import java.time.ZoneId
import java.util.IllformedLocaleException
import java.util.Locale
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

internal val availableTimeZones: Set<String> = ZoneId.getAvailableZoneIds()

@Service
class RegionalSettings(private val entityManager: EntityManager) {
    data class Values(val locale: String, val timeZone: String)

    @Transactional(readOnly = true)
    fun current(): Values {
        val preferences = preferences(LockModeType.NONE)
        return Values(preferences.locale, preferences.timeZone)
    }

    @Transactional
    fun update(locale: String?, timeZone: String?): Values {
        val normalizedLocale = locale?.let(::normalizeLocale)
        if (timeZone != null && timeZone !in availableTimeZones) {
            throw DataRestFieldException(mapOf("timeZone" to listOf("Enter an IANA time zone such as Australia/Adelaide")))
        }

        val preferences = preferences(LockModeType.PESSIMISTIC_WRITE)
        normalizedLocale?.let { preferences.locale = it }
        timeZone?.let { preferences.timeZone = it }
        return Values(preferences.locale, preferences.timeZone)
    }

    private fun normalizeLocale(value: String): String {
        fun invalidLocale() = DataRestFieldException(mapOf("locale" to listOf("Enter a language tag such as en-AU")))
        if (value.isBlank() || value.length > 255) throw invalidLocale()
        val normalized = try {
            Locale.Builder().setLanguageTag(value).build().toLanguageTag()
        } catch (_: IllformedLocaleException) {
            throw invalidLocale()
        }
        if (normalized.length > 255) throw invalidLocale()
        return normalized
    }

    private fun preferences(lockMode: LockModeType): ClubPreferences =
        checkNotNull(entityManager.find(ClubPreferences::class.java, true, lockMode)) { "Club preferences are missing" }
}
