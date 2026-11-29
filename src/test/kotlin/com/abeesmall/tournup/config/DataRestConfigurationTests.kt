package com.abeesmall.tournup.config

import jakarta.persistence.Column
import java.util.Optional
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when` as whenever
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.data.annotation.Id
import org.springframework.data.core.TypeInformation
import org.springframework.data.mapping.Association
import org.springframework.data.mapping.PersistentEntity
import org.springframework.data.mapping.model.AnnotationBasedPersistentProperty
import org.springframework.data.mapping.model.BasicPersistentEntity
import org.springframework.data.mapping.model.Property
import org.springframework.data.mapping.model.SimpleTypeHolder
import org.springframework.data.repository.Repository
import org.springframework.data.repository.core.support.DefaultRepositoryMetadata
import org.springframework.data.repository.support.Repositories
import org.springframework.data.rest.core.annotation.RepositoryRestResource
import org.springframework.data.rest.core.mapping.HttpMethods
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.data.rest.core.mapping.ResourceMetadata
import org.springframework.data.rest.core.mapping.ResourceType.COLLECTION
import org.springframework.data.rest.core.mapping.ResourceType.ITEM
import org.springframework.data.rest.core.mapping.SupportedHttpMethods
import org.springframework.data.rest.core.support.EntityLookup
import org.springframework.http.HttpMethod
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.config.annotation.CorsRegistry

class DataRestConfigurationTests {
    private val beans = DefaultListableBeanFactory()
    private val config = restConfiguration()

    private fun configure() = DataRestConfiguration(beans).configureRepositoryRestConfiguration(config, CorsRegistry())

    @Suppress("UNCHECKED_CAST")
    private fun lookup(): EntityLookup<ExampleResource> =
        config.getEntityLookups(Repositories(beans)).single() as EntityLookup<ExampleResource>

    @Test
    fun `only opted in repositories are exported and PUT cannot create records`() {
        configure()
        val strategy = config.repositoryDetectionStrategy
        assertTrue(strategy.isExported(DefaultRepositoryMetadata(ExampleRepository::class.java)))
        assertFalse(strategy.isExported(DefaultRepositoryMetadata(PrivateExampleRepository::class.java)))
        assertEquals("/api/data", config.basePath.toString())
        assertFalse(config.exposureConfiguration.allowsPutForCreation(ExampleResource::class.java))
    }

    @Test
    fun `native lookup construction survives Springs null valued startup probe`() {
        val repository = beans.addRepository(ExampleRepository::class.java, ExampleResource::class.java)
        configure()
        val lookup = lookup() // Spring invokes the real converter on its recording proxy here.
        assertEquals(Optional.of("nanoId"), lookup.lookupProperty)
        assertEquals("example-BCDF", lookup.getResourceIdentifier(ExampleResource()))
        verifyNoInteractions(repository)
    }

    @Test
    fun `stale slug resolves by NanoID and each lookup uses the current repository result`() {
        val repository = beans.addRepository(ExampleRepository::class.java, ExampleResource::class.java)
        val first = ExampleResource().apply { slug = "renamed" }
        val second = ExampleResource().apply { slug = "another-context" }
        whenever(repository.findByNanoId("BCDF")).thenReturn(first, second)
        configure()
        val lookup = lookup()
        assertSame(first, lookup.lookupEntity("old-name-BCDF").orElseThrow())
        assertSame(second, lookup.lookupEntity("old-name-BCDF").orElseThrow())
        assertEquals("renamed-BCDF", lookup.getResourceIdentifier(first))
    }

    @Test
    fun `private conventional repositories bind references and unwrap optional results`() {
        val repository = beans.addRepository(PrivateExampleRepository::class.java, ExampleResource::class.java)
        val entity = ExampleResource()
        whenever(repository.findByNanoId("BCDF")).thenReturn(Optional.of(entity))
        configure()
        assertTrue(config.isLookupType(ExampleResource::class.java))
        assertSame(entity, lookup().lookupEntity("example-BCDF").orElseThrow())
        assertFalse(config.repositoryDetectionStrategy.isExported(DefaultRepositoryMetadata(PrivateExampleRepository::class.java)))
    }

    @Test
    fun `invalid locators fail without querying the backend`() {
        val repository = beans.addRepository(ExampleRepository::class.java, ExampleResource::class.java)
        configure()
        val lookup = lookup()
        for (id in listOf("invalid", "example-B0DF", UUID.randomUUID().toString())) {
            assertEquals(404, assertFailsWith<ResponseStatusException> { lookup.lookupEntity(id) }.statusCode.value())
        }
        verifyNoInteractions(repository)
    }

    @Test
    fun `missing nullable or optional results return 404`() {
        beans.addRepository(ExampleRepository::class.java, ExampleResource::class.java)
        configure()
        assertEquals(404, assertFailsWith<ResponseStatusException> {
            lookup().lookupEntity("example-BCDF")
        }.statusCode.value())
        val privateBeans = DefaultListableBeanFactory()
        val privateRepository = privateBeans.addRepository(PrivateExampleRepository::class.java, ExampleResource::class.java)
        whenever(privateRepository.findByNanoId("BCDF")).thenReturn(Optional.empty())
        val privateConfig = restConfiguration()
        DataRestConfiguration(privateBeans).configureRepositoryRestConfiguration(privateConfig, CorsRegistry())
        assertEquals(404, assertFailsWith<ResponseStatusException> {
            privateConfig.getEntityLookups(Repositories(privateBeans)).single().lookupEntity("example-BCDF")
        }.statusCode.value())
    }

    @Test
    fun `backend failures propagate without a reflection wrapper`() {
        val repository = beans.addRepository(ExampleRepository::class.java, ExampleResource::class.java)
        val failure = DataAccessResourceFailureException("backend unavailable")
        whenever(repository.findByNanoId("BCDF")).thenThrow(failure)
        configure()
        assertSame(failure, assertFailsWith<DataAccessResourceFailureException> { lookup().lookupEntity("example-BCDF") })
    }

    @Test
    fun `missing finder fails configuration and internal non web repositories are ignored`() {
        beans.addRepository(MissingFinderRepository::class.java, ExampleResource::class.java)
        assertTrue(assertFailsWith<IllegalStateException> { configure() }.message.orEmpty().contains("findByNanoId"))
        val internalBeans = DefaultListableBeanFactory()
        internalBeans.addRepository(InternalRepository::class.java, InternalRecord::class.java)
        val internalConfig = restConfiguration()
        DataRestConfiguration(internalBeans).configureRepositoryRestConfiguration(internalConfig, CorsRegistry())
        assertTrue(internalConfig.getEntityLookups(Repositories(internalBeans)).isEmpty())
    }

    @Test
    fun `startup rejects an immutable NanoID on a resource exposing create`() {
        val error = assertFailsWith<IllegalStateException> { validateWriteIds(ReadOnlyNanoId::class.java, collection = HttpMethod.POST) }
        val message = error.message.orEmpty()
        assertTrue(message.contains(ReadOnlyNanoId::class.java.name))
        assertTrue(message.contains("protected setter"))
    }

    @Test
    fun `startup accepts a protected setter and allows an immutable NanoID on read only or private resources`() {
        validateWriteIds(InsertableNanoId::class.java, collection = HttpMethod.POST)
        validateWriteIds(ReadOnlyNanoId::class.java, collection = HttpMethod.GET)
        validateWriteIds(ReadOnlyNanoId::class.java, collection = HttpMethod.POST, exported = false)
    }

    @Test
    fun `startup rejects a NanoID excluded from database inserts`() {
        assertFailsWith<IllegalStateException> { validateWriteIds(NonInsertableNanoId::class.java, collection = HttpMethod.POST) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["PUT", "PATCH"])
    fun `startup rejects a body val primary key on a resource exposing updates`(method: String) {
        val error = assertFailsWith<IllegalStateException> {
            validateWriteIds(UnrestorableId::class.java, item = HttpMethod.valueOf(method))
        }
        assertTrue(error.message.orEmpty().contains("${UnrestorableId::class.java.name}.storageKey"))
        assertTrue(error.message.orEmpty().contains("protected setter"))
    }

    @Test
    fun `startup accepts restorable primary keys and skips read only and private resources`() {
        validateWriteIds(MutableInternalId::class.java, item = HttpMethod.PUT)
        validateWriteIds(ConstructorInternalId::class.java, item = HttpMethod.PATCH)
        validateWriteIds(UnrestorableId::class.java, item = HttpMethod.GET)
        validateWriteIds(UnrestorableId::class.java, item = HttpMethod.PATCH, exported = false)
    }

    @Test
    fun `startup reports a missing mapped primary key on a resource exposing updates`() {
        val error = assertFailsWith<IllegalStateException> {
            validateWriteIds(InsertableNanoId::class.java, item = HttpMethod.PUT)
        }
        assertEquals("${InsertableNanoId::class.java.name} exposes PUT or PATCH and needs a mapped primary key.", error.message)
    }

    private fun <T : Any> validateWriteIds(
        type: Class<T>,
        collection: HttpMethod? = null,
        item: HttpMethod? = null,
        exported: Boolean = true,
    ) {
        val methods = mock(SupportedHttpMethods::class.java)
        whenever(methods.getMethodsFor(COLLECTION)).thenReturn(HttpMethods.of(listOfNotNull(collection)))
        whenever(methods.getMethodsFor(ITEM)).thenReturn(HttpMethods.of(listOfNotNull(item)))
        val resource = mock(ResourceMetadata::class.java)
        whenever(resource.supportedHttpMethods).thenReturn(methods)
        whenever(resource.isExported).thenReturn(exported)
        whenever(resource.domainType).thenReturn(type)
        val mappings = mock(ResourceMappings::class.java)
        whenever(mappings.iterator()).thenAnswer { listOf(resource).iterator() }
        val info = TypeInformation.of(type)
        val entity = BasicPersistentEntity<T, TestPersistentProperty>(info)
        for (field in type.declaredFields) {
            entity.addPersistentProperty(TestPersistentProperty(Property.of(info, field), entity))
        }
        val repositories = mock(Repositories::class.java)
        whenever(repositories.getPersistentEntity(type)).thenReturn(entity)
        val startupBeans = DefaultListableBeanFactory()
        startupBeans.registerSingleton("mappings", mappings)
        startupBeans.registerSingleton("repositories", repositories)

        DataRestConfiguration(startupBeans).validateWriteIdentifiers(
            startupBeans.getBeanProvider(ResourceMappings::class.java),
            startupBeans.getBeanProvider(Repositories::class.java),
        ).afterSingletonsInstantiated()
    }

    private class TestPersistentProperty(property: Property, owner: PersistentEntity<*, TestPersistentProperty>) :
        AnnotationBasedPersistentProperty<TestPersistentProperty>(property, owner, SimpleTypeHolder.DEFAULT) {
        override fun createAssociation() = Association(this, null)
    }

    private class ReadOnlyNanoId(val nanoId: String = "BCDF")

    private class InsertableNanoId {
        @field:Column(updatable = false)
        var nanoId: String = "BCDF"
            protected set
    }

    private class NonInsertableNanoId {
        @field:Column(insertable = false)
        var nanoId: String = "BCDF"
    }

    private class UnrestorableId {
        @field:Id
        val storageKey: UUID = UUID.randomUUID()
    }

    private class MutableInternalId {
        @field:Id
        var internalId: UUID = UUID.randomUUID()
            protected set
    }

    private class ConstructorInternalId(@field:Id val id: UUID)

    @RepositoryRestResource
    interface MissingFinderRepository : Repository<ExampleResource, UUID>
    class InternalRecord
    interface InternalRepository : Repository<InternalRecord, UUID>
}
