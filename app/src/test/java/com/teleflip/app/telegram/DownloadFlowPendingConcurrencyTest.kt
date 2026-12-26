package com.teleflip.app.telegram

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DownloadFlowPendingConcurrencyTest {
    @Test
    fun concurrentRecordAndClearPendingDownload_losesZeroIds() {
        val prefs = UnsynchronizedInMemoryPrefs()
        val flow =
            DownloadFlow(
                tdClient = { null },
                prefs = prefs,
                downloadProgress = MutableStateFlow(emptyMap()),
                pausedDownloadIds = ConcurrentHashMap.newKeySet(),
                fileDownloadWaiters = ConcurrentHashMap(),
                downloadProgressSizes = ConcurrentHashMap(),
                sendQuery = { TdApi.Ok() },
                localFilePath = { null },
                handleFileUpdate = {},
                removeDownloadProgress = {},
                clearDownloadTracking = {},
                reportOperationError = {},
            )

        val threadCount = 8
        val idsPerThread = 20
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            // Phase 1: 8 threads concurrently record 160 distinct pending IDs (under maxPendingDownloads=200).
            val recordStart = CountDownLatch(1)
            val recordDone = CountDownLatch(threadCount)
            for (t in 0 until threadCount) {
                val baseId = t * idsPerThread + 1
                executor.execute {
                    try {
                        recordStart.await(5, TimeUnit.SECONDS)
                        for (offset in 0 until idsPerThread) {
                            flow.recordPendingDownload(baseId + offset)
                        }
                    } finally {
                        recordDone.countDown()
                    }
                }
            }
            recordStart.countDown()
            assertEquals(true, recordDone.await(15, TimeUnit.SECONDS))

            val expectedAfterPhase1 = (1..(threadCount * idsPerThread)).toSet()
            assertEquals(expectedAfterPhase1, flow.readPendingDownloadIds())

            // Phase 2: 4 threads clear even IDs while 4 threads record 40 new IDs concurrently.
            val mixedStart = CountDownLatch(1)
            val mixedDone = CountDownLatch(8)
            val evenIds = expectedAfterPhase1.filter { it % 2 == 0 }
            val evenChunks = evenIds.chunked(evenIds.size / 4)
            for (chunk in evenChunks) {
                executor.execute {
                    try {
                        mixedStart.await(5, TimeUnit.SECONDS)
                        for (id in chunk) {
                            flow.clearPendingDownload(id)
                        }
                    } finally {
                        mixedDone.countDown()
                    }
                }
            }
            for (t in 0 until 4) {
                val baseNewId = 1001 + t * 10
                executor.execute {
                    try {
                        mixedStart.await(5, TimeUnit.SECONDS)
                        for (offset in 0 until 10) {
                            flow.recordPendingDownload(baseNewId + offset)
                        }
                    } finally {
                        mixedDone.countDown()
                    }
                }
            }
            mixedStart.countDown()
            assertEquals(true, mixedDone.await(15, TimeUnit.SECONDS))

            val expectedAfterPhase2 =
                expectedAfterPhase1.filter { it % 2 != 0 }.toSet() + (1001..1040).toSet()
            assertEquals(expectedAfterPhase2, flow.readPendingDownloadIds())
        } finally {
            executor.shutdownNow()
        }
    }

    /**
     * Intentionally unsynchronized in-memory SharedPreferences so any missing lock around
     * DownloadFlow's read-modify-write cycle surfaces as lost pending IDs under concurrency.
     */
    private class UnsynchronizedInMemoryPrefs : SharedPreferences {
        @Volatile
        private var stringSets: Map<String, Set<String>> = emptyMap()

        override fun getAll(): MutableMap<String, *> = stringSets.toMutableMap()

        override fun getString(
            key: String?,
            defValue: String?,
        ): String? = defValue

        override fun getStringSet(
            key: String?,
            defValues: MutableSet<String>?,
        ): MutableSet<String>? {
            val existing = stringSets[key] ?: return defValues
            return existing.toMutableSet()
        }

        override fun getInt(
            key: String?,
            defValue: Int,
        ): Int = defValue

        override fun getLong(
            key: String?,
            defValue: Long,
        ): Long = defValue

        override fun getFloat(
            key: String?,
            defValue: Float,
        ): Float = defValue

        override fun getBoolean(
            key: String?,
            defValue: Boolean,
        ): Boolean = defValue

        override fun contains(key: String?): Boolean = key != null && stringSets.containsKey(key)

        override fun edit(): SharedPreferences.Editor = InMemoryEditor()

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class InMemoryEditor : SharedPreferences.Editor {
            private val staged = mutableMapOf<String, Set<String>?>()

            override fun putString(
                key: String?,
                value: String?,
            ): SharedPreferences.Editor = this

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor {
                if (key != null) staged[key] = values?.toSet()
                return this
            }

            override fun putInt(
                key: String?,
                value: Int,
            ): SharedPreferences.Editor = this

            override fun putLong(
                key: String?,
                value: Long,
            ): SharedPreferences.Editor = this

            override fun putFloat(
                key: String?,
                value: Float,
            ): SharedPreferences.Editor = this

            override fun putBoolean(
                key: String?,
                value: Boolean,
            ): SharedPreferences.Editor = this

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) staged[key] = null
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                staged.clear()
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                val updated = stringSets.toMutableMap()
                for ((k, v) in staged) {
                    if (v == null) updated.remove(k) else updated[k] = v
                }
                stringSets = updated
            }
        }
    }
}
