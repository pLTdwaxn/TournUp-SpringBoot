package com.abeesmall.tournup

import com.abeesmall.tournup.config.SportCatalogue
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration

@SpringBootApplication(
    exclude = [UserDetailsServiceAutoConfiguration::class],
)
@EnableConfigurationProperties(SportCatalogue::class)
class TournUpSpringBootApplication

fun main(args: Array<String>) {
    runApplication<TournUpSpringBootApplication>(*args)
}
