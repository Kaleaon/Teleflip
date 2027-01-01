// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Pure, dependency-free policy for aggregating, sorting, and formatting
 * TDLib network usage statistics so plain JUnit tests cover the logic
 * without Android or native TDLib dependencies.
 */
enum class NetworkUsageScope(
    val label: String,
) {
    ALL("All Networks"),
    WIFI("Wi-Fi"),
    MOBILE("Mobile Data"),
    ROAMING("Roaming"),
    OTHER("Other"),
}

enum class NetworkUsageCategory(
    val label: String,
    val icon: String,
) {
    PHOTOS("Photos", "🖼"),
    VIDEOS("Videos", "🎬"),
    VOICE("Voice", "🎤"),
    DOCUMENTS("Documents", "📄"),
    STICKERS("Stickers", "🏷"),
    CALLS("Calls", "📞"),
    OTHER("Other", "📦"),
}

data class RawNetworkUsageEntry(
    val scope: NetworkUsageScope,
    val category: NetworkUsageCategory,
    val sentBytes: Long,
    val receivedBytes: Long,
    val durationSeconds: Double = 0.0,
)

data class NetworkCategoryUsage(
    val category: NetworkUsageCategory,
    val sentBytes: Long,
    val receivedBytes: Long,
    val durationSeconds: Double = 0.0,
) {
    val totalBytes: Long
        get() = sentBytes + receivedBytes
}

data class NetworkScopeUsage(
    val scope: NetworkUsageScope,
    val sentBytes: Long,
    val receivedBytes: Long,
    val durationSeconds: Double = 0.0,
    val byCategory: List<NetworkCategoryUsage>,
) {
    val totalBytes: Long
        get() = sentBytes + receivedBytes
}

data class NetworkUsageSummary(
    val sinceDateSeconds: Int,
    val all: NetworkScopeUsage,
    val wifi: NetworkScopeUsage,
    val mobile: NetworkScopeUsage,
    val roaming: NetworkScopeUsage,
    val other: NetworkScopeUsage,
) {
    fun visibleScopes(): List<NetworkScopeUsage> =
        buildList {
            add(all)
            add(wifi)
            add(mobile)
            add(roaming)
            if (other.totalBytes > 0L || other.durationSeconds > 0.0) {
                add(other)
            }
        }
}

private data class CategoryAccumulator(
    var sentBytes: Long = 0L,
    var receivedBytes: Long = 0L,
    var durationSeconds: Double = 0.0,
)

private fun sanitizeDuration(durationSeconds: Double): Double = if (durationSeconds.isFinite() && durationSeconds > 0.0) durationSeconds else 0.0

private fun buildScopeUsage(
    scope: NetworkUsageScope,
    entries: List<RawNetworkUsageEntry>,
): NetworkScopeUsage {
    val grouped = linkedMapOf<NetworkUsageCategory, CategoryAccumulator>()
    var totalSent = 0L
    var totalReceived = 0L
    var totalDuration = 0.0

    entries.forEach { entry ->
        val safeSent = entry.sentBytes.coerceAtLeast(0L)
        val safeReceived = entry.receivedBytes.coerceAtLeast(0L)
        val safeDuration = sanitizeDuration(entry.durationSeconds)
        totalSent += safeSent
        totalReceived += safeReceived
        totalDuration += safeDuration

        val acc = grouped.getOrPut(entry.category) { CategoryAccumulator() }
        acc.sentBytes += safeSent
        acc.receivedBytes += safeReceived
        acc.durationSeconds += safeDuration
    }

    val categories =
        grouped.entries
            .map { (category, acc) ->
                NetworkCategoryUsage(
                    category = category,
                    sentBytes = acc.sentBytes,
                    receivedBytes = acc.receivedBytes,
                    durationSeconds = acc.durationSeconds,
                )
            }
            .filter { it.totalBytes > 0L || it.durationSeconds > 0.0 }
            .sortedWith(
                compareByDescending<NetworkCategoryUsage> { it.totalBytes }
                    .thenByDescending { it.durationSeconds }
                    .thenBy { it.category.ordinal },
            )

    return NetworkScopeUsage(
        scope = scope,
        sentBytes = totalSent,
        receivedBytes = totalReceived,
        durationSeconds = totalDuration,
        byCategory = categories,
    )
}

object NetworkUsagePolicy {
    private const val KB: Double = 1024.0
    private const val MB: Double = 1024.0 * KB
    private const val GB: Double = 1024.0 * MB
    private const val SECONDS_PER_MINUTE: Long = 60L
    private const val SECONDS_PER_HOUR: Long = 3600L
    private const val MILLIS_PER_SECOND: Long = 1000L

    fun buildSummary(
        sinceDateSeconds: Int,
        entries: List<RawNetworkUsageEntry>,
    ): NetworkUsageSummary {
        val safeSince = sinceDateSeconds.coerceAtLeast(0)
        val byScope = entries.groupBy { it.scope }
        return NetworkUsageSummary(
            sinceDateSeconds = safeSince,
            all = buildScopeUsage(NetworkUsageScope.ALL, entries),
            wifi = buildScopeUsage(NetworkUsageScope.WIFI, byScope[NetworkUsageScope.WIFI].orEmpty()),
            mobile = buildScopeUsage(NetworkUsageScope.MOBILE, byScope[NetworkUsageScope.MOBILE].orEmpty()),
            roaming = buildScopeUsage(NetworkUsageScope.ROAMING, byScope[NetworkUsageScope.ROAMING].orEmpty()),
            other = buildScopeUsage(NetworkUsageScope.OTHER, byScope[NetworkUsageScope.OTHER].orEmpty()),
        )
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= GB.toLong() -> String.format(Locale.US, "%.1f GB", safe / GB)
            safe >= MB.toLong() -> String.format(Locale.US, "%.1f MB", safe / MB)
            safe >= KB.toLong() -> String.format(Locale.US, "%.1f KB", safe / KB)
            else -> "$safe B"
        }
    }

    fun formatDuration(durationSeconds: Double): String {
        val totalSeconds = sanitizeDuration(durationSeconds).roundToLong()
        val hours = totalSeconds / SECONDS_PER_HOUR
        val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSeconds % SECONDS_PER_MINUTE
        return when {
            hours > 0L -> String.format(Locale.US, "%dh %02dm", hours, minutes)
            minutes > 0L -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
            else -> "${seconds}s"
        }
    }

    fun formatSinceDate(
        sinceDateSeconds: Int,
        locale: Locale = Locale.US,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (sinceDateSeconds <= 0) return ""
        val formatter =
            SimpleDateFormat("MMM d, yyyy", locale).apply {
                this.timeZone = timeZone
            }
        return "Since ${formatter.format(Date(sinceDateSeconds.toLong() * MILLIS_PER_SECOND))}"
    }

    fun formatOverviewTitle(totalBytes: Long): String = "Network Usage (${formatBytes(totalBytes)})"

    fun formatScopeTitle(usage: NetworkScopeUsage): String = "${usage.scope.label} (${formatBytes(usage.totalBytes)})"

    fun formatScopeRowTitle(usage: NetworkScopeUsage): String = "${usage.scope.label} — ${formatBytes(usage.totalBytes)}"

    fun formatScopeRowSubtitle(usage: NetworkScopeUsage): String {
        val base = "Sent ${formatBytes(usage.sentBytes)} · Received ${formatBytes(usage.receivedBytes)}"
        return if (usage.durationSeconds > 0.0) {
            "$base · Calls ${formatDuration(usage.durationSeconds)}"
        } else {
            base
        }
    }

    fun formatCategoryRowTitle(usage: NetworkCategoryUsage): String = "${usage.category.icon} ${usage.category.label} — ${formatBytes(usage.totalBytes)}"

    fun formatCategoryRowSubtitle(usage: NetworkCategoryUsage): String {
        val base = "Sent ${formatBytes(usage.sentBytes)} · Received ${formatBytes(usage.receivedBytes)}"
        return if (usage.category == NetworkUsageCategory.CALLS && usage.durationSeconds > 0.0) {
            "$base · ${formatDuration(usage.durationSeconds)}"
        } else {
            base
        }
    }
}
