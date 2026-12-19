package com.teleflip.app.mcp.control

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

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
        val entry = "$stamp $message"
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
            entries.addAll(saved.lines().filter { it.isNotEmpty() }.takeLast(maxEvents))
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
