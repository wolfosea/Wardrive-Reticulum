package net.reticulum.wardrive.data.model

data class LocationPoint(
    val lat: Double,
    val lon: Double,
    val timestamp: Long = System.currentTimeMillis(),
)
