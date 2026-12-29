package id.mototrack.app.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale("id", "ID"))
    private val shortTimeFormat = SimpleDateFormat("HH:mm", Locale("id", "ID"))
    private val dateTimeFormat = SimpleDateFormat("dd MMM yyyy • HH:mm", Locale("id", "ID"))

    fun formatDurationClock(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDurationHuman(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val h = safe / 3600
        val m = (safe % 3600) / 60
        val s = safe % 60
        return when {
            h > 0 && m > 0 -> "${h}j ${m}m"
            h > 0 -> "${h}j"
            m > 0 && s > 0 -> "${m}m ${s}d"
            m > 0 -> "${m} mnt"
            else -> "${s} dtk"
        }
    }

    fun formatDurationHumanMs(ms: Long): String = formatDurationHuman(ms / 1000L)

    fun formatDistanceKm(meters: Double): String {
        return String.format(Locale.US, "%.2f km", meters / 1000.0)
    }

    fun formatSpeed(speedKmh: Float): String {
        return String.format(Locale.US, "%.1f", speedKmh)
    }

    fun formatSpeedInt(speedKmh: Float): String {
        return String.format(Locale.US, "%.0f", speedKmh)
    }

    fun formatClockTime(timestampMillis: Long): String = timeFormat.format(Date(timestampMillis))

    fun formatShortTime(timestampMillis: Long): String = shortTimeFormat.format(Date(timestampMillis))

    fun formatDateTime(timestampMillis: Long): String = dateTimeFormat.format(Date(timestampMillis))
}
