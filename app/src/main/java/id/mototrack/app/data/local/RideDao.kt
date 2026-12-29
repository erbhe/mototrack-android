package id.mototrack.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RideDao {
    @Query("SELECT * FROM rides ORDER BY startTimeMillis DESC")
    fun observeAllRides(): Flow<List<RideEntity>>

    @Query("SELECT COUNT(*) FROM rides")
    suspend fun getRideCount(): Int

    @Query("SELECT * FROM rides WHERE id = :rideId")
    suspend fun getRideById(rideId: Long): RideEntity?

    @Query("SELECT * FROM rides WHERE id = :rideId")
    fun observeRideById(rideId: Long): Flow<RideEntity?>

    @Query("SELECT * FROM track_points WHERE rideId = :rideId ORDER BY timestampMillis ASC")
    suspend fun getRawPoints(rideId: Long): List<TrackPointEntity>

    @Query("SELECT * FROM snapped_points WHERE rideId = :rideId ORDER BY timestampMillis ASC")
    suspend fun getSnappedPoints(rideId: Long): List<SnappedPointEntity>

    @Query("SELECT * FROM ride_stops WHERE rideId = :rideId ORDER BY sequenceNumber ASC")
    suspend fun getStops(rideId: Long): List<RideStopEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRide(ride: RideEntity): Long

    @Update
    suspend fun updateRide(ride: RideEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrackPoint(point: TrackPointEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrackPoints(points: List<TrackPointEntity>)

    @Query("DELETE FROM track_points WHERE rideId = :rideId")
    suspend fun deleteTrackPoints(rideId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSnappedPoints(points: List<SnappedPointEntity>)

    @Query("DELETE FROM snapped_points WHERE rideId = :rideId")
    suspend fun deleteSnappedPoints(rideId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStop(stop: RideStopEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStops(stops: List<RideStopEntity>)

    @Query("UPDATE ride_stops SET label = :label, category = :category WHERE id = :stopId")
    suspend fun updateStopDetails(stopId: Long, label: String, category: String)

    @Query("UPDATE ride_stops SET endTimeMillis = :endTimeMillis, durationSeconds = :durationSeconds WHERE id = :stopId")
    suspend fun updateStopDuration(stopId: Long, endTimeMillis: Long, durationSeconds: Long)

    @Query("DELETE FROM rides WHERE id = :rideId")
    suspend fun deleteRideById(rideId: Long)

    @Query("SELECT title FROM rides")
    suspend fun getAllRideTitles(): List<String>

    @Query("SELECT * FROM address_cache WHERE gridKey = :gridKey LIMIT 1")
    suspend fun getCachedAddress(gridKey: String): AddressCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCachedAddress(entry: AddressCacheEntity)

    @Transaction
    suspend fun insertCompleteRide(
        ride: RideEntity,
        rawPoints: List<TrackPointEntity>,
        snappedPoints: List<SnappedPointEntity>,
        stops: List<RideStopEntity>
    ): Long {
        val rideId = insertRide(ride)
        if (rawPoints.isNotEmpty()) {
            insertTrackPoints(rawPoints.map { it.copy(rideId = rideId) })
        }
        if (snappedPoints.isNotEmpty()) {
            insertSnappedPoints(snappedPoints.map { it.copy(rideId = rideId) })
        }
        if (stops.isNotEmpty()) {
            insertStops(stops.map { it.copy(rideId = rideId) })
        }
        return rideId
    }

    @Transaction
    suspend fun replaceRawPointsAndElevation(
        rideId: Long,
        rawPoints: List<TrackPointEntity>,
        gainMeters: Double,
        lossMeters: Double
    ) {
        deleteTrackPoints(rideId)
        if (rawPoints.isNotEmpty()) {
            insertTrackPoints(rawPoints.map { it.copy(rideId = rideId) })
        }
        val existing = getRideById(rideId) ?: return
        updateRide(
            existing.copy(
                elevationGainMeters = gainMeters,
                elevationLossMeters = lossMeters
            )
        )
    }

    @Transaction
    suspend fun replaceSnappedPoints(
        rideId: Long,
        snappedPoints: List<SnappedPointEntity>,
        recalculatedDistanceMeters: Double? = null,
        elevationGainMeters: Double? = null,
        elevationLossMeters: Double? = null
    ) {
        deleteSnappedPoints(rideId)
        if (snappedPoints.isNotEmpty()) {
            insertSnappedPoints(snappedPoints.map { it.copy(rideId = rideId) })
        }
        val existing = getRideById(rideId) ?: return
        val newDist = recalculatedDistanceMeters ?: existing.distanceMeters
        val newAvg = if (existing.movingDurationMs > 0L) {
            ((newDist / (existing.movingDurationMs / 1000.0)) * 3.6).toFloat()
        } else {
            existing.avgSpeedKmh
        }
        updateRide(
            existing.copy(
                isSnappedToRoad = snappedPoints.size >= 2,
                snappedPointCount = snappedPoints.size,
                distanceMeters = newDist,
                avgSpeedKmh = newAvg,
                elevationGainMeters = elevationGainMeters ?: existing.elevationGainMeters,
                elevationLossMeters = elevationLossMeters ?: existing.elevationLossMeters
            )
        )
    }
}
