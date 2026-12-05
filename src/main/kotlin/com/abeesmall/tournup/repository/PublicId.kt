package com.abeesmall.tournup.repository

/** Use this property directly as the public ID and look it up with findBy<Property>. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class PublicId(val value: String)
