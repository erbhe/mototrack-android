package id.mototrack.app

import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.roads.OsrmRoadSnapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsrmRoadSnapperTest {

    @Test
    fun buildMatchUrl_usesLonLatOrderAndExpectedQueryParams() {
        val batch = listOf(
            RoutePoint(-6.893800, 107.612900, 1_000L, 30f, 0f, accuracyMeters = 12f),
            RoutePoint(-6.889100, 107.613400, 31_000L, 40f, 0f, accuracyMeters = 28f),
            RoutePoint(-6.884200, 107.614050, 61_000L, 35f, 0f, accuracyMeters = 60f)
        )
        val url = OsrmRoadSnapper.buildMatchUrl(batch)

        assertTrue(url.startsWith("https://router.project-osrm.org/match/v1/driving/"))
        // Verify strict lon,lat order (NOT lat,lon!)
        assertTrue(url.contains("107.612900,-6.893800;107.613400,-6.889100;107.614050,-6.884200"))
        assertTrue(url.contains("overview=full"))
        assertTrue(url.contains("geometries=geojson"))
        assertTrue(url.contains("gaps=ignore"))
        assertTrue(url.contains("tidy=true"))
        // Clamped accuracy radiuses [20..45]
        assertTrue(url.contains("radiuses=20;28;45"))
    }

    @Test
    fun buildBatches_chunksOver75PointsWith5PointOverlap() {
        val points = (0 until 155).map { i ->
            RoutePoint(
                latitude = -6.890 + i * 0.0005,
                longitude = 107.613,
                timestampMillis = i * 1000L,
                speedKmh = 40f,
                bearing = 0f
            )
        }
        val batches = OsrmRoadSnapper.buildBatches(points)
        assertEquals(3, batches.size)
        assertEquals(75, batches[0].size)
        assertEquals(75, batches[1].size)
        assertEquals(15, batches[2].size) // 155 - 140 = 15

        // Verify 5-point overlap between batch 0 and batch 1
        assertEquals(batches[0][70].timestampMillis, batches[1][0].timestampMillis)
        assertEquals(batches[0][74].timestampMillis, batches[1][4].timestampMillis)
    }

    @Test
    fun parseAndInterpolateMatchResponse_handlesGeoJsonLonLatNullOutliersAndInterpolatesSpeedAndTime() {
        val batch = listOf(
            RoutePoint(-6.8900, 107.6130, 10_000L, 20f, 0f),
            RoutePoint(-6.8870, 107.6500, 15_000L, 99f, 0f), // Outlier -> null tracepoint
            RoutePoint(-6.8800, 107.6130, 30_000L, 60f, 0f)
        )

        // GeoJSON coordinates are [longitude, latitude]
        val osrmJson = """
            {
              "code": "Ok",
              "matchings": [
                {
                  "confidence": 0.96,
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [
                      [107.6130, -6.8900],
                      [107.6130, -6.8850],
                      [107.6130, -6.8800]
                    ]
                  }
                }
              ],
              "tracepoints": [
                { "matchings_index": 0, "waypoint_index": 0, "location": [107.6130, -6.8900], "distance": 2.1, "name": "Jl. Dago" },
                null,
                { "matchings_index": 0, "waypoint_index": 1, "location": [107.6130, -6.8800], "distance": 1.8, "name": "Jl. Dago" }
              ]
            }
        """.trimIndent()

        val result = OsrmRoadSnapper.parseAndInterpolateMatchResponse(osrmJson, batch)
        assertEquals(3, result.size)
        assertTrue(result.all { it.isSnapped })

        // Verify lat/lon swapped properly from GeoJSON [lon, lat]
        assertEquals(-6.8900, result[0].latitude, 1e-6)
        assertEquals(107.6130, result[0].longitude, 1e-6)
        assertEquals(-6.8850, result[1].latitude, 1e-6)
        assertEquals(-6.8800, result[2].latitude, 1e-6)

        // Verify timestamp & speed interpolation ignoring null outlier
        assertEquals(10_000L, result[0].timestampMillis)
        assertEquals(20_000.0, result[1].timestampMillis.toDouble(), 500.0)
        assertEquals(30_000L, result[2].timestampMillis)

        assertEquals(20f, result[0].speedKmh, 0.5f)
        assertEquals(40f, result[1].speedKmh, 1.0f)
        assertEquals(60f, result[2].speedKmh, 0.5f)
    }
}
