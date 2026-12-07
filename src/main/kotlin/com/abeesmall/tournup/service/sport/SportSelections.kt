package com.abeesmall.tournup.service.sport

import com.abeesmall.tournup.config.DataRestFieldException
import com.abeesmall.tournup.config.SportCatalogue
import com.abeesmall.tournup.model.sport.Sport
import com.abeesmall.tournup.repository.sport.SportRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class SportSelections(private val sports: SportRepository, private val catalogue: SportCatalogue) {
    data class Choice(val code: String, val name: String, val enabled: Boolean, val available: Boolean)

    fun requireCatalogueEntry(code: String?, field: String = "code"): SportCatalogue.Entry =
        code?.let { catalogue[it] }
            ?: throw DataRestFieldException(mapOf(field to listOf("Choose a sport from the catalogue")))

    @Transactional(readOnly = true)
    fun choices(): List<Choice> = choices(sports.findAll())

    @Transactional
    fun replaceEnabled(enabledCodes: Set<String?>): List<Choice> {
        val requested = enabledCodes.map { requireCatalogueEntry(it, "enabledCodes") }.associateBy { it.code }
        sports.lockSelectionsForWrite()
        val existing = sports.findAll().associateBy(Sport::code)
        for (sport in existing.values) {
            sport.enabled = sport.code in requested
        }
        val added = requested.values.filter { it.code !in existing }.map { entry ->
            Sport().apply {
                code = entry.code
                name = entry.name
            }
        }
        sports.saveAll(added)
        return choices(existing.values + added)
    }

    private fun choices(selections: Collection<Sport>): List<Choice> {
        val saved = selections.associateBy(Sport::code)
        return catalogue.entries.map { Choice(it.code, it.name, saved[it.code]?.enabled == true, available = true) } +
            selections.filter { catalogue[it.code] == null }.sortedBy(Sport::code)
                .map { Choice(it.code, it.name, it.enabled, available = false) }
    }
}
