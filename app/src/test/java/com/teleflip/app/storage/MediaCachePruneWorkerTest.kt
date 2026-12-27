// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MediaCachePruneWorkerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        MediaCachePruneWorker.managerProvider = { null }
    }

    @After
    fun tearDown() {
        MediaCachePruneWorker.managerProvider = { TelegramManager.getInstanceOrNull() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T = any<T>() as T

    @Test
    fun enqueueDailySchedulesUniquePeriodicWorkWithKeepPolicy() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        MediaCachePruneWorker.enqueueDaily(context)
        MediaCachePruneWorker.enqueueDaily(context)

        val workInfos =
            WorkManager
                .getInstance(context)
                .getWorkInfosForUniqueWork(MediaCachePruneWorker.UNIQUE_WORK_NAME)
                .get()
        assertEquals(1, workInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, workInfos[0].state)
        assertTrue(workInfos[0].constraints.requiresBatteryNotLow())
    }

    @Test
    fun doWorkSkipsWhenTelegramManagerNotReady(): Unit =
        runBlocking {
            val manager = mock(TelegramManager::class.java)
            `when`(manager.authState).thenReturn(MutableStateFlow<AuthState>(AuthState.Initial))
            MediaCachePruneWorker.managerProvider = { manager }

            val worker = TestListenableWorkerBuilder<MediaCachePruneWorker>(context).build()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            verify(manager, never()).pruneMediaCacheByPolicy(anyLong(), anyInt(), anyInt(), anyKotlin())
        }

    @Test
    fun doWorkInvokesPolicyPrunerWhenTdlibReady(): Unit =
        runBlocking {
            StorageManager.setMediaCacheMaxBytes(context, 512L * MediaCacheSizeOptions.MB)
            StorageManager.setKeepMediaDuration(context, KeepMediaDuration.WEEK_1)

            val manager = mock(TelegramManager::class.java)
            `when`(manager.authState).thenReturn(MutableStateFlow<AuthState>(AuthState.Ready))
            var capturedMaxBytes = 0L
            var capturedTtlDays = -1
            doAnswer { invocation ->
                capturedMaxBytes = invocation.arguments[0] as Long
                capturedTtlDays = invocation.arguments[1] as Int
                @Suppress("UNCHECKED_CAST")
                val cb = invocation.arguments[3] as (Boolean, Long) -> Unit
                cb(true, 10L * MediaCacheSizeOptions.MB)
                null
            }.`when`(manager).pruneMediaCacheByPolicy(anyLong(), anyInt(), anyInt(), anyKotlin())
            MediaCachePruneWorker.managerProvider = { manager }

            val worker = TestListenableWorkerBuilder<MediaCachePruneWorker>(context).build()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(512L * MediaCacheSizeOptions.MB, capturedMaxBytes)
            assertEquals(KeepMediaDuration.WEEK_1.days, capturedTtlDays)
        }

    @Test
    fun doWorkSkipsWhenBothLimitsAreUnbounded(): Unit =
        runBlocking {
            StorageManager.setMediaCacheMaxBytes(context, MediaCacheSizeOptions.UNLIMITED_BYTES)
            StorageManager.setKeepMediaDuration(context, KeepMediaDuration.FOREVER)

            val manager = mock(TelegramManager::class.java)
            `when`(manager.authState).thenReturn(MutableStateFlow<AuthState>(AuthState.Ready))
            MediaCachePruneWorker.managerProvider = { manager }

            val worker = TestListenableWorkerBuilder<MediaCachePruneWorker>(context).build()
            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertFalse(StorageManager.getKeepMediaDuration(context).days > 0)
            verify(manager, never()).pruneMediaCacheByPolicy(anyLong(), anyInt(), anyInt(), anyKotlin())
        }
}
