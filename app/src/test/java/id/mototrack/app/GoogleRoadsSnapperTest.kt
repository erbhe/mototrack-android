package id.mototrack.app

import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.roads.GoogleRoadsSnapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleRoadsSnapperTest {

    @Test
    fun buildBatches_chunksOver100PointsWith5PointOverlap() {
        val points = (0 until 210).map { i ->
            RoutePoint(
                latitude = -6.890 + i * 0.0005,
                longitude = 107.613,
                timestampMillis = i * 1000L,
                speedKmh = 40f,
                bearing = 0f
            )
        }
        val batches = GoogleRoadsSnapper.buildBatches(points)
        assertEquals(3, batches.size)
        assertEquals(95, batches[0].size)
        assertEquals(95, batches[1].size)
        assertEquals(30, batches[2].size) // 210 - 180 = 30

        // Overlap check: last 5 points of batch 0 match first 5 points of batch 1
        assertEquals(batches[0][90].timestampMillis, batches[1][0].timestampMillis)
        assertEquals(batches[0][94].timestampMillis, batches[1][4].timestampMillis)
    }

    @Test
    fun parseAndInterpolateBatchResponse_interpolatesCurveVerticesByArcLength() {
        val batch = listOf(
            RoutePoint(-6.8900, 107.6130, 10_000L, 20f, 0f),
            RoutePoint(-6.8800, 107.6130, 30_000L, 60f, 0f)
        )
        // Simulated Google Roads API JSON with an interpolated curve point (no originalIndex) right in the middle
        val sampleJson = """
            {
              "snappedPoints": [
                { "location": { "latitude": -6.8900, "longitude": 107.6130 }, "originalIndex": 0, "placeId": "a" },
                { "location": { "latitude": -6.8850, "longitude": 107.6130 }, "placeId": "mid" },
                { "location": { "latitude": -6.8800, "longitude": 107.6130 }, "originalIndex": 1, "placeId": "b" }
              ]
            }
        """.trimIndent()

        val result = GoogleRoadsSnapper.parseAndInterpolateBatchResponse(sampleJson, batch)
        assertEquals(3, result.size)
        assertTrue(result.all { it.isSnapped })

        assertEquals(10_000L, result[0].timestampMillis)
        assertEquals(20_000.0, result[1].timestampMillis.toDouble(), 500.0)
        assertEquals(30_000L, result[2].timestampMillis)

        assertEquals(20f, result[0].speedKmh, 0.5f)
        assertEquals(40f, result[1].speedKmh, 1.0f)
        assertEquals(60f, result[2].speedKmh, 0.5f)
    }
}
