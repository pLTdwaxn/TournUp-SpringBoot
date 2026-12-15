package com.abeesmall.tournup.config

import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.PersistenceUnitUtil
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType
import jakarta.persistence.metamodel.EntityType
import jakarta.persistence.metamodel.Metamodel
import jakarta.persistence.metamodel.SingularAttribute
import jakarta.validation.Validation
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito.any
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when` as whenever
import org.springframework.beans.factory.ObjectProvider
import org.springframework.data.repository.support.RepositoryInvoker
import org.springframework.data.repository.support.RepositoryInvokerFactory
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.data.repository.support.Repositories
import org.springframework.data.rest.core.Path
import org.springframework.data.rest.core.config.RepositoryRestConfiguration
import org.springframework.data.rest.core.mapping.ResourceMappings
import org.springframework.data.rest.core.mapping.ResourceMetadata
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.util.ServletRequestPathUtils
import tools.jackson.databind.json.JsonMapper

class DataRestWritesTests {
    private val beans = DefaultListableBeanFactory()
    private val entities = mock(EntityManagerFactory::class.java)
    private val mappings = mock(ResourceMappings::class.java)
    private val metadata = mock(ResourceMetadata::class.java)
    private val rest = mock(RepositoryRestConfiguration::class.java)
    private val invokers = mock(RepositoryInvokerFactory::class.java)
    private val invoker = mock(RepositoryInvoker::class.java)
    private val original = ExampleResource().apply { parent = ExampleParent(); compositeParent = ExampleParent() }
    private lateinit var resources: DataRestResourceMetadata
    private lateinit var writes: DataRestWrites

    @BeforeEach
    @Suppress("UNCHECKED_CAST")
    fun setup() {
        beans.addRepository(ExampleRepository::class.java, ExampleResource::class.java)
        beans.registerSingleton("repositories", Repositories(beans))
        beans.registerSingleton("invokers", invokers)
        whenever(mappings.iterator()).thenAnswer { listOf(metadata).iterator() }
        whenever(metadata.isExported).thenReturn(true)
        whenever(metadata.path).thenReturn(Path("examples"))
        whenever(metadata.domainType).thenReturn(ExampleResource::class.java)
        val parents = mock(ResourceMetadata::class.java)
        whenever(parents.isExported).thenReturn(true)
        whenever(parents.path).thenReturn(Path("parents"))
        whenever(mappings.getMetadataFor(ExampleParent::class.java)).thenReturn(parents)
        whenever(rest.isLookupType(ExampleParent::class.java)).thenReturn(true)
        whenever(invokers.getInvokerFor(ExampleResource::class.java)).thenReturn(invoker)
        whenever(invoker.invokeFindById<Any>("example-BCDF")).thenReturn(Optional.of(original))
        val metamodel = mock(Metamodel::class.java)
        val entityType = mock(EntityType::class.java) as EntityType<ExampleResource>
        whenever(entities.metamodel).thenReturn(metamodel)
        whenever(metamodel.entity(ExampleResource::class.java)).thenReturn(entityType)
        val associations = setOf("parent", "compositeParent", "movableParent")
        val attributes = (listOf("internalId", "nanoId", "name", "slug") + associations).map { name ->
            (mock(SingularAttribute::class.java) as SingularAttribute<ExampleResource, Any>).apply {
                whenever(this.name).thenReturn(name)
                whenever(javaMember).thenReturn(ExampleResource::class.java.getDeclaredField(name))
                whenever(isId).thenReturn(name == "internalId")
                whenever(isAssociation).thenReturn(name in associations)
                whenever(persistentAttributeType).thenReturn(
                    if (name in associations) PersistentAttributeType.MANY_TO_ONE else PersistentAttributeType.BASIC,
                )
                if (name in associations) {
                    whenever(javaType).thenReturn(ExampleParent::class.java as Class<Any>)
                    whenever(isOptional).thenReturn(true)
                }
            }
        }.toSet()
        whenever(entityType.singularAttributes).thenReturn(attributes)
        val persistence = mock(PersistenceUnitUtil::class.java)
        whenever(entities.persistenceUnitUtil).thenReturn(persistence)
        doAnswer { (it.arguments[0] as ExampleParent).id }.`when`(persistence).getIdentifier(any())
        loadMetadata()
        writes = DataRestWrites(
            entities,
            object : ObjectProvider<DataRestResourceMetadata> {
                override fun getObject(): DataRestResourceMetadata = resources
            },
            beans.getBeanProvider(Repositories::class.java),
            beans.getBeanProvider(RepositoryInvokerFactory::class.java),
        )
    }

    private fun loadMetadata() {
        Validation.buildDefaultValidatorFactory().use { factory ->
            resources = DataRestResourceMetadata(
                entities, mappings, rest, JsonMapper.builder().build(), factory.validator, beans.getBean(Repositories::class.java),
            )
        }
        clearInvocations(entities)
    }

    @AfterEach
    fun clearRequest() = RequestContextHolder.resetRequestAttributes()

    private fun snapshot(method: String = "PATCH", uri: String = "/api/data/examples/example-BCDF"): MockHttpServletRequest {
        val request = MockHttpServletRequest(method, uri)
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        assertTrue(writes.preHandle(request, MockHttpServletResponse(), Any()))
        return request
    }

    @ParameterizedTest
    @ValueSource(strings = ["PUT", "PATCH"])
    fun `immutable values are captured before the same entity instance is modified`(method: String) {
        snapshot(method)
        original.nanoId = "GHJK"
        original.parent = ExampleParent()
        val errors = assertFailsWith<DataRestFieldException> { writes.checkImmutableFields(original) }.errors
        assertEquals(setOf("nanoId", "parent"), errors.keys)
        assertTrue(errors.values.all { it == listOf("Cannot be changed after creation") })
    }

    @Test
    fun `mutable fields can change and reloaded parents are compared by identity`() {
        snapshot()
        original.name = "Renamed"
        original.slug = "renamed"
        original.parent = original.parent!!.copy(slug = "renamed-parent")
        original.compositeParent = original.compositeParent!!.copy()
        writes.checkImmutableFields(original)
    }

    @Test
    fun `a required parent with an updatable join is advertised as editable and can change`() {
        val schema = assertNotNull(DataRestWriteSchema(resources).schema("examples").body)
        assertTrue(schema.relationships.getValue("movableParent").create.required)
        assertTrue(schema.relationships.getValue("movableParent").edit.writable)
        assertFalse(schema.relationships.getValue("parent").edit.writable)
        original.movableParent = ExampleParent()
        snapshot()
        original.movableParent = ExampleParent()
        writes.checkImmutableFields(original)
        original.parent = ExampleParent()
        assertEquals(setOf("parent"), assertFailsWith<DataRestFieldException> { writes.checkImmutableFields(original) }.errors.keys)
        verify(entities, never()).metamodel
    }

    @Test
    fun `primary keys composite joins and clearing an immutable parent are rejected`() {
        snapshot()
        original.internalId = java.util.UUID.randomUUID()
        original.compositeParent = ExampleParent()
        original.parent = null
        assertEquals(setOf("internalId", "compositeParent", "parent"),
            assertFailsWith<DataRestFieldException> { writes.checkImmutableFields(original) }.errors.keys)
    }

    @Test
    fun `snapshots do not leak between requests or apply to unrelated objects`() {
        snapshot()
        writes.checkImmutableFields(Any())
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(MockHttpServletRequest()))
        original.nanoId = "GHJK"
        writes.checkImmutableFields(original)
        RequestContextHolder.resetRequestAttributes()
        writes.checkImmutableFields(original)
    }

    @Test
    fun `non item requests are left to their normal handler`() {
        for ((method, uri) in listOf("GET" to "/api/data/examples/example-BCDF",
            "POST" to "/api/data/examples", "PATCH" to "/api/data/examples",
            "PUT" to "/api/data/examples/example-BCDF/parent", "PATCH" to "/api/data/examples/search/by-parent")) {
            snapshot(method, uri)
        }
        verifyNoInteractions(invokers, entities)
    }

    @Test
    fun `private resources and missing records are not snapshotted`() {
        whenever(metadata.isExported).thenReturn(false)
        loadMetadata()
        snapshot()
        verifyNoInteractions(invokers, entities)
        whenever(metadata.isExported).thenReturn(true)
        loadMetadata()
        whenever(invoker.invokeFindById<Any>("example-BCDF")).thenReturn(Optional.empty())
        snapshot()
        original.nanoId = "GHJK"
        writes.checkImmutableFields(original)
        verifyNoInteractions(entities)
    }

    @Test
    fun `servlet context paths are removed before resource lookup`() {
        val request = MockHttpServletRequest("PUT", "/backend/api/data/examples/example-BCDF").apply { contextPath = "/backend" }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        writes.preHandle(request, MockHttpServletResponse(), Any())
        original.nanoId = "GHJK"
        assertFailsWith<DataRestFieldException> { writes.checkImmutableFields(original) }
    }

    @Test
    fun `mapped interceptor covers repository handler mappings without affecting legacy URLs`() {
        val mapped = writes.dataRestImmutableFieldsInterceptor()
        fun matches(uri: String): Boolean {
            val request = MockHttpServletRequest("PATCH", uri)
            ServletRequestPathUtils.parseAndCache(request)
            return mapped.matches(request)
        }
        assertTrue(matches("/api/data/examples/example-BCDF"))
        assertFalse(matches("/api/tournaments/example-BCDF/"))
        val request = MockHttpServletRequest("PATCH", "/api/data/examples/example-BCDF")
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        mapped.interceptor.preHandle(request, MockHttpServletResponse(), Any())
        original.nanoId = "GHJK"
        assertFailsWith<DataRestFieldException> { writes.checkImmutableFields(original) }
    }
}
