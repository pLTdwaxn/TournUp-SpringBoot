package com.abeesmall.tournup.config

import jakarta.persistence.Column
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.OneToOne
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType.MANY_TO_ONE
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType.ONE_TO_ONE
import jakarta.validation.Validator
import jakarta.validation.constraints.NotNull
import java.lang.reflect.AccessibleObject
import org.springframework.data.repository.support.Repositories
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/** Describes exported resources using the application's static mapping and validation rules. */
@Component
class DataRestResourceMetadata(
    entities: EntityManagerFactory,
    mappings: ResourceMappings,
    rest: RepositoryRestConfiguration,
    mapper: JsonMapper,
    validator: Validator,
    repositories: Repositories,
) {
    data class Schema(val relationships: Map<String, Relationship>, val requiresNanoId: Boolean)
    data class Relationship(val resource: String, val valueField: String?, val create: Create, val edit: Edit)
    data class Create(val required: Boolean)
    data class Edit(val writable: Boolean)

    internal data class Resource(
        val type: Class<*>,
        val schema: Schema,
        val immutableFields: List<ImmutableField>,
    )

    internal data class ImmutableField(val name: String, val member: AccessibleObject, val association: Boolean)

    private val resources = mappings.asSequence().filter { it.isExported }.associate { mapping ->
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

        val relationships = mutableMapOf<String, Relationship>()
        val immutableFields = mutableListOf<ImmutableField>()
        for (attribute in entities.metamodel.entity(type).singularAttributes) {
            val member = attribute.javaMember as? AccessibleObject ?: continue
            val joinColumns = member.getAnnotationsByType(JoinColumn::class.java)
            val writable = !attribute.isId && member.getAnnotation(Column::class.java)?.updatable != false &&
                joinColumns.all { it.updatable }
            if (!writable) {
                member.trySetAccessible()
                immutableFields += ImmutableField(attribute.name, member, attribute.isAssociation)
            }

            if (attribute.persistentAttributeType !in setOf(MANY_TO_ONE, ONE_TO_ONE)) continue
            if (!member.getAnnotation(OneToOne::class.java)?.mappedBy.isNullOrEmpty() ||
                member.isAnnotationPresent(JoinTable::class.java)) continue
            val input = inputFields[attribute.name] ?: continue
            val target = mappings.getMetadataFor(attribute.javaType)
                ?.takeIf { it.isExported && rest.isLookupType(attribute.javaType) } ?: continue
            if (joinColumns.any { !it.insertable }) continue
            val required = !attribute.isOptional || joinColumns.any { !it.nullable } ||
                constraints.getConstraintsForProperty(attribute.name)?.constraintDescriptors.orEmpty()
                    .any { it.annotation is NotNull }

            relationships[input] = Relationship(
                resource = target.path.toString().trim('/'),
                valueField = listOf("${input}Id", input).firstOrNull(outputFields::contains),
                create = Create(required),
                edit = Edit(writable),
            )
        }
        mapping.path.toString().trim('/') to Resource(
            type, Schema(relationships, requiresNanoId = repositories.publicIdProperty(type) == null), immutableFields,
        )
    }
    private val resourcesByType = resources.values.associateBy(Resource::type)

    internal fun forPath(path: String): Resource? = resources[path]
    internal fun forType(type: Class<*>): Resource? = resourcesByType[type]
}
