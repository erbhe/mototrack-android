package id.mototrack.app

import id.mototrack.app.domain.analysis.ZoneAnalyzer
import id.mototrack.app.domain.analysis.ZoneMode
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import id.mototrack.app.domain.replay.ReplayEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayEngineTest {

    @Test
    fun lerpAngleDegrees_takesShortestArcAcrossNorthWrap() {
        val mid = GeoMath.lerpAngleDegrees(355f, 5f, 0.5f)
        assertTrue("Expected angle near 0°, got $mid", mid <= 1f || mid >= 359f)

        val midReverse = GeoMath.lerpAngleDegrees(5f, 355f, 0.5f)
        assertTrue("Expected angle near 0°, got $midReverse", midReverse <= 1f || midReverse >= 359f)
    }

    @Test
    fun computeFrame_interpolatesPositionAndDetectsActiveTransitStop() {
        val t0 = 5_000_000L
        val points = listOf(
            RoutePoint(-6.890, 107.613, t0, 40f, 355f),
            RoutePoint(-6.880, 107.613, t0 + 100_000L, 0f, 5f),
            RoutePoint(-6.880, 107.613, t0 + 250_000L, 0f, 5f),
            RoutePoint(-6.870, 107.613, t0 + 350_000L, 60f, 5f)
        )
        val stop = TransitStop(
            sequenceNumber = 1,
            latitude = -6.880,
            longitude = 107.613,
            startTimeMillis = t0 + 100_000L,
            endTimeMillis = t0 + 250_000L,
            durationSeconds = 150L,
            category = "ISTIRAHAT",
            label = "Kopi Transit",
            isManual = false
        )
        val zoneResult = ZoneAnalyzer.analyze(points, listOf(stop), ZoneMode.SPEED)

        // While moving (progress ~0.14 -> t0 + 50_000ms)
        val movingFrame = ReplayEngine.computeFrame(points, listOf(stop), 50_000f / 350_000f, zoneResult)
        assertNotNull(movingFrame)
        assertNull(movingFrame!!.activeTransitStop)
        assertEquals(-6.885, movingFrame.latitude, 0.0005)
        assertTrue("Bearing should wrap near 0°", movingFrame.bearing <= 5f || movingFrame.bearing >= 355f)

        // While stopped at transit (progress 0.5 -> t0 + 175_000ms)
        val transitFrame = ReplayEngine.computeFrame(points, listOf(stop), 0.5f, zoneResult)
        assertNotNull(transitFrame)
        assertNotNull(transitFrame!!.activeTransitStop)
        assertEquals("Kopi Transit", transitFrame.activeTransitStop!!.label)
        assertEquals(0f, transitFrame.speedKmh, 0.01f)
    }
}
