package com.abeesmall.tournup.model.club

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "club_preferences")
class ClubPreferences(
    @Id @Column(updatable = false) val id: Boolean,
    @Column(nullable = false, length = 255) var locale: String,
    @Column(name = "time_zone", nullable = false, length = 255) var timeZone: String,
)
