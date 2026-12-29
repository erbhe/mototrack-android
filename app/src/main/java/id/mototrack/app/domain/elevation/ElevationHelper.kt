package id.mototrack.app.domain.elevation

import id.mototrack.app.domain.model.RoutePoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class ElevationStats(
    val gainMeters: Double,
    val lossMeters: Double,
    val minMeters: Double?,
    val maxMeters: Double?
)

/**
 * Computes smoothed elevation gain/loss (with jitter deadband) and enriches missing
 * altitudes online using free OpenTopoData (SRTM90m) with Open-Elevation fallback.
 */
object ElevationHelper {

    private const val DEADBAND_METERS = 2.5
    private const val MAX_LOCATIONS_PER_BATCH = 90

    fun computeStats(points: List<RoutePoint>): ElevationStats {
        val altitudes = points.mapNotNull { it.altitudeMeters }
        if (altitudes.size < 2) {
            val single = altitudes.firstOrNull()
            return ElevationStats(0.0, 0.0, single, single)
        }
        var gain = 0.0
        var loss = 0.0
        var min = altitudes.first()
        var max = altitudes.first()
        var anchor = altitudes.first()
        for (i in 1 until altitudes.size) {
            val alt = altitudes[i]
            if (alt < min) min = alt
            if (alt > max) max = alt
            val delta = alt - anchor
            if (delta >= DEADBAND_METERS) {
                gain += delta
                anchor = alt
            } else if (delta <= -DEADBAND_METERS) {
                loss += -delta
                anchor = alt
            }
        }
        return ElevationStats(
            gainMeters = gain,
            lossMeters = loss,
            minMeters = min,
            maxMeters = max
        )
    }

    /**
     * Enriches up to ~90 evenly sampled points per batch via OpenTopoData SRTM90m
     * (primary) or Open-Elevation (fallback), then linearly interpolates intermediate points.
     */
    suspend fun enrichPointsOnline(points: List<RoutePoint>): Result<List<RoutePoint>> =
        withContext(Dispatchers.IO) {
            if (points.isEmpty()) return@withContext Result.success(points)

            val sampleIndices = if (points.size <= MAX_LOCATIONS_PER_BATCH) {
                points.indices.toList()
            } else {
                val step = (points.size - 1).toDouble() / (MAX_LOCATIONS_PER_BATCH - 1)
                (0 until MAX_LOCATIONS_PER_BATCH).map { (it * step).toInt().coerceIn(0, points.lastIndex) }.distinct()
            }

            val coords = sampleIndices.map { points[it].latitude to points[it].longitude }
            val elevations = fetchOpenTopoData(coords) ?: fetchOpenElevation(coords)
                ?: return@withContext Result.failure(
                    IllegalStateException("Layanan elevasi gratis sedang sibuk / tidak terjangkau.")
                )

            val updated = points.toMutableList()
            val knownPairs = sampleIndices.mapIndexedNotNull { i, ptIdx ->
                val alt = elevations.getOrNull(i) ?: return@mapIndexedNotNull null
                ptIdx to alt
            }
            if (knownPairs.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Data elevasi kosong."))
            }

            for ((idx, alt) in knownPairs) {
                updated[idx] = updated[idx].copy(altitudeMeters = alt)
            }
            // Linearly fill points between sampled indices.
            for (k in 0 until knownPairs.size - 1) {
                val (startIdx, startAlt) = knownPairs[k]
                val (endIdx, endAlt) = knownPairs[k + 1]
                val span = (endIdx - startIdx).coerceAtLeast(1)
                for (i in (startIdx + 1) until endIdx) {
                    val t = (i - startIdx).toDouble() / span
                    updated[i] = updated[i].copy(altitudeMeters = startAlt + (endAlt - startAlt) * t)
                }
            }
            Result.success(updated)
        }

    private fun fetchOpenTopoData(coords: List<Pair<Double, Double>>): List<Double?>? {
        val locParam = coords.joinToString("|") { (lat, lon) ->
            String.format("%.5f,%.5f", lat, lon)
        }
        val url = "https://api.opentopodata.org/v1/srtm90m?locations=$locParam"
        val jsonStr = getJson(url) ?: return null
        return try {
            val arr = JSONObject(jsonStr).optJSONArray("results") ?: return null
            List(arr.length()) { i ->
                val obj = arr.optJSONObject(i)
                if (obj == null || obj.isNull("elevation")) null else obj.optDouble("elevation")
            }.takeIf { list -> list.any { it != null } }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchOpenElevation(coords: List<Pair<Double, Double>>): List<Double?>? {
        val locParam = coords.joinToString("|") { (lat, lon) ->
            String.format("%.5f,%.5f", lat, lon)
        }
        val url = "https://api.open-elevation.com/api/v1/lookup?locations=$locParam"
        val jsonStr = getJson(url) ?: return null
        return try {
            val arr = JSONObject(jsonStr).optJSONArray("results") ?: return null
            List(arr.length()) { i ->
                val obj = arr.optJSONObject(i)
                if (obj == null || obj.isNull("elevation")) null else obj.optDouble("elevation")
            }.takeIf { list -> list.any { it != null } }
        } catch (_: Exception) {
            null
        }
    }

    private fun getJson(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", "MotoTrack-Android/1.3.0")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
