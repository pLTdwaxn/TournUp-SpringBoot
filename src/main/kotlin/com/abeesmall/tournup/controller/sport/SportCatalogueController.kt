package com.abeesmall.tournup.controller.sport

import com.abeesmall.tournup.config.SportCatalogue
import org.springframework.data.rest.webmvc.BasePathAwareController
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping

@BasePathAwareController
class SportCatalogueController(private val sports: SportCatalogue) {
    @GetMapping("/sport-catalogue")
    fun catalogue(): ResponseEntity<List<SportCatalogue.Entry>> =
        ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(sports.entries)
}
