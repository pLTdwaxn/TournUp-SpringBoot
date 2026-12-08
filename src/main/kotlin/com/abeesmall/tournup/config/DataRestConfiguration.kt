package com.abeesmall.tournup.config

import com.abeesmall.tournup.controller.club.CLUB_SETTINGS_PATH
import com.abeesmall.tournup.model.ResourceIdentifiers
import com.abeesmall.tournup.repository.PublicId
import com.abeesmall.tournup.security.canManageClubSettings
import com.abeesmall.tournup.security.resourceManagerRoles
import jakarta.persistence.Column
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier
import java.util.Optional
import org.springframework.beans.BeanUtils
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.data.mapping.PersistentEntity
import org.springframework.data.repository.Repository
import org.springframework.data.repository.support.Repositories
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.core.convert.converter.Converter
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.data.rest.core.mapping.RepositoryDetectionStrategy.RepositoryDetectionStrategies
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.data.rest.core.mapping.ResourceType.COLLECTION
import org.springframework.data.rest.core.mapping.ResourceType.ITEM
import org.springframework.data.rest.webmvc.config.RepositoryRestConfigurer
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationManager
import org.springframework.web.server.ResponseStatusException
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.access.intercept.RequestAuthorizationContext
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.web.servlet.config.annotation.CorsRegistry

internal fun Repositories.publicIdProperty(type: Class<*>): String? =
    getRepositoryInformationFor(type).orElse(null)?.repositoryInterface?.getAnnotation(PublicId::class.java)?.value

/** Repository API for explicitly opted-in resources. */
@Configuration(proxyBeanMethods = false)
class DataRestConfiguration(private val beanFactory: ListableBeanFactory) : RepositoryRestConfigurer {
    override fun configureRepositoryRestConfiguration(config: RepositoryRestConfiguration, cors: CorsRegistry) {
        config.setBasePath("/api/data")
        config.setRepositoryDetectionStrategy(RepositoryDetectionStrategies.ANNOTATED)
        config.setDefaultPageSize(20)
        config.setMaxPageSize(100)
        config.setReturnBodyOnCreate(true)
        config.setReturnBodyOnUpdate(true)
        config.exposureConfiguration.disablePutForCreation()
        config.exposureConfiguration.withAssociationExposure { _, methods ->
            methods.disable(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)
        }
        configurePublicIdentifiers(config)
    }

    @Suppress("UNCHECKED_CAST")
    private fun configurePublicIdentifiers(config: RepositoryRestConfiguration) {
        val repositories = Repositories(beanFactory)
        for (domainType in repositories) {
            val information = repositories.getRepositoryInformationFor(domainType).orElseThrow()
            val repositoryType = information.repositoryInterface
            val exposure = AnnotatedElementUtils.findMergedAnnotation(repositoryType, RepositoryRestResource::class.java)
            val exported = exposure?.exported == true
            val publicId = repositoryType.getAnnotation(PublicId::class.java)?.value
            val lookupProperty = publicId ?: "nanoId"
            val lookupGetter = BeanUtils.getPropertyDescriptor(domainType, lookupProperty)?.readMethod
            val slug = if (publicId == null) BeanUtils.getPropertyDescriptor(domainType, "slug")?.readMethod else null
            // Private repositories can supply reference values without exposing their HTTP API.
            if (!exported && publicId == null && (slug == null || lookupGetter == null)) continue
            val getter = requireNotNull(lookupGetter) {
                "${domainType.simpleName}: public identity requires a readable $lookupProperty"
            }
            require(getter.returnType == String::class.java && (publicId != null || slug?.returnType == String::class.java)) {
                "${domainType.simpleName}: public identity requires a String $lookupProperty" +
                    if (publicId == null) " and a String slug" else ""
            }
            val finderName = "findBy${lookupProperty.replaceFirstChar(Char::uppercaseChar)}"
            val finder = repositoryType.methods.singleOrNull {
                it.name == finderName && it.parameterTypes.contentEquals(arrayOf(String::class.java))
            } ?: error("${repositoryType.simpleName}: declare $finderName($lookupProperty: String)")
            val identifierMapping = Converter<Any, String> { entity ->
                // Spring probes this converter with a proxy returning null to discover the lookup property.
                val value = getter.invoke(entity) as String? ?: return@Converter ""
                if (slug == null) value else ResourceIdentifiers.locator(slug.invoke(entity) as String, value)
            }
            config.withEntityLookup()
                .forLookupRepository<Any, String, Repository<Any, *>>(repositoryType as Class<Repository<Any, *>>)
                .withIdMapping(identifierMapping)
                .withLookup { repository, locator ->
                    val lookupValue = if (publicId == null) ResourceIdentifiers.nanoId(locator) else locator
                    val result = lookupValue?.let { id ->
                        try {
                            finder.invoke(repository, id)
                        } catch (failure: InvocationTargetException) {
                            throw failure.targetException
                        }
                    }
                    val found = if (result is Optional<*>) result else Optional.ofNullable(result)
                    val entity = found.orElseThrow { ResponseStatusException(HttpStatus.NOT_FOUND, "${domainType.simpleName} not found") }
                    if (exported && publicId == null) redirectStaleItemRead(config.basePath.toString(), locator) {
                        requireNotNull(identifierMapping.convert(entity))
                    }
                    found
                }
        }
    }

    @Bean
    fun validateWriteIdentifiers(
        mappings: ObjectProvider<ResourceMappings>,
        repositories: ObjectProvider<Repositories>,
    ) = SmartInitializingSingleton {
        // Use the final HTTP mappings, including repository and method exposure settings.
        mappings.ifAvailable?.forEach { resource ->
            if (!resource.isExported) return@forEach
            val methods = resource.supportedHttpMethods
            val creates = methods.getMethodsFor(COLLECTION).contains(HttpMethod.POST)
            val itemMethods = methods.getMethodsFor(ITEM)
            val updates = itemMethods.contains(HttpMethod.PUT) || itemMethods.contains(HttpMethod.PATCH)
            if (!creates && !updates) return@forEach

            val available = repositories.getObject()
            val entity = available.getPersistentEntity(resource.domainType)
            if (creates && available.publicIdProperty(resource.domainType) == null) validateCreateNanoId(entity)
            if (updates) validateUpdateId(entity)
        }
    }

    private fun validateCreateNanoId(entity: PersistentEntity<*, *>) {
        val nanoId = entity.getPersistentProperty("nanoId")
        val hasWriteAccess = if (nanoId?.usePropertyAccess() == true) nanoId.setter != null
            else nanoId?.field?.let { !Modifier.isFinal(it.modifiers) } == true
        val assignable = nanoId != null && nanoId.type == String::class.java && !nanoId.isTransient &&
            !nanoId.isImmutable && hasWriteAccess && nanoId.findAnnotation(Column::class.java)?.insertable != false

        check(assignable) {
            "${entity.type.name} exposes POST and needs a persistent String nanoId assignable during creation. " +
                "Declare `var nanoId: String = ResourceIdentifiers.nanoId()` with a protected setter."
        }
    }

    private fun validateUpdateId(entity: PersistentEntity<*, *>) {
        val id = checkNotNull(entity.idProperty) { "${entity.type.name} exposes PUT or PATCH and needs a mapped primary key." }
        val creator = entity.instanceCreatorMetadata
        // Spring's update accessor can also restore the ID by rebuilding the entity through its persistence constructor.
        val canRestore = id.isReadable || (creator != null && creator.isCreatorParameter(id) && creator.parameters.all { it.hasName() })
        check(canRestore) {
            "${entity.type.name}.${id.name} must accept the existing primary key during PUT or PATCH. " +
                "Declare `${id.name}` as a `var` with a protected setter, or include it in the persistence constructor."
        }
    }

    @Bean
    @Order(0)
    fun dataRestSecurityFilterChain(
        http: HttpSecurity,
        securityContextRepository: SecurityContextRepository,
        clubSettings: ClubSettingResources,
    ): SecurityFilterChain {
        val clubEntries = clubSettings.entries()
        val clubPaths = listOf(CLUB_SETTINGS_PATH) + clubEntries.mapNotNull { it.settingsPath }
        val clubRoutes = clubPaths.distinct().flatMap { listOf(it, "$it/**") }.toTypedArray()
        val selectionRoutes = clubEntries.mapNotNull { it.selectionsPath }.distinct()
            .flatMap { listOf(it, "$it/**") }.toTypedArray()
        val clubAccess = AuthorizationManager<RequestAuthorizationContext> { authentication, _ ->
            AuthorizationDecision(authentication.get().canManageClubSettings())
        }
        http.securityMatcher("/api/data", "/api/data/**", *clubRoutes, *selectionRoutes)
        http.securityContext { it.securityContextRepository(securityContextRepository) }
        http.authorizeHttpRequests { requests ->
            requests.requestMatchers(*clubRoutes).access(clubAccess)
            for (method in listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS)) {
                requests.requestMatchers(method, "/**").authenticated()
            }
            // An exported repository still needs to declare save/delete methods to expose writes.
            for (method in listOf(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)) {
                if (selectionRoutes.isNotEmpty()) {
                    requests.requestMatchers(method, *selectionRoutes).access(clubAccess)
                }
                requests.requestMatchers(method, "/**")
                    .hasAnyRole(*resourceManagerRoles)
            }
            requests.anyRequest().denyAll()
        }
        http.exceptionHandling { it.authenticationEntryPoint(HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)) }
        // CSRF remains enabled, using the existing login/session and CSRF endpoint.
        return http.build()
    }
}
