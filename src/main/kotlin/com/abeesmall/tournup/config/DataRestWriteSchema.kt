package com.abeesmall.tournup.config

import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.JoinTable
import jakarta.persistence.OneToOne
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType.MANY_TO_ONE
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType.ONE_TO_ONE
import jakarta.validation.Validator
import jakarta.validation.constraints.NotNull
import java.lang.reflect.AnnotatedElement
import org.springframework.data.repository.support.Repositories
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.data.rest.webmvc.BasePathAwareController
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper

/** Describes writable public parent references on exported repositories. */
@BasePathAwareController
class DataRestWriteSchema(
    private val entities: EntityManagerFactory,
    private val mappings: ResourceMappings,
    private val rest: RepositoryRestConfiguration,
    private val mapper: JsonMapper,
    private val validator: Validator,
    private val repositories: Repositories,
) {
    data class Schema(val relationships: Map<String, Relationship>, val requiresNanoId: Boolean)
    data class Relationship(val resource: String, val valueField: String?, val create: Create, val edit: Edit)
    data class Create(val required: Boolean)
    data class Edit(val writable: Boolean)

    @GetMapping("/write-schema/{resource}")
    fun schema(@PathVariable resource: String): ResponseEntity<Schema> {
        val mapping = mappings.firstOrNull { it.isExported && it.path.toString().trim('/') == resource }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val type = mapping.domainType
        val javaType = mapper.constructType(type)
        val readConfig = mapper.serializationConfig()
        val writeConfig = mapper.deserializationConfig()
        val introspector = readConfig.classIntrospectorInstance()
        val annotations = introspector.introspectClassAnnotations(javaType)
        val outputFields = introspector.forOperation(readConfig).introspectForSerialization(javaType, annotations)
            .findProperties().filter { it.couldSerialize() }.map { it.name }.toSet()
        val inputFields = introspector.forOperation(writeConfig).introspectForDeserialization(javaType, annotations)
            .findProperties().filter { it.couldDeserialize() }.associate { it.internalName to it.name }
        val constraints = validator.getConstraintsForClass(type)

        val relationships = entities.metamodel.entity(type).singularAttributes.mapNotNull { attribute ->
            if (attribute.persistentAttributeType !in setOf(MANY_TO_ONE, ONE_TO_ONE)) return@mapNotNull null
            val member = attribute.javaMember as? AnnotatedElement ?: return@mapNotNull null
            if (!member.getAnnotation(OneToOne::class.java)?.mappedBy.isNullOrEmpty() ||
                member.isAnnotationPresent(JoinTable::class.java)) return@mapNotNull null

            val input = inputFields[attribute.name] ?: return@mapNotNull null
            val target = mappings.getMetadataFor(attribute.javaType)
                ?.takeIf { it.isExported && rest.isLookupType(attribute.javaType) } ?: return@mapNotNull null
            val joinColumns = member.dataRestJoinColumns()
            if (joinColumns.any { !it.insertable }) return@mapNotNull null
            val required = !attribute.isOptional || joinColumns.any { !it.nullable } ||
                constraints.getConstraintsForProperty(attribute.name)?.constraintDescriptors.orEmpty()
                    .any { it.annotation is NotNull }

            input to Relationship(
                resource = target.path.toString().trim('/'),
                valueField = listOf("${input}Id", input).firstOrNull(outputFields::contains),
                create = Create(required),
                edit = Edit(member.allowsDataRestUpdate()),
            )
        }.toMap()
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
            .body(Schema(relationships, requiresNanoId = repositories.publicIdProperty(type) == null))
    }
}
