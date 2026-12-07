package com.abeesmall.tournup.config

import com.abeesmall.tournup.repository.ClubSetting
import org.springframework.data.repository.support.Repositories
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.stereotype.Component

@Component
class ClubSettingResources(
    private val repositories: Repositories,
    private val mappings: ResourceMappings,
    private val rest: RepositoryRestConfiguration,
    private val explicitEntries: List<Entry>,
) {
    data class Entry(
        val section: String,
        val selectionsPath: String? = null,
        val cataloguePath: String? = null,
        val settingsPath: String? = null,
    )

    fun entries(): List<Entry> = mappings.mapNotNull { mapping ->
        val repository = repositories.getRepositoryInformationFor(mapping.domainType).orElse(null)?.repositoryInterface
        val setting = repository?.getAnnotation(ClubSetting::class.java) ?: return@mapNotNull null
        val settingsPath = setting.settingsPath.takeIf(String::isNotBlank)
        if (!mapping.isExported && settingsPath == null) return@mapNotNull null
        Entry(
            section = mapping.rel.value(),
            selectionsPath = if (mapping.isExported) "${rest.basePath}${mapping.path}" else null,
            cataloguePath = setting.cataloguePath.takeIf(String::isNotBlank),
            settingsPath = settingsPath,
        )
    } + explicitEntries
}
