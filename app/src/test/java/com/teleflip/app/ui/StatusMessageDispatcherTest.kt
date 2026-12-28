package com.teleflip.app.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.snackbar.Snackbar
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.lang.ref.WeakReference

@RunWith(AndroidJUnit4::class)
class StatusMessageDispatcherTest {
    private class RecordingContentActivity : AppCompatActivity() {
        lateinit var recordingRoot: FrameLayout

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_TeleFlip)
            super.onCreate(savedInstanceState)
            recordingRoot = FrameLayout(this)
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

    private class SoftkeyAnchoredActivity : AppCompatActivity() {
        lateinit var recordingRoot: FrameLayout
        lateinit var softkeyBar: LinearLayout
        lateinit var focusButton: Button

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_TeleFlip_Dark)
            super.onCreate(savedInstanceState)
            recordingRoot = FrameLayout(this)
            val contentColumn =
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                }
            focusButton =
                Button(this).apply {
                    text = "Row 1"
                    isFocusable = true
                    isFocusableInTouchMode = true
                }
            softkeyBar =
                LinearLayout(this).apply {
                    id = R.id.softkey_bar
                    visibility = View.VISIBLE
                }
            contentColumn.addView(focusButton)
            contentColumn.addView(softkeyBar)
            recordingRoot.addView(contentColumn)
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
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    @After
    fun tearDown() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
    }

    private fun currentActiveSnackbar(): Snackbar? {
        val field = StatusMessageDispatcher::class.java.getDeclaredField("currentSnackbar")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return (field.get(StatusMessageDispatcher) as? WeakReference<Snackbar>)?.get()
    }

    @Test
    fun testShowStatusWithActivityDoesNotCrash() {
        StatusMessageDispatcher.showStatus(activity, "Test message", isError = false)
        StatusMessageDispatcher.showStatus(activity, "Error message", isError = true)
        assertNull("Activity status must not spawn duplicate Toast", ShadowToast.getLatestToast())
    }

    @Test
    fun testShowStatusWithContextDoesNotCrash() {
        StatusMessageDispatcher.showStatus(activity.applicationContext, "Test context message", isError = false)
        assertEquals("Test context message", ShadowToast.getTextOfLatestToast())
        assertEquals("Test context message", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }

    @Test
    fun testShowStatusWithNonMainActivityContextDispatchesAccessibilityAnnouncement() {
        val controller = Robolectric.buildActivity(RecordingContentActivity::class.java).setup()
        val hostActivity = controller.get()
        val accessibilityManager = hostActivity.getSystemService(AccessibilityManager::class.java)
        val shadowAm = shadowOf(accessibilityManager)
        shadowAm.setEnabled(true)

        val wrappedContext: Context = ContextWrapper(hostActivity)
        StatusMessageDispatcher.showStatus(wrappedContext, "Search engine: DuckDuckGo", isError = false)
        ShadowLooper.idleMainLooper()

        val announcer = AccessibilityAnnouncer.findAnnouncerView(hostActivity.recordingRoot)
        assertNotNull("Expected shared live-region announcer view to be attached", announcer)
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, announcer?.accessibilityLiveRegion)
        assertFalse(announcer?.isFocusable ?: true)
        assertEquals("Search engine: DuckDuckGo", announcer?.text?.toString())
        val contentChangedEvents =
            shadowAm.sentAccessibilityEvents.filter { it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED }
        assertTrue(
            "Expected TYPE_WINDOW_CONTENT_CHANGED live-region event for non-MainActivity Context",
            contentChangedEvents.isNotEmpty(),
        )
        assertNull("Expected Snackbar instead of Toast fallback for Activity context", ShadowToast.getLatestToast())

        controller.destroy()
    }

    @Test
    fun testShowStatusWithView() {
        val view = Button(activity)
        activity.setContentView(view)

        StatusMessageDispatcher.showStatus(view, "View status message", isError = true)
        assertEquals(
            StatusMessageDispatcher.DispatchedStatus("View status message", isError = true),
            StatusMessageDispatcher.latestDispatchedStatusForTesting(),
        )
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
    fun testAnchorsAboveSoftkeyBarAndDegradesGracefullyWhenAbsent() {
        val anchoredController = Robolectric.buildActivity(SoftkeyAnchoredActivity::class.java).setup()
        val anchoredActivity = anchoredController.get()
        StatusMessageDispatcher.showStatus(anchoredActivity, "Quoted message not found", isError = true)
        ShadowLooper.idleMainLooper()

        val anchoredSnackbar = currentActiveSnackbar()
        assertNotNull("Expected active Snackbar", anchoredSnackbar)
        assertSame(
            "Snackbar must anchor above softkey_bar when present and visible",
            anchoredActivity.softkeyBar,
            anchoredSnackbar!!.anchorView,
        )
        assertNull("No Toast should be shown when Activity Snackbar is active", ShadowToast.getLatestToast())
        anchoredController.destroy()

        val unanchoredController = Robolectric.buildActivity(RecordingContentActivity::class.java).setup()
        val unanchoredActivity = unanchoredController.get()
        StatusMessageDispatcher.showStatus(unanchoredActivity, "Saved", isError = false)
        ShadowLooper.idleMainLooper()

        val unanchoredSnackbar = currentActiveSnackbar()
        assertNotNull("Expected active Snackbar without softkey_bar", unanchoredSnackbar)
        assertNull("Anchor should be null when softkey_bar is absent", unanchoredSnackbar!!.anchorView)
        unanchoredController.destroy()
    }

    @Test
    fun testSnackbarAppliesActiveThemePaletteColorsAndErrorAccent() {
        val controller = Robolectric.buildActivity(SoftkeyAnchoredActivity::class.java).setup()
        val hostActivity = controller.get()

        StatusMessageDispatcher.showStatus(hostActivity, "Quoted message not found", isError = true)
        ShadowLooper.idleMainLooper()

        val darkSnackbar = currentActiveSnackbar()!!
        val darkText = darkSnackbar.view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
        val darkAction = darkSnackbar.view.findViewById<TextView>(com.google.android.material.R.id.snackbar_action)
        assertEquals(ThemeApplier.resolveColor(hostActivity, R.attr.tfTextPrimary), darkText.currentTextColor)
        assertEquals(ThemeApplier.resolveColor(hostActivity, R.attr.tfFocusGold), darkAction.currentTextColor)
        assertEquals("OK", darkAction.text.toString())
        assertTrue("Error Snackbar should use LayerDrawable with error accent", darkSnackbar.view.background is LayerDrawable)

        hostActivity.setTheme(R.style.Theme_TeleFlip_Light)
        StatusMessageDispatcher.showStatus(hostActivity, "Switched to light", isError = false)
        ShadowLooper.idleMainLooper()

        val lightSnackbar = currentActiveSnackbar()!!
        val lightText = lightSnackbar.view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
        assertEquals(ThemeApplier.resolveColor(hostActivity, R.attr.tfTextPrimary), lightText.currentTextColor)
        assertTrue("Info Snackbar should use GradientDrawable surface background", lightSnackbar.view.background is GradientDrawable)

        controller.destroy()
    }

    @Test
    fun testErrorToInfoTransitionDismissesPreviousSnackbarWithoutStacking() {
        val controller = Robolectric.buildActivity(SoftkeyAnchoredActivity::class.java).setup()
        val hostActivity = controller.get()

        StatusMessageDispatcher.showStatus(hostActivity, "First error", isError = true)
        ShadowLooper.idleMainLooper()
        val firstSnackbar = currentActiveSnackbar()!!
        assertEquals("First error", AccessibilityAnnouncer.findAnnouncerView(hostActivity.recordingRoot)?.text?.toString())

        StatusMessageDispatcher.showStatus(hostActivity, "Second error", isError = true)
        ShadowLooper.idleMainLooper()
        val secondSnackbar = currentActiveSnackbar()!!

        assertFalse("Previous Snackbar should be dismissed before showing a new one", firstSnackbar.isShown)
        assertTrue("Replacement Snackbar should be visible or queued", secondSnackbar.isShownOrQueued)
        assertEquals("Second error", StatusMessageDispatcher.latestDispatchedMessageForTesting())
        assertEquals("Second error", AccessibilityAnnouncer.findAnnouncerView(hostActivity.recordingRoot)?.text?.toString())
        controller.destroy()
    }

    @Test
    fun testInformationalSnackbarDoesNotStealFocus() {
        val controller = Robolectric.buildActivity(SoftkeyAnchoredActivity::class.java).setup().visible()
        val hostActivity = controller.get()
        assertTrue(hostActivity.focusButton.requestFocus())
        ShadowLooper.idleMainLooper()

        StatusMessageDispatcher.showStatus(hostActivity, "Synced", isError = false)
        ShadowLooper.idleMainLooper()

        assertTrue("Informational Snackbar must not steal D-pad focus", hostActivity.focusButton.hasFocus())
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
        assertEquals(
            StatusMessageDispatcher.DispatchedStatus("Chat archived", isError = false, actionLabel = "Undo"),
            StatusMessageDispatcher.latestDispatchedStatusForTesting(),
        )
    }

    @Test
    fun testShowStatusSanitizesRawTdlibAndProtocolTokensWhenIsErrorTrue() {
        val controller = Robolectric.buildActivity(RecordingContentActivity::class.java).setup()
        val hostActivity = controller.get()

        StatusMessageDispatcher.showStatus(hostActivity, "TDLib is not connected", isError = true)
        ShadowLooper.idleMainLooper()

        val firstText = AccessibilityAnnouncer.findAnnouncerView(hostActivity.recordingRoot)?.text?.toString()
        assertEquals("Connecting to Telegram. Try again in a moment.", firstText)
        assertFalse(firstText.orEmpty().contains("TDLib"))

        StatusMessageDispatcher.showStatus(hostActivity, "UNKNOWN_PROTOCOL_TOKEN", isError = true)
        ShadowLooper.idleMainLooper()

        val secondText = AccessibilityAnnouncer.findAnnouncerView(hostActivity.recordingRoot)?.text?.toString()
        assertEquals("Something went wrong. Please try again.", secondText)
        assertFalse(secondText.orEmpty().contains("UNKNOWN_PROTOCOL_TOKEN"))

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
