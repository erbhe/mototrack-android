package id.mototrack.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import id.mototrack.app.domain.model.RideSummary
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop

@Entity(tableName = "rides")
data class RideEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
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
) {
    fun toDomain(): RideSummary = RideSummary(
        id = id,
        title = title,
        startTimeMillis = startTimeMillis,
        endTimeMillis = endTimeMillis,
        totalDurationMs = totalDurationMs,
        movingDurationMs = movingDurationMs,
        stoppedDurationMs = stoppedDurationMs,
        distanceMeters = distanceMeters,
        avgSpeedKmh = avgSpeedKmh,
        maxSpeedKmh = maxSpeedKmh,
        isSnappedToRoad = isSnappedToRoad,
        rawPointCount = rawPointCount,
        snappedPointCount = snappedPointCount,
        stopCount = stopCount,
        notes = notes,
        elevationGainMeters = elevationGainMeters,
        elevationLossMeters = elevationLossMeters,
        avgHeartRateBpm = avgHeartRateBpm,
        maxHeartRateBpm = maxHeartRateBpm
    )
}

@Entity(
    tableName = "track_points",
    foreignKeys = [
        ForeignKey(
            entity = RideEntity::class,
            parentColumns = ["id"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("rideId"), Index(value = ["rideId", "timestampMillis"])]
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val rideId: Long,
    val latitude: Double,
    val longitude: Double,
    val timestampMillis: Long,
    val speedKmh: Float,
    val bearing: Float,
    val accuracyMeters: Float,
    val altitudeMeters: Double? = null,
    val heartRateBpm: Int? = null
) {
    fun toDomain(): RoutePoint = RoutePoint(
        latitude = latitude,
        longitude = longitude,
        timestampMillis = timestampMillis,
        speedKmh = speedKmh,
        bearing = bearing,
        accuracyMeters = accuracyMeters,
        isSnapped = false,
        altitudeMeters = altitudeMeters,
        heartRateBpm = heartRateBpm
    )
}

@Entity(
    tableName = "snapped_points",
    foreignKeys = [
        ForeignKey(
            entity = RideEntity::class,
            parentColumns = ["id"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("rideId"), Index(value = ["rideId", "timestampMillis"])]
)
data class SnappedPointEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val rideId: Long,
    val latitude: Double,
    val longitude: Double,
    val timestampMillis: Long,
    val speedKmh: Float,
    val bearing: Float,
    val altitudeMeters: Double? = null,
    val heartRateBpm: Int? = null
) {
    fun toDomain(): RoutePoint = RoutePoint(
        latitude = latitude,
        longitude = longitude,
        timestampMillis = timestampMillis,
        speedKmh = speedKmh,
        bearing = bearing,
        accuracyMeters = 2f,
        isSnapped = true,
        altitudeMeters = altitudeMeters,
        heartRateBpm = heartRateBpm
    )
}

@Entity(
    tableName = "ride_stops",
    foreignKeys = [
        ForeignKey(
            entity = RideEntity::class,
            parentColumns = ["id"],
            childColumns = ["rideId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("rideId")]
)
data class RideStopEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val rideId: Long,
    val sequenceNumber: Int,
    val latitude: Double,
    val longitude: Double,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val durationSeconds: Long,
    val category: String,
    val label: String,
    val isManual: Boolean
) {
    fun toDomain(): TransitStop = TransitStop(
        id = id,
        rideId = rideId,
        sequenceNumber = sequenceNumber,
        latitude = latitude,
        longitude = longitude,
        startTimeMillis = startTimeMillis,
        endTimeMillis = endTimeMillis,
        durationSeconds = durationSeconds,
        category = category,
        label = label,
        isManual = isManual
    )
}

@Entity(tableName = "address_cache")
data class AddressCacheEntity(
    @PrimaryKey
    val gridKey: String,
    val road: String,
    val village: String,
    val district: String,
    val city: String,
    val state: String,
    val updatedAtMillis: Long
)
