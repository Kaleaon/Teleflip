package com.teleflip.app.ui

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class StatusMessageDispatcherTest {
    private class RecordingRootView(context: Context) : FrameLayout(context) {
        val announcements = mutableListOf<String>()

        @Suppress("DEPRECATION")
        override fun announceForAccessibility(text: CharSequence?) {
            announcements.add(text?.toString().orEmpty())
            super.announceForAccessibility(text)
        }
    }

    private class RecordingContentActivity : AppCompatActivity() {
        lateinit var recordingRoot: RecordingRootView

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_TeleFlip)
            super.onCreate(savedInstanceState)
            recordingRoot = RecordingRootView(this)
            setContentView(recordingRoot)
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : View?> findViewById(id: Int): T {
            if (id == android.R.id.content && ::recordingRoot.isInitialized) {
                return recordingRoot as T
            }
            return super.findViewById(id)
        }
    }

    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        ShadowToast.reset()
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun testShowStatusWithActivityDoesNotCrash() {
        StatusMessageDispatcher.showStatus(activity, "Test message", isError = false)
        StatusMessageDispatcher.showStatus(activity, "Error message", isError = true)
    }

    @Test
    fun testShowStatusWithContextDoesNotCrash() {
        StatusMessageDispatcher.showStatus(activity.applicationContext, "Test context message", isError = false)
        assertEquals("Test context message", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun testShowStatusWithNonMainActivityContextDispatchesAccessibilityAnnouncement() {
        val controller = Robolectric.buildActivity(RecordingContentActivity::class.java).setup()
        val hostActivity = controller.get()

        val wrappedContext: Context = ContextWrapper(hostActivity)
        StatusMessageDispatcher.showStatus(wrappedContext, "Search engine: DuckDuckGo", isError = false)
        ShadowLooper.idleMainLooper()

        assertTrue(
            "Expected accessibility announcement for non-MainActivity Context, got: ${hostActivity.recordingRoot.announcements}",
            hostActivity.recordingRoot.announcements.contains("Search engine: DuckDuckGo"),
        )
        assertNull("Expected Snackbar instead of Toast fallback for Activity context", ShadowToast.getLatestToast())

        controller.destroy()
    }

    @Test
    fun testShowStatusWithView() {
        val view = Button(activity)
        activity.setContentView(view)

        StatusMessageDispatcher.showStatus(view, "View status message", isError = true)
    }

    @Test
    fun testConsecutivePlainStatusesShowLatestImmediately() {
        // Regression (CI #2198/#2199): a second plain status queued
        // behind the first snackbar's dismiss transition, so the
        // newest message was not visible yet. Latest must win now.
        val controller = Robolectric.buildActivity(RecordingContentActivity::class.java).setup()
        val hostActivity = controller.get()
        StatusMessageDispatcher.showStatus(hostActivity, "Link mode", isError = false)
        ShadowLooper.idleMainLooper()
        StatusMessageDispatcher.showStatus(hostActivity, "Scroll mode", isError = false)
        ShadowLooper.idleMainLooper()
        val shown =
            hostActivity.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.text?.toString()
        assertEquals("Scroll mode", shown)
        controller.destroy()
    }

    @Test
    fun testShowStatusWithUndoActionDoesNotCrash() {
        val view = Button(activity)
        activity.setContentView(view)

        StatusMessageDispatcher.showStatus(
            view = view,
            message = "Chat archived",
            isError = false,
            actionLabel = "Undo",
            onAction = {},
        )
    }

    @Test
    fun testShowStatusSanitizesRawTdlibAndProtocolTokensWhenIsErrorTrue() {
        val controller = Robolectric.buildActivity(RecordingContentActivity::class.java).setup()
        val hostActivity = controller.get()

        StatusMessageDispatcher.showStatus(hostActivity, "TDLib is not connected", isError = true)
        ShadowLooper.idleMainLooper()

        assertTrue(
            hostActivity.recordingRoot.announcements.contains("Connecting to Telegram. Try again in a moment."),
        )
        assertFalse(hostActivity.recordingRoot.announcements.any { it.contains("TDLib") })

        StatusMessageDispatcher.showStatus(hostActivity, "UNKNOWN_PROTOCOL_TOKEN", isError = true)
        ShadowLooper.idleMainLooper()

        assertTrue(
            hostActivity.recordingRoot.announcements.contains("Something went wrong. Please try again."),
        )
        assertFalse(hostActivity.recordingRoot.announcements.any { it.contains("UNKNOWN_PROTOCOL_TOKEN") })

        controller.destroy()
    }

    @Test
    fun testShowStatusPreservesNonErrorAndPlainErrorMessages() {
        StatusMessageDispatcher.showStatus(
            activity.applicationContext,
            "Failed to update timeout",
            isError = true,
        )
        assertEquals("Failed to update timeout", ShadowToast.getTextOfLatestToast())

        StatusMessageDispatcher.showStatus(
            activity.applicationContext,
            "TDLib info message",
            isError = false,
        )
        assertEquals("TDLib info message", ShadowToast.getTextOfLatestToast())
    }
}
