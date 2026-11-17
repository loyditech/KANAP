package com.example.kanap

import java.util.Locale

/** Validated coordinates for shared catalog locations and manually positioned stall pins. */
internal data class StallLocation(val latitude: Double, val longitude: Double) {
    init {
        require(latitude.isFinite() && latitude in -85.0..85.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
    }
    fun coordinateText(): String = String.format(Locale.US, "%.6f,%.6f", latitude, longitude)
}

internal fun parseStallLocation(latitude: String, longitude: String): StallLocation? {
    val lat = latitude.trim().toDoubleOrNull() ?: return null
    val lon = longitude.trim().toDoubleOrNull() ?: return null
    return runCatching { StallLocation(lat, lon) }.getOrNull()
}
