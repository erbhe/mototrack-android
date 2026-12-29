package id.mototrack.app.domain.roads

import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.RoutePoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

@Serializable
private data class OsrmMatchResponse(
    val code: String = "",
    val matchings: List<OsrmMatching> = emptyList(),
    val tracepoints: List<OsrmTracepoint?> = emptyList(),
    val message: String? = null
)

@Serializable
private data class OsrmRouteResponse(
    val code: String = "",
    val routes: List<OsrmRoute> = emptyList(),
    val message: String? = null
)

@Serializable
private data class OsrmMatching(
    val geometry: OsrmGeometry,
    val confidence: Double = 0.0
)

@Serializable
private data class OsrmRoute(
    val geometry: OsrmGeometry,
    val distance: Double = 0.0,
    val duration: Double = 0.0
)

@Serializable
private data class OsrmGeometry(
    val type: String = "LineString",
    /** GeoJSON coordinate order is [longitude, latitude] */
    val coordinates: List<List<Double>> = emptyList()
)

@Serializable
private data class OsrmTracepoint(
    @SerialName("matchings_index")
    val matchingsIndex: Int = 0,
    @SerialName("waypoint_index")
    val waypointIndex: Int = 0,
    /** [longitude, latitude] */
    val location: List<Double> = emptyList(),
    val distance: Double = 0.0,
    val name: String = ""
)

/**
 * Free, zero-API-key road snapping using OpenStreetMap road data via OSRM Map Matching API.
 * Uses primary router.project-osrm.org with automatic fallback to routing.openstreetmap.de/routed-car,
 * and falls back to OSRM /route/v1/driving if sparse GPS points return "NoMatch".
 *
 * IMPORTANT: OSRM URLs and GeoJSON geometries strictly use [longitude, latitude] order.
 */
object OsrmRoadSnapper {
    const val PRIMARY_BASE_URL = "https://router.project-osrm.org"
    const val FALLBACK_BASE_URL = "https://routing.openstreetmap.de/routed-car"
    const val USER_AGENT = "MotoTrack-Android/1.1.0-osm"

    const val BATCH_SIZE = 75
    const val OVERLAP_SIZE = 5
    const val BATCH_STEP = BATCH_SIZE - OVERLAP_SIZE // 70

    private const val MAX_ROUTE_FALLBACK_WAYPOINTS = 25
    private val json = Json { ignoreUnknownKeys = true }

    fun buildBatches(points: List<RoutePoint>): List<List<RoutePoint>> {
        if (points.size <= BATCH_SIZE) return listOf(points)
        val batches = mutableListOf<List<RoutePoint>>()
        var start = 0
        while (start < points.size) {
            val end = (start + BATCH_SIZE).coerceAtMost(points.size)
            batches.add(points.subList(start, end))
            if (end == points.size) break
            start += BATCH_STEP
        }
        return batches
    }

    fun buildMatchUrl(batch: List<RoutePoint>, baseUrl: String = PRIMARY_BASE_URL): String {
        val coords = batch.joinToString(separator = ";") { pt ->
            String.format(Locale.US, "%.6f,%.6f", pt.longitude, pt.latitude)
        }
        val radiuses = batch.joinToString(separator = ";") { pt ->
            pt.accuracyMeters.coerceIn(20f, 45f).toInt().toString()
        }
        return "$baseUrl/match/v1/driving/$coords?overview=full&geometries=geojson&gaps=ignore&tidy=true&radiuses=$radiuses"
    }

    fun buildRouteFallbackUrl(batch: List<RoutePoint>, baseUrl: String = PRIMARY_BASE_URL): String {
        val sampled = subsamplePreservingEnds(batch, MAX_ROUTE_FALLBACK_WAYPOINTS)
        val coords = sampled.joinToString(separator = ";") { pt ->
            String.format(Locale.US, "%.6f,%.6f", pt.longitude, pt.latitude)
        }
        return "$baseUrl/route/v1/driving/$coords?overview=full&geometries=geojson"
    }

    private fun subsamplePreservingEnds(points: List<RoutePoint>, maxCount: Int): List<RoutePoint> {
        if (points.size <= maxCount || maxCount < 2) return points
        val out = ArrayList<RoutePoint>(maxCount)
        val step = (points.size - 1).toDouble() / (maxCount - 1).toDouble()
        for (i in 0 until maxCount) {
            val idx = Math.round(i * step).toInt().coerceIn(0, points.lastIndex)
            out.add(points[idx])
        }
        return out
    }

    /**
     * Parses an OSRM /match/v1/driving GeoJSON response and maps timestamps, speeds, and bearings
     * onto every snapped road vertex via monotonic tracepoint anchoring + cumulative arc-length interpolation.
     */
    fun parseAndInterpolateMatchResponse(
        responseBody: String,
        originalBatch: List<RoutePoint>
    ): List<RoutePoint> {
        if (originalBatch.isEmpty()) return emptyList()
        val parsed = json.decodeFromString<OsrmMatchResponse>(responseBody)
        if (!parsed.code.equals("Ok", ignoreCase = true) || parsed.matchings.isEmpty()) {
            return emptyList()
        }

        val combined = mutableListOf<RoutePoint>()
        var lastTimestamp = originalBatch.first().timestampMillis

        for (mIdx in parsed.matchings.indices) {
            val coords = parsed.matchings[mIdx].geometry.coordinates
                .filter { it.size >= 2 }
                .map { it[1] to it[0] } // convert GeoJSON [lon, lat] -> (lat, lon)
            if (coords.isEmpty()) continue

            // Collect matched input points belonging to this matching index
            val matchedInputs = mutableListOf<Triple<Int, Double, Double>>() // (origIdx, lat, lon)
            for (origIdx in parsed.tracepoints.indices) {
                if (origIdx !in originalBatch.indices) break
                val tp = parsed.tracepoints[origIdx] ?: continue
                if (tp.matchingsIndex == mIdx && tp.location.size >= 2) {
                    matchedInputs.add(Triple(origIdx, tp.location[1], tp.location[0]))
                }
            }

            val anchorPairs = mutableListOf<Pair<Int, Int>>() // (vertexIndexInCoords, origBatchIndex)
            if (matchedInputs.isNotEmpty()) {
                var searchStart = 0
                for ((origIdx, tpLat, tpLon) in matchedInputs) {
                    val bestIdx = findNearestVertexMonotonic(coords, tpLat, tpLon, searchStart)
                    if (anchorPairs.isEmpty() || bestIdx > anchorPairs.last().first) {
                        anchorPairs.add(bestIdx to origIdx)
                    } else if (bestIdx == anchorPairs.last().first) {
                        // Prefer newer anchor timestamp at identical vertex if we have none later
                        anchorPairs[anchorPairs.lastIndex] = bestIdx to origIdx
                    }
                    searchStart = bestIdx
                }
            }

            val segmentPoints = interpolateVertices(
                coords = coords,
                anchorPairs = anchorPairs,
                originalBatch = originalBatch,
                minTimestampFloor = if (combined.isEmpty()) originalBatch.first().timestampMillis else lastTimestamp
            )
            if (segmentPoints.isNotEmpty()) {
                lastTimestamp = segmentPoints.last().timestampMillis
                combined.addAll(segmentPoints)
            }
        }

        return combined
    }

    /**
     * Parses an OSRM /route/v1/driving GeoJSON fallback response when map matching reports NoMatch.
     */
    fun parseAndInterpolateRouteResponse(
        responseBody: String,
        originalBatch: List<RoutePoint>
    ): List<RoutePoint> {
        if (originalBatch.isEmpty()) return emptyList()
        val parsed = json.decodeFromString<OsrmRouteResponse>(responseBody)
        if (!parsed.code.equals("Ok", ignoreCase = true) || parsed.routes.isEmpty()) {
            return emptyList()
        }
        val coords = parsed.routes.first().geometry.coordinates
            .filter { it.size >= 2 }
            .map { it[1] to it[0] } // [lon, lat] -> (lat, lon)
        if (coords.isEmpty()) return emptyList()

        val sampled = subsamplePreservingEnds(originalBatch, MAX_ROUTE_FALLBACK_WAYPOINTS)
        val anchorPairs = mutableListOf<Pair<Int, Int>>()
        var searchStart = 0
        for (sPt in sampled) {
            val origIdx = originalBatch.indexOfFirst { it.timestampMillis == sPt.timestampMillis }
                .takeIf { it >= 0 } ?: continue
            val vIdx = findNearestVertexMonotonic(coords, sPt.latitude, sPt.longitude, searchStart)
            if (anchorPairs.isEmpty() || vIdx > anchorPairs.last().first) {
                anchorPairs.add(vIdx to origIdx)
            }
            searchStart = vIdx
        }

        return interpolateVertices(
            coords = coords,
            anchorPairs = anchorPairs,
            originalBatch = originalBatch,
            minTimestampFloor = originalBatch.first().timestampMillis
        )
    }

    private fun findNearestVertexMonotonic(
        coords: List<Pair<Double, Double>>,
        targetLat: Double,
        targetLon: Double,
        startIdx: Int
    ): Int {
        var bestIdx = startIdx.coerceIn(0, coords.lastIndex)
        var bestDist = Double.MAX_VALUE
        for (i in bestIdx until coords.size) {
            val (lat, lon) = coords[i]
            val d = GeoMath.haversineMeters(targetLat, targetLon, lat, lon)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            } else if (d > bestDist + 250.0 && bestDist < 25.0) {
                // Early exit once clearly moving past a close match
                break
            }
        }
        return bestIdx
    }

    private fun interpolateVertices(
        coords: List<Pair<Double, Double>>,
        anchorPairs: List<Pair<Int, Int>>,
        originalBatch: List<RoutePoint>,
        minTimestampFloor: Long
    ): List<RoutePoint> {
        val timestamps = LongArray(coords.size)
        val speeds = FloatArray(coords.size)

        if (anchorPairs.size < 2) {
            val firstOrig = anchorPairs.firstOrNull()?.second?.let { originalBatch[it] } ?: originalBatch.first()
            val lastOrig = originalBatch.last()
            assignByArcLength(
                coords = coords,
                fromIdx = 0,
                toIdx = coords.lastIndex,
                startTime = maxOf(minTimestampFloor, firstOrig.timestampMillis),
                endTime = maxOf(minTimestampFloor, lastOrig.timestampMillis),
                startSpeed = firstOrig.speedKmh,
                endSpeed = lastOrig.speedKmh,
                timestamps = timestamps,
                speeds = speeds
            )
        } else {
            val (firstV, firstOrigIdx) = anchorPairs.first()
            val firstPt = originalBatch[firstOrigIdx]
            for (i in 0..firstV) {
                timestamps[i] = maxOf(minTimestampFloor, firstPt.timestampMillis)
                speeds[i] = firstPt.speedKmh
            }

            for (a in 0 until anchorPairs.lastIndex) {
                val (vA, origA) = anchorPairs[a]
                val (vB, origB) = anchorPairs[a + 1]
                val ptA = originalBatch[origA]
                val ptB = originalBatch[origB]
                assignByArcLength(
                    coords = coords,
                    fromIdx = vA,
                    toIdx = vB,
                    startTime = maxOf(minTimestampFloor, ptA.timestampMillis),
                    endTime = maxOf(minTimestampFloor, ptB.timestampMillis),
                    startSpeed = ptA.speedKmh,
                    endSpeed = ptB.speedKmh,
                    timestamps = timestamps,
                    speeds = speeds
                )
            }

            val (lastV, lastOrigIdx) = anchorPairs.last()
            val lastPt = originalBatch[lastOrigIdx]
            for (i in lastV..coords.lastIndex) {
                timestamps[i] = maxOf(minTimestampFloor, lastPt.timestampMillis)
                speeds[i] = lastPt.speedKmh
            }
        }

        val out = ArrayList<RoutePoint>(coords.size)
        var prevTs = maxOf(minTimestampFloor, timestamps.firstOrNull() ?: minTimestampFloor)
        for (i in coords.indices) {
            val (lat, lon) = coords[i]
            val bearing = when {
                i < coords.lastIndex -> GeoMath.bearingDegrees(lat, lon, coords[i + 1].first, coords[i + 1].second)
                i > 0 -> GeoMath.bearingDegrees(coords[i - 1].first, coords[i - 1].second, lat, lon)
                else -> originalBatch.first().bearing
            }
            val safeTs = maxOf(prevTs, timestamps[i])
            prevTs = safeTs
            out.add(
                RoutePoint(
                    latitude = lat,
                    longitude = lon,
                    timestampMillis = safeTs,
                    speedKmh = speeds[i].coerceAtLeast(0f),
                    bearing = bearing,
                    accuracyMeters = 2.0f,
                    isSnapped = true
                )
            )
        }
        return out
    }

    private fun assignByArcLength(
        coords: List<Pair<Double, Double>>,
        fromIdx: Int,
        toIdx: Int,
        startTime: Long,
        endTime: Long,
        startSpeed: Float,
        endSpeed: Float,
        timestamps: LongArray,
        speeds: FloatArray
    ) {
        if (fromIdx == toIdx) {
            timestamps[fromIdx] = startTime
            speeds[fromIdx] = startSpeed
            return
        }
        val count = toIdx - fromIdx + 1
        val cumDist = DoubleArray(count)
        cumDist[0] = 0.0
        for (k in 1 until count) {
            val pPrev = coords[fromIdx + k - 1]
            val pCur = coords[fromIdx + k]
            cumDist[k] = cumDist[k - 1] + GeoMath.haversineMeters(
                pPrev.first, pPrev.second, pCur.first, pCur.second
            )
        }
        val totalDist = cumDist.last()
        val spanTime = (endTime - startTime).coerceAtLeast(0L)
        for (k in 0 until count) {
            val frac = if (totalDist > 0.01) {
                (cumDist[k] / totalDist).coerceIn(0.0, 1.0)
            } else {
                k.toDouble() / (count - 1).coerceAtLeast(1)
            }
            val targetIdx = fromIdx + k
            timestamps[targetIdx] = startTime + (spanTime * frac).toLong()
            speeds[targetIdx] = GeoMath.lerpFloat(startSpeed, endSpeed, frac.toFloat())
        }
    }

    suspend fun snapRidePoints(rawPoints: List<RoutePoint>): SnapToRoadResult = withContext(Dispatchers.IO) {
        if (rawPoints.size < 2) {
            return@withContext SnapToRoadResult.Failure(
                "Titik GPS terlalu sedikit untuk melakukan snap-to-road."
            )
        }

        val compressed = GoogleRoadsSnapper.compressStationaryPoints(rawPoints, minSeparationMeters = 3.0)
        val batches = buildBatches(compressed.anchorPoints)
        val batchResults = mutableListOf<List<RoutePoint>>()
        var lastError = ""

        for (batch in batches) {
            if (batch.size < 2) continue
            val matched = fetchBatchWithFallbacks(batch)
            if (matched.isSuccess && matched.points.size >= 2) {
                batchResults.add(matched.points)
            } else {
                lastError = matched.errorMessage
                // Keep original batch points if only one sub-batch failed? Better to report failure if none matched.
            }
        }

        if (batchResults.isEmpty()) {
            return@withContext SnapToRoadResult.Failure(
                lastError.ifBlank { "Server OSRM tidak dapat mencocokkan jalur ini ke jalan OpenStreetMap." }
            )
        }

        val stitched = GoogleRoadsSnapper.stitchBatches(batchResults)
        if (stitched.size < 2) {
            return@withContext SnapToRoadResult.Failure(
                "OSRM tidak menemukan jalan di sekitar koordinat ini."
            )
        }
        val finalPoints = GoogleRoadsSnapper.reinsertStationaryHolds(stitched, compressed)
        SnapToRoadResult.Success(snappedPoints = finalPoints, batchesProcessed = batches.size)
    }

    suspend fun testConnection(): ApiKeyTestResult = withContext(Dispatchers.IO) {
        val sample = listOf(
            RoutePoint(-6.89380, 107.61290, 1_700_000_000_000L, 30f, 0f, 15f),
            RoutePoint(-6.88910, 107.61340, 1_700_000_030_000L, 30f, 0f, 15f),
            RoutePoint(-6.88420, 107.61405, 1_700_000_060_000L, 30f, 0f, 15f)
        )
        val outcome = fetchBatchWithFallbacks(sample)
        if (outcome.isSuccess && outcome.points.isNotEmpty()) {
            ApiKeyTestResult.Success(
                snappedCount = outcome.points.size,
                message = "Terhubung ke server OSRM! Jalur berhasil diselaraskan ke jalan OpenStreetMap (${outcome.points.size} titik jalan) secara gratis."
            )
        } else {
            ApiKeyTestResult.Failure(
                outcome.errorMessage.ifBlank { "Gagal menghubungi server OSRM. Periksa koneksi internet Anda." }
            )
        }
    }

    private data class BatchFetchOutcome(
        val isSuccess: Boolean,
        val points: List<RoutePoint> = emptyList(),
        val errorMessage: String = ""
    )

    private fun fetchBatchWithFallbacks(batch: List<RoutePoint>): BatchFetchOutcome {
        val servers = listOf(PRIMARY_BASE_URL, FALLBACK_BASE_URL)
        var lastError = ""

        // 1. Try OSRM /match/v1/driving on primary, then fallback server
        for (baseUrl in servers) {
            val res = executeGet(buildMatchUrl(batch, baseUrl))
            if (res.isSuccess) {
                try {
                    val parsedPts = parseAndInterpolateMatchResponse(res.body, batch)
                    if (parsedPts.size >= 2) {
                        return BatchFetchOutcome(isSuccess = true, points = parsedPts)
                    } else {
                        lastError = "OSRM Match mengembalikan hasil kosong (NoMatch)."
                    }
                } catch (e: Exception) {
                    lastError = "Gagal membaca respons OSRM: ${e.message ?: "format tidak valid"}"
                }
            } else {
                lastError = res.errorMessage
            }
        }

        // 2. Fallback to OSRM /route/v1/driving for sparse traces (e.g. demo routes)
        for (baseUrl in servers) {
            val res = executeGet(buildRouteFallbackUrl(batch, baseUrl))
            if (res.isSuccess) {
                try {
                    val parsedPts = parseAndInterpolateRouteResponse(res.body, batch)
                    if (parsedPts.size >= 2) {
                        return BatchFetchOutcome(isSuccess = true, points = parsedPts)
                    }
                } catch (e: Exception) {
                    lastError = "Gagal membaca respons OSRM Route: ${e.message ?: "format tidak valid"}"
                }
            } else {
                lastError = res.errorMessage
            }
        }

        return BatchFetchOutcome(
            isSuccess = false,
            errorMessage = lastError.ifBlank { "Tidak dapat terhubung ke server OSRM." }
        )
    }

    private data class HttpGetOutcome(
        val isSuccess: Boolean,
        val body: String = "",
        val errorMessage: String = ""
    )

    private fun executeGet(urlString: String): HttpGetOutcome {
        var connection: HttpsURLConnection? = null
        return try {
            val url = URL(urlString)
            connection = (url.openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                HttpGetOutcome(isSuccess = true, body = body)
            } else {
                HttpGetOutcome(isSuccess = false, errorMessage = "Server OSRM mengembalikan HTTP $code.")
            }
        } catch (e: Exception) {
            HttpGetOutcome(
                isSuccess = false,
                errorMessage = "Koneksi OSRM gagal: ${e.localizedMessage ?: "periksa jaringan internet Anda"}"
            )
        } finally {
            connection?.disconnect()
        }
    }
}
