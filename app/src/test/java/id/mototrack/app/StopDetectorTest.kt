package id.mototrack.app

import id.mototrack.app.domain.tracking.StopDetectionUpdate
import id.mototrack.app.domain.tracking.StopDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopDetectorTest {

    @Test
    fun briefTrafficLightStopUnderTwoMinutes_isDiscarded() {
        val detector = StopDetector(minStopDurationMs = 120_000L, stopRadiusMeters = 25.0)
        val startLat = -6.89000
        val startLon = 107.61300
        val t0 = 1_000_000L

        // Moving
        val u0 = detector.onLocationSample(startLat, startLon, 40f, t0)
        assertTrue(u0 is StopDetectionUpdate.Moving)

        // Stops for 50 seconds (e.g. red light)
        val u1 = detector.onLocationSample(startLat, startLon, 0f, t0 + 1_000L)
        assertTrue(u1 is StopDetectionUpdate.CandidatePending)

        val u2 = detector.onLocationSample(startLat + 0.00003, startLon, 0f, t0 + 51_000L)
        assertTrue(u2 is StopDetectionUpdate.CandidatePending)
        val pending = u2 as StopDetectionUpdate.CandidatePending
        assertEquals(50_000L, pending.elapsedStopMs)
        assertEquals(70_000L, pending.remainingToConfirmMs)

        // Resumes moving > exit radius
        val u3 = detector.onLocationSample(startLat + 0.0006, startLon, 28f, t0 + 56_000L)
        assertTrue(u3 is StopDetectionUpdate.Moving)
        assertFalse(detector.hasActiveConfirmedStop())
    }

    @Test
    fun stationaryStopOverTwoMinutes_confirmsAndSealsAccurateDuration() {
        val detector = StopDetector(minStopDurationMs = 120_000L, stopRadiusMeters = 25.0)
        val lat = -6.86740
        val lon = 107.61950
        val t0 = 2_000_000L

        detector.onLocationSample(lat, lon, 0f, t0)
        val confirmUpdate = detector.onLocationSample(lat + 0.00002, lon, 0f, t0 + 120_000L)
        assertTrue(confirmUpdate is StopDetectionUpdate.TransitActive)
        val active = confirmUpdate as StopDetectionUpdate.TransitActive
        assertTrue(active.justConfirmed)
        assertEquals(1, active.stop.sequenceNumber)
        assertFalse(active.stop.isManual)

        // Stays parked for another 90s (total 210s)
        val stillParked = detector.onLocationSample(lat, lon, 0f, t0 + 210_000L)
        assertTrue(stillParked is StopDetectionUpdate.TransitActive)
        assertFalse((stillParked as StopDetectionUpdate.TransitActive).justConfirmed)
        assertEquals(210L, stillParked.stop.durationSeconds)

        // Rides away (> exitRadiusMeters)
        val departed = detector.onLocationSample(lat + 0.001, lon, 32f, t0 + 215_000L)
        assertTrue(departed is StopDetectionUpdate.TransitCompleted)
        val sealed = (departed as StopDetectionUpdate.TransitCompleted).stop
        assertEquals(215L, sealed.durationSeconds)
        assertFalse(detector.hasActiveConfirmedStop())
    }

    @Test
    fun markManualTransit_confirmsImmediatelyAndAccumulatesDuration() {
        val detector = StopDetector(minStopDurationMs = 120_000L)
        val lat = -6.24420
        val lon = 106.78590
        val t0 = 3_000_000L

        // Enter brief candidate stop
        detector.onLocationSample(lat, lon, 0f, t0)

        // User manually tags SPBU after only 15 seconds
        val manual = detector.markManualTransit(
            lat = lat,
            lon = lon,
            timestampMillis = t0 + 15_000L,
            category = "SPBU",
            label = "SPBU Pertamina"
        )
        assertTrue(manual.isManual)
        assertEquals("SPBU", manual.category)
        assertEquals("SPBU Pertamina", manual.label)
        assertTrue(detector.hasActiveConfirmedStop())

        // Continues waiting 60 more seconds
        val tick = detector.onLocationSample(lat, lon, 0f, t0 + 75_000L)
        assertTrue(tick is StopDetectionUpdate.TransitActive)
        assertEquals(75L, (tick as StopDetectionUpdate.TransitActive).stop.durationSeconds)
    }
}
