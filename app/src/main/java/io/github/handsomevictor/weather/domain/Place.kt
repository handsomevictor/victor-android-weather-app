package io.github.handsomevictor.weather.domain

import io.github.handsomevictor.weather.core.GridPoint

/** A place of the user. The current location is one of them and is always the first. */
data class Place(
    val id: Long,
    val isCurrentLocation: Boolean,
    /** Empty when the name of the current location is not known. */
    val name: String,
    val region: String?,
    val country: String?,
    val countryCode: String?,
    val timezone: String,
    val point: GridPoint,
)

/** The [key] of the place where the phone is, also before it is found. The ids of places in the database begin with 1. */
const val HERE = 0L

/** What belongs to one place and is not in the database, its page for example, belongs to this number. */
val Place?.key: Long get() = if (this == null || isCurrentLocation) HERE else id
