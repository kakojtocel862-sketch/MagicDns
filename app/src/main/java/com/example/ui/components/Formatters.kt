package com.example.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.example.model.ServerStatus
import com.example.ui.theme.LocalMagicColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatSpeed(bytesPerSec: Long): String {
    return when {
        bytesPerSec >= 1_048_576L -> String.format(Locale.US, "%.1f МБ/с", bytesPerSec / 1_048_576.0)
        bytesPerSec >= 1024L -> String.format(Locale.US, "%.0f КБ/с", bytesPerSec / 1024.0)
        else -> "$bytesPerSec Б/с"
    }
}

fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1_048_576L -> String.format(Locale.US, "%.1f МБ", bytes / 1_048_576.0)
        bytes >= 1024L -> String.format(Locale.US, "%.1f КБ", bytes / 1024.0)
        else -> "$bytes Б"
    }
}

fun formatDuration(connectedSinceMs: Long?, nowMs: Long): String {
    if (connectedSinceMs == null || nowMs < connectedSinceMs) return "00:00:00"
    val totalSec = (nowMs - connectedSinceMs) / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

fun formatLogTime(timestampMs: Long): String {
    val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return formatter.format(Date(timestampMs))
}

@Composable
fun statusColor(status: ServerStatus): Color {
    val magic = LocalMagicColors.current
    return when (status) {
        ServerStatus.ONLINE -> magic.emerald
        ServerStatus.BUSY -> magic.amber
        ServerStatus.UNREACHABLE -> magic.rose
        ServerStatus.CHECKING -> MaterialTheme.colorScheme.primary
        ServerStatus.UNKNOWN -> magic.mutedText
    }
}

@Composable
fun statusContainerColor(status: ServerStatus): Color {
    val magic = LocalMagicColors.current
    return when (status) {
        ServerStatus.ONLINE -> magic.emeraldContainer
        ServerStatus.BUSY -> magic.amberContainer
        ServerStatus.UNREACHABLE -> magic.roseContainer
        ServerStatus.CHECKING -> MaterialTheme.colorScheme.primaryContainer
        ServerStatus.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
}
