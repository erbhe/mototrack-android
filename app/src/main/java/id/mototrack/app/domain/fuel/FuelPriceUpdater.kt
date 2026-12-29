package id.mototrack.app.domain.fuel

import id.mototrack.app.data.preferences.FuelType
import id.mototrack.app.data.preferences.currentYearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class FuelPriceCheckResult(
    val updated: Boolean,
    val checkedMonth: String,
    val parsedPriceIdr: Int?,
    val sourceNote: String,
    val needsManualVerification: Boolean
)

/**
 * Checks public Indonesian fuel price sources once per month (YYYY-MM).
 * Falls back gracefully without corrupting existing prices if a website is JS-rendered
 * or blocked by CDN/rate-limits, prompting manual confirmation only when stale.
 */
object FuelPriceUpdater {

    const val PERTAMINA_OFFICIAL_URL = "https://pertaminapatraniaga.com/page/harga-terbaru-bbm"
    private const val MIN_SANE_PRICE = 10_000
    private const val MAX_SANE_PRICE = 30_000

    private val candidateUrls = listOf(
        "https://www.pertaminapatraniaga.com/page/harga-terbaru-bbm",
        "https://mypertamina.id/fuels-harga"
    )

    suspend fun checkMonthlyPrice(fuelType: FuelType): FuelPriceCheckResult = withContext(Dispatchers.IO) {
        val month = currentYearMonth()
        if (fuelType == FuelType.CUSTOM) {
            return@withContext FuelPriceCheckResult(
                updated = false,
                checkedMonth = month,
                parsedPriceIdr = null,
                sourceNote = "Harga custom — diperbarui manual",
                needsManualVerification = false
            )
        }
        if (fuelType == FuelType.PERTALITE) {
            return@withContext FuelPriceCheckResult(
                updated = false,
                checkedMonth = month,
                parsedPriceIdr = null,
                sourceNote = "Pertalite subsidi · Cek manual bila ada penyesuaian ($month)",
                needsManualVerification = false
            )
        }

        val labelRegex = buildPriceRegex(fuelType)

        if (labelRegex != null) {
            for (urlStr in candidateUrls) {
                val html = fetchTextOrNull(urlStr) ?: continue
                val extracted = extractPriceFromHtml(html, labelRegex)
                if (extracted != null) {
                    return@withContext FuelPriceCheckResult(
                        updated = true,
                        checkedMonth = month,
                        parsedPriceIdr = extracted,
                        sourceNote = "Auto-update Pertamina ($month)",
                        needsManualVerification = false
                    )
                }
            }
        }

        FuelPriceCheckResult(
            updated = false,
            checkedMonth = month,
            parsedPriceIdr = null,
            sourceNote = "Bulan baru ($month): cek & konfirmasi harga di Pertamina Patra Niaga",
            needsManualVerification = true
        )
    }

    internal fun buildPriceRegex(fuelType: FuelType): Regex? = when (fuelType) {
        FuelType.PERTAMAX -> Regex("""Pertamax\b(?!\s*(?:Green|Turbo|Dex))[\s\S]{0,80}?Rp\.?\s*([1-2]\d[.,]\d{3})""", RegexOption.IGNORE_CASE)
        FuelType.PERTAMAX_GREEN -> Regex("""Pertamax\s+Green[\s\S]{0,80}?Rp\.?\s*([1-2]\d[.,]\d{3})""", RegexOption.IGNORE_CASE)
        FuelType.PERTAMAX_TURBO -> Regex("""Pertamax\s+Turbo[\s\S]{0,80}?Rp\.?\s*([1-2]\d[.,]\d{3})""", RegexOption.IGNORE_CASE)
        else -> null
    }

    internal fun extractPriceFromHtml(html: String, regex: Regex): Int? {
        val match = regex.find(html) ?: return null
        val digits = match.groupValues.getOrNull(1)
            ?.replace(".", "")
            ?.replace(",", "")
            ?.trim()
            ?: return null
        val value = digits.toIntOrNull() ?: return null
        return value.takeIf { it in MIN_SANE_PRICE..MAX_SANE_PRICE }
    }

    private fun fetchTextOrNull(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MotoTrack-Android/1.3.0")
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
            }
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                    val sb = StringBuilder()
                    var line: String?
                    var chars = 0
                    while (reader.readLine().also { line = it } != null && chars < 250_000) {
                        sb.append(line).append('\n')
                        chars += (line?.length ?: 0)
                    }
                    sb.toString()
                }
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
