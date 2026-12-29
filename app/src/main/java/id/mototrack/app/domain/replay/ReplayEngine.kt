package id.mototrack.app.domain.replay

import id.mototrack.app.domain.analysis.ZoneAnalysisResult
import id.mototrack.app.domain.analysis.ZoneAnalyzer
import id.mototrack.app.domain.analysis.ZoneMode
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop

data class ReplayFrame(
    val progress: Float,
    val latitude: Double,
    val longitude: Double,
    val bearing: Float,
    val speedKmh: Float,
    val timestampMillis: Long,
    val elapsedMillis: Long,
    val totalDurationMillis: Long,
    val distanceCoveredMeters: Double,
    val totalDistanceMeters: Double,
    val activeZoneLabel: String,
    val activeZoneColorHex: Long,
    val activeTransitStop: TransitStop?,
    val segmentIndex: Int,
    val altitudeMeters: Double? = null,
    val heartRateBpm: Int? = null
)

/**
 * Computes interpolated ride replay animation frames using binary search on timestampMillis,
 * shortest-arc bearing interpolation, active zone lookup, and active transit stop detection.
 */
object ReplayEngine {

    fun buildCumulativeDistances(points: List<RoutePoint>): DoubleArray {
        if (points.isEmpty()) return DoubleArray(0)
        val cum = DoubleArray(points.size)
        cum[0] = 0.0
        for (i in 1 until points.size) {
            cum[i] = cum[i - 1] + GeoMath.haversineMeters(
                points[i - 1].latitude,
                points[i - 1].longitude,
                points[i].latitude,
                points[i].longitude
            )
        }
        return cum
    }

    fun computeFrame(
        points: List<RoutePoint>,
        stops: List<TransitStop>,
        progress: Float,
        zoneResult: ZoneAnalysisResult,
        cumulativeDistances: DoubleArray = buildCumulativeDistances(points)
    ): ReplayFrame? {
        if (points.isEmpty()) return null
        val p = progress.coerceIn(0f, 1f)
        val startMs = points.first().timestampMillis
        val endMs = points.last().timestampMillis
        val totalSpanMs = (endMs - startMs).coerceAtLeast(1L)
        val targetMs = startMs + (p.toDouble() * totalSpanMs).toLong()
        val totalDist = cumulativeDistances.lastOrNull() ?: 0.0

        val sample = if (points.size == 1) {
            val only = points.first()
            FrameSample(only.latitude, only.longitude, only.bearing, only.speedKmh, 0.0, 0, only.altitudeMeters, only.heartRateBpm)
        } else {
            val i = findSegmentIndex(points, targetMs)
            val a = points[i]
            val b = points[i + 1]
            val span = (b.timestampMillis - a.timestampMillis).toDouble()
            val t = if (span > 0.0) {
                ((targetMs - a.timestampMillis).toDouble() / span).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            val interpLat = GeoMath.lerp(a.latitude, b.latitude, t)
            val interpLon = GeoMath.lerp(a.longitude, b.longitude, t)
            val interpBearing = GeoMath.lerpAngleDegrees(a.bearing, b.bearing, t.toFloat())
            val interpSpeed = GeoMath.lerpFloat(a.speedKmh, b.speedKmh, t.toFloat())
            val dA = cumulativeDistances.getOrElse(i) { 0.0 }
            val dB = cumulativeDistances.getOrElse(i + 1) { dA }
            val interpDist = GeoMath.lerp(dA, dB, t)
            val interpAlt = when {
                a.altitudeMeters != null && b.altitudeMeters != null ->
                    GeoMath.lerp(a.altitudeMeters, b.altitudeMeters, t)
                else -> a.altitudeMeters ?: b.altitudeMeters
            }
            val interpHr = when {
                a.heartRateBpm != null && b.heartRateBpm != null ->
                    GeoMath.lerp(a.heartRateBpm.toDouble(), b.heartRateBpm.toDouble(), t).toInt()
                else -> a.heartRateBpm ?: b.heartRateBpm
            }
            FrameSample(interpLat, interpLon, interpBearing, interpSpeed, interpDist, i, interpAlt, interpHr)
        }

        val activeStop = stops.firstOrNull { stop ->
            targetMs >= stop.startTimeMillis && targetMs <= stop.endTimeMillis
        }

        val effectiveSpeed = if (activeStop != null) 0f else sample.speedKmh

        val (zoneLabel, zoneColor) = resolveActiveZone(
            targetMs = targetMs,
            rideStartMs = startMs,
            speedKmh = effectiveSpeed,
            zoneResult = zoneResult
        )

        return ReplayFrame(
            progress = p,
            latitude = activeStop?.latitude ?: sample.lat,
            longitude = activeStop?.longitude ?: sample.lon,
            bearing = sample.bearing,
            speedKmh = effectiveSpeed,
            timestampMillis = targetMs,
            elapsedMillis = (targetMs - startMs).coerceAtLeast(0L),
            totalDurationMillis = endMs - startMs,
            distanceCoveredMeters = sample.distCovered,
            totalDistanceMeters = totalDist,
            activeZoneLabel = zoneLabel,
            activeZoneColorHex = zoneColor,
            activeTransitStop = activeStop,
            segmentIndex = sample.index,
            altitudeMeters = sample.alt,
            heartRateBpm = sample.hr
        )
    }

    private fun resolveActiveZone(
        targetMs: Long,
        rideStartMs: Long,
        speedKmh: Float,
        zoneResult: ZoneAnalysisResult
    ): Pair<String, Long> {
        return when (zoneResult.mode) {
            ZoneMode.SPEED -> {
                val tier = ZoneAnalyzer.SpeedTier.fromSpeed(speedKmh)
                tier.title to tier.colorHex
            }
            ZoneMode.TIME -> {
                val intervalMs = zoneResult.timeIntervalMinutes.coerceAtLeast(1) * 60_000L
                val bucket = (((targetMs - rideStartMs).coerceAtLeast(0L)) / intervalMs).toInt()
                val match = zoneResult.breakdown.firstOrNull { it.zoneId == "TIME_$bucket" }
                    ?: zoneResult.breakdown.lastOrNull()
                if (match != null) {
                    "${match.title} · ${match.subtitle}" to match.colorHex
                } else {
                    "Zona ${bucket + 1}" to 0xFF06B6D4
                }
            }
        }
    }

    private fun findSegmentIndex(points: List<RoutePoint>, targetMs: Long): Int {
        var low = 0
        var high = points.size - 2
        while (low <= high) {
            val mid = (low + high) ushr 1
            val tMid = points[mid].timestampMillis
            val tNext = points[mid + 1].timestampMillis
            when {
                targetMs < tMid -> high = mid - 1
                targetMs > tNext -> low = mid + 1
                else -> return mid
            }
        }
        return low.coerceIn(0, points.size - 2)
    }

    private data class FrameSample(
        val lat: Double,
        val lon: Double,
        val bearing: Float,
        val speedKmh: Float,
        val distCovered: Double,
        val index: Int,
        val alt: Double?,
        val hr: Int?
    )
}
