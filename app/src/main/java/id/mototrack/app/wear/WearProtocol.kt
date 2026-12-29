package id.mototrack.app.wear

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object WearProtocol {
    const val PATH_TELEMETRY = "/mototrack/telemetry"
    const val PATH_FEEDBACK = "/mototrack/feedback"
    const val PATH_HR_BATCH = "/mototrack/hr"

    const val CMD_START_GPS = "/mototrack/cmd/start_gps"
    const val CMD_START_SIM = "/mototrack/cmd/start_sim"
    const val CMD_PAUSE = "/mototrack/cmd/pause"
    const val CMD_RESUME = "/mototrack/cmd/resume"
    const val CMD_MARK_TRANSIT = "/mototrack/cmd/mark_transit"
    const val CMD_STOP_SAVE = "/mototrack/cmd/stop_save"
    const val CMD_TOGGLE_HR = "/mototrack/cmd/toggle_hr"
    const val CMD_PING = "/mototrack/cmd/ping"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeTelemetry(payload: WearTelemetryPayload): ByteArray {
        return json.encodeToString(payload).toByteArray(Charsets.UTF_8)
    }

    fun decodeTelemetry(bytes: ByteArray): WearTelemetryPayload? {
        return try {
            json.decodeFromString<WearTelemetryPayload>(bytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    fun encodeHeartRateBatch(payload: HeartRateBatchPayload): ByteArray {
        return json.encodeToString(payload).toByteArray(Charsets.UTF_8)
    }

    fun decodeHeartRateBatch(bytes: ByteArray): HeartRateBatchPayload? {
        return try {
            json.decodeFromString<HeartRateBatchPayload>(bytes.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }
}

@Serializable
data class HeartRateSample(
    val timestampMs: Long,
    val bpm: Int
)

@Serializable
data class HeartRateBatchPayload(
    val samples: List<HeartRateSample> = emptyList()
)

@Serializable
data class WearTelemetryPayload(
    val status: String = "IDLE",
    val isSimulation: Boolean = false,
    val speedKmh: Float = 0f,
    val avgSpeedKmh: Float = 0f,
    val maxSpeedKmh: Float = 0f,
    val distanceMeters: Double = 0.0,
    val totalDurationMs: Long = 0L,
    val movingDurationMs: Long = 0L,
    val stopCount: Int = 0,
    val activeTransitLabel: String = "",
    val activeTransitDurationSec: Long = 0L,
    val candidateStopElapsedSec: Long = 0L,
    val candidateStopRemainingSec: Long = 0L,
    val batteryModeLabel: String = "Hemat",
    val isStationaryPowerSave: Boolean = false,
    val hrMonitoringEnabled: Boolean = true,
    val latestHeartRateBpm: Int = 0,
    val feedbackMessage: String = "",
    val timestampMs: Long = 0L
)
