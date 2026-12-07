package com.abeesmall.tournup.repository

/** Add this repository to Club Settings discovery. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class ClubSetting(val cataloguePath: String = "", val settingsPath: String = "")
