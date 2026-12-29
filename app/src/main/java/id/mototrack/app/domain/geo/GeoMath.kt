package id.mototrack.app.domain.geo

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun haversineMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val sinDLat = sin(dLat / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val a = sinDLat * sinDLat + cos(rLat1) * cos(rLat2) * sinDLon * sinDLon
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_METERS * c
    }

    fun bearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Float {
        if (lat1 == lat2 && lon1 == lon2) return 0f
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val deltaLambda = Math.toRadians(lon2 - lon1)
        val y = sin(deltaLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(deltaLambda)
        val deg = Math.toDegrees(atan2(y, x))
        return ((deg + 360.0) % 360.0).toFloat()
    }

    fun lerp(a: Double, b: Double, t: Double): Double {
        val clamped = t.coerceIn(0.0, 1.0)
        return a + (b - a) * clamped
    }

    fun lerpFloat(a: Float, b: Float, t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        return a + (b - a) * clamped
    }

    fun lerpAngleDegrees(fromDeg: Float, toDeg: Float, t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        val f = ((fromDeg % 360f) + 360f) % 360f
        val to = ((toDeg % 360f) + 360f) % 360f
        var diff = to - f
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        return (((f + diff * clamped) % 360f) + 360f) % 360f
    }

    fun metersPerDegreeLon(latitude: Double): Double {
        return (PI / 180.0) * EARTH_RADIUS_METERS * cos(Math.toRadians(latitude)).coerceAtLeast(0.05)
    }

    /**
     * Converts bearing degrees [0..360) to Indonesian compass abbreviation and full label.
     * Example: 45f -> ("TL", "Timur Laut").
     */
    fun cardinalDirectionId(bearingDeg: Float): Pair<String, String> {
        val norm = ((bearingDeg % 360f) + 360f) % 360f
        return when (((norm + 22.5f) / 45f).toInt() % 8) {
            0 -> "U" to "Utara"
            1 -> "TL" to "Timur Laut"
            2 -> "T" to "Timur"
            3 -> "TG" to "Tenggara"
            4 -> "S" to "Selatan"
            5 -> "BD" to "Barat Daya"
            6 -> "B" to "Barat"
            else -> "BL" to "Barat Laut"
        }
    }
}
