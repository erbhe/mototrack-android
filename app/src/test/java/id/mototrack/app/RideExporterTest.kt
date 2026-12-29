package id.mototrack.app

import id.mototrack.app.domain.export.RideExporter
import id.mototrack.app.domain.model.RideFullDetail
import id.mototrack.app.domain.model.RideSummary
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import org.junit.Assert.assertTrue
import org.junit.Test

class RideExporterTest {

    @Test
    fun toGpx_containsValidStructureWaypointsAndTrackPoints() {
        val t0 = 1_700_000_000_000L
        val detail = RideFullDetail(
            summary = RideSummary(
                id = 1,
                title = "Sunmori Bandung & Lembang",
                startTimeMillis = t0,
                endTimeMillis = t0 + 300_000L,
                totalDurationMs = 300_000L,
                movingDurationMs = 180_000L,
                stoppedDurationMs = 120_000L,
                distanceMeters = 4500.0,
                avgSpeedKmh = 45f,
                maxSpeedKmh = 72f,
                isSnappedToRoad = true,
                rawPointCount = 2,
                snappedPointCount = 2,
                stopCount = 1
            ),
            rawPoints = listOf(
                RoutePoint(-6.890, 107.613, t0, 40f, 10f),
                RoutePoint(-6.860, 107.620, t0 + 300_000L, 65f, 15f)
            ),
            snappedPoints = listOf(
                RoutePoint(-6.8901, 107.6131, t0, 40f, 10f, isSnapped = true),
                RoutePoint(-6.8601, 107.6201, t0 + 300_000L, 65f, 15f, isSnapped = true)
            ),
            stops = listOf(
                TransitStop(
                    sequenceNumber = 1,
                    latitude = -6.875,
                    longitude = 107.617,
                    startTimeMillis = t0 + 60_000L,
                    endTimeMillis = t0 + 180_000L,
                    durationSeconds = 120L,
                    category = "SPBU",
                    label = "SPBU Dago",
                    isManual = true
                )
            )
        )

        val gpx = RideExporter.toGpx(detail, preferSnapped = true)
        assertTrue(gpx.contains("<gpx version=\"1.1\""))
        assertTrue(gpx.contains("Sunmori Bandung &amp; Lembang"))
        assertTrue(gpx.contains("<wpt lat=\"-6.875000\" lon=\"107.617000\">"))
        assertTrue(gpx.contains("SPBU Dago"))
        assertTrue(gpx.contains("<trkpt lat=\"-6.890100\" lon=\"107.613100\">"))
        assertTrue(gpx.contains("<mt:snapped>true</mt:snapped>"))

        val json = RideExporter.toJson(detail)
        assertTrue(json.contains("Sunmori Bandung & Lembang"))
        assertTrue(json.contains("SPBU Dago"))
    }
}
