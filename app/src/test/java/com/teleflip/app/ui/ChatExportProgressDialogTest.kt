package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.export.ExportFormat
import com.teleflip.app.storage.ChatExportProgress
import com.teleflip.app.storage.ExportStage
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ChatExportProgressDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun chatExportProgressDialog_invokesOnCancelRequestedAndDismissesOnBackKey() {
        var cancelRequested = false
        val dialog =
            ChatExportProgressDialog(context) {
                cancelRequested = true
            }
        dialog.show()

        assertTrue(dialog.isShowing)

        val backEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
        val handled = dialog.dispatchKeyEvent(backEvent)

        assertTrue(handled)
        assertTrue(cancelRequested)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun chatExportProgressDialog_invokesOnCancelRequestedAndDismissesOnSoftRightKey() {
        var cancelRequested = false
        val dialog =
            ChatExportProgressDialog(context) {
                cancelRequested = true
            }
        dialog.show()

        assertTrue(dialog.isShowing)

        val softRightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        val handled = dialog.dispatchKeyEvent(softRightEvent)

        assertTrue(handled)
        assertTrue(cancelRequested)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun chatExportProgressDialog_invokesOnCancelRequestedAndDismissesOnCancelButtonClick() {
        var cancelRequested = false
        val dialog =
            ChatExportProgressDialog(context) {
                cancelRequested = true
            }
        dialog.show()

        assertTrue(dialog.isShowing)

        val btnCancel = dialog.findViewById<Button>(R.id.btn_cancel_progress)
        btnCancel?.performClick()

        assertTrue(cancelRequested)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun chatExportProgressDialog_cancelsCoroutineJobOnBackKey() =
        runTest {
            var exportJob: Job? = null
            val dialog =
                ChatExportProgressDialog(context) {
                    exportJob?.cancel()
                }
            dialog.show()

            exportJob =
                launch {
                    kotlinx.coroutines.delay(10000)
                }

            assertFalse(exportJob.isCancelled)

            val backEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
            dialog.dispatchKeyEvent(backEvent)

            assertTrue(exportJob.isCancelled)
            assertFalse(dialog.isShowing)
        }

    @Test
    fun chatExportProgressDialog_updatesProgressUI() {
        val dialog = ChatExportProgressDialog(context) {}
        dialog.show()

        val progress =
            ChatExportProgress(
                stage = ExportStage.FETCHING_CLOUD_HISTORY,
                messagesProcessed = 50,
                totalMessages = 50,
                mediaDownloaded = 5,
                totalMedia = 5,
                statusText = "Retrieved 50 messages...",
            )
        dialog.updateProgress(progress)

        assertTrue(dialog.isShowing)
        dialog.dismiss()
    }

    @Test
    fun chatExportProgressDialog_generatingFiles_updatesDeterminateDiskFlushProgress() {
        val dialog = ChatExportProgressDialog(context) {}
        dialog.show()

        val progress =
            ChatExportProgress(
                stage = ExportStage.GENERATING_FILES,
                messagesProcessed = 400,
                totalMessages = 1000,
                statusText = "Writing JSON chat log: 400/1000",
            )
        dialog.updateProgress(progress)

        val progressBar = dialog.findViewById<ProgressBar>(R.id.pb_export_progress)
        val tvDetail = dialog.findViewById<TextView>(R.id.tv_progress_detail)
        val tvStatus = dialog.findViewById<TextView>(R.id.tv_progress_status)

        assertNotNull(progressBar)
        assertFalse(progressBar.isIndeterminate)
        assertEquals(40, progressBar.progress)
        assertEquals("Writing JSON chat log: 400/1000", tvStatus.text.toString())
        assertEquals("Written 400/1000 messages (40%)", tvDetail.text.toString())

        dialog.dismiss()
    }

    @Test
    fun chatExportProgressDialog_callbackLayout_setsInitialFocusAndSoftkeys() {
        val dialog = ChatExportProgressDialog(context) {}
        dialog.show()

        val btnCancel = dialog.findViewById<Button>(R.id.btn_cancel_progress)
        assertNotNull("btn_cancel_progress should exist", btnCancel)
        assertTrue("btn_cancel_progress should be focusable", btnCancel.isFocusable)
        assertTrue("btn_cancel_progress should be focusable in touch mode", btnCancel.isFocusableInTouchMode)
        assertTrue("Initial focus should be on btn_cancel_progress", btnCancel.hasFocus())

        assertNotNull("SoftkeyManager should be initialized", dialog.softkeyManager)
        val tvSoftkeyLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvSoftkeyCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvSoftkeyRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("Softkey left view should exist", tvSoftkeyLeft)
        assertNotNull("Softkey center view should exist", tvSoftkeyCenter)
        assertNotNull("Softkey right view should exist", tvSoftkeyRight)
        assertEquals("", tvSoftkeyLeft.text.toString())
        assertEquals("", tvSoftkeyCenter.text.toString())
        assertEquals("Cancel", tvSoftkeyRight.text.toString())

        dialog.dismiss()
    }

    @Test
    fun chatExportProgressDialog_callbackLayout_cancelsAndDismissesOnRightSoftkeyClick() {
        var cancelCount = 0
        val dialog =
            ChatExportProgressDialog(context) {
                cancelCount++
            }
        dialog.show()

        val tvSoftkeyRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertNotNull("Softkey right view should exist", tvSoftkeyRight)
        tvSoftkeyRight.performClick()

        assertEquals(1, cancelCount)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun chatExportProgressDialog_guardsAgainstDuplicateCancellationCallbacks() {
        var cancelCount = 0
        val dialog =
            ChatExportProgressDialog(context) {
                cancelCount++
            }
        dialog.show()

        val btnCancel = dialog.findViewById<Button>(R.id.btn_cancel_progress)
        val tvSoftkeyRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        btnCancel?.performClick()
        tvSoftkeyRight?.performClick()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))

        assertEquals(1, cancelCount)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun chatExportProgressDialog_engineLayout_setsInitialFocusAndSoftkeysAndCancelsOnClick() {
        val latch = CountDownLatch(1)
        val scope = CoroutineScope(SupervisorJob())
        val telegramManager = mock(TelegramManager::class.java)
        runBlocking {
            `when`(telegramManager.getChatHistoryBatch(1L, 0L, 100)).thenAnswer {
                latch.await(5, TimeUnit.SECONDS)
                emptyList<TdApi.Message>()
            }
        }

        val dialog =
            ChatExportProgressDialog(
                context = context,
                scope = scope,
                telegramManager = telegramManager,
                chatId = 1L,
                chatTitle = "Test Chat",
                format = ExportFormat.JSON,
                onCompleteCallback = {},
            )

        try {
            dialog.show()

            val btnCancel = dialog.findViewById<Button>(R.id.btn_cancel_export)
            assertNotNull("btn_cancel_export should exist", btnCancel)
            assertTrue("btn_cancel_export should be focusable", btnCancel.isFocusable)
            assertTrue("btn_cancel_export should be focusable in touch mode", btnCancel.isFocusableInTouchMode)
            assertTrue("Initial focus should be on btn_cancel_export", btnCancel.hasFocus())

            assertNotNull("SoftkeyManager should be initialized", dialog.softkeyManager)
            val tvSoftkeyRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
            assertNotNull("Softkey right view should exist", tvSoftkeyRight)
            assertEquals("Cancel", tvSoftkeyRight.text.toString())

            tvSoftkeyRight.performClick()

            assertFalse("Dialog should dismiss when right softkey is clicked", dialog.isShowing)
        } finally {
            latch.countDown()
            scope.cancel()
        }
    }

    @Test
    fun chatExportProgressDialog_callbackLayout_cancelsCoroutineJobOnDialogCancel() =
        runTest {
            var cancelCount = 0
            var exportJob: Job? = null
            val dialog =
                ChatExportProgressDialog(context) {
                    cancelCount++
                    exportJob?.cancel()
                }
            dialog.show()

            exportJob =
                launch {
                    kotlinx.coroutines.delay(10_000)
                }

            assertTrue(dialog.isShowing)
            assertFalse(exportJob.isCancelled)

            dialog.cancel()
            ShadowLooper.idleMainLooper()

            assertEquals(1, cancelCount)
            assertTrue(exportJob.isCancelled)
            assertFalse(dialog.isShowing)
        }

    @Test
    fun chatExportProgressDialog_engineLayout_cancelsExportJobOnBackKey() {
        val latch = CountDownLatch(1)
        val parentJob = SupervisorJob()
        val scope = CoroutineScope(parentJob)
        val telegramManager = mock(TelegramManager::class.java)
        runBlocking {
            `when`(telegramManager.getChatHistoryBatch(1L, 0L, 100)).thenAnswer {
                latch.await(5, TimeUnit.SECONDS)
                emptyList<TdApi.Message>()
            }
        }

        val dialog =
            ChatExportProgressDialog(
                context = context,
                scope = scope,
                telegramManager = telegramManager,
                chatId = 1L,
                chatTitle = "Test Chat",
                format = ExportFormat.JSON,
                onCompleteCallback = {},
            )

        try {
            dialog.show()
            val exportJob = parentJob.children.single()
            assertFalse("Export job should be active before Back key", exportJob.isCancelled)

            val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))

            assertTrue("Back key should be handled", handled)
            assertTrue("Export job should be cancelled on Back key", exportJob.isCancelled)
            assertFalse("Dialog should dismiss on Back key", dialog.isShowing)
        } finally {
            latch.countDown()
            scope.cancel()
        }
    }

    @Test
    fun chatExportProgressDialog_engineLayout_cancelsExportJobOnDialogCancel() {
        val latch = CountDownLatch(1)
        val parentJob = SupervisorJob()
        val scope = CoroutineScope(parentJob)
        val telegramManager = mock(TelegramManager::class.java)
        runBlocking {
            `when`(telegramManager.getChatHistoryBatch(1L, 0L, 100)).thenAnswer {
                latch.await(5, TimeUnit.SECONDS)
                emptyList<TdApi.Message>()
            }
        }

        val dialog =
            ChatExportProgressDialog(
                context = context,
                scope = scope,
                telegramManager = telegramManager,
                chatId = 1L,
                chatTitle = "Test Chat",
                format = ExportFormat.JSON,
                onCompleteCallback = {},
            )

        try {
            dialog.show()
            val exportJob = parentJob.children.single()
            assertFalse("Export job should be active before cancel()", exportJob.isCancelled)

            dialog.cancel()
            ShadowLooper.idleMainLooper()

            assertTrue("Export job should be cancelled on dialog.cancel()", exportJob.isCancelled)
            assertFalse("Dialog should dismiss on dialog.cancel()", dialog.isShowing)
        } finally {
            latch.countDown()
            scope.cancel()
        }
    }
}
