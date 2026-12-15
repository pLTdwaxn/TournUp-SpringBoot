package com.abeesmall.tournup.config

import com.abeesmall.tournup.config.DataRestResourceMetadata.Schema
import org.springframework.data.rest.webmvc.BasePathAwareController
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.server.ResponseStatusException

/** Describes writable public parent references on exported repositories. */
@BasePathAwareController
class DataRestWriteSchema(private val metadata: DataRestResourceMetadata) {
    @GetMapping("/write-schema/{resource}")
    fun schema(@PathVariable resource: String): ResponseEntity<Schema> {
        val schema = metadata.forPath(resource)?.schema
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(schema)
    }
}
