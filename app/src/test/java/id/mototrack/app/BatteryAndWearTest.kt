package id.mototrack.app

import id.mototrack.app.data.preferences.BatteryMode
import id.mototrack.app.domain.tracking.AdaptiveGpsPolicy
import id.mototrack.app.wear.WearProtocol
import id.mototrack.app.wear.WearTelemetryPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryAndWearTest {

    @Test
    fun adaptiveGpsPolicy_returnsBatterySavingCadenceForTouringAndStationaryTransit() {
        val touringMoving = AdaptiveGpsPolicy.resolveSpec(BatteryMode.BALANCED_TOURING, isStationaryTransit = false)
        assertEquals(3_000L, touringMoving.intervalMs)
        assertEquals(6f, touringMoving.minDistanceMeters, 0.01f)
        assertEquals(4_500L, touringMoving.maxDelayMs)
        assertTrue(touringMoving.highAccuracy)

        val touringTransit = AdaptiveGpsPolicy.resolveSpec(BatteryMode.BALANCED_TOURING, isStationaryTransit = true)
        assertEquals(20_000L, touringTransit.intervalMs)
        assertEquals(15f, touringTransit.minDistanceMeters, 0.01f)
        assertEquals(25_000L, touringTransit.maxDelayMs)
        assertFalse(touringTransit.highAccuracy)

        val preciseMoving = AdaptiveGpsPolicy.resolveSpec(BatteryMode.HIGH_PRECISION, isStationaryTransit = false)
        assertEquals(1_500L, preciseMoving.intervalMs)
        assertEquals(0f, preciseMoving.minDistanceMeters, 0.01f)
        assertEquals(0L, preciseMoving.maxDelayMs)
        assertTrue(preciseMoving.highAccuracy)
    }

    @Test
    fun wearTelemetryPayload_jsonRoundTripPreservesAllFields() {
        val original = WearTelemetryPayload(
            status = "RECORDING",
            isSimulation = false,
            speedKmh = 54.5f,
            avgSpeedKmh = 41.2f,
            maxSpeedKmh = 78.0f,
            distanceMeters = 12345.6,
            totalDurationMs = 900_000L,
            movingDurationMs = 780_000L,
            stopCount = 2,
            activeTransitLabel = "SPBU Dago",
            activeTransitDurationSec = 185L,
            candidateStopElapsedSec = 0L,
            candidateStopRemainingSec = 0L,
            batteryModeLabel = "Hemat",
            isStationaryPowerSave = true,
            feedbackMessage = "Transit ditandai",
            timestampMs = 1_700_000_000_000L
        )

        val encoded = WearProtocol.encodeTelemetry(original)
        val decoded = WearProtocol.decodeTelemetry(encoded)

        assertNotNull(decoded)
        assertEquals(original, decoded)
    }
}
