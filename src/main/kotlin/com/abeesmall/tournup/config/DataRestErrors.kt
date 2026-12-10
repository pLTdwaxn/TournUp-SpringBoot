package com.abeesmall.tournup.config

import com.abeesmall.tournup.controller.club.RegionalSettingsController
import com.abeesmall.tournup.controller.season.SeasonEnrolmentController
import com.abeesmall.tournup.controller.sport.ClubSportSettingsController
import jakarta.validation.ConstraintViolationException
import java.sql.SQLException
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.transaction.TransactionSystemException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.server.ResponseStatusException

class DataRestFieldException(val errors: Map<String, List<String>>) : RuntimeException("Invalid resource input")

/** Translate resource write errors into API problem details. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(
    basePackages = ["org.springframework.data.rest.webmvc"],
    assignableTypes = [ClubSportSettingsController::class, RegionalSettingsController::class, SeasonEnrolmentController::class],
)
class DataRestErrors {
    @ExceptionHandler(DataRestCanonicalRedirect::class)
    internal fun canonicalRedirect(redirect: DataRestCanonicalRedirect): ResponseEntity<Void> =
        ResponseEntity.status(HttpStatus.MOVED_PERMANENTLY).location(redirect.location)
            .cacheControl(CacheControl.noStore()).build()

    @ExceptionHandler(
        DataRestFieldException::class, ConstraintViolationException::class,
        DataIntegrityViolationException::class, TransactionSystemException::class,
        HttpMessageNotReadableException::class, ResponseStatusException::class,
    )
    fun writeFailure(exception: Exception): ProblemDetail {
        val causes = generateSequence<Throwable>(exception) { it.cause }.toList()
        causes.filterIsInstance<DataRestFieldException>().firstOrNull()?.let {
            return invalid(it.errors)
        }
        causes.filterIsInstance<ResponseStatusException>().firstOrNull()?.let {
            return ProblemDetail.forStatusAndDetail(it.statusCode, it.reason ?: "Request failed")
        }
        causes.filterIsInstance<ConstraintViolationException>().firstOrNull()?.let {
            return invalid(it.constraintViolations.groupBy { violation -> violation.propertyPath.toString() }
                .mapValues { (_, violations) -> violations.map { violation -> violation.message }.distinct() })
        }
        val sqlState = causes.filterIsInstance<SQLException>().firstOrNull()?.sqlState
        if (sqlState == "23505") {
            val constraint = causes.filterIsInstance<org.hibernate.exception.ConstraintViolationException>()
                .firstOrNull()?.constraintName.orEmpty()
            val (field, message) = when {
                constraint == "tournaments_slug_unique" -> "slug" to "A tournament with this slug already exists"
                constraint == "players_username_key" -> "username" to "A player with this username already exists"
                constraint == "sports_code_key" -> "code" to "This sport is already set up for the club"
                constraint == "seasons_tournament_name_unique" ->
                    "name" to "A season with this name already exists in this tournament"
                constraint.contains("nano_id") -> "nanoId" to "NanoID is already in use. Try again with a new NanoID."
                else -> "resource" to "A unique value is already in use"
            }
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, message).apply {
                setProperty("errors", mapOf(field to listOf(message)))
            }
        }
        if (sqlState == "23503") return ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT, "The operation conflicts with an existing relationship",
        )
        if (exception is HttpMessageNotReadableException || sqlState in setOf("23502", "23514")) {
            return invalid(mapOf("request" to listOf("Missing or invalid field values")))
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to write resource")
    }

    private fun invalid(errors: Map<String, List<String>>) =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid resource input").apply {
            setProperty("errors", errors)
        }
}
