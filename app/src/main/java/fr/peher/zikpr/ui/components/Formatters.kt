package fr.peher.zikpr.ui.components

import java.util.Locale
import kotlin.math.roundToInt

fun formatDurationSeconds(seconds: Double): String {
    val totalSec = seconds.roundToInt().coerceAtLeast(0)
    val hours = totalSec / 3600
    val mins = (totalSec % 3600) / 60
    val secs = totalSec % 60
    return if (hours > 0) {
        String.format(Locale.FRANCE, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.FRANCE, "%d:%02d", mins, secs)
    }
}

fun formatDurationMs(ms: Long): String = formatDurationSeconds(ms.coerceAtLeast(0L) / 1000.0)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 Mo"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.FRANCE, "%.1f Go", mb / 1024.0)
    } else {
        String.format(Locale.FRANCE, "%.1f Mo", mb)
    }
}
