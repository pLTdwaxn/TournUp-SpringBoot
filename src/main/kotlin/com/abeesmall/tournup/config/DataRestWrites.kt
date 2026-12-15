package com.abeesmall.tournup.config

import com.abeesmall.tournup.config.DataRestResourceMetadata.Resource
import com.abeesmall.tournup.model.ResourceIdentifiers
import jakarta.persistence.EntityManagerFactory
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.lang.reflect.Field
import java.lang.reflect.Method
import org.hibernate.Hibernate
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.repository.support.Repositories
import org.springframework.data.repository.support.RepositoryInvokerFactory
import org.springframework.data.rest.core.annotation.HandleBeforeCreate
import org.springframework.data.rest.core.annotation.HandleBeforeSave
import org.springframework.data.rest.core.annotation.RepositoryEventHandler
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.handler.MappedInterceptor

/** Handles create-time identifiers and protects immutable fields on repository updates. */
@Configuration(proxyBeanMethods = false)
@RepositoryEventHandler
class DataRestWrites(
    private val entities: EntityManagerFactory,
    private val metadata: ObjectProvider<DataRestResourceMetadata>,
    private val repositories: ObjectProvider<Repositories>,
    private val invokers: ObjectProvider<RepositoryInvokerFactory>,
) {
    private data class Snapshot(val resource: Resource, val values: Map<String, Any?>)
    private val snapshotKey = "${DataRestWrites::class.java.name}.snapshot"
    private val nanoIdPattern = Regex(ResourceIdentifiers.NANO_ID_PATTERN)

    @HandleBeforeCreate
    fun applyNanoIdCandidate(entity: Any) {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return
        if (request.method != "POST") return
        val candidate = request.getParameterValues("nanoId") ?: return
        val resource = metadata.getObject().forType(entity.javaClass) ?: return
        if (!resource.schema.requiresNanoId) return
        val nanoId = candidate.singleOrNull()?.takeIf(nanoIdPattern::matches)
            ?: throw DataRestFieldException(mapOf(
                "nanoId" to listOf("Provide one NanoID of four characters from ${ResourceIdentifiers.NANO_ID_ALPHABET}"),
            ))

        val persistentEntity = repositories.getObject().getPersistentEntity(resource.type)
        val property = persistentEntity.getRequiredPersistentProperty("nanoId")
        val accessor = persistentEntity.getPropertyAccessor(entity)
        accessor.setProperty(property, nanoId)
        check(accessor.bean === entity) { "${resource.type.simpleName}.nanoId must allow in-place assignment on create" }
    }

    // A mapped bean also applies to Spring Data REST's own HandlerMapping.
    @Bean
    fun dataRestImmutableFieldsInterceptor() = MappedInterceptor(arrayOf("/api/data/**"), object : HandlerInterceptor {
        override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean =
            this@DataRestWrites.preHandle(request, response, handler)
    })

    fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        if (request.method !in setOf("PUT", "PATCH")) return true
        val segments = request.requestURI.removePrefix(request.contextPath).removePrefix("/api/data/")
            .split('/').filter { it.isNotEmpty() }
        if (segments.size != 2) return true
        val resource = metadata.getObject().forPath(segments[0]) ?: return true
        val original = invokers.getObject().getInvokerFor(resource.type).invokeFindById<Any>(segments[1]).orElse(null)
            ?: return true // The normal item handler returns 404.
        request.setAttribute(snapshotKey, Snapshot(resource, immutableValues(resource, original)))
        return true
    }

    @HandleBeforeSave
    fun checkImmutableFields(entity: Any) {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return
        val snapshot = request.getAttribute(snapshotKey) as? Snapshot ?: return
        if (!snapshot.resource.type.isInstance(entity)) return
        val current = immutableValues(snapshot.resource, entity)
        val changed = snapshot.values.keys.filter { snapshot.values[it] != current[it] }
        if (changed.isNotEmpty()) throw DataRestFieldException(
            changed.associateWith { listOf("Cannot be changed after creation") },
        )
    }

    private fun immutableValues(resource: Resource, entity: Any): Map<String, Any?> {
        val target = Hibernate.unproxy(entity)
        return resource.immutableFields.mapNotNull { field ->
            // JPA field access also handles an omitted, uninitialised lateinit parent during PUT.
            val value = when (val member = field.member) {
                is Field -> member.get(target)
                is Method -> member.invoke(target)
                else -> return@mapNotNull null
            }
            val identity = if (field.association && value != null) entities.persistenceUnitUtil.getIdentifier(value) else value
            field.name to identity
        }.toMap()
    }
}
