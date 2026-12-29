package id.mototrack.app.domain.export

import id.mototrack.app.domain.model.RideFullDetail
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Exports completed rides into GPX 1.1 XML (with transit waypoints and speed extensions)
 * and formatted JSON backups.
 */
object RideExporter {
    private val isoFormatter = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC)
    private val prettyJson = Json { prettyPrint = true }

    fun toGpx(detail: RideFullDetail, preferSnapped: Boolean = true): String {
        val points = detail.activeRoutePoints(preferSnapped)
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine(
            """<gpx version="1.1" creator="MotoTrack Android" xmlns="http://www.topografix.com/GPX/1/1" xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1" xmlns:mt="https://mototrack.id/gpx/1">"""
        )
        sb.appendLine("  <metadata>")
        sb.appendLine("    <name>${escapeXml(detail.summary.title)}</name>")
        sb.appendLine("    <time>${isoFormatter.format(Instant.ofEpochMilli(detail.summary.startTimeMillis))}</time>")
        sb.appendLine("    <desc>Jarak: ${String.format(Locale.US, "%.2f", detail.summary.distanceMeters / 1000.0)} km | Rata-rata: ${String.format(Locale.US, "%.1f", detail.summary.avgSpeedKmh)} km/j | Transit: ${detail.stops.size}</desc>")
        sb.appendLine("  </metadata>")

        // Transit stops as GPX waypoints
        for (stop in detail.stops) {
            sb.appendLine(
                String.format(
                    Locale.US,
                    """  <wpt lat="%.6f" lon="%.6f">""",
                    stop.latitude,
                    stop.longitude
                )
            )
            sb.appendLine("    <time>${isoFormatter.format(Instant.ofEpochMilli(stop.startTimeMillis))}</time>")
            sb.appendLine("    <name>${escapeXml("#${stop.sequenceNumber} ${stop.label}")}</name>")
            sb.appendLine("    <desc>Kategori: ${escapeXml(stop.category)} | Durasi berhenti: ${stop.durationSeconds} detik</desc>")
            sb.appendLine("    <type>${escapeXml(stop.category)}</type>")
            sb.appendLine("  </wpt>")
        }

        // Main track segment
        sb.appendLine("  <trk>")
        sb.appendLine("    <name>${escapeXml(detail.summary.title)}</name>")
        sb.appendLine("    <type>motorcycle</type>")
        sb.appendLine("    <trkseg>")
        for (pt in points) {
            sb.appendLine(
                String.format(
                    Locale.US,
                    """      <trkpt lat="%.6f" lon="%.6f">""",
                    pt.latitude,
                    pt.longitude
                )
            )
            pt.altitudeMeters?.let { alt ->
                sb.appendLine(String.format(Locale.US, "        <ele>%.1f</ele>", alt))
            }
            sb.appendLine("        <time>${isoFormatter.format(Instant.ofEpochMilli(pt.timestampMillis))}</time>")
            sb.appendLine("        <extensions>")
            pt.heartRateBpm?.takeIf { it > 30 }?.let { bpm ->
                sb.appendLine("          <gpxtpx:TrackPointExtension>")
                sb.appendLine("            <gpxtpx:hr>$bpm</gpxtpx:hr>")
                sb.appendLine("          </gpxtpx:TrackPointExtension>")
            }
            sb.appendLine(String.format(Locale.US, "          <mt:speedKmh>%.2f</mt:speedKmh>", pt.speedKmh))
            sb.appendLine(String.format(Locale.US, "          <mt:bearing>%.1f</mt:bearing>", pt.bearing))
            sb.appendLine("          <mt:snapped>${pt.isSnapped}</mt:snapped>")
            sb.appendLine("        </extensions>")
            sb.appendLine("      </trkpt>")
        }
        sb.appendLine("    </trkseg>")
        sb.appendLine("  </trk>")
        sb.appendLine("</gpx>")
        return sb.toString()
    }

    fun toJson(detail: RideFullDetail): String {
        return prettyJson.encodeToString(detail)
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
