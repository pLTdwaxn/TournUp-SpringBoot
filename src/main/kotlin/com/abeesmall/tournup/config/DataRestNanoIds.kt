package com.abeesmall.tournup.config

import com.abeesmall.tournup.model.ResourceIdentifiers
import org.springframework.data.rest.webmvc.BasePathAwareController
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping

@BasePathAwareController
class DataRestNanoIds {
    data class Candidate(val nanoId: String)

    @PostMapping("/nano-id")
    fun issue(): ResponseEntity<Candidate> = ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noStore())
        .body(Candidate(ResourceIdentifiers.nanoId()))
}
