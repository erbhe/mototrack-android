package id.mototrack.app.domain.roads

import id.mototrack.app.domain.geo.GeoMath
import id.mototrack.app.domain.model.RoutePoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import java.net.URL

sealed interface ApiKeyTestResult {
    data class Success(val snappedCount: Int, val message: String) : ApiKeyTestResult
    data class Failure(val message: String) : ApiKeyTestResult
}

sealed interface SnapToRoadResult {
    data class Success(val snappedPoints: List<RoutePoint>, val batchesProcessed: Int) : SnapToRoadResult
    data class Failure(val message: String) : SnapToRoadResult
}

data class CompressedTrackData(
    val anchorPoints: List<RoutePoint>,
    val stationarySpansByAnchorIndex: Map<Int, RoutePoint>
)

@Serializable
private data class RoadsApiResponse(
    val snappedPoints: List<RoadsSnappedPoint> = emptyList()
)

@Serializable
private data class RoadsSnappedPoint(
    val location: RoadsLocation,
    val originalIndex: Int? = null,
    val placeId: String? = null
)

@Serializable
private data class RoadsLocation(
    val latitude: Double,
    val longitude: Double
)

/**
 * Integrates with Google Roads API v1/snapToRoads (interpolate=true) to align GPS tracks accurately to roads.
 * Handles stationary compression, overlapping 95-point batching, and arc-length timestamp/speed interpolation.
 */
object GoogleRoadsSnapper {
    const val BATCH_SIZE = 95
    const val OVERLAP_SIZE = 5
    const val BATCH_STEP = BATCH_SIZE - OVERLAP_SIZE // 90

    private val json = Json { ignoreUnknownKeys = true }

    fun compressStationaryPoints(
        rawPoints: List<RoutePoint>,
        minSeparationMeters: Double = 2.5
    ): CompressedTrackData {
        if (rawPoints.size <= 2) {
            return CompressedTrackData(rawPoints, emptyMap())
        }
        val anchors = mutableListOf<RoutePoint>()
        val stationaryTails = mutableMapOf<Int, RoutePoint>()

        anchors.add(rawPoints.first())
        for (i in 1 until rawPoints.lastIndex) {
            val candidate = rawPoints[i]
            val lastAnchor = anchors.last()
            val dist = GeoMath.haversineMeters(
                lastAnchor.latitude,
                lastAnchor.longitude,
                candidate.latitude,
                candidate.longitude
            )
            if (dist >= minSeparationMeters) {
                anchors.add(candidate)
            } else {
                // Keep the latest stationary timestamp for this anchor so replay clock stays accurate
                stationaryTails[anchors.lastIndex] = candidate
            }
        }
        val lastRaw = rawPoints.last()
        val tailDist = GeoMath.haversineMeters(
            anchors.last().latitude,
            anchors.last().longitude,
            lastRaw.latitude,
            lastRaw.longitude
        )
        if (tailDist >= 0.5 || anchors.last().timestampMillis != lastRaw.timestampMillis) {
            anchors.add(lastRaw)
        }
        return CompressedTrackData(anchors, stationaryTails)
    }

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

    fun buildRequestUrl(batch: List<RoutePoint>, apiKey: String): String {
        val pathParam = batch.joinToString(separator = "|") { pt ->
            String.format(Locale.US, "%.6f,%.6f", pt.latitude, pt.longitude)
        }
        val encodedPath = URLEncoder.encode(pathParam, StandardCharsets.UTF_8.name())
        val encodedKey = URLEncoder.encode(apiKey.trim(), StandardCharsets.UTF_8.name())
        return "https://roads.googleapis.com/v1/snapToRoads?interpolate=true&path=$encodedPath&key=$encodedKey"
    }

    /**
     * Parses a single Google Roads API JSON response and interpolates timestamps, speeds, and bearings
     * onto road-curve vertices (where originalIndex is null).
     */
    fun parseAndInterpolateBatchResponse(
        responseBody: String,
        originalBatch: List<RoutePoint>
    ): List<RoutePoint> {
        if (originalBatch.isEmpty()) return emptyList()
        val parsed = json.decodeFromString<RoadsApiResponse>(responseBody)
        val snappedRaw = parsed.snappedPoints
        if (snappedRaw.isEmpty()) return emptyList()

        // Track anchor positions inside snappedRaw list
        val anchorPositions = mutableListOf<Pair<Int, Int>>() // (indexInSnapped, originalBatchIndex)
        for (i in snappedRaw.indices) {
            val origIdx = snappedRaw[i].originalIndex
            if (origIdx != null && origIdx in originalBatch.indices) {
                anchorPositions.add(i to origIdx)
            }
        }

        val timestamps = LongArray(snappedRaw.size)
        val speeds = FloatArray(snappedRaw.size)

        if (anchorPositions.isEmpty()) {
            // Fallback: distribute evenly by arc length across the batch time span
            assignByCumulativeArcLength(
                snappedRaw = snappedRaw,
                fromIdx = 0,
                toIdx = snappedRaw.lastIndex,
                startTime = originalBatch.first().timestampMillis,
                endTime = originalBatch.last().timestampMillis,
                startSpeed = originalBatch.first().speedKmh,
                endSpeed = originalBatch.last().speedKmh,
                timestamps = timestamps,
                speeds = speeds
            )
        } else {
            // Fill prefix before first anchor
            val (firstSnapPos, firstOrigIdx) = anchorPositions.first()
            val firstAnchorPt = originalBatch[firstOrigIdx]
            for (i in 0..firstSnapPos) {
                timestamps[i] = firstAnchorPt.timestampMillis
                speeds[i] = firstAnchorPt.speedKmh
            }

            // Interpolate between each consecutive pair of anchors by Haversine arc length
            for (a in 0 until anchorPositions.lastIndex) {
                val (posA, origA) = anchorPositions[a]
                val (posB, origB) = anchorPositions[a + 1]
                val ptA = originalBatch[origA]
                val ptB = originalBatch[origB]
                assignByCumulativeArcLength(
                    snappedRaw = snappedRaw,
                    fromIdx = posA,
                    toIdx = posB,
                    startTime = ptA.timestampMillis,
                    endTime = ptB.timestampMillis,
                    startSpeed = ptA.speedKmh,
                    endSpeed = ptB.speedKmh,
                    timestamps = timestamps,
                    speeds = speeds
                )
            }

            // Fill suffix after last anchor
            val (lastSnapPos, lastOrigIdx) = anchorPositions.last()
            val lastAnchorPt = originalBatch[lastOrigIdx]
            for (i in lastSnapPos..snappedRaw.lastIndex) {
                timestamps[i] = lastAnchorPt.timestampMillis
                speeds[i] = lastAnchorPt.speedKmh
            }
        }

        // Compute bearings along snapped road geometry and enforce monotonic timestamps
        val result = ArrayList<RoutePoint>(snappedRaw.size)
        var prevTimestamp = timestamps.firstOrNull() ?: originalBatch.first().timestampMillis
        for (i in snappedRaw.indices) {
            val cur = snappedRaw[i].location
            val bearing = when {
                i < snappedRaw.lastIndex -> {
                    val next = snappedRaw[i + 1].location
                    GeoMath.bearingDegrees(cur.latitude, cur.longitude, next.latitude, next.longitude)
                }
                i > 0 -> {
                    val prev = snappedRaw[i - 1].location
                    GeoMath.bearingDegrees(prev.latitude, prev.longitude, cur.latitude, cur.longitude)
                }
                else -> originalBatch.first().bearing
            }
            val safeTs = maxOf(prevTimestamp, timestamps[i])
            prevTimestamp = safeTs
            result.add(
                RoutePoint(
                    latitude = cur.latitude,
                    longitude = cur.longitude,
                    timestampMillis = safeTs,
                    speedKmh = speeds[i].coerceAtLeast(0f),
                    bearing = bearing,
                    accuracyMeters = 2.0f,
                    isSnapped = true
                )
            )
        }
        return result
    }

    private fun assignByCumulativeArcLength(
        snappedRaw: List<RoadsSnappedPoint>,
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
            val pPrev = snappedRaw[fromIdx + k - 1].location
            val pCur = snappedRaw[fromIdx + k].location
            cumDist[k] = cumDist[k - 1] + GeoMath.haversineMeters(
                pPrev.latitude, pPrev.longitude, pCur.latitude, pCur.longitude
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

    fun stitchBatches(batchResults: List<List<RoutePoint>>): List<RoutePoint> {
        val stitched = mutableListOf<RoutePoint>()
        for (batch in batchResults) {
            if (batch.isEmpty()) continue
            if (stitched.isEmpty()) {
                stitched.addAll(batch)
                continue
            }
            val tail = stitched.last()
            var startIdx = 0
            // Skip overlapping prefix vertices already covered by the previous batch
            for (i in 0 until batch.size.coerceAtMost(25)) {
                val pt = batch[i]
                val dist = GeoMath.haversineMeters(tail.latitude, tail.longitude, pt.latitude, pt.longitude)
                if (pt.timestampMillis <= tail.timestampMillis || dist < 3.0) {
                    startIdx = i + 1
                } else {
                    break
                }
            }
            for (i in startIdx until batch.size) {
                stitched.add(batch[i])
            }
        }
        return stitched
    }

    internal fun reinsertStationaryHolds(
        snappedPoints: List<RoutePoint>,
        compressed: CompressedTrackData
    ): List<RoutePoint> {
        if (snappedPoints.isEmpty() || compressed.stationarySpansByAnchorIndex.isEmpty()) {
            return snappedPoints
        }
        val holdWindows = compressed.stationarySpansByAnchorIndex.entries.mapNotNull { (idx, tailPt) ->
            val anchor = compressed.anchorPoints.getOrNull(idx) ?: return@mapNotNull null
            if (tailPt.timestampMillis > anchor.timestampMillis + 2_000L) {
                anchor to tailPt
            } else null
        }.sortedBy { it.first.timestampMillis }

        if (holdWindows.isEmpty()) return snappedPoints

        val expanded = mutableListOf<RoutePoint>()
        val used = BooleanArray(holdWindows.size)
        for (pt in snappedPoints) {
            expanded.add(pt)
            for (wIdx in holdWindows.indices) {
                if (used[wIdx]) continue
                val (anchor, tailPt) = holdWindows[wIdx]
                if (pt.timestampMillis >= anchor.timestampMillis && pt.timestampMillis <= tailPt.timestampMillis) {
                    val holdDist = GeoMath.haversineMeters(pt.latitude, pt.longitude, anchor.latitude, anchor.longitude)
                    if (holdDist <= 30.0) {
                        expanded.add(
                            pt.copy(
                                timestampMillis = anchor.timestampMillis,
                                speedKmh = 0f
                            )
                        )
                        expanded.add(
                            pt.copy(
                                timestampMillis = tailPt.timestampMillis,
                                speedKmh = 0f
                            )
                        )
                        used[wIdx] = true
                    }
                }
            }
        }
        return expanded.sortedBy { it.timestampMillis }
    }

    suspend fun snapRidePoints(
        rawPoints: List<RoutePoint>,
        apiKey: String
    ): SnapToRoadResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext SnapToRoadResult.Failure(
                "Google Cloud API Key belum diatur. Masukkan API Key di menu Pengaturan."
            )
        }
        if (rawPoints.size < 2) {
            return@withContext SnapToRoadResult.Failure(
                "Titik GPS terlalu sedikit untuk melakukan snap-to-road."
            )
        }

        val compressed = compressStationaryPoints(rawPoints)
        val batches = buildBatches(compressed.anchorPoints)
        val batchResults = mutableListOf<List<RoutePoint>>()

        for (batch in batches) {
            val urlStr = buildRequestUrl(batch, cleanKey)
            val response = executeGet(urlStr)
            if (!response.isSuccess) {
                return@withContext SnapToRoadResult.Failure(response.errorMessage)
            }
            try {
                val snappedBatch = parseAndInterpolateBatchResponse(response.body, batch)
                batchResults.add(snappedBatch)
            } catch (e: Exception) {
                return@withContext SnapToRoadResult.Failure(
                    "Gagal membaca respons Google Roads API: ${e.message ?: "format tidak valid"}"
                )
            }
        }

        val stitched = stitchBatches(batchResults)
        if (stitched.size < 2) {
            return@withContext SnapToRoadResult.Failure(
                "Google Roads API tidak menemukan jalan di sekitar koordinat ini."
            )
        }
        val finalPoints = reinsertStationaryHolds(stitched, compressed)
        SnapToRoadResult.Success(snappedPoints = finalPoints, batchesProcessed = batches.size)
    }

    suspend fun testApiKey(apiKey: String): ApiKeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext ApiKeyTestResult.Failure("API Key tidak boleh kosong.")
        }
        val sample = listOf(
            RoutePoint(-6.200000, 106.816666, 0L, 30f, 0f),
            RoutePoint(-6.201000, 106.817500, 10_000L, 30f, 0f)
        )
        val response = executeGet(buildRequestUrl(sample, cleanKey))
        if (!response.isSuccess) {
            return@withContext ApiKeyTestResult.Failure(response.errorMessage)
        }
        return@withContext try {
            val parsed = json.decodeFromString<RoadsApiResponse>(response.body)
            ApiKeyTestResult.Success(
                snappedCount = parsed.snappedPoints.size,
                message = "Koneksi berhasil! Roads API mengembalikan ${parsed.snappedPoints.size} titik jalan."
            )
        } catch (e: Exception) {
            ApiKeyTestResult.Failure("Respons tidak valid: ${e.message ?: "unknown error"}")
        }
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
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                HttpGetOutcome(isSuccess = true, body = body)
            } else {
                HttpGetOutcome(isSuccess = false, errorMessage = parseGoogleError(code, body))
            }
        } catch (e: Exception) {
            HttpGetOutcome(
                isSuccess = false,
                errorMessage = "Koneksi gagal: ${e.localizedMessage ?: "periksa jaringan internet Anda"}"
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseGoogleError(httpCode: Int, body: String): String {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val errObj = root["error"]?.jsonObject
            val status = errObj?.get("status")?.jsonPrimitive?.content
            val message = errObj?.get("message")?.jsonPrimitive?.content
            when {
                !message.isNullOrBlank() && !status.isNullOrBlank() -> "Google Roads API ($status): $message"
                !message.isNullOrBlank() -> "Google Roads API (HTTP $httpCode): $message"
                else -> "Google Roads API gagal (HTTP $httpCode). Pastikan Roads API aktif & billing terhubung."
            }
        } catch (_: Exception) {
            "Google Roads API gagal (HTTP $httpCode). Periksa API Key dan koneksi internet."
        }
    }
}
