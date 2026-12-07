package com.abeesmall.tournup.config

import com.abeesmall.tournup.validation.RESOURCE_NAME_MAX_LENGTH
import com.abeesmall.tournup.validation.RESOURCE_SLUG_MAX_LENGTH
import com.abeesmall.tournup.validation.RESOURCE_SLUG_PATTERN
import java.text.Normalizer
import java.util.Locale
import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("tournup.sports")
class SportCatalogue(catalogue: List<Definition> = emptyList()) {
    data class Definition(val name: String, val code: String? = null)
    data class Entry(val code: String, val name: String)

    private val codePattern = Regex(RESOURCE_SLUG_PATTERN)
    val entries = catalogue.map { (name, configuredCode) ->
        require(name.isNotBlank() && name.length <= RESOURCE_NAME_MAX_LENGTH) {
            "Invalid sport catalogue display name: $name"
        }
        val code = configuredCode ?: slugify(name)
        require(code.length <= RESOURCE_SLUG_MAX_LENGTH && codePattern.matches(code) && code !in setOf("create", "search")) {
            "Invalid sport catalogue code '$code' for '$name'. Supply a URL-friendly code."
        }
        Entry(code, name)
    }
    private val entriesByCode = entries.associateBy(Entry::code)

    init {
        require(entriesByCode.size == entries.size) { "Sport catalogue codes must be unique" }
    }

    operator fun get(code: String): Entry? = entriesByCode[code]

    private fun slugify(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
}
