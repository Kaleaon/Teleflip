package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.mcp.VoskModelDownloader
import com.teleflip.app.model.VoskModelPolicy
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class VoiceModelSettingsTest {
    private fun createActivity(): AppCompatActivity =
        Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }

    @Test
    fun settingsLabelPerformsZeroDiskReads() {
        val activity = createActivity()
        val ioDispatcher = StandardTestDispatcher()
        var readyChecks = 0
        val settings =
            VoiceModelSettings(
                activity = activity,
                notify = { _, _ -> },
                ioDispatcher = ioDispatcher,
                isModelReady = {
                    readyChecks++
                    true
                },
            )

        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED),
            settings.settingsLabel(),
        )
        assertEquals(0, readyChecks)
    }

    @Test
    fun refreshModelStateUpdatesCacheAndLabelAsynchronously() {
        val activity = createActivity()
        val ioDispatcher = StandardTestDispatcher()
        var readyChecks = 0
        val labels = mutableListOf<String>()
        val settings =
            VoiceModelSettings(
                activity = activity,
                notify = { _, _ -> },
                ioDispatcher = ioDispatcher,
                isModelReady = {
                    readyChecks++
                    true
                },
            )

        settings.refreshModelState { labels.add(it) }
        // No synchronous disk read before ioDispatcher executes
        assertEquals(0, readyChecks)
        assertTrue(labels.isEmpty())

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, readyChecks)
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY),
            labels.last(),
        )
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY),
            settings.settingsLabel(),
        )
        // Subsequent settingsLabel() reads cache with no additional disk check
        assertEquals(1, readyChecks)
    }

    @Test
    fun onSettingsClickResolvesUncachedStateOffMainThreadThenUsesCache() {
        val activity = createActivity()
        val ioDispatcher = StandardTestDispatcher()
        var readyChecks = 0
        val labels = mutableListOf<String>()
        val settings =
            VoiceModelSettings(
                activity = activity,
                notify = { _, _ -> },
                ioDispatcher = ioDispatcher,
                isModelReady = {
                    readyChecks++
                    true
                },
            )

        ShadowDialog.reset()
        settings.onSettingsClick { labels.add(it) }
        assertEquals(0, readyChecks)
        assertNull(ShadowDialog.getLatestDialog())

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, readyChecks)
        val firstDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(firstDialog)
        assertTrue(firstDialog!!.isShowing)
        firstDialog.dismiss()

        // Second click uses cachedReady without hitting disk again
        ShadowDialog.reset()
        settings.onSettingsClick { labels.add(it) }
        assertEquals(1, readyChecks)
        val secondDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(secondDialog)
        assertTrue(secondDialog!!.isShowing)
        secondDialog.dismiss()
    }

    @Test
    fun deleteRunsOffMainThreadGuardsInFlightClicksAndUpdatesLabel() {
        val activity = createActivity()
        val ioDispatcher = StandardTestDispatcher()
        var modelOnDisk = true
        var deleteCalls = 0
        val labels = mutableListOf<String>()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val settings =
            VoiceModelSettings(
                activity = activity,
                notify = { msg, err -> notifications.add(msg to err) },
                ioDispatcher = ioDispatcher,
                isModelReady = { modelOnDisk },
                deleteModel = {
                    deleteCalls++
                    modelOnDisk = false
                },
            )

        // Prime cache to READY
        settings.refreshModelState { labels.add(it) }
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        // Open ready options and press 2 to delete
        ShadowDialog.reset()
        settings.onSettingsClick { labels.add(it) }
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))

        // Delete has not executed synchronously yet; label shows DELETING
        assertEquals(0, deleteCalls)
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DELETING),
            labels.last(),
        )
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DELETING),
            settings.settingsLabel(),
        )

        // Repeated click during active delete is ignored and opens no dialog
        ShadowDialog.reset()
        settings.onSettingsClick { labels.add(it) }
        assertNull(ShadowDialog.getLatestDialog())

        // Complete background delete
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, deleteCalls)
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED),
            labels.last(),
        )
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED),
            settings.settingsLabel(),
        )
        assertEquals(listOf("Voice model deleted" to false), notifications)
    }

    @Test
    fun partialDeleteFailureReconcilesWithRealDiskState() {
        val activity = createActivity()
        val ioDispatcher = StandardTestDispatcher()
        val labels = mutableListOf<String>()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val settings =
            VoiceModelSettings(
                activity = activity,
                notify = { msg, err -> notifications.add(msg to err) },
                ioDispatcher = ioDispatcher,
                isModelReady = { true },
                deleteModel = { /* simulate partial failure leaving markers intact */ },
            )

        settings.refreshModelState { labels.add(it) }
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        settings.onSettingsClick { labels.add(it) }
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY),
            labels.last(),
        )
        assertEquals(listOf("Could not delete voice model" to true), notifications)
    }

    @Test
    fun downloadUpdatesCachedReadinessOnIoWithoutMainThreadDiskReads() {
        val activity = createActivity()
        val ioDispatcher = StandardTestDispatcher()
        var modelOnDisk = false
        val labels = mutableListOf<String>()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val settings =
            VoiceModelSettings(
                activity = activity,
                notify = { msg, err -> notifications.add(msg to err) },
                ioDispatcher = ioDispatcher,
                isModelReady = { modelOnDisk },
                downloadModel = { _, onProgress, _ ->
                    onProgress(50)
                    modelOnDisk = true
                    VoskModelDownloader.Outcome.Success
                },
            )

        settings.refreshModelState { labels.add(it) }
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        settings.onSettingsClick { labels.add(it) }
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))

        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY),
            labels.last(),
        )
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY),
            settings.settingsLabel(),
        )
        assertTrue(notifications.any { it == ("Voice model downloaded ✓" to false) })
    }

    @Test
    fun isModelReadyAndDeleteModelNeverRunOnMainThread() {
        val activity = createActivity()
        val mainThread = Looper.getMainLooper().thread
        val executor = Executors.newSingleThreadExecutor()
        val ioDispatcher = executor.asCoroutineDispatcher()
        val readyThread = AtomicReference<Thread?>()
        val deleteThread = AtomicReference<Thread?>()
        val initialLabelUpdated = AtomicBoolean(false)
        val deleteNotified = AtomicBoolean(false)
        var modelOnDisk = true

        try {
            val settings =
                VoiceModelSettings(
                    activity = activity,
                    notify = { _, _ -> deleteNotified.set(true) },
                    ioDispatcher = ioDispatcher,
                    isModelReady = {
                        val current = Thread.currentThread()
                        assertNotEquals(mainThread, current)
                        readyThread.set(current)
                        modelOnDisk
                    },
                    deleteModel = {
                        val current = Thread.currentThread()
                        assertNotEquals(mainThread, current)
                        deleteThread.set(current)
                        modelOnDisk = false
                    },
                )

            settings.refreshModelState { initialLabelUpdated.set(true) }
            val readyDeadline = System.currentTimeMillis() + 5_000L
            while (!initialLabelUpdated.get() && System.currentTimeMillis() < readyDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertTrue(initialLabelUpdated.get())
            assertNotNull(readyThread.get())
            assertNotEquals(mainThread, readyThread.get())

            ShadowDialog.reset()
            settings.onSettingsClick {}
            val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull(dialog)
            dialog!!.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))

            val deleteDeadline = System.currentTimeMillis() + 5_000L
            while (!deleteNotified.get() && System.currentTimeMillis() < deleteDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertTrue(deleteNotified.get())
            assertNotNull(deleteThread.get())
            assertNotEquals(mainThread, deleteThread.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun detachLabelUpdaterCancelsPendingRefreshAndStopsCallbackUpdates() {
        val activity = createActivity()
        val ioDispatcher = StandardTestDispatcher()
        var modelOnDisk = true
        var readyChecks = 0
        val labels = mutableListOf<String>()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val settings =
            VoiceModelSettings(
                activity = activity,
                notify = { msg, err -> notifications.add(msg to err) },
                ioDispatcher = ioDispatcher,
                isModelReady = {
                    readyChecks++
                    modelOnDisk
                },
                deleteModel = { modelOnDisk = false },
            )

        // Detaching before refresh executes prevents callback invocation
        settings.refreshModelState { labels.add(it) }
        settings.detachLabelUpdater()
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, readyChecks)
        assertTrue(labels.isEmpty())

        // Re-attach, prime cache, start delete, then detach mid-delete:
        // delete still completes in background, updates cached state, and notifies,
        // without invoking the detached label callback.
        settings.refreshModelState { labels.add(it) }
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, readyChecks)

        ShadowDialog.reset()
        settings.onSettingsClick { labels.add(it) }
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        val labelsBeforeDetach = labels.size

        settings.detachLabelUpdater()
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(labelsBeforeDetach, labels.size)
        assertEquals(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED),
            settings.settingsLabel(),
        )
        assertEquals(listOf("Voice model deleted" to false), notifications)
    }
}
