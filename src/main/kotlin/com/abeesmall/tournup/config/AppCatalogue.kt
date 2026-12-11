package com.abeesmall.tournup.config

import com.abeesmall.tournup.validation.RESOURCE_SLUG_PATTERN
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.beans.factory.annotation.Value
import org.springframework.beans.factory.config.YamlMapFactoryBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.Resource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

@Configuration(proxyBeanMethods = false)
class AppCatalogueConfiguration {
    private val definitionName = Regex(RESOURCE_SLUG_PATTERN)

    private data class LayoutDefinition(val type: String, val regions: List<String>)

    @Bean
    fun appCatalogue(
        @Value("\${TOURNUP_APP_CATALOGUE:classpath:apps.yml}") source: Resource,
        mapper: JsonMapper,
    ): AppCatalogue {
        val definition = requireNotNull(source.readYaml()["tournup"]) { "Missing 'tournup' in ${source.description}" }
        val catalogue = mapper.valueToTree<JsonNode>(definition)
        val pageLists = catalogue.path("apps").asSequence().map { it.path("pages") }.filterIsInstance<ArrayNode>().toList()
        source.resolveReferences(pageLists, "page", mapper)
        val pages = pageLists.flatten().filterIsInstance<ObjectNode>()
        val layouts = mutableMapOf<String, LayoutDefinition>()
        for (page in pages) {
            val name = source.referenceName("layout", page.path("layout"))
            val layout = layouts.getOrPut(name) {
                val layoutDefinition = mapper.convertValue(source.readDefinition("layouts", name), LayoutDefinition::class.java)
                require(layoutDefinition.type.isNotBlank()) { "Layout '$name' needs a nonblank type" }
                val regions = layoutDefinition.regions
                require(regions.isNotEmpty() && regions.none(String::isBlank) && regions.toSet().size == regions.size) {
                    "Layout '$name' needs unique, nonblank regions"
                }
                layoutDefinition
            }
            val regions = page.path("regions")
            require(regions.isObject && regions.propertyNames().toSet() == layout.regions.toSet()) {
                "Page '${page.path("id").asString()}' with layout '$name' needs regions ${layout.regions}"
            }
            page.put("layout", layout.type)
        }

        val regions = pages.flatMap { it.path("regions") }.filterIsInstance<ArrayNode>()
        source.resolveReferences(regions, "component", mapper, overridableFields = setOf("props", "links"))
        source.resolveToolbarActions(regions.flatten(), mapper)
        return mapper.treeToValue(catalogue, AppCatalogue::class.java)
    }

    private fun Resource.resolveToolbarActions(components: List<JsonNode>, mapper: JsonMapper) {
        val toolbars = components.mapNotNull { component ->
            val actions = component.path("props").get("toolbarActions") ?: return@mapNotNull null
            require(actions is ArrayNode) { "Component '${component.path("type").asString()}' needs a toolbarActions list" }
            component.path("links").propertyNames() to actions
        }
        resolveReferences(
            toolbars.map { it.second }, "action", mapper,
            overridableFields = setOf("picker", "submit"),
            textOverrides = setOf("id", "label"),
        )
        for ((links, actions) in toolbars) {
            for (action in actions) {
                require(action is ObjectNode) { "Toolbar action must be an object" }
                val id = action.path("id")
                require(id.isString && id.asString().isNotBlank()) { "Toolbar action needs a nonblank ID" }
                val picker = action.remove("picker")
                if (picker != null) {
                    require(picker is ObjectNode) { "Toolbar action '${id.asString()}' needs a picker object" }
                    require(!action.has("fields")) { "Toolbar action '${id.asString()}' declares both picker and fields" }
                    action.putArray("fields").add(picker)
                }
                val references = action.path("fields").mapNotNull { it.get("collectionLink") } +
                    listOfNotNull(action.path("submit").get("link"))
                for (reference in references) {
                    require(reference.isString && reference.asString() in links) {
                        "Toolbar action '${id.asString()}' references unknown component link $reference"
                    }
                }
            }
        }
    }

    private fun Resource.resolveReferences(
        lists: List<ArrayNode>,
        kind: String,
        mapper: JsonMapper,
        overridableFields: Set<String> = emptySet(),
        textOverrides: Set<String> = emptySet(),
    ) {
        val definitions = mutableMapOf<String, Map<String, Any>>()
        for (list in lists) {
            for ((index, entry) in list.withIndex()) {
                val ref = entry.get("ref") ?: continue
                val name = referenceName(kind, ref)
                val description = "Reference '${kind}s/$name.yml'"
                val fields = entry.propertyNames() - "ref"
                val unsupported = fields - overridableFields - textOverrides
                require(unsupported.isEmpty()) { "$description cannot override fields $unsupported" }
                val definition = definitions.getOrPut(name) { readDefinition("${kind}s", name) }
                val resolved = mapper.valueToTree<ObjectNode>(definition)
                for (field in fields) {
                    val overrides = entry.path(field)
                    if (field in textOverrides) {
                        require(overrides.isString && overrides.asString().isNotBlank()) {
                            "$description must supply nonblank text for '$field'"
                        }
                        resolved.set(field, overrides)
                        continue
                    }
                    require(overrides is ObjectNode) { "$description must supply an object for '$field'" }
                    val defaults = resolved.get(field)
                    require(defaults == null || defaults is ObjectNode) { "$description needs object defaults for '$field'" }
                    resolved.withObjectProperty(field).setAll(overrides)
                }
                list.set(index, resolved)
            }
        }
    }

    private fun Resource.referenceName(kind: String, value: JsonNode): String {
        require(value.isString && definitionName.matches(value.asString())) {
            "Invalid $kind reference $value in $description. Use a lowercase, hyphenated file name without .yml."
        }
        return value.asString()
    }

    private fun Resource.readDefinition(directory: String, name: String): Map<String, Any> {
        val path = "$directory/$name.yml"
        val file = createRelative(path)
        require(file.exists()) { "Definition '$path' not found at ${file.description}" }
        return file.readYaml()
    }

    private fun Resource.readYaml(): Map<String, Any> =
        requireNotNull(YamlMapFactoryBean().apply { setResources(this@readYaml) }.getObject()) {
            "Missing YAML definition in $description"
        }
}

class AppCatalogue(val apps: List<App>) {
    enum class Access {
        @JsonProperty("authenticated") AUTHENTICATED,
        @JsonProperty("manage-club-settings") MANAGE_CLUB_SETTINGS,
        @JsonProperty("manage-resources") MANAGE_RESOURCES,
    }

    data class App(
        val id: String,
        val title: String,
        val pages: List<Page> = emptyList(),
        val menu: Menu = Menu(),
        @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY) val access: Access = Access.AUTHENTICATED,
    )

    data class Page(
        val id: String,
        val label: String,
        val layout: String,
        val regions: Map<String, List<Component>>,
        val labelDisplay: String = "show",
        @get:JsonInclude(JsonInclude.Include.NON_NULL) val labelFromRecord: String? = null,
        @get:JsonInclude(JsonInclude.Include.NON_NULL) val recordRoute: RecordRoute? = null,
        @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY) val access: Access = Access.AUTHENTICATED,
    )

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class RecordRoute(val resource: String? = null)

    data class Menu(val sections: List<MenuSection> = emptyList())
    data class MenuSection(val id: String, val label: String, val pageIds: List<String>)

    data class Component(
        val type: String,
        val props: Map<String, Any?> = emptyMap(),
        val links: Map<String, Link> = emptyMap(),
    )

    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class Link(
        val href: String? = null,
        val resource: String? = null,
        val clubSettingsSection: String? = null,
        @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY) val resourceIndex: Boolean = false,
        @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY) val search: String? = null,
        @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY) val sort: List<String> = emptyList(),
    )

    init {
        requireUniqueIds("App catalogue", apps.map(App::id))
        for (app in apps) {
            val pageIds = app.pages.map(Page::id)
            requireUniqueIds("Pages in '${app.id}'", pageIds)
            requireUniqueIds("Record routes in '${app.id}'", app.pages.mapNotNull { page ->
                page.recordRoute?.let { it.resource ?: "*" }
            })
            requireUniqueIds("Menu sections in '${app.id}'", app.menu.sections.map(MenuSection::id))
            for (section in app.menu.sections) {
                val missing = section.pageIds - pageIds.toSet()
                require(missing.isEmpty()) { "Menu section '${app.id}/${section.id}' references unknown pages: $missing" }
            }
            for (page in app.pages) {
                require(page.labelDisplay == "show" || page.labelDisplay == "hide") {
                    "Page '${app.id}/${page.id}' needs labelDisplay to be 'show' or 'hide'"
                }
                require(page.labelFromRecord == null || (page.recordRoute != null && page.labelFromRecord.isNotBlank())) {
                    "Page '${app.id}/${page.id}' needs a record route and a nonblank field for labelFromRecord"
                }
                require(page.regions.values.flatten().none { it.type.isBlank() }) {
                    "Page '${app.id}/${page.id}' has a component with a blank type"
                }
            }
        }
    }

    private fun requireUniqueIds(description: String, ids: List<String>) {
        require(ids.none(String::isBlank) && ids.toSet().size == ids.size) { "$description needs unique, nonblank IDs" }
    }
}
