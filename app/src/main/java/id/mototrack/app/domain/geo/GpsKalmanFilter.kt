package id.mototrack.app.domain.geo

import kotlin.math.max

data class FilteredGpsSample(
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Float,
    val bearing: Float,
    val accuracyMeters: Float,
    val timestampMillis: Long,
    val distanceFromPreviousMeters: Double
)

/**
 * Lightweight 2D variance-weighted Kalman-style GPS filter tuned for motorcycle telemetry.
 * Rejects coarse GPS fixes, suppresses stationary jitter, and rejects unrealistic teleport spikes.
 */
class GpsKalmanFilter(
    private val processNoiseMetersPerSec: Float = 3.0f,
    private val maxAccuracyMeters: Float = 45f,
    private val maxReasonableSpeedKmh: Float = 185f
) {
    private var variance: Double = -1.0
    private var filteredLat: Double = 0.0
    private var filteredLon: Double = 0.0
    private var lastTimestampMillis: Long = 0L
    private var lastBearing: Float = 0f
    private var lastSpeedKmh: Float = 0f

    fun reset() {
        variance = -1.0
        filteredLat = 0.0
        filteredLon = 0.0
        lastTimestampMillis = 0L
        lastBearing = 0f
        lastSpeedKmh = 0f
    }

    fun processSample(
        lat: Double,
        lon: Double,
        accuracyMeters: Float,
        rawSpeedMps: Float?,
        hasSpeed: Boolean,
        bearing: Float?,
        timestampMillis: Long
    ): FilteredGpsSample? {
        val safeAccuracy = accuracyMeters.coerceAtLeast(3f)

        if (variance < 0.0) {
            if (safeAccuracy > 80f) return null
            filteredLat = lat
            filteredLon = lon
            variance = (safeAccuracy * safeAccuracy).toDouble()
            lastTimestampMillis = timestampMillis
            val initSpeed = if (hasSpeed && rawSpeedMps != null) {
                (rawSpeedMps * 3.6f).coerceIn(0f, maxReasonableSpeedKmh)
            } else {
                0f
            }
            lastSpeedKmh = if (initSpeed < 2.0f) 0f else initSpeed
            lastBearing = bearing?.let { normalizeBearing(it) } ?: 0f
            return FilteredGpsSample(
                latitude = filteredLat,
                longitude = filteredLon,
                speedKmh = lastSpeedKmh,
                bearing = lastBearing,
                accuracyMeters = safeAccuracy,
                timestampMillis = timestampMillis,
                distanceFromPreviousMeters = 0.0
            )
        }

        if (safeAccuracy > maxAccuracyMeters) return null

        val dtMs = timestampMillis - lastTimestampMillis
        if (dtMs <= 0L) return null
        val dtSec = dtMs / 1000.0

        val rawDistance = GeoMath.haversineMeters(filteredLat, filteredLon, lat, lon)
        val impliedSpeedKmh = ((rawDistance / dtSec) * 3.6).toFloat()
        if (impliedSpeedKmh > maxReasonableSpeedKmh && rawDistance > 30.0) {
            // Reject GPS teleport glitch
            return null
        }

        // Prediction step
        variance += dtSec * processNoiseMetersPerSec * processNoiseMetersPerSec
        val measurementVariance = (safeAccuracy * safeAccuracy).toDouble()
        val kalmanGain = variance / (variance + measurementVariance)

        val prevLat = filteredLat
        val prevLon = filteredLon

        filteredLat += kalmanGain * (lat - filteredLat)
        filteredLon += kalmanGain * (lon - filteredLon)
        variance = (1.0 - kalmanGain) * variance

        val stepDist = GeoMath.haversineMeters(prevLat, prevLon, filteredLat, filteredLon)
        val derivedSpeedKmh = ((stepDist / dtSec) * 3.6).toFloat()

        val sensorSpeedKmh = if (hasSpeed && rawSpeedMps != null && rawSpeedMps >= 0f) {
            (rawSpeedMps * 3.6f).coerceAtMost(maxReasonableSpeedKmh)
        } else {
            null
        }

        var speedKmh = when {
            sensorSpeedKmh != null && sensorSpeedKmh < 2.0f && stepDist < 3.5 -> 0f
            sensorSpeedKmh != null -> sensorSpeedKmh * 0.7f + derivedSpeedKmh.coerceAtMost(maxReasonableSpeedKmh) * 0.3f
            else -> derivedSpeedKmh.coerceAtMost(maxReasonableSpeedKmh)
        }

        // Smooth speed slightly to reduce sudden spikes
        speedKmh = if (speedKmh < 2.0f && stepDist < 3.5) {
            0f
        } else {
            (lastSpeedKmh * 0.25f + speedKmh * 0.75f).coerceIn(0f, maxReasonableSpeedKmh)
        }

        val resolvedBearing = when {
            stepDist >= 3.0 -> GeoMath.bearingDegrees(prevLat, prevLon, filteredLat, filteredLon)
            bearing != null && speedKmh >= 3.0f -> normalizeBearing(bearing)
            else -> lastBearing
        }

        val acceptedStepDistance = if (speedKmh == 0f && stepDist < 3.5) 0.0 else stepDist

        lastTimestampMillis = timestampMillis
        lastBearing = resolvedBearing
        lastSpeedKmh = speedKmh

        return FilteredGpsSample(
            latitude = filteredLat,
            longitude = filteredLon,
            speedKmh = speedKmh,
            bearing = resolvedBearing,
            accuracyMeters = safeAccuracy,
            timestampMillis = timestampMillis,
            distanceFromPreviousMeters = max(0.0, acceptedStepDistance)
        )
    }

    private fun normalizeBearing(deg: Float): Float = ((deg % 360f) + 360f) % 360f
}
