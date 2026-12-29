package id.mototrack.app.domain.tracking

import id.mototrack.app.data.preferences.BatteryMode

data class GpsRequestSpec(
    val intervalMs: Long,
    val minIntervalMs: Long,
    val maxDelayMs: Long,
    val minDistanceMeters: Float,
    val highAccuracy: Boolean,
    val label: String
)

/**
 * Adaptive GPS & power-saving policy for motorcycle tracking.
 * Uses hardware batching and throttles cadence drastically while parked at transit stops.
 */
object AdaptiveGpsPolicy {
    const val DB_BATCH_FLUSH_COUNT = 15
    const val DB_BATCH_FLUSH_INTERVAL_MS = 20_000L
    const val NOTIFICATION_UPDATE_INTERVAL_MS = 10_000L
    const val WEAR_PUSH_MOVING_INTERVAL_MS = 2_000L
    const val WEAR_PUSH_IDLE_INTERVAL_MS = 10_000L

    fun resolveSpec(mode: BatteryMode, isStationaryTransit: Boolean): GpsRequestSpec {
        return when (mode) {
            BatteryMode.BALANCED_TOURING -> {
                if (isStationaryTransit) {
                    GpsRequestSpec(
                        intervalMs = 20_000L,
                        minIntervalMs = 10_000L,
                        maxDelayMs = 25_000L,
                        minDistanceMeters = 15f,
                        highAccuracy = false,
                        label = "Hemat • Transit"
                    )
                } else {
                    GpsRequestSpec(
                        intervalMs = 3_000L,
                        minIntervalMs = 2_000L,
                        maxDelayMs = 4_500L,
                        minDistanceMeters = 6f,
                        highAccuracy = true,
                        label = "Hemat • Touring"
                    )
                }
            }
            BatteryMode.HIGH_PRECISION -> {
                if (isStationaryTransit) {
                    GpsRequestSpec(
                        intervalMs = 8_000L,
                        minIntervalMs = 4_000L,
                        maxDelayMs = 10_000L,
                        minDistanceMeters = 10f,
                        highAccuracy = true,
                        label = "Presisi • Transit"
                    )
                } else {
                    GpsRequestSpec(
                        intervalMs = 1_500L,
                        minIntervalMs = 1_000L,
                        maxDelayMs = 0L,
                        minDistanceMeters = 0f,
                        highAccuracy = true,
                        label = "Presisi Tinggi"
                    )
                }
            }
        }
    }
}
