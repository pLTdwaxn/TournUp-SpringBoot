package com.abeesmall.tournup.config

import com.abeesmall.tournup.validation.ResourceName
import com.abeesmall.tournup.validation.ResourceSlug
import jakarta.validation.ConstraintViolationException
import jakarta.validation.Validation
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.http.MockHttpInputMessage
import org.springframework.transaction.TransactionSystemException
import org.springframework.web.server.ResponseStatusException

class DataRestErrorsTests {
    private val advice = DataRestErrors()

    @Test
    fun `immutable field errors survive transaction wrapping`() {
        val errors = mapOf("parent" to listOf("Cannot be changed after creation"))
        val problem = advice.writeFailure(TransactionSystemException("commit failed", DataRestFieldException(errors)))
        assertEquals(400, problem.status)
        assertEquals(errors, problem.properties?.get("errors"))
    }

    @Test
    fun `real validation violations become field errors through transaction wrapping`() {
        Validation.buildDefaultValidatorFactory().use { factory ->
            val violations = factory.validator.validate(InvalidInput("", "Invalid_Slug"))
            val problem = advice.writeFailure(TransactionSystemException("commit failed", ConstraintViolationException(violations)))
            assertEquals(400, problem.status)
            assertEquals(mapOf("name" to listOf("Name is required"),
                "slug" to listOf("Use lowercase letters and digits separated by single hyphens")), problem.properties?.get("errors"))
        }
    }

    @Test
    fun `missing references preserve 404 through JSON binding failures`() {
        val problem = advice.writeFailure(HttpMessageNotReadableException("Cannot bind parent",
            ResponseStatusException(HttpStatus.NOT_FOUND, "Parent not found"), MockHttpInputMessage(byteArrayOf())))
        assertEquals(404, problem.status)
        assertEquals("Parent not found", problem.detail)
    }

    @Test
    fun `NanoID collisions produce a retryable field conflict without database details`() {
        val sql = SQLException("secret SQL and duplicate values", "23505")
        val constraint = org.hibernate.exception.ConstraintViolationException("insert failed", sql, "examples_nano_id_key")
        val problem = advice.writeFailure(DataIntegrityViolationException("insert failed", constraint))
        assertEquals(409, problem.status)
        assertEquals(mapOf("nanoId" to listOf("NanoID is already in use. Try again with a new NanoID.")),
            problem.properties?.get("errors"))
        assertSanitized(problem)
    }

    @Test
    fun `other unique constraints remain generic conflicts`() {
        val problem = advice.writeFailure(DataIntegrityViolationException("secret SQL", SQLException("secret SQL", "23505")))
        assertEquals(409, problem.status)
        assertEquals(mapOf("resource" to listOf("A unique value is already in use")), problem.properties?.get("errors"))
        assertSanitized(problem)
    }

    @Test
    fun `foreign key violations return a relationship conflict`() {
        val problem = advice.writeFailure(DataIntegrityViolationException("secret SQL", SQLException("secret SQL", "23503")))
        assertEquals(409, problem.status)
        assertEquals("The operation conflicts with an existing relationship", problem.detail)
        assertSanitized(problem)
    }

    @ParameterizedTest
    @ValueSource(strings = ["23502", "23514"])
    fun `database null and check violations return invalid input`(state: String) {
        val problem = advice.writeFailure(DataIntegrityViolationException("secret SQL", SQLException("secret SQL", state)))
        assertEquals(400, problem.status)
        assertEquals(mapOf("request" to listOf("Missing or invalid field values")), problem.properties?.get("errors"))
        assertSanitized(problem)
    }

    @Test
    fun `malformed JSON returns bad input and unexpected transaction failures stay server errors`() {
        assertEquals(400, advice.writeFailure(HttpMessageNotReadableException("secret SQL", MockHttpInputMessage(byteArrayOf()))).status)
        val problem = advice.writeFailure(TransactionSystemException("secret SQL", SQLException("secret SQL", "08006")))
        assertEquals(500, problem.status)
        assertEquals("Unable to write resource", problem.detail)
        assertSanitized(problem)
    }

    private fun assertSanitized(problem: ProblemDetail) {
        assertFalse(problem.toString().contains("secret SQL"))
    }

    private data class InvalidInput(@field:ResourceName val name: String, @field:ResourceSlug val slug: String)
}
