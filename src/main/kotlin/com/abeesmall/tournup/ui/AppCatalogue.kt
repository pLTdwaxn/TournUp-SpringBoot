package com.abeesmall.tournup.ui

import com.abeesmall.tournup.config.ClubSettingResources
import com.abeesmall.tournup.controller.club.ClubSettingsForm
import com.abeesmall.tournup.ui.AppCatalogue.Access
import com.abeesmall.tournup.ui.AppCatalogue.Action
import com.abeesmall.tournup.ui.AppCatalogue.ActionSource
import com.abeesmall.tournup.ui.AppCatalogue.App
import com.abeesmall.tournup.ui.AppCatalogue.Component
import com.abeesmall.tournup.ui.AppCatalogue.Link
import com.abeesmall.tournup.validation.RESOURCE_SLUG_PATTERN
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.beans.factory.annotation.Value
import org.springframework.beans.factory.config.YamlMapFactoryBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.Resource
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.data.rest.core.mapping.ResourceType.COLLECTION
import org.springframework.hateoas.LinkRelation
import org.springframework.http.HttpMethod
import org.springframework.web.util.UriComponentsBuilder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode

private const val RECORD_CREATOR = "record-creator"

@Configuration(proxyBeanMethods = false)
class AppCatalogueConfiguration {
    private val definitionName = Regex(RESOURCE_SLUG_PATTERN)

    private data class LayoutDefinition(val type: String, val regions: List<String>)
    private data class ActionList(
        val description: String,
        val links: Set<String>,
        val actions: ArrayNode,
        val recordResource: String?,
    )

    @Bean
    fun appCatalogue(
        @Value("\${TOURNUP_APP_CATALOGUE:classpath:apps.yml}") source: Resource,
        mapper: JsonMapper,
        settings: ClubSettingResources,
        rest: RepositoryRestConfiguration,
        mappings: ResourceMappings,
        forms: List<ClubSettingsForm>,
    ): AppCatalogue {
        val catalogue = load(source, mapper)
        val resourcesHref = rest.basePath.toString()
        val settingsSections = forms.map(ClubSettingsForm::section).toSet()
        val settingsEntries = settings.entries()
        val settingsPaths = settingsEntries.filter { it.section in settingsSections }.mapNotNull { entry ->
            entry.settingsPath?.let { entry.section to it }
        }.toMap()
        val resources = mappings.asSequence().filter { it.isExported }.associateBy { it.rel.value() }
        val clubSelections = settingsEntries.mapNotNull { it.selectionsPath }.toSet()
        val createAccess = resources.toSortedMap().filterValues { resource ->
            HttpMethod.POST in resource.supportedHttpMethods.getMethodsFor(COLLECTION)
        }.mapValues { (_, resource) ->
            if ("$resourcesHref${resource.path}" in clubSelections) Access.MANAGE_CLUB_SETTINGS else Access.MANAGE_RESOURCES
        }

        fun resolveCreateActions(actions: List<Action>): List<Action> = actions.flatMap { action ->
            if (action.presentation != RECORD_CREATOR) return@flatMap listOf(action)
            val target = action.target.resource
            val collections = if (target == null) createAccess.keys else listOf(target)
            collections.mapNotNull { resource ->
                val access = createAccess[resource] ?: return@mapNotNull null
                action.copy(
                    id = if (target == null) "${action.id}-$resource" else action.id,
                    target = action.target.copy(resource = resource),
                    access = if (action.access == Access.MANAGE_CLUB_SETTINGS) action.access else access,
                )
            }
        }

        fun resolveLink(app: App, name: String, link: Link): Link {
            val description = "Link '$name' in app '${app.id}'"
            val sources = listOf(link.href != null, link.resource != null, link.clubSettingsSection != null, link.resourceIndex)
            require(sources.count { it } == 1) { "$description needs exactly one link source" }
            require(link.sort.isEmpty() || link.resource != null) { "$description needs a resource to specify sort order" }
            require(link.search == null || link.resource != null) { "$description needs a resource to specify a search" }
            val href = when {
                link.href != null -> {
                    require(link.href == "/api" || link.href.startsWith("/api/")) { "$description needs a local /api path" }
                    link.href
                }
                link.resource != null -> {
                    val resource = requireNotNull(resources[link.resource]) {
                        "$description references unknown resource '${link.resource}'"
                    }
                    val searchPath = link.search?.let { searchName ->
                        val searches = resource.searchResourceMappings
                        val search = requireNotNull(searches.getExportedMethodMappingForRel(LinkRelation.of(searchName))) {
                            "$description references unknown search '$searchName' on '${link.resource}'"
                        }
                        "${searches.path}${search.path}"
                    }.orEmpty()
                    UriComponentsBuilder.fromPath("$resourcesHref${resource.path}$searchPath").apply {
                        link.sort.forEach { queryParam("sort", it) }
                    }.build().encode().toUriString()
                }
                link.clubSettingsSection != null -> {
                    require(app.access == Access.MANAGE_CLUB_SETTINGS) { "$description needs the manage-club-settings access policy" }
                    requireNotNull(settingsPaths[link.clubSettingsSection]) {
                        "$description references unavailable club settings section '${link.clubSettingsSection}'"
                    }
                }
                else -> resourcesHref
            }
            return link.copy(href = href)
        }

        return AppCatalogue(catalogue.apps.map { app ->
            val pages = app.pages.map { page ->
                val declared = listOfNotNull(page.recordRoute?.resource, page.resource) +
                    page.regions.values.flatten().mapNotNull(Component::resource)
                for (resource in declared) {
                    require(resource in resources) { "Page '${app.id}/${page.id}' references unknown resource '$resource'" }
                }
                page.copy(
                    actions = resolveCreateActions(page.actions),
                    regions = page.regions.mapValues { (_, components) ->
                        components.map { component -> component.copy(actions = resolveCreateActions(component.actions)) }
                    },
                )
            }
            app.copy(pages = pages).mapLinks { name, link -> resolveLink(app, name, link) }
        })
    }

    internal fun load(source: Resource, mapper: JsonMapper): AppCatalogue {
        val definition = requireNotNull(source.readYaml()["tournup"]) { "Missing 'tournup' in ${source.description}" }
        val catalogue = mapper.valueToTree<JsonNode>(definition)
        val pageLists = catalogue.path("apps").asSequence().map { it.path("pages") }.filterIsInstance<ArrayNode>().toList()
        source.resolveReferences(pageLists, "page", mapper)
        for (list in pageLists) {
            val pages = list.flatMap { page ->
                val overrides = if (page is ObjectNode) recordPageOverrides(page) else emptyList()
                listOf(page) + overrides
            }
            list.removeAll().addAll(pages)
        }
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
        source.resolveReferences(
            regions, "component", mapper,
            overridableFields = setOf("props", "links"),
            textOverrides = setOf("resource"),
            listOverrides = setOf("actions"),
        )
        val actionLists = pages.mapNotNull { page ->
            actionList(
                page, "Page '${page.path("id").asString()}'", page.get("actions"),
                recordResource = page.path("recordRoute").get("resource")?.takeIf(JsonNode::isString)?.asString(),
            )
        } + regions.flatten().mapNotNull { component ->
            actionList(component, "Component '${component.path("type").asString()}'", component.get("actions"))
        }
        source.resolveActions(actionLists, mapper)
        return mapper.treeToValue(catalogue, AppCatalogue::class.java).also(::validateActionTargets)
    }

    private fun recordPageOverrides(page: ObjectNode): List<ObjectNode> {
        val overrides = page.remove("resourceOverrides") ?: return emptyList()
        val name = "Page '${page.path("id").asString()}'"
        val route = page.path("recordRoute")
        require(overrides is ObjectNode && route.isObject && !route.has("resource")) {
            "$name needs a shared record route and a resourceOverrides object"
        }
        return overrides.properties().map { (resource, definition) ->
            val description = "$name override for '$resource'"
            require(resource.isNotBlank() && definition is ObjectNode) { "$description needs a resource and an object" }
            require(definition.propertyNames().all { it in setOf("id", "label", "regions", "links", "actions") }) {
                "$description can override id, label, regions, links and actions"
            }
            val variant = page.deepCopy()
            variant.withObjectProperty("recordRoute").put("resource", resource)
            val id = definition.path("id")
            require(id.isString && id.asString().isNotBlank()) { "$description needs a nonblank id" }
            variant.set("id", id)
            definition.get("label")?.let { label ->
                require(label.isString && label.asString().isNotBlank()) { "$description needs a nonblank label" }
                variant.set("label", label)
            }
            for (field in listOf("regions", "links")) {
                val values = definition.get(field) ?: continue
                require(values is ObjectNode) { "$description needs a $field object" }
                variant.withObjectProperty(field).setAll(values)
            }
            definition.get("actions")?.let { additional ->
                val actions = variant.get("actions") ?: variant.putArray("actions")
                require(actions is ArrayNode && additional is ArrayNode) { "$description needs actions lists" }
                actions.addAll(additional)
            }
            variant
        }
    }

    private fun actionList(host: JsonNode, description: String, actions: JsonNode?, recordResource: String? = null): ActionList? {
        if (actions == null) return null
        require(actions is ArrayNode) { "$description needs an actions list" }
        return ActionList(description, host.path("links").propertyNames().toSet(), actions, recordResource)
    }

    private fun Resource.resolveActions(lists: List<ActionList>, mapper: JsonMapper) {
        resolveReferences(
            lists.map(ActionList::actions), "action", mapper,
            overridableFields = setOf("picker", "submit", "target", "requiresSelection"),
            textOverrides = setOf("id", "label", "access"),
        )
        for ((description, links, actions, recordResource) in lists) {
            for (action in actions) {
                require(action is ObjectNode) { "$description needs action objects" }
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
                        "Toolbar action '${id.asString()}' references unknown link $reference on $description"
                    }
                }
                // Association templates supply bounds for their selection placement.
                val target = action.path("target")
                val source = target.path("source")
                if (source.isString && source.asString() in setOf("record", "collection")) {
                    action.remove("requiresSelection")
                }
                if (recordResource != null && target is ObjectNode && !target.has("resource") &&
                    source.isString && source.asString() == "record" && action.path("presentation").asString() == "record-editor") {
                    target.put("resource", recordResource)
                }
            }
        }
    }

    private fun validateActionTargets(catalogue: AppCatalogue) {
        for (app in catalogue.apps) for (page in app.pages) {
            val pageName = "Page '${app.id}/${page.id}'"
            val record = page.recordRoute?.resource
            require(page.resource == null || (page.resource.isNotBlank() && page.recordRoute == null)) {
                "$pageName can only declare a collection resource on a collection page"
            }
            validateActions(pageName, page.actions, record, page.resource, genericRecord = page.recordRoute != null && record == null)
            for (component in page.regions.values.flatten()) {
                val name = "Component '${component.type}' on $pageName"
                val collection = component.links["collection"]?.resource
                require(component.resource == null || (component.resource.isNotBlank() &&
                    (collection == null || component.resource == collection))) {
                    "$name needs a resource that matches its collection link"
                }
                val selectionMode = (component.props["selection"] as? Map<*, *>)?.get("mode") as? String
                validateActions(
                    name, component.actions,
                    record = if (collection == null) component.resource ?: record else null,
                    collection = collection ?: component.resource,
                    selectionMode = selectionMode,
                    resourceIndex = component.links.values.any(Link::resourceIndex),
                )
            }
        }
    }

    private fun validateActions(
        host: String,
        actions: List<Action>,
        record: String?,
        collection: String?,
        selectionMode: String? = null,
        genericRecord: Boolean = false,
        resourceIndex: Boolean = false,
    ) {
        val ids = actions.map(Action::id)
        require(ids.toSet().size == ids.size) { "$host needs unique action IDs" }
        for (action in actions) {
            val source = action.target.source
            val resource = when (source) {
                ActionSource.RECORD -> record
                ActionSource.COLLECTION -> collection
                ActionSource.SELECTION -> collection?.takeIf { selectionMode in setOf("single", "multiple") }
            }
            val description = "Action '${action.id}' on $host"
            val recordEditor = action.presentation == "record-editor"
            val recordCreator = action.presentation == RECORD_CREATOR
            val usesRouteResource = genericRecord && recordEditor && source == ActionSource.RECORD && action.target.resource == null
            val usesSelectedCollection = resourceIndex && recordCreator && source == ActionSource.COLLECTION && action.target.resource == null
            require(usesRouteResource || usesSelectedCollection || (resource == action.target.resource && !resource.isNullOrBlank())) {
                "$description targets '${action.target.resource}' via $source but the host provides ${resource ?: "no resource"}"
            }
            val bounds = action.requiresSelection
            if (source == ActionSource.SELECTION) {
                require(bounds != null && bounds.min >= 0 && bounds.max >= bounds.min &&
                    (selectionMode != "single" || bounds.max <= 1)) {
                    "$description needs valid selection bounds for mode '$selectionMode'"
                }
            }
            require(action.label.isNotBlank()) { "$description needs a label" }
            val submit = action.submit
            if (recordEditor || recordCreator) {
                val formSource = if (recordEditor) ActionSource.RECORD else ActionSource.COLLECTION
                require(source == formSource && submit == null && action.fields.isEmpty()) {
                    "$description needs a $formSource target and uses the resource's form"
                }
                continue
            }
            require(action.presentation == "modal" && submit?.method == "POST") {
                "$description needs a resource form or a POST modal submission"
            }
            val fieldIds = action.fields.map { it.path("id") }.filter(JsonNode::isString).map(JsonNode::asString)
            require(fieldIds.size == action.fields.size && fieldIds.none(String::isBlank) && fieldIds.toSet().size == fieldIds.size) {
                "$description needs unique, nonblank field IDs"
            }
            for ((name, binding) in submit.body) {
                val sourceKey = binding.propertyNames().singleOrNull()
                val value = sourceKey?.let { binding.get(it) }
                val valid = value?.isString == true && when (sourceKey) {
                    "fromRecord" -> source == ActionSource.RECORD && value.asString().isNotBlank()
                    "fromSelection" -> source == ActionSource.SELECTION && bounds?.min == 1 && bounds.max == 1 && value.asString() == "id"
                    "fromField" -> value.asString() in fieldIds
                    else -> false
                }
                require(valid) { "$description has an invalid binding for '$name'" }
            }
        }
    }

    private fun Resource.resolveReferences(
        lists: List<ArrayNode>,
        kind: String,
        mapper: JsonMapper,
        overridableFields: Set<String> = emptySet(),
        textOverrides: Set<String> = emptySet(),
        listOverrides: Set<String> = emptySet(),
    ) {
        val definitions = mutableMapOf<String, Map<String, Any>>()
        for (list in lists) {
            for ((index, entry) in list.withIndex()) {
                val ref = entry.get("ref") ?: continue
                val name = referenceName(kind, ref)
                val description = "Reference '${kind}s/$name.yml'"
                val fields = entry.propertyNames() - "ref"
                val unsupported = fields - overridableFields - textOverrides - listOverrides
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
                    if (field in listOverrides) {
                        require(overrides is ArrayNode) { "$description must supply a list for '$field'" }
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
        @get:JsonInclude(JsonInclude.Include.NON_NULL) val resource: String? = null,
        @get:JsonInclude(JsonInclude.Include.NON_EMPTY) val actions: List<Action> = emptyList(),
        @get:JsonInclude(JsonInclude.Include.NON_EMPTY) val links: Map<String, Link> = emptyMap(),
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
        @get:JsonInclude(JsonInclude.Include.NON_NULL) val resource: String? = null,
        @get:JsonInclude(JsonInclude.Include.NON_EMPTY) val actions: List<Action> = emptyList(),
    )

    data class Action(
        val id: String,
        val label: String,
        val target: ActionTarget,
        val presentation: String,
        @get:JsonInclude(JsonInclude.Include.NON_NULL) val requiresSelection: SelectionBounds? = null,
        val fields: List<JsonNode> = emptyList(),
        @get:JsonInclude(JsonInclude.Include.NON_NULL) val submit: ActionSubmission? = null,
        @get:JsonProperty(access = JsonProperty.Access.WRITE_ONLY) val access: Access = Access.AUTHENTICATED,
    )

    data class ActionTarget(
        @get:JsonInclude(JsonInclude.Include.NON_NULL) val resource: String? = null,
        val source: ActionSource,
    )

    enum class ActionSource {
        @JsonProperty("record") RECORD,
        @JsonProperty("collection") COLLECTION,
        @JsonProperty("selection") SELECTION,
    }

    data class SelectionBounds(val min: Int, val max: Int)
    data class ActionSubmission(val method: String, val link: String, val body: Map<String, JsonNode> = emptyMap())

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

internal fun App.mapLinks(transform: (String, Link) -> Link): App = copy(
    pages = pages.map { page ->
        page.copy(
            links = page.links.mapValues { (name, link) -> transform(name, link) },
            regions = page.regions.mapValues { (_, components) ->
                components.map { component ->
                    component.copy(links = component.links.mapValues { (name, link) -> transform(name, link) })
                }
            },
        )
    },
)
