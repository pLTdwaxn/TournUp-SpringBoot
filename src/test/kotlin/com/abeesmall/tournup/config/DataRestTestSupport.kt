package com.abeesmall.tournup.config

import jakarta.persistence.Column
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinColumns
import java.util.Optional
import java.util.UUID
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever
import org.springframework.beans.factory.FactoryBean
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.data.repository.Repository
import org.springframework.data.repository.NoRepositoryBean
import org.springframework.data.repository.core.RepositoryInformation
import org.springframework.data.repository.core.support.RepositoryFactoryInformation
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.config.EnumTranslationConfiguration
import org.springframework.data.rest.core.config.MetadataConfiguration
import org.springframework.data.rest.core.config.ProjectionDefinitionConfiguration
import org.springframework.data.rest.core.config.RepositoryRestConfiguration

// Deliberately not JPA entities: these fixtures must not enter application entity scanning.
open class ExampleResource {
    @field:Id
    open var internalId: UUID = UUID.randomUUID()
    @field:Column(updatable = false)
    open var nanoId: String = "BCDF"
    open var slug: String = "example"
    open var name: String = "Example"
    @field:JoinColumn(updatable = false)
    open var parent: ExampleParent? = null
    @field:JoinColumns(JoinColumn(name = "parent_code", updatable = false), JoinColumn(name = "parent_region"))
    open var compositeParent: ExampleParent? = null
    @field:JoinColumn(nullable = false)
    open var movableParent: ExampleParent? = null
}

data class ExampleParent(val id: UUID = UUID.randomUUID(), val slug: String = "parent")

@RepositoryRestResource(path = "examples")
@NoRepositoryBean
interface ExampleRepository : Repository<ExampleResource, UUID> {
    fun findByNanoId(nanoId: String): ExampleResource?
}

@NoRepositoryBean
interface PrivateExampleRepository : Repository<ExampleResource, UUID> {
    fun findByNanoId(nanoId: String): Optional<ExampleResource>
}

/** Supplies real Spring repository discovery with a mock backend, without JPA or a database. */
@Suppress("UNCHECKED_CAST")
internal fun <T : Any> DefaultListableBeanFactory.addRepository(type: Class<T>, domain: Class<*>): T {
    val repository = mock(type)
    val information = mock(RepositoryInformation::class.java)
    whenever(information.domainType).thenReturn(domain)
    whenever(information.repositoryInterface).thenReturn(type)
    whenever(information.alternativeDomainTypes).thenReturn(emptySet())
    val factory = mock(RepositoryFactoryInformation::class.java) as RepositoryFactoryInformation<Any, UUID>
    whenever(factory.repositoryInformation).thenReturn(information)
    registerSingleton(type.simpleName, object : FactoryBean<T>, RepositoryFactoryInformation<Any, UUID> by factory {
        override fun getObject(): T = repository
        override fun getObjectType(): Class<T> = type
        override fun isSingleton(): Boolean = true
    })
    return repository
}

internal fun restConfiguration() = RepositoryRestConfiguration(
    ProjectionDefinitionConfiguration(), MetadataConfiguration(), mock(EnumTranslationConfiguration::class.java),
)
