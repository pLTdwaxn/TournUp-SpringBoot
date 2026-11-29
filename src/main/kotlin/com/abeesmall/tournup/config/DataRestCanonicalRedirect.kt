package com.abeesmall.tournup.config

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.servlet.HandlerMapping
import org.springframework.web.util.UriUtils

internal class DataRestCanonicalRedirect(val location: URI) : RuntimeException()

/** Runs during the existing tenant-scoped item lookup, before Spring Data REST builds a read response. */
internal fun redirectStaleItemRead(basePath: String, locator: String, canonicalLocator: () -> String) {
    val request = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request ?: return
    if (request.method != "GET" && request.method != "HEAD") return
    if (request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) != "$basePath/{repository}/{id}") return
    val variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) as? Map<*, *> ?: return
    if (variables["id"] != locator) return
    val repository = variables["repository"] as? String ?: return

    val canonical = canonicalLocator()
    if (locator == canonical) return
    val location = buildString {
        append(request.contextPath).append(basePath)
        append('/').append(UriUtils.encodePathSegment(repository, UTF_8))
        append('/').append(UriUtils.encodePathSegment(canonical, UTF_8))
        request.queryString?.let { append('?').append(it) }
    }
    throw DataRestCanonicalRedirect(URI.create(location))
}
