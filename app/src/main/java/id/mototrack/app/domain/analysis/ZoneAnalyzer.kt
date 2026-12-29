package id.mototrack.app.domain.analysis

import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop

enum class ZoneMode(val displayName: String) {
    SPEED("Zona Kecepatan"),
    TIME("Zona Waktu")
}

data class ColoredPolylineSegment(
    val zoneId: String,
    val label: String,
    val colorHex: Long,
    val points: List<RoutePoint>,
    val startTimestampMs: Long,
    val endTimestampMs: Long
)

data class ZoneBreakdownItem(
    val zoneId: String,
    val title: String,
    val subtitle: String,
    val colorHex: Long,
    val distanceMeters: Double,
    val durationMs: Long,
    val distanceSharePercent: Float,
    val timeSharePercent: Float,
    val avgSpeedKmh: Float,
    val maxSpeedKmh: Float,
    val firstTimestampMs: Long,
    val endTimestampMs: Long,
    val stopCount: Int = 0
)

data class ZoneAnalysisResult(
    val mode: ZoneMode,
    val timeIntervalMinutes: Int,
    val segments: List<ColoredPolylineSegment>,
    val breakdown: List<ZoneBreakdownItem>,
    val totalDistanceMeters: Double,
    val totalDurationMs: Long
)

/**
 * Splits a motorcycle ride into visual and analytical zones either by:
 * - Speed tiers (<20, 20-40, 40-60, 60-80, >=80 km/h)
 * - Chronological time intervals (5 / 10 / 15 min) with exact boundary interpolation
 */
object ZoneAnalyzer {

    enum class SpeedTier(
        val id: String,
        val title: String,
        val subtitle: String,
        val colorHex: Long,
        val minKmh: Float,
        val maxKmh: Float
    ) {
        MACET("MACET", "Macet / Merayap", "< 20 km/j", 0xFFEF4444, 0f, 20f),
        SANTAI("SANTAI", "Santai / Kota", "20 – 40 km/j", 0xFFF59E0B, 20f, 40f),
        LANCAR("LANCAR", "Lancar / Cruising", "40 – 60 km/j", 0xFF10B981, 40f, 60f),
        CEPAT("CEPAT", "Cepat", "60 – 80 km/j", 0xFF3B82F6, 60f, 80f),
        TINGGI("TINGGI", "Kecepatan Tinggi", "≥ 80 km/j", 0xFF8B5CF6, 80f, Float.MAX_VALUE);

        companion object {
            fun fromSpeed(speedKmh: Float): SpeedTier {
                return when {
                    speedKmh < 20f -> MACET
                    speedKmh < 40f -> SANTAI
                    speedKmh < 60f -> LANCAR
                    speedKmh < 80f -> CEPAT
                    else -> TINGGI
                }
            }
        }
    }

    private val timeZonePalette = longArrayOf(
        0xFF06B6D4, // Cyan
        0xFF10B981, // Emerald
        0xFFF59E0B, // Amber
        0xFFF97316, // Orange
        0xFFEC4899, // Pink
        0xFF8B5CF6, // Violet
        0xFF3B82F6, // Blue
        0xFF84CC16  // Lime
    )

    fun analyze(
        points: List<RoutePoint>,
        stops: List<TransitStop>,
        mode: ZoneMode,
        timeIntervalMinutes: Int = 10
    ): ZoneAnalysisResult {
        return when (mode) {
            ZoneMode.SPEED -> analyzeBySpeed(points, stops)
            ZoneMode.TIME -> analyzeByTime(points, stops, timeIntervalMinutes.coerceIn(1, 60))
        }
    }

    private class MutableZoneStats(
        val zoneId: String,
        val title: String,
        val subtitle: String,
        val colorHex: Long,
        var distanceMeters: Double = 0.0,
        var durationMs: Long = 0L,
        var maxSpeedKmh: Float = 0f,
        var firstTimestampMs: Long = Long.MAX_VALUE,
        var endTimestampMs: Long = 0L,
        var stopCount: Int = 0
    )

    fun analyzeBySpeed(
        points: List<RoutePoint>,
        stops: List<TransitStop>
    ): ZoneAnalysisResult {
        if (points.size < 2) {
            return ZoneAnalysisResult(ZoneMode.SPEED, 10, emptyList(), emptyList(), 0.0, 0L)
        }

        val segments = mutableListOf<ColoredPolylineSegment>()
        val statsMap = SpeedTier.entries.associateWith { tier ->
            MutableZoneStats(
                zoneId = tier.id,
                title = tier.title,
                subtitle = tier.subtitle,
                colorHex = tier.colorHex
            )
        }

        var currentTier: SpeedTier? = null
        var currentPoints = mutableListOf<RoutePoint>()
        var currentSegStart = points.first().timestampMillis
        var totalDist = 0.0
        var totalDur = 0L

        for (i in 0 until points.lastIndex) {
            val p1 = points[i]
            val p2 = points[i + 1]
            val edgeDist = GeoMath.haversineMeters(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
            val edgeDur = (p2.timestampMillis - p1.timestampMillis).coerceAtLeast(0L)
            val edgeSpeed = (p1.speedKmh + p2.speedKmh) / 2f
            val tier = SpeedTier.fromSpeed(edgeSpeed)

            totalDist += edgeDist
            totalDur += edgeDur

            val st = statsMap.getValue(tier)
            st.distanceMeters += edgeDist
            st.durationMs += edgeDur
            st.maxSpeedKmh = maxOf(st.maxSpeedKmh, p1.speedKmh, p2.speedKmh)
            st.firstTimestampMs = minOf(st.firstTimestampMs, p1.timestampMillis)
            st.endTimestampMs = maxOf(st.endTimestampMs, p2.timestampMillis)

            if (tier != currentTier) {
                if (currentTier != null && currentPoints.size >= 2) {
                    segments.add(
                        ColoredPolylineSegment(
                            zoneId = currentTier.id,
                            label = currentTier.title,
                            colorHex = currentTier.colorHex,
                            points = currentPoints,
                            startTimestampMs = currentSegStart,
                            endTimestampMs = currentPoints.last().timestampMillis
                        )
                    )
                }
                currentTier = tier
                currentSegStart = p1.timestampMillis
                currentPoints = mutableListOf(p1, p2)
            } else {
                currentPoints.add(p2)
            }
        }

        if (currentTier != null && currentPoints.size >= 2) {
            segments.add(
                ColoredPolylineSegment(
                    zoneId = currentTier.id,
                    label = currentTier.title,
                    colorHex = currentTier.colorHex,
                    points = currentPoints,
                    startTimestampMs = currentSegStart,
                    endTimestampMs = currentPoints.last().timestampMillis
                )
            )
        }

        // Count transit stops under MACET tier since stops are stationary
        if (stops.isNotEmpty()) {
            statsMap.getValue(SpeedTier.MACET).stopCount = stops.size
        }

        val breakdown = SpeedTier.entries.mapNotNull { tier ->
            val st = statsMap.getValue(tier)
            if (st.durationMs <= 0L && st.distanceMeters <= 0.0) return@mapNotNull null
            val avgSpeed = if (st.durationMs > 0L) {
                ((st.distanceMeters / (st.durationMs / 1000.0)) * 3.6).toFloat()
            } else 0f
            ZoneBreakdownItem(
                zoneId = st.zoneId,
                title = st.title,
                subtitle = st.subtitle,
                colorHex = st.colorHex,
                distanceMeters = st.distanceMeters,
                durationMs = st.durationMs,
                distanceSharePercent = if (totalDist > 0.0) ((st.distanceMeters / totalDist) * 100.0).toFloat() else 0f,
                timeSharePercent = if (totalDur > 0L) ((st.durationMs.toDouble() / totalDur) * 100.0).toFloat() else 0f,
                avgSpeedKmh = avgSpeed,
                maxSpeedKmh = st.maxSpeedKmh,
                firstTimestampMs = if (st.firstTimestampMs == Long.MAX_VALUE) points.first().timestampMillis else st.firstTimestampMs,
                endTimestampMs = st.endTimestampMs,
                stopCount = st.stopCount
            )
        }

        return ZoneAnalysisResult(
            mode = ZoneMode.SPEED,
            timeIntervalMinutes = 10,
            segments = segments,
            breakdown = breakdown,
            totalDistanceMeters = totalDist,
            totalDurationMs = totalDur
        )
    }

    fun analyzeByTime(
        points: List<RoutePoint>,
        stops: List<TransitStop>,
        intervalMinutes: Int = 10
    ): ZoneAnalysisResult {
        if (points.size < 2) {
            return ZoneAnalysisResult(ZoneMode.TIME, intervalMinutes, emptyList(), emptyList(), 0.0, 0L)
        }

        val intervalMs = intervalMinutes * 60_000L
        val rideStartMs = points.first().timestampMillis
        val segments = mutableListOf<ColoredPolylineSegment>()
        val statsByBucket = linkedMapOf<Int, MutableZoneStats>()

        fun getBucketStats(bucket: Int): MutableZoneStats {
            return statsByBucket.getOrPut(bucket) {
                val startMin = bucket * intervalMinutes
                val endMin = startMin + intervalMinutes
                val color = timeZonePalette[bucket % timeZonePalette.size]
                MutableZoneStats(
                    zoneId = "TIME_$bucket",
                    title = "Zona ${bucket + 1}",
                    subtitle = "Menit $startMin – $endMin",
                    colorHex = color
                )
            }
        }

        var currentBucket = 0
        var currentPoints = mutableListOf<RoutePoint>()
        var currentSegStart = rideStartMs
        var totalDist = 0.0
        var totalDur = 0L

        fun flushSegment(bucket: Int) {
            if (currentPoints.size >= 2) {
                val st = getBucketStats(bucket)
                segments.add(
                    ColoredPolylineSegment(
                        zoneId = st.zoneId,
                        label = "${st.title} (${st.subtitle})",
                        colorHex = st.colorHex,
                        points = currentPoints,
                        startTimestampMs = currentSegStart,
                        endTimestampMs = currentPoints.last().timestampMillis
                    )
                )
            }
        }

        fun appendSubEdge(bucket: Int, a: RoutePoint, b: RoutePoint) {
            val dist = GeoMath.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)
            val dur = (b.timestampMillis - a.timestampMillis).coerceAtLeast(0L)
            totalDist += dist
            totalDur += dur

            val st = getBucketStats(bucket)
            st.distanceMeters += dist
            st.durationMs += dur
            st.maxSpeedKmh = maxOf(st.maxSpeedKmh, a.speedKmh, b.speedKmh)
            st.firstTimestampMs = minOf(st.firstTimestampMs, a.timestampMillis)
            st.endTimestampMs = maxOf(st.endTimestampMs, b.timestampMillis)

            if (currentPoints.isEmpty()) {
                currentBucket = bucket
                currentSegStart = a.timestampMillis
                currentPoints = mutableListOf(a, b)
            } else if (bucket != currentBucket) {
                flushSegment(currentBucket)
                currentBucket = bucket
                currentSegStart = a.timestampMillis
                currentPoints = mutableListOf(a, b)
            } else {
                currentPoints.add(b)
            }
        }

        for (i in 0 until points.lastIndex) {
            var segStart = points[i]
            val segEnd = points[i + 1]
            val edgeDur = segEnd.timestampMillis - segStart.timestampMillis

            if (edgeDur <= 0L) {
                val bucket = (((segStart.timestampMillis - rideStartMs).coerceAtLeast(0L)) / intervalMs).toInt()
                appendSubEdge(bucket, segStart, segEnd)
                continue
            }

            // Split the edge across every exact interval boundary it crosses
            while (segStart.timestampMillis < segEnd.timestampMillis) {
                val bucket = (((segStart.timestampMillis - rideStartMs).coerceAtLeast(0L)) / intervalMs).toInt()
                val boundaryMs = rideStartMs + (bucket + 1) * intervalMs
                if (segEnd.timestampMillis <= boundaryMs) {
                    appendSubEdge(bucket, segStart, segEnd)
                    break
                } else {
                    val t = ((boundaryMs - segStart.timestampMillis).toDouble() /
                        (segEnd.timestampMillis - segStart.timestampMillis).toDouble()).coerceIn(0.0, 1.0)
                    val boundaryPoint = RoutePoint(
                        latitude = GeoMath.lerp(segStart.latitude, segEnd.latitude, t),
                        longitude = GeoMath.lerp(segStart.longitude, segEnd.longitude, t),
                        timestampMillis = boundaryMs,
                        speedKmh = GeoMath.lerpFloat(segStart.speedKmh, segEnd.speedKmh, t.toFloat()),
                        bearing = GeoMath.lerpAngleDegrees(segStart.bearing, segEnd.bearing, t.toFloat()),
                        accuracyMeters = segStart.accuracyMeters,
                        isSnapped = segStart.isSnapped && segEnd.isSnapped
                    )
                    appendSubEdge(bucket, segStart, boundaryPoint)
                    segStart = boundaryPoint
                }
            }
        }

        flushSegment(currentBucket)

        // Count stops overlapping each time bucket
        for ((bucket, st) in statsByBucket) {
            val bucketStart = rideStartMs + bucket * intervalMs
            val bucketEnd = bucketStart + intervalMs
            st.stopCount = stops.count { stop ->
                stop.startTimeMillis < bucketEnd && stop.endTimeMillis >= bucketStart
            }
        }

        val breakdown = statsByBucket.values.map { st ->
            val avgSpeed = if (st.durationMs > 0L) {
                ((st.distanceMeters / (st.durationMs / 1000.0)) * 3.6).toFloat()
            } else 0f
            ZoneBreakdownItem(
                zoneId = st.zoneId,
                title = st.title,
                subtitle = st.subtitle,
                colorHex = st.colorHex,
                distanceMeters = st.distanceMeters,
                durationMs = st.durationMs,
                distanceSharePercent = if (totalDist > 0.0) ((st.distanceMeters / totalDist) * 100.0).toFloat() else 0f,
                timeSharePercent = if (totalDur > 0L) ((st.durationMs.toDouble() / totalDur) * 100.0).toFloat() else 0f,
                avgSpeedKmh = avgSpeed,
                maxSpeedKmh = st.maxSpeedKmh,
                firstTimestampMs = if (st.firstTimestampMs == Long.MAX_VALUE) rideStartMs else st.firstTimestampMs,
                endTimestampMs = st.endTimestampMs,
                stopCount = st.stopCount
            )
        }

        return ZoneAnalysisResult(
            mode = ZoneMode.TIME,
            timeIntervalMinutes = intervalMinutes,
            segments = segments,
            breakdown = breakdown,
            totalDistanceMeters = totalDist,
            totalDurationMs = totalDur
        )
    }
}
