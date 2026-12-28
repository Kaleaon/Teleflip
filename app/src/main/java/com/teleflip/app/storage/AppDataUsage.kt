// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * App-data storage breakdown (Joe, Dec 24 2026: Android showed
 * TeleFlip user data at 2.67 GB with cache 0 B, and nothing in the
 * app explained what that 2.67 GB was — the Storage Usage dialog
 * only totals TDLib's cached media, which is a subset).
 *
 * This scanner walks the app's own directories (internal files,
 * cache, app-private external files/cache on phone and SD, and the
 * data-dir siblings like app_webview) and buckets every top-level
 * entry by what it is, so Settings can show the same total Android
 * shows, split into named parts. Display only: nothing here deletes
 * anything. Cleanup stays with the existing scoped controls (media
 * types / per-chat clear, chat-cache size, keep-media duration) and
 * Joe's word for anything else.
 *
 * Pure java.io so plain JUnit tests cover it with temp dirs; the
 * caller supplies the roots and runs the scan off the UI thread.
 * The walk is iterative, never follows symlinks, dedupes nested
 * roots, and stops at [MAX_SCANNED_FILES] files (flagged in the
 * summary) so a 19,000-item folder cannot hang a Go-class phone.
 */
enum class AppDataRootKind {
    FILES,
    CACHE,
    EXTERNAL_FILES,
    EXTERNAL_CACHE,
    DATA_DIR,
}

enum class AppDataBucket(
    val label: String,
    val icon: String,
    val note: String,
) {
    TELEGRAM_DATABASE(
        "Telegram database (login)",
        "🔐",
        "Your sign-in and chat database. Never clear this — clearing it signs you out.",
    ),
    TELEGRAM_MEDIA(
        "Downloaded Telegram media",
        "🎞",
        "Media TDLib downloaded. Clear it by type or per chat in Storage Usage.",
    ),
    CHAT_CACHE(
        "Chat cache (offline copies)",
        "💬",
        "Offline chat copies. Cap it under Chat Cache Size in Settings.",
    ),
    VOICE_MODEL(
        "Voice dictation model",
        "🎤",
        "On-device speech model. Remove it from the voice settings if unused.",
    ),
    UPDATE_DOWNLOAD(
        "Downloaded app update",
        "⬆",
        "A downloaded TeleFlip update waiting to install, or left over from one.",
    ),
    EXPORTS(
        "Chat exports",
        "📤",
        "Exported chats you saved. These are your files — delete only what you no longer want.",
    ),
    APP_DOWNLOADS(
        "App-private downloads",
        "⬇",
        "Downloads still in the app folder instead of the public Download folder.",
    ),
    BROWSER_DATA(
        "Browser data",
        "🌐",
        "WebView cookies, cache and site data from the built-in browser.",
    ),
    SETTINGS_DATA(
        "Settings & databases",
        "⚙",
        "App settings and small databases. Small unless something is wrong.",
    ),
    TEMP_CACHE(
        "Temporary cache",
        "🧺",
        "Temporary files (recordings, thumbnails, compiled code). Safe for Android to clear.",
    ),
    REPORTS(
        "Bug reports & logs",
        "🐞",
        "Queued bug reports and diagnostic logs waiting to send.",
    ),
    OTHER(
        "Other app data",
        "📦",
        "Anything that does not fit the named buckets above.",
    ),
}

data class AppDataRoot(
    val dir: File,
    val kind: AppDataRootKind,
    val excludeTopLevel: Set<String> = emptySet(),
)

data class AppDataBucketUsage(
    val bucket: AppDataBucket,
    val sizeBytes: Long,
    val fileCount: Int,
)

data class AppDataUsageSummary(
    val totalBytes: Long,
    val totalFileCount: Int,
    val buckets: List<AppDataBucketUsage>,
    val truncated: Boolean,
)

object AppDataUsage {
    /** Hard stop for the walk; far above any sane app-data file count. */
    const val MAX_SCANNED_FILES: Int = 200_000

    fun scan(roots: List<AppDataRoot>): AppDataUsageSummary {
        val totals = linkedMapOf<AppDataBucket, Pair<Long, Int>>()
        var scanned = 0
        var truncated = false
        for (root in dedupeRoots(roots)) {
            val entries = root.dir.listFiles() ?: continue
            for (entry in entries) {
                if (entry.name in root.excludeTopLevel) continue
                val bucket = classify(root.kind, entry.name)
                val walk = measure(entry, MAX_SCANNED_FILES - scanned)
                scanned += walk.fileCount
                if (walk.truncated) truncated = true
                val current = totals[bucket]
                totals[bucket] =
                    if (current == null) {
                        walk.sizeBytes to walk.fileCount
                    } else {
                        (current.first + walk.sizeBytes) to (current.second + walk.fileCount)
                    }
                if (truncated) break
            }
            if (truncated) break
        }
        val buckets =
            totals.entries
                .map { (bucket, totalsPair) -> AppDataBucketUsage(bucket, totalsPair.first, totalsPair.second) }
                .filter { it.sizeBytes > 0L }
                .sortedWith(compareByDescending<AppDataBucketUsage> { it.sizeBytes }.thenBy { it.bucket.ordinal })
        return AppDataUsageSummary(
            totalBytes = buckets.sumOf { it.sizeBytes },
            totalFileCount = buckets.sumOf { it.fileCount },
            buckets = buckets,
            truncated = truncated,
        )
    }

    /** Which bucket a top-level entry of a root belongs to. */
    fun classify(
        kind: AppDataRootKind,
        entryName: String,
    ): AppDataBucket {
        val name = entryName.lowercase(Locale.US)
        return when (kind) {
            AppDataRootKind.FILES -> classifyFiles(name)
            AppDataRootKind.CACHE, AppDataRootKind.EXTERNAL_CACHE -> classifyCache(name)
            AppDataRootKind.EXTERNAL_FILES -> classifyExternalFiles(name)
            AppDataRootKind.DATA_DIR -> classifyDataDir(name)
        }
    }

    private fun classifyFiles(name: String): AppDataBucket =
        when {
            name.startsWith("tdlib") -> AppDataBucket.TELEGRAM_DATABASE
            name == "vosk" -> AppDataBucket.VOICE_MODEL
            name == "update" -> AppDataBucket.UPDATE_DOWNLOAD
            name.startsWith("telegram") -> AppDataBucket.TELEGRAM_MEDIA
            name == "teleflip_exports" -> AppDataBucket.EXPORTS
            name == "teleflip_downloads" || name == "download" -> AppDataBucket.APP_DOWNLOADS
            isReportName(name) -> AppDataBucket.REPORTS
            else -> AppDataBucket.OTHER
        }

    private fun classifyCache(name: String): AppDataBucket =
        when {
            name == "chats.jsonl" || name == "messages" || name == "meta.json" -> AppDataBucket.CHAT_CACHE
            name.startsWith("chatcache") -> AppDataBucket.CHAT_CACHE
            else -> AppDataBucket.TEMP_CACHE
        }

    private fun classifyExternalFiles(name: String): AppDataBucket =
        when {
            name.startsWith("telegram") -> AppDataBucket.TELEGRAM_MEDIA
            name == "teleflip_exports" -> AppDataBucket.EXPORTS
            name == "teleflip_downloads" || name == "download" -> AppDataBucket.APP_DOWNLOADS
            isReportName(name) -> AppDataBucket.REPORTS
            else -> AppDataBucket.OTHER
        }

    private fun classifyDataDir(name: String): AppDataBucket =
        when {
            name.startsWith("app_webview") -> AppDataBucket.BROWSER_DATA
            name == "databases" || name == "shared_prefs" || name == "no_backup" -> AppDataBucket.SETTINGS_DATA
            name == "code_cache" -> AppDataBucket.TEMP_CACHE
            else -> AppDataBucket.OTHER
        }

    private fun isReportName(name: String): Boolean = name.startsWith("bug_reports") || name == "teleflip_reports.log"

    /**
     * Drop duplicate roots and roots nested inside an earlier root,
     * so overlapping locations (internal external-files vs the data
     * dir, SD mirrors) are never counted twice.
     */
    private fun dedupeRoots(roots: List<AppDataRoot>): List<AppDataRoot> {
        val kept = mutableListOf<AppDataRoot>()
        val keptPaths = mutableListOf<String>()
        for (root in roots) {
            val path = canonicalPath(root.dir) ?: continue
            if (keptPaths.any { path == it || path.startsWith(it + File.separator) }) continue
            kept.add(root)
            keptPaths.add(path)
        }
        return kept
    }

    private fun canonicalPath(dir: File): String? =
        try {
            if (dir.exists()) dir.canonicalPath else null
        } catch (ignored: Exception) {
            null
        }

    private data class Measure(
        val sizeBytes: Long,
        val fileCount: Int,
        val truncated: Boolean,
    )

    /** Iterative size walk; symlinks count as zero and are never followed. */
    private fun measure(
        entry: File,
        fileBudget: Int,
    ): Measure {
        var size = 0L
        var count = 0
        val stack = ArrayDeque<File>()
        stack.add(entry)
        while (stack.isNotEmpty()) {
            if (count >= fileBudget) return Measure(size, count, truncated = true)
            val file = stack.removeLast()
            if (Files.isSymbolicLink(file.toPath())) continue
            if (file.isDirectory) {
                file.listFiles()?.forEach { stack.add(it) }
            } else if (file.isFile) {
                size += file.length().coerceAtLeast(0L)
                count++
            }
        }
        return Measure(size, count, truncated = false)
    }
}

/** Labels for the app-data breakdown dialog. */
object AppDataUsageFormat {
    private const val MB: Long = 1024L * 1024L
    private const val GB: Long = 1024L * MB

    /** One-decimal label ("2.7 GB", "312.4 MB") — whole units hide the story here. */
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= GB -> String.format(Locale.US, "%.1f GB", safe.toDouble() / GB)
            safe >= MB -> String.format(Locale.US, "%.1f MB", safe.toDouble() / MB)
            safe >= 1024L -> String.format(Locale.US, "%.1f KB", safe.toDouble() / 1024.0)
            else -> "$safe B"
        }
    }

    fun formatTitle(summary: AppDataUsageSummary): String {
        val suffix = if (summary.truncated) "+" else ""
        return "📦 App Data (${formatBytes(summary.totalBytes)}$suffix)"
    }

    fun formatRow(usage: AppDataBucketUsage): String = "${usage.bucket.icon} ${usage.bucket.label} — ${formatBytes(usage.sizeBytes)} (${usage.fileCount} files)"
}
