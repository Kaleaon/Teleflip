package com.teleflip.app.mcp.control

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * One persisted MCP event entry, bounded and single-line. Log
 * messages carry agent-controlled text (an unknown method or
 * tool name is echoed into the failure entry, and a relay frame
 * may be 256 KB), so an uncapped entry could bloat the
 * SharedPreferences copy and the events response without limit,
 * and an embedded newline would hydrate back as extra forged
 * entries. Entries are flattened to one line and capped at
 * [MAX_MCP_EVENT_ENTRY_CHARS]; the same cap is applied on
 * hydrate so an oversized entry persisted by an older build
 * cannot come back at full size.
 */
internal const val MAX_MCP_EVENT_ENTRY_CHARS = 512

internal fun sanitizeMcpEventEntry(entry: String): String {
    val flat = entry.replace('\n', ' ').replace('\r', ' ')
    if (flat.length <= MAX_MCP_EVENT_ENTRY_CHARS) return flat
    return flat.take(MAX_MCP_EVENT_ENTRY_CHARS - 3) + "..."
}

internal class McpEventLogCache(
    private val prefsName: String,
    private val keyEvents: String,
    private val maxEvents: Int,
) {
    private val lock = Any()
    private val entries = ArrayDeque<String>(maxEvents)
    private var hydrated: Boolean = false
    private var flushScheduled: Boolean = false

    @Volatile
    private var prefs: SharedPreferences? = null

    internal var flushDelayMs: Long = DEFAULT_FLUSH_DELAY_MS

    private val flushExecutor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "mcp-control-log").apply { isDaemon = true }
        }

    fun ensureHydrated(context: Context) {
        val existing = prefs
        if (existing != null) {
            synchronized(lock) {
                if (!hydrated) hydrateLocked(existing)
            }
            return
        }
        val appStore = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        synchronized(lock) {
            val activeStore = prefs ?: appStore.also { prefs = it }
            if (!hydrated) hydrateLocked(activeStore)
        }
    }

    fun snapshot(context: Context? = null): List<String> {
        if (context != null) ensureHydrated(context)
        return synchronized(lock) { entries.toList() }
    }

    fun clear(context: Context) {
        ensureHydrated(context)
        synchronized(lock) {
            entries.clear()
            hydrated = true
        }
        append("event log cleared")
    }

    fun append(message: String) {
        val store = prefs ?: return
        val stamp = LocalTime.now().format(TIME_FORMATTER)
        val entry = sanitizeMcpEventEntry("$stamp $message")
        val shouldScheduleFlush: Boolean
        synchronized(lock) {
            if (!hydrated) hydrateLocked(store)
            while (entries.size >= maxEvents) {
                entries.removeFirst()
            }
            entries.addLast(entry)
            shouldScheduleFlush = !flushScheduled
            if (shouldScheduleFlush) {
                flushScheduled = true
            }
        }
        if (shouldScheduleFlush) {
            scheduleFlush(store)
        }
    }

    fun resetForTesting() {
        synchronized(lock) {
            entries.clear()
            hydrated = false
            flushScheduled = false
            prefs = null
        }
        flushDelayMs = DEFAULT_FLUSH_DELAY_MS
    }

    private fun hydrateLocked(store: SharedPreferences) {
        entries.clear()
        val saved = store.getString(keyEvents, "") ?: ""
        if (saved.isNotEmpty()) {
            entries.addAll(
                saved
                    .lines()
                    .filter { it.isNotEmpty() }
                    .takeLast(maxEvents)
                    .map { sanitizeMcpEventEntry(it) },
            )
        }
        hydrated = true
    }

    private fun scheduleFlush(store: SharedPreferences) {
        flushExecutor.schedule(
            {
                val serialized =
                    synchronized(lock) {
                        flushScheduled = false
                        entries.joinToString("\n")
                    }
                if (serialized.isEmpty()) {
                    store.edit().remove(keyEvents).apply()
                } else {
                    store.edit().putString(keyEvents, serialized).apply()
                }
            },
            flushDelayMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private companion object {
        const val DEFAULT_FLUSH_DELAY_MS = 500L
        val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
    }
}
