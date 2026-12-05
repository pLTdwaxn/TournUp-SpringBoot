package com.abeesmall.tournup.config

import com.abeesmall.tournup.model.ResourceIdentifiers
import jakarta.persistence.Column
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.JoinColumn
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.lang.reflect.AnnotatedElement
import java.lang.reflect.Field
import java.lang.reflect.Method
import org.hibernate.Hibernate
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.repository.support.Repositories
import org.springframework.data.repository.support.RepositoryInvokerFactory
import org.springframework.data.rest.core.annotation.HandleBeforeCreate
import org.springframework.data.rest.core.annotation.HandleBeforeSave
import org.springframework.data.rest.core.annotation.RepositoryEventHandler
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.handler.MappedInterceptor

internal fun AnnotatedElement.dataRestJoinColumns(): List<JoinColumn> =
    getAnnotationsByType(JoinColumn::class.java).toList()

internal fun AnnotatedElement.allowsDataRestUpdate(): Boolean =
    getAnnotation(Column::class.java)?.updatable != false && dataRestJoinColumns().all { it.updatable }

/** Handles create-time identifiers and protects immutable fields on repository updates. */
@Configuration(proxyBeanMethods = false)
@RepositoryEventHandler
class DataRestWrites(
    private val beanFactory: ListableBeanFactory,
    private val entities: EntityManagerFactory,
    private val mappings: ObjectProvider<ResourceMappings>,
    private val invokers: ObjectProvider<RepositoryInvokerFactory>,
) {
    private data class Snapshot(val type: Class<*>, val values: Map<String, Any?>)
    private val snapshotKey = "${DataRestWrites::class.java.name}.snapshot"
    private val nanoIdPattern = Regex(ResourceIdentifiers.NANO_ID_PATTERN)

    @HandleBeforeCreate
    fun applyNanoIdCandidate(entity: Any) {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return
        if (request.method != "POST") return
        val candidate = request.getParameterValues("nanoId") ?: return
        val repositories = Repositories(beanFactory)
        if (repositories.publicIdProperty(entity.javaClass) != null) return
        val nanoId = candidate.singleOrNull()?.takeIf(nanoIdPattern::matches)
            ?: throw DataRestFieldException(mapOf(
                "nanoId" to listOf("Provide one NanoID of four characters from ${ResourceIdentifiers.NANO_ID_ALPHABET}"),
            ))

        val metadata = repositories.getPersistentEntity(entity.javaClass)
        val property = metadata.getRequiredPersistentProperty("nanoId")
        val accessor = metadata.getPropertyAccessor(entity)
        accessor.setProperty(property, nanoId)
        check(accessor.bean === entity) { "${metadata.type.simpleName}.nanoId must allow in-place assignment on create" }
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
        val repositories = Repositories(beanFactory)
        val type = repositories.firstOrNull { candidate ->
            val mapping = mappings.getObject().getMetadataFor(candidate)
            mapping != null && mapping.isExported && mapping.path.toString().trim('/') == segments[0]
        } ?: return true
        val original = invokers.getObject().getInvokerFor(type).invokeFindById<Any>(segments[1]).orElse(null)
            ?: return true // The normal item handler returns 404.
        request.setAttribute(snapshotKey, Snapshot(type, immutableValues(type, original)))
        return true
    }

    @HandleBeforeSave
    fun checkImmutableFields(entity: Any) {
        val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return
        val snapshot = request.getAttribute(snapshotKey) as? Snapshot ?: return
        if (!snapshot.type.isInstance(entity)) return
        val current = immutableValues(snapshot.type, entity)
        val changed = snapshot.values.keys.filter { snapshot.values[it] != current[it] }
        if (changed.isNotEmpty()) throw DataRestFieldException(
            changed.associateWith { listOf("Cannot be changed after creation") },
        )
    }

    private fun immutableValues(type: Class<*>, entity: Any): Map<String, Any?> {
        val target = Hibernate.unproxy(entity)
        return entities.metamodel.entity(type).singularAttributes.mapNotNull { attribute ->
            val member = attribute.javaMember
            if (member !is AnnotatedElement || (!attribute.isId && member.allowsDataRestUpdate())) return@mapNotNull null
            // JPA field access also handles an omitted, uninitialised lateinit parent during PUT.
            val value = when (member) {
                is Field -> member.apply { trySetAccessible() }.get(target)
                is Method -> member.apply { trySetAccessible() }.invoke(target)
                else -> return@mapNotNull null
            }
            val identity = if (attribute.isAssociation && value != null) entities.persistenceUnitUtil.getIdentifier(value) else value
            attribute.name to identity
        }.toMap()
    }
}
