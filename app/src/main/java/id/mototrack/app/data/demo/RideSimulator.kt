package id.mototrack.app.data.demo

import id.mototrack.app.domain.geo.GeoMath
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.cos
import kotlin.math.sin

data class SimulatedLocationFix(
    val latitude: Double,
    val longitude: Double,
    val speedMps: Float,
    val bearing: Float,
    val accuracyMeters: Float,
    val altitudeMeters: Double,
    val timestampMillis: Long,
    val phaseLabel: String
)

/**
 * Generates realistic indoor motorcycle telemetry including altitude climb so users can test
 * live tracking, speedometer updates, elevation/azimuth pills, and auto-transit detection indoors.
 */
object RideSimulator {

    private data class Leg(
        val startLat: Double,
        val startLon: Double,
        val endLat: Double,
        val endLon: Double,
        val startAlt: Double,
        val endAlt: Double,
        val speedKmh: Float,
        val durationSec: Int,
        val label: String
    )

    private val legs = listOf(
        Leg(-6.89020, 107.61320, -6.88560, 107.61395, 735.0, 760.0, 38f, 18, "Akselerasi awal"),
        Leg(-6.88560, 107.61395, -6.88560, 107.61395, 760.0, 760.0, 0f, 12, "Simulasi Lampu Merah (12 dtk)"),
        Leg(-6.88560, 107.61395, -6.87810, 107.61560, 760.0, 808.0, 56f, 22, "Melaju lancar"),
        Leg(-6.87810, 107.61560, -6.87120, 107.61790, 808.0, 855.0, 74f, 18, "Kecepatan cepat"),
        Leg(-6.87120, 107.61790, -6.86750, 107.61940, 855.0, 878.0, 18f, 14, "Antrean padat"),
        Leg(-6.86750, 107.61940, -6.86750, 107.61940, 878.0, 878.0, 0f, 130, "Simulasi Transit SPBU (2m 10d)"),
        Leg(-6.86750, 107.61940, -6.85980, 107.62260, 878.0, 932.0, 62f, 24, "Lanjut perjalanan")
    )

    fun stream(): Flow<SimulatedLocationFix> = flow {
        var legIdx = 0
        while (true) {
            val leg = legs[legIdx % legs.size]
            val bearing = GeoMath.bearingDegrees(leg.startLat, leg.startLon, leg.endLat, leg.endLon)
            for (sec in 0 until leg.durationSec) {
                val t = if (leg.durationSec > 1) sec.toDouble() / leg.durationSec else 0.0
                val curve = if (leg.speedKmh > 0f) sin(t * Math.PI) * 0.00022 else 0.0
                val lat = GeoMath.lerp(leg.startLat, leg.endLat, t) + curve
                val lon = GeoMath.lerp(leg.startLon, leg.endLon, t) + cos(t * Math.PI) * curve * 0.5
                val alt = GeoMath.lerp(leg.startAlt, leg.endAlt, t)
                val jitterSpeed = if (leg.speedKmh > 0f) {
                    (leg.speedKmh + sin(sec * 0.6) * 4.5).toFloat().coerceAtLeast(10f)
                } else {
                    0f
                }
                emit(
                    SimulatedLocationFix(
                        latitude = lat,
                        longitude = lon,
                        speedMps = jitterSpeed / 3.6f,
                        bearing = bearing,
                        accuracyMeters = 4.0f,
                        altitudeMeters = alt,
                        timestampMillis = System.currentTimeMillis(),
                        phaseLabel = leg.label
                    )
                )
                delay(1000L)
            }
            legIdx++
        }
    }
}
