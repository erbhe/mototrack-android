package id.mototrack.app.domain.geo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class FullAddress(
    val road: String = "",
    val village: String = "",
    val district: String = "",
    val city: String = "",
    val state: String = ""
) {
    /**
     * Order requested by user: Nama Jalan -> Kelurahan/Desa -> Kecamatan -> Kota/Kab -> Provinsi.
     */
    fun formattedShort(): String {
        return listOf(road, village, district, city, state)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" · ")
    }

    fun isEmpty(): Boolean = formattedShort().isEmpty()
}

/**
 * Free OSM Nominatim reverse geocoder used ONLY during Replay (never during live GPS recording,
 * so zero extra battery drain while riding). Rate-limited >= 1.1s between network requests.
 */
object NominatimGeocoder {

    private val requestMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private var lastRequestMs = 0L

    fun gridKey(lat: Double, lon: Double): String = String.format("%.3f,%.3f", lat, lon)

    suspend fun reverseGeocode(lat: Double, lon: Double): FullAddress? = withContext(Dispatchers.IO) {
        requestMutex.withLock {
            val now = System.currentTimeMillis()
            val waitMs = 1_100L - (now - lastRequestMs)
            if (waitMs > 0L) {
                kotlinx.coroutines.delay(waitMs)
            }
            lastRequestMs = System.currentTimeMillis()

            var conn: HttpURLConnection? = null
            try {
                val url = URL(
                    "https://nominatim.openstreetmap.org/reverse" +
                        "?format=jsonv2&lat=${String.format("%.6f", lat)}&lon=${String.format("%.6f", lon)}" +
                        "&zoom=18&addressdetails=1&accept-language=id"
                )
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", "MotoTrack-Android/1.3.0 (id.mototrack.app)")
                    setRequestProperty("Accept", "application/json")
                }
                if (conn.responseCode in 200..299) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                    parseNominatimJson(body)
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

    internal fun parseNominatimJson(jsonString: String): FullAddress? {
        return try {
            val root = json.parseToJsonElement(jsonString).jsonObject
            val addr = root["address"]?.jsonObject ?: return null
            fun field(key: String): String? = runCatching { addr[key]?.jsonPrimitive?.content }.getOrNull()

            val road = firstNonBlank(
                field("road"),
                field("pedestrian"),
                field("footway"),
                field("residential"),
                field("path")
            )
            val village = firstNonBlank(
                field("village"),
                field("suburb"),
                field("neighbourhood"),
                field("quarter"),
                field("hamlet")
            )
            val district = firstNonBlank(
                field("city_district"),
                field("district"),
                field("municipality"),
                field("subdistrict")
            )
            val city = firstNonBlank(
                field("city"),
                field("town"),
                field("county"),
                field("regency")
            )
            val state = firstNonBlank(
                field("state"),
                field("region")
            )
            val parsed = FullAddress(
                road = road,
                village = village,
                district = district,
                city = city,
                state = state
            )
            parsed.takeUnless { it.isEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private fun firstNonBlank(vararg values: String?): String {
        for (v in values) {
            val t = v?.trim().orEmpty()
            if (t.isNotEmpty() && !t.equals("null", ignoreCase = true)) return t
        }
        return ""
    }
}
