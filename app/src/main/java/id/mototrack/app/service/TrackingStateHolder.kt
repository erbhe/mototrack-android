package id.mototrack.app.service

import id.mototrack.app.data.preferences.BatteryMode
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import id.mototrack.app.wear.HeartRateSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

enum class TrackingStatus {
    IDLE,
    RECORDING,
    PAUSED,
    SAVING
}

data class ActiveTrackingUiState(
    val status: TrackingStatus = TrackingStatus.IDLE,
    val isSimulation: Boolean = false,
    val simulationPhaseLabel: String = "",
    val rideId: Long? = null,
    val startTimeMillis: Long = 0L,
    val totalDurationMs: Long = 0L,
    val movingDurationMs: Long = 0L,
    val stoppedDurationMs: Long = 0L,
    val distanceMeters: Double = 0.0,
    val currentSpeedKmh: Float = 0f,
    val avgSpeedKmh: Float = 0f,
    val maxSpeedKmh: Float = 0f,
    val currentAltitudeMeters: Double? = null,
    val currentHeartRateBpm: Int? = null,
    val avgHeartRateBpm: Int = 0,
    val maxHeartRateBpm: Int = 0,
    val hrMonitoringEnabled: Boolean = true,
    val isWatchConnected: Boolean = false,
    val lastHrSampleMs: Long = 0L,
    val batteryMode: BatteryMode = BatteryMode.BALANCED_TOURING,
    val isStationaryPowerSave: Boolean = false,
    val minStopThresholdSeconds: Int = 120,
    val candidateStopElapsedMs: Long = 0L,
    val candidateStopRemainingMs: Long = 0L,
    val activeTransitStop: TransitStop? = null,
    val confirmedStops: List<TransitStop> = emptyList(),
    val livePoints: List<RoutePoint> = emptyList(),
    val latestPoint: RoutePoint? = null,
    val statusMessage: String? = null,
    val lastCompletedRideId: Long? = null
)

object TrackingStateHolder {
    private val _state = MutableStateFlow(ActiveTrackingUiState())
    val state: StateFlow<ActiveTrackingUiState> = _state.asStateFlow()

    private val hrSumLock = Any()
    private var hrSampleCount = 0
    private var hrSampleSum = 0L
    private var hrMax = 0

    fun update(transform: (ActiveTrackingUiState) -> ActiveTrackingUiState) {
        _state.value = transform(_state.value)
    }

    fun resetHrStats() {
        synchronized(hrSumLock) {
            hrSampleCount = 0
            hrSampleSum = 0L
            hrMax = 0
        }
    }

    fun recordHeartRateSamples(samples: List<HeartRateSample>) {
        val valid = samples.filter { it.bpm in 30..240 }
        if (valid.isEmpty()) return
        val latest = valid.maxByOrNull { it.timestampMs } ?: return
        val avg: Int
        val maxVal: Int
        synchronized(hrSumLock) {
            for (s in valid) {
                hrSampleCount++
                hrSampleSum += s.bpm
                if (s.bpm > hrMax) hrMax = s.bpm
            }
            avg = if (hrSampleCount > 0) (hrSampleSum.toDouble() / hrSampleCount).roundToInt() else 0
            maxVal = hrMax
        }
        _state.value = _state.value.copy(
            isWatchConnected = true,
            currentHeartRateBpm = latest.bpm,
            avgHeartRateBpm = avg,
            maxHeartRateBpm = maxVal,
            lastHrSampleMs = latest.timestampMs
        )
    }

    fun setWatchConnected(connected: Boolean) {
        val cur = _state.value
        if (cur.isWatchConnected == connected) return
        _state.value = if (connected) {
            cur.copy(isWatchConnected = true)
        } else {
            cur.copy(
                isWatchConnected = false,
                currentHeartRateBpm = null,
                lastHrSampleMs = 0L
            )
        }
    }

    fun setHrMonitoringEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(hrMonitoringEnabled = enabled)
    }

    fun latestHeartRateIfFresh(nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = 35_000L): Int? {
        val cur = _state.value
        if (!cur.isWatchConnected || !cur.hrMonitoringEnabled) return null
        val bpm = cur.currentHeartRateBpm ?: return null
        return if (cur.lastHrSampleMs > 0L && (nowMs - cur.lastHrSampleMs) <= maxAgeMs) bpm else null
    }

    fun consumeLastCompletedRideId() {
        _state.value = _state.value.copy(lastCompletedRideId = null)
    }

    fun clearStatusMessage() {
        _state.value = _state.value.copy(statusMessage = null)
    }

    fun resetToIdle(completedRideId: Long? = null, statusMessage: String? = null) {
        val keepWatchConnected = _state.value.isWatchConnected
        resetHrStats()
        _state.value = ActiveTrackingUiState(
            status = TrackingStatus.IDLE,
            isWatchConnected = keepWatchConnected,
            lastCompletedRideId = completedRideId,
            statusMessage = statusMessage
        )
    }
}
