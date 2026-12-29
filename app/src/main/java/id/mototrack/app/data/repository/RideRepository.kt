package id.mototrack.app.data.repository

import id.mototrack.app.data.demo.DemoRideSeeder
import id.mototrack.app.data.local.AddressCacheEntity
import id.mototrack.app.data.local.RideDao
import id.mototrack.app.data.local.RideEntity
import id.mototrack.app.data.local.RideStopEntity
import id.mototrack.app.data.local.SnappedPointEntity
import id.mototrack.app.data.local.TrackPointEntity
import id.mototrack.app.data.preferences.MapProvider
import id.mototrack.app.domain.elevation.ElevationHelper
import id.mototrack.app.domain.geo.FullAddress
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.geo.NominatimGeocoder
import id.mototrack.app.domain.model.RideFullDetail
import id.mototrack.app.domain.model.RideSummary
import id.mototrack.app.domain.model.RoutePoint
import id.mototrack.app.domain.model.TransitStop
import id.mototrack.app.domain.roads.GoogleRoadsSnapper
import id.mototrack.app.domain.roads.OsrmRoadSnapper
import id.mototrack.app.domain.roads.SnapToRoadResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RideRepository(private val dao: RideDao) {

    fun observeRideSummaries(): Flow<List<RideSummary>> {
        return dao.observeAllRides().map { list -> list.map { it.toDomain() } }
    }

    suspend fun getRideDetail(rideId: Long): RideFullDetail? {
        val ride = dao.getRideById(rideId) ?: return null
        val raw = dao.getRawPoints(rideId).map { it.toDomain() }
        val snapped = dao.getSnappedPoints(rideId).map { it.toDomain() }
        val stops = dao.getStops(rideId).map { it.toDomain() }
        return RideFullDetail(
            summary = ride.toDomain(),
            rawPoints = raw,
            snappedPoints = snapped,
            stops = stops
        )
    }

    suspend fun createRideSession(title: String, startTimeMillis: Long, notes: String = ""): Long {
        return dao.insertRide(
            RideEntity(
                title = title,
                startTimeMillis = startTimeMillis,
                endTimeMillis = startTimeMillis,
                totalDurationMs = 0L,
                movingDurationMs = 0L,
                stoppedDurationMs = 0L,
                distanceMeters = 0.0,
                avgSpeedKmh = 0f,
                maxSpeedKmh = 0f,
                isSnappedToRoad = false,
                rawPointCount = 0,
                snappedPointCount = 0,
                stopCount = 0,
                notes = notes
            )
        )
    }

    suspend fun appendRawPoint(rideId: Long, point: RoutePoint) {
        dao.insertTrackPoint(
            TrackPointEntity(
                rideId = rideId,
                latitude = point.latitude,
                longitude = point.longitude,
                timestampMillis = point.timestampMillis,
                speedKmh = point.speedKmh,
                bearing = point.bearing,
                accuracyMeters = point.accuracyMeters,
                altitudeMeters = point.altitudeMeters,
                heartRateBpm = point.heartRateBpm
            )
        )
    }

    suspend fun appendRawPointsBatch(rideId: Long, points: List<RoutePoint>) {
        if (points.isEmpty()) return
        dao.insertTrackPoints(
            points.map { point ->
                TrackPointEntity(
                    rideId = rideId,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    timestampMillis = point.timestampMillis,
                    speedKmh = point.speedKmh,
                    bearing = point.bearing,
                    accuracyMeters = point.accuracyMeters,
                    altitudeMeters = point.altitudeMeters,
                    heartRateBpm = point.heartRateBpm
                )
            }
        )
    }

    suspend fun insertStop(rideId: Long, stop: TransitStop): Long {
        return dao.insertStop(
            RideStopEntity(
                rideId = rideId,
                sequenceNumber = stop.sequenceNumber,
                latitude = stop.latitude,
                longitude = stop.longitude,
                startTimeMillis = stop.startTimeMillis,
                endTimeMillis = stop.endTimeMillis,
                durationSeconds = stop.durationSeconds,
                category = stop.category,
                label = stop.label,
                isManual = stop.isManual
            )
        )
    }

    suspend fun updateStopDuration(stopId: Long, endTimeMillis: Long, durationSeconds: Long) {
        dao.updateStopDuration(stopId, endTimeMillis, durationSeconds)
    }

    suspend fun updateStopDetails(stopId: Long, label: String, category: String) {
        dao.updateStopDetails(stopId, label.trim(), category)
    }

    suspend fun finalizeRideSession(
        rideId: Long,
        title: String,
        startTimeMillis: Long,
        endTimeMillis: Long,
        totalDurationMs: Long,
        movingDurationMs: Long,
        stoppedDurationMs: Long,
        distanceMeters: Double,
        avgSpeedKmh: Float,
        maxSpeedKmh: Float,
        rawPointCount: Int,
        stopCount: Int,
        notes: String = "",
        elevationGainMeters: Double = 0.0,
        elevationLossMeters: Double = 0.0,
        avgHeartRateBpm: Int = 0,
        maxHeartRateBpm: Int = 0
    ) {
        val existing = dao.getRideById(rideId) ?: return
        dao.updateRide(
            existing.copy(
                title = title,
                startTimeMillis = startTimeMillis,
                endTimeMillis = endTimeMillis,
                totalDurationMs = totalDurationMs,
                movingDurationMs = movingDurationMs,
                stoppedDurationMs = stoppedDurationMs,
                distanceMeters = distanceMeters,
                avgSpeedKmh = avgSpeedKmh,
                maxSpeedKmh = maxSpeedKmh,
                rawPointCount = rawPointCount,
                stopCount = stopCount,
                notes = notes,
                elevationGainMeters = elevationGainMeters,
                elevationLossMeters = elevationLossMeters,
                avgHeartRateBpm = avgHeartRateBpm,
                maxHeartRateBpm = maxHeartRateBpm
            )
        )
    }

    suspend fun deleteRide(rideId: Long) {
        dao.deleteRideById(rideId)
    }

    suspend fun snapRideToRoad(
        rideId: Long,
        provider: MapProvider = MapProvider.OSM,
        googleApiKey: String = ""
    ): SnapToRoadResult {
        val detail = getRideDetail(rideId)
            ?: return SnapToRoadResult.Failure("Data perjalanan tidak ditemukan.")
        val result = when (provider) {
            MapProvider.OSM -> OsrmRoadSnapper.snapRidePoints(detail.rawPoints)
            MapProvider.GOOGLE -> GoogleRoadsSnapper.snapRidePoints(detail.rawPoints, googleApiKey)
        }
        if (result is SnapToRoadResult.Success) {
            val rawPoints = detail.rawPoints
            val entities = result.snappedPoints.map { pt ->
                val (alt, hr) = interpolateAltAndHr(rawPoints, pt.timestampMillis)
                SnappedPointEntity(
                    rideId = rideId,
                    latitude = pt.latitude,
                    longitude = pt.longitude,
                    timestampMillis = pt.timestampMillis,
                    speedKmh = pt.speedKmh,
                    bearing = pt.bearing,
                    altitudeMeters = pt.altitudeMeters ?: alt,
                    heartRateBpm = pt.heartRateBpm ?: hr
                )
            }
            val snappedDist = calculateTotalDistance(result.snappedPoints)
            val elevStats = ElevationHelper.computeStats(entities.map { it.toDomain() })
            dao.replaceSnappedPoints(
                rideId = rideId,
                snappedPoints = entities,
                recalculatedDistanceMeters = if (snappedDist > 10.0) snappedDist else null,
                elevationGainMeters = if (elevStats.gainMeters > 0.0 || elevStats.lossMeters > 0.0) elevStats.gainMeters else null,
                elevationLossMeters = if (elevStats.gainMeters > 0.0 || elevStats.lossMeters > 0.0) elevStats.lossMeters else null
            )
        }
        return result
    }

    suspend fun enrichRideElevation(rideId: Long): Result<Int> {
        val detail = getRideDetail(rideId)
            ?: return Result.failure(IllegalStateException("Data perjalanan tidak ditemukan."))
        val enrichedRawRes = ElevationHelper.enrichPointsOnline(detail.rawPoints)
        val enrichedRaw = enrichedRawRes.getOrElse { return Result.failure(it) }
        val stats = ElevationHelper.computeStats(enrichedRaw)
        dao.replaceRawPointsAndElevation(
            rideId = rideId,
            rawPoints = enrichedRaw.map { pt ->
                TrackPointEntity(
                    rideId = rideId,
                    latitude = pt.latitude,
                    longitude = pt.longitude,
                    timestampMillis = pt.timestampMillis,
                    speedKmh = pt.speedKmh,
                    bearing = pt.bearing,
                    accuracyMeters = pt.accuracyMeters,
                    altitudeMeters = pt.altitudeMeters,
                    heartRateBpm = pt.heartRateBpm
                )
            },
            gainMeters = stats.gainMeters,
            lossMeters = stats.lossMeters
        )
        if (detail.snappedPoints.size >= 2) {
            val updatedSnapped = detail.snappedPoints.map { pt ->
                val (alt, hr) = interpolateAltAndHr(enrichedRaw, pt.timestampMillis)
                SnappedPointEntity(
                    rideId = rideId,
                    latitude = pt.latitude,
                    longitude = pt.longitude,
                    timestampMillis = pt.timestampMillis,
                    speedKmh = pt.speedKmh,
                    bearing = pt.bearing,
                    altitudeMeters = alt ?: pt.altitudeMeters,
                    heartRateBpm = pt.heartRateBpm ?: hr
                )
            }
            dao.replaceSnappedPoints(
                rideId = rideId,
                snappedPoints = updatedSnapped,
                elevationGainMeters = stats.gainMeters,
                elevationLossMeters = stats.lossMeters
            )
        }
        return Result.success(enrichedRaw.count { it.altitudeMeters != null })
    }

    suspend fun resolveAddress(lat: Double, lon: Double): FullAddress? {
        val key = NominatimGeocoder.gridKey(lat, lon)
        val cached = dao.getCachedAddress(key)
        if (cached != null) {
            return FullAddress(
                road = cached.road,
                village = cached.village,
                district = cached.district,
                city = cached.city,
                state = cached.state
            )
        }
        val fetched = NominatimGeocoder.reverseGeocode(lat, lon) ?: return null
        dao.putCachedAddress(
            AddressCacheEntity(
                gridKey = key,
                road = fetched.road,
                village = fetched.village,
                district = fetched.district,
                city = fetched.city,
                state = fetched.state,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        return fetched
    }

    suspend fun seedDemoIfEmpty() {
        DemoRideSeeder.seedIfEmpty(dao)
    }

    suspend fun restoreDemoRides(): Int {
        return DemoRideSeeder.restoreDemoRides(dao)
    }

    private fun interpolateAltAndHr(rawPoints: List<RoutePoint>, targetMs: Long): Pair<Double?, Int?> {
        if (rawPoints.isEmpty()) return null to null
        if (targetMs <= rawPoints.first().timestampMillis) {
            return rawPoints.first().altitudeMeters to rawPoints.first().heartRateBpm
        }
        if (targetMs >= rawPoints.last().timestampMillis) {
            return rawPoints.last().altitudeMeters to rawPoints.last().heartRateBpm
        }
        var lo = 0
        var hi = rawPoints.size - 2
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val a = rawPoints[mid]
            val b = rawPoints[mid + 1]
            when {
                targetMs < a.timestampMillis -> hi = mid - 1
                targetMs > b.timestampMillis -> lo = mid + 1
                else -> {
                    val span = (b.timestampMillis - a.timestampMillis).toDouble()
                    val t = if (span > 0.0) ((targetMs - a.timestampMillis) / span).coerceIn(0.0, 1.0) else 0.0
                    val alt = when {
                        a.altitudeMeters != null && b.altitudeMeters != null ->
                            GeoMath.lerp(a.altitudeMeters, b.altitudeMeters, t)
                        else -> a.altitudeMeters ?: b.altitudeMeters
                    }
                    val hr = when {
                        a.heartRateBpm != null && b.heartRateBpm != null ->
                            GeoMath.lerp(a.heartRateBpm.toDouble(), b.heartRateBpm.toDouble(), t).toInt()
                        else -> a.heartRateBpm ?: b.heartRateBpm
                    }
                    return alt to hr
                }
            }
        }
        return rawPoints[lo.coerceIn(0, rawPoints.lastIndex)].let { it.altitudeMeters to it.heartRateBpm }
    }

    private fun calculateTotalDistance(points: List<RoutePoint>): Double {
        var total = 0.0
        for (i in 1 until points.size) {
            total += GeoMath.haversineMeters(
                points[i - 1].latitude,
                points[i - 1].longitude,
                points[i].latitude,
                points[i].longitude
            )
        }
        return total
    }
}
