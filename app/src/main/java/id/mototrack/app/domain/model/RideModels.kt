package id.mototrack.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class RoutePoint(
    val latitude: Double,
    val longitude: Double,
    val timestampMillis: Long,
    val speedKmh: Float,
    val bearing: Float,
    val accuracyMeters: Float = 5f,
    val isSnapped: Boolean = false,
    val altitudeMeters: Double? = null,
    val heartRateBpm: Int? = null
)

@Serializable
data class TransitStop(
    val id: Long = 0,
    val rideId: Long = 0,
    val sequenceNumber: Int,
    val latitude: Double,
    val longitude: Double,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val durationSeconds: Long,
    val category: String,
    val label: String,
    val isManual: Boolean
)

@Serializable
data class RideSummary(
    val id: Long,
    val title: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val totalDurationMs: Long,
    val movingDurationMs: Long,
    val stoppedDurationMs: Long,
    val distanceMeters: Double,
    val avgSpeedKmh: Float,
    val maxSpeedKmh: Float,
    val isSnappedToRoad: Boolean,
    val rawPointCount: Int,
    val snappedPointCount: Int,
    val stopCount: Int,
    val notes: String = "",
    val elevationGainMeters: Double = 0.0,
    val elevationLossMeters: Double = 0.0,
    val avgHeartRateBpm: Int = 0,
    val maxHeartRateBpm: Int = 0
)

@Serializable
data class RideFullDetail(
    val summary: RideSummary,
    val rawPoints: List<RoutePoint>,
    val snappedPoints: List<RoutePoint>,
    val stops: List<TransitStop>
) {
    fun activeRoutePoints(preferSnapped: Boolean): List<RoutePoint> {
        return if (preferSnapped && snappedPoints.size >= 2) snappedPoints else rawPoints
    }
}

enum class TransitCategory(val code: String, val displayName: String) {
    SPBU("SPBU", "SPBU / Isi Bensin"),
    MINIMARKET("MINIMARKET", "Minimarket"),
    REST("ISTIRAHAT", "Istirahat / Kopi"),
    WORKSHOP("BENGKEL", "Bengkel / Tambal Ban"),
    PARKING("PARKIR", "Parkir / Transit"),
    AUTO("TRANSIT", "Transit Otomatis");

    companion object {
        fun fromCode(code: String): TransitCategory {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
        }
    }
}
