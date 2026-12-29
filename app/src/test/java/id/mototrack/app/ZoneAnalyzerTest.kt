package id.mototrack.app

import id.mototrack.app.domain.analysis.ZoneAnalyzer
import id.mototrack.app.domain.analysis.ZoneMode
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoneAnalyzerTest {

    @Test
    fun speedZones_classifyAllTiersAndPreserveContiguityAndDistance() {
        val t0 = 1_000_000L
        val speeds = listOf(12f, 15f, 30f, 35f, 50f, 52f, 70f, 72f, 88f, 90f)
        val points = speeds.mapIndexed { idx, spd ->
            RoutePoint(
                latitude = -6.890 + idx * 0.002,
                longitude = 107.613,
                timestampMillis = t0 + idx * 15_000L,
                speedKmh = spd,
                bearing = 0f
            )
        }

        val result = ZoneAnalyzer.analyze(points, emptyList(), ZoneMode.SPEED)
        assertEquals(ZoneMode.SPEED, result.mode)
        assertTrue("Expected all 5 speed zones present", result.breakdown.size == 5)

        // Check polyline contiguity: end of segment i == start of segment i + 1
        for (i in 0 until result.segments.lastIndex) {
            val endPt = result.segments[i].points.last()
            val startNext = result.segments[i + 1].points.first()
            assertEquals(endPt.latitude, startNext.latitude, 1e-7)
            assertEquals(endPt.longitude, startNext.longitude, 1e-7)
        }

        // Sum of zone distances matches raw total distance
        val rawTotal = (0 until points.lastIndex).sumOf { i ->
            GeoMath.haversineMeters(points[i].latitude, points[i].longitude, points[i + 1].latitude, points[i + 1].longitude)
        }
        val zoneSum = result.breakdown.sumOf { it.distanceMeters }
        assertEquals(rawTotal, zoneSum, 0.5)
    }

    @Test
    fun timeZones_splitAtExactBoundariesAndCountOverlappingStops() {
        val t0 = 10_000_000L
        // 12-minute ride across 3 points (0m, 6m, 12m) split into 5-minute intervals => 3 zones (0-5, 5-10, 10-12)
        val p0 = RoutePoint(-6.890, 107.613, t0, 40f, 0f)
        val p1 = RoutePoint(-6.870, 107.613, t0 + 6 * 60_000L, 40f, 0f)
        val p2 = RoutePoint(-6.850, 107.613, t0 + 12 * 60_000L, 40f, 0f)

        val stopInZone2 = TransitStop(
            sequenceNumber = 1,
            latitude = -6.870,
            longitude = 107.613,
            startTimeMillis = t0 + 6 * 60_000L,
            endTimeMillis = t0 + 8 * 60_000L,
            durationSeconds = 120L,
            category = "SPBU",
            label = "SPBU",
            isManual = false
        )

        val result = ZoneAnalyzer.analyze(listOf(p0, p1, p2), listOf(stopInZone2), ZoneMode.TIME, timeIntervalMinutes = 5)
        assertEquals(3, result.breakdown.size)
        assertEquals(3, result.segments.size)

        // Exact boundary timestamp check
        assertEquals(t0 + 5 * 60_000L, result.segments[0].endTimestampMs)
        assertEquals(t0 + 5 * 60_000L, result.segments[1].startTimestampMs)
        assertEquals(t0 + 10 * 60_000L, result.segments[1].endTimestampMs)
        assertEquals(t0 + 10 * 60_000L, result.segments[2].startTimestampMs)

        // Boundary latitude check (5/6 of the way from -6.890 to -6.870)
        val expectedLat5m = GeoMath.lerp(p0.latitude, p1.latitude, 5.0 / 6.0)
        assertEquals(expectedLat5m, result.segments[0].points.last().latitude, 1e-6)
        assertEquals(expectedLat5m, result.segments[1].points.first().latitude, 1e-6)

        // Stop counted inside Zona 2 (Menit 5 - 10)
        assertEquals(0, result.breakdown[0].stopCount)
        assertEquals(1, result.breakdown[1].stopCount)
        assertEquals(0, result.breakdown[2].stopCount)
    }
}
