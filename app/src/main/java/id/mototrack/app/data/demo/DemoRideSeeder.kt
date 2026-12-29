package id.mototrack.app.data.demo

import id.mototrack.app.data.local.RideDao
import id.mototrack.app.data.local.RideEntity
import id.mototrack.app.data.local.RideStopEntity
import id.mototrack.app.data.local.TrackPointEntity
import id.mototrack.app.domain.elevation.ElevationHelper
import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.TransitCategory
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Seeds 2 realistic Indonesian motorcycle rides on first launch so the user can immediately explore
 * speed zones, time zones, transit stops, elevation profile, heart rate BPM, fuel estimation,
 * animated playback, and GPX/JSON export.
 */
object DemoRideSeeder {
    private const val BANDUNG_TITLE = "Sunmori Bandung – Lembang (Dago – Punclut)"
    private const val JAKARTA_TITLE = "Commute Pagi Lebak Bulus – Sudirman"

    suspend fun seedIfEmpty(dao: RideDao) {
        if (dao.getRideCount() == 0) {
            seedBandungRide(dao)
            seedJakartaRide(dao)
        }
    }

    suspend fun restoreDemoRides(dao: RideDao): Int {
        val existingTitles = dao.getAllRideTitles().toSet()
        var inserted = 0
        if (BANDUNG_TITLE !in existingTitles) {
            seedBandungRide(dao)
            inserted++
        }
        if (JAKARTA_TITLE !in existingTitles) {
            seedJakartaRide(dao)
            inserted++
        }
        return inserted
    }

    private data class WaypointSpec(
        val lat: Double,
        val lon: Double,
        val targetSpeedKmh: Float,
        val altitudeMeters: Double,
        val stopDurationSeconds: Long = 0L,
        val stopCategory: String = TransitCategory.AUTO.code,
        val stopLabel: String = ""
    )

    private suspend fun seedBandungRide(dao: RideDao) {
        val now = System.currentTimeMillis()
        val startMs = now - 6 * 3_600_000L

        // Curvy Bandung (Dago Bawah ~720 mdpl -> Dago Atas -> Punclut ~1120 -> Lembang ~1300 mdpl)
        val waypoints = listOf(
            WaypointSpec(-6.89380, 107.61290, 28f, 720.0),
            WaypointSpec(-6.88910, 107.61340, 34f, 742.0),
            WaypointSpec(-6.88420, 107.61405, 18f, 768.0),
            WaypointSpec(-6.87880, 107.61520, 46f, 805.0),
            WaypointSpec(-6.87320, 107.61710, 52f, 845.0),
            WaypointSpec(
                -6.86740, 107.61950, 0f, 878.0,
                stopDurationSeconds = 210L,
                stopCategory = TransitCategory.SPBU.code,
                stopLabel = "SPBU Dago Atas"
            ),
            WaypointSpec(-6.86150, 107.62190, 42f, 922.0),
            WaypointSpec(-6.85590, 107.62480, 58f, 968.0),
            WaypointSpec(-6.85010, 107.62610, 68f, 1024.0),
            WaypointSpec(-6.84420, 107.62430, 76f, 1075.0),
            WaypointSpec(-6.83840, 107.62270, 55f, 1118.0),
            WaypointSpec(-6.83250, 107.62380, 38f, 1148.0),
            WaypointSpec(-6.82730, 107.62490, 24f, 1192.0),
            WaypointSpec(-6.82260, 107.62320, 48f, 1236.0),
            WaypointSpec(-6.81910, 107.62090, 62f, 1265.0),
            WaypointSpec(
                -6.81680, 107.61840, 0f, 1280.0,
                stopDurationSeconds = 375L,
                stopCategory = TransitCategory.REST.code,
                stopLabel = "Warung Kopi Lembang"
            ),
            WaypointSpec(-6.81530, 107.62250, 44f, 1298.0),
            WaypointSpec(-6.81420, 107.62790, 66f, 1284.0),
            WaypointSpec(-6.81360, 107.63310, 82f, 1262.0),
            WaypointSpec(-6.81510, 107.63780, 54f, 1245.0),
            WaypointSpec(-6.81720, 107.64160, 32f, 1238.0),
            WaypointSpec(-6.81850, 107.64420, 16f, 1232.0)
        )

        insertGeneratedRide(
            dao = dao,
            title = BANDUNG_TITLE,
            notes = "Rute contoh Sunmori lengkap dengan tanjakan 720–1.298 mdpl, detak jantung Galaxy Watch, zona kecepatan 16–82 km/j, dan 2 titik transit.",
            startTimeMillis = startMs,
            waypoints = waypoints,
            curveAmplitude = 0.00055,
            baseHeartRate = 84
        )
    }

    private suspend fun seedJakartaRide(dao: RideDao) {
        val now = System.currentTimeMillis()
        val startMs = now - 26 * 3_600_000L

        // Flat urban Jakarta corridor (Lebak Bulus ~46 mdpl -> Sudirman ~24 mdpl)
        val waypoints = listOf(
            WaypointSpec(-6.28920, 106.77450, 22f, 46.0),
            WaypointSpec(-6.28410, 106.77980, 15f, 44.0),
            WaypointSpec(-6.27840, 106.78320, 36f, 42.0),
            WaypointSpec(-6.27120, 106.78390, 52f, 39.0),
            WaypointSpec(-6.26430, 106.78290, 64f, 36.0),
            WaypointSpec(-6.25680, 106.78170, 58f, 33.0),
            WaypointSpec(-6.24940, 106.78310, 19f, 31.0),
            WaypointSpec(
                -6.24420, 106.78590, 0f, 30.0,
                stopDurationSeconds = 165L,
                stopCategory = TransitCategory.MINIMARKET.code,
                stopLabel = "Minimarket Transit Gandaria"
            ),
            WaypointSpec(-6.23890, 106.79010, 48f, 29.0),
            WaypointSpec(-6.23310, 106.79540, 62f, 27.0),
            WaypointSpec(-6.22860, 106.79980, 68f, 26.0),
            WaypointSpec(-6.22390, 106.80340, 41f, 25.0),
            WaypointSpec(-6.21940, 106.80870, 28f, 24.0),
            WaypointSpec(-6.21480, 106.81410, 54f, 23.0),
            WaypointSpec(-6.21020, 106.81860, 46f, 23.0),
            WaypointSpec(-6.20630, 106.82140, 17f, 22.0)
        )

        insertGeneratedRide(
            dao = dao,
            title = JAKARTA_TITLE,
            notes = "Rute contoh perjalanan harian dalam kota dengan variasi macet (< 20 km/j), elevasi landai, detak jantung, dan 1 transit minimarket.",
            startTimeMillis = startMs,
            waypoints = waypoints,
            curveAmplitude = 0.00032,
            baseHeartRate = 80
        )
    }

    private suspend fun insertGeneratedRide(
        dao: RideDao,
        title: String,
        notes: String,
        startTimeMillis: Long,
        waypoints: List<WaypointSpec>,
        curveAmplitude: Double,
        baseHeartRate: Int
    ) {
        val rawPoints = mutableListOf<TrackPointEntity>()
        val stops = mutableListOf<RideStopEntity>()

        var currentTime = startTimeMillis
        var totalDistance = 0.0
        var movingDurationMs = 0L
        var stoppedDurationMs = 0L
        var maxSpeed = 0f
        var stopSeq = 1

        for (i in 0 until waypoints.lastIndex) {
            val from = waypoints[i]
            val to = waypoints[i + 1]

            if (from.stopDurationSeconds > 0L) {
                val stopStart = currentTime
                val stopEnd = stopStart + from.stopDurationSeconds * 1000L
                stops.add(
                    RideStopEntity(
                        rideId = 0,
                        sequenceNumber = stopSeq++,
                        latitude = from.lat,
                        longitude = from.lon,
                        startTimeMillis = stopStart,
                        endTimeMillis = stopEnd,
                        durationSeconds = from.stopDurationSeconds,
                        category = from.stopCategory,
                        label = from.stopLabel,
                        isManual = false
                    )
                )
                val restingHr = (baseHeartRate - 6).coerceAtLeast(68)
                rawPoints.add(
                    TrackPointEntity(
                        rideId = 0,
                        latitude = from.lat,
                        longitude = from.lon,
                        timestampMillis = stopStart,
                        speedKmh = 0f,
                        bearing = rawPoints.lastOrNull()?.bearing ?: 0f,
                        accuracyMeters = 4.0f,
                        altitudeMeters = from.altitudeMeters,
                        heartRateBpm = restingHr + 2
                    )
                )
                rawPoints.add(
                    TrackPointEntity(
                        rideId = 0,
                        latitude = from.lat,
                        longitude = from.lon,
                        timestampMillis = stopEnd,
                        speedKmh = 0f,
                        bearing = rawPoints.lastOrNull()?.bearing ?: 0f,
                        accuracyMeters = 4.0f,
                        altitudeMeters = from.altitudeMeters,
                        heartRateBpm = restingHr
                    )
                )
                stoppedDurationMs += from.stopDurationSeconds * 1000L
                currentTime = stopEnd
            }

            val baseSpeed = if (to.targetSpeedKmh > 5f) to.targetSpeedKmh else 32f
            val subSteps = 10
            val sideSign = if (i % 2 == 0) 1.0 else -1.0
            val dLat = to.lat - from.lat
            val dLon = to.lon - from.lon
            val segLen = kotlin.math.hypot(dLat, dLon).coerceAtLeast(1e-6)
            val perpLat = -dLon / segLen
            val perpLon = dLat / segLen
            val isClimbing = to.altitudeMeters - from.altitudeMeters > 10.0

            for (s in 0 until subSteps) {
                val frac = s.toDouble() / subSteps
                val nextFrac = (s + 1).toDouble() / subSteps
                val curveOffset = sin(frac * Math.PI) * curveAmplitude * sideSign
                val nextCurveOffset = sin(nextFrac * Math.PI) * curveAmplitude * sideSign

                val lat = GeoMath.lerp(from.lat, to.lat, frac) + perpLat * curveOffset
                val lon = GeoMath.lerp(from.lon, to.lon, frac) + perpLon * curveOffset
                val nLat = GeoMath.lerp(from.lat, to.lat, nextFrac) + perpLat * nextCurveOffset
                val nLon = GeoMath.lerp(from.lon, to.lon, nextFrac) + perpLon * nextCurveOffset

                val stepDist = GeoMath.haversineMeters(lat, lon, nLat, nLon)
                val speedWave = 1.0 + 0.10 * sin((i * 3 + s) * 0.7)
                val stepSpeed = (baseSpeed * speedWave).toFloat().coerceIn(8f, 92f)
                val stepDurMs = ((stepDist / (stepSpeed / 3.6)) * 1000.0).toLong().coerceAtLeast(1000L)
                val bearing = GeoMath.bearingDegrees(lat, lon, nLat, nLon)
                val alt = GeoMath.lerp(from.altitudeMeters, to.altitudeMeters, frac) + sin(s * 0.8) * 1.6
                val hrWave = sin((i * 5 + s) * 0.45) * 4.5
                val hr = (baseHeartRate + (stepSpeed * 0.42f) + (if (isClimbing) 8 else 0) + hrWave)
                    .roundToInt()
                    .coerceIn(70, 146)

                rawPoints.add(
                    TrackPointEntity(
                        rideId = 0,
                        latitude = lat,
                        longitude = lon,
                        timestampMillis = currentTime,
                        speedKmh = stepSpeed,
                        bearing = bearing,
                        accuracyMeters = 4.5f,
                        altitudeMeters = alt,
                        heartRateBpm = hr
                    )
                )

                totalDistance += stepDist
                movingDurationMs += stepDurMs
                if (stepSpeed > maxSpeed) maxSpeed = stepSpeed
                currentTime += stepDurMs
            }
        }

        val lastWp = waypoints.last()
        rawPoints.add(
            TrackPointEntity(
                rideId = 0,
                latitude = lastWp.lat,
                longitude = lastWp.lon,
                timestampMillis = currentTime,
                speedKmh = lastWp.targetSpeedKmh.coerceAtLeast(0f),
                bearing = rawPoints.lastOrNull()?.bearing ?: 0f,
                accuracyMeters = 4.0f,
                altitudeMeters = lastWp.altitudeMeters,
                heartRateBpm = baseHeartRate + 6
            )
        )

        val totalDur = (currentTime - startTimeMillis).coerceAtLeast(1L)
        val avgSpeed = if (movingDurationMs > 0L) {
            ((totalDistance / (movingDurationMs / 1000.0)) * 3.6).toFloat()
        } else 0f
        val elevStats = ElevationHelper.computeStats(rawPoints.map { it.toDomain() })
        val hrs = rawPoints.mapNotNull { it.heartRateBpm }.filter { it > 30 }
        val avgHr = if (hrs.isNotEmpty()) hrs.average().roundToInt() else 0
        val maxHr = hrs.maxOrNull() ?: 0

        val ride = RideEntity(
            title = title,
            startTimeMillis = startTimeMillis,
            endTimeMillis = currentTime,
            totalDurationMs = totalDur,
            movingDurationMs = movingDurationMs,
            stoppedDurationMs = stoppedDurationMs,
            distanceMeters = totalDistance,
            avgSpeedKmh = avgSpeed,
            maxSpeedKmh = maxSpeed,
            isSnappedToRoad = false,
            rawPointCount = rawPoints.size,
            snappedPointCount = 0,
            stopCount = stops.size,
            notes = notes,
            elevationGainMeters = elevStats.gainMeters,
            elevationLossMeters = elevStats.lossMeters,
            avgHeartRateBpm = avgHr,
            maxHeartRateBpm = maxHr
        )

        dao.insertCompleteRide(ride, rawPoints, emptyList(), stops)
    }
}
