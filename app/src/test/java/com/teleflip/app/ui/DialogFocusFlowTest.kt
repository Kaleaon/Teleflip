package com.teleflip.app.ui

import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class DialogFocusFlowTest {
    private class TrackingButton(context: Context) : Button(context) {
        var requestFocusCalls = 0
        val postedRunnables = mutableListOf<Runnable>()
        val removedRunnables = mutableListOf<Runnable>()
        val accessibilityEvents = mutableListOf<Int>()

        override fun requestFocus(
            direction: Int,
            previouslyFocusedRect: Rect?,
        ): Boolean {
            requestFocusCalls++
            return super.requestFocus(direction, previouslyFocusedRect)
        }

        override fun post(action: Runnable): Boolean {
            postedRunnables.add(action)
            return super.post(action)
        }

        override fun removeCallbacks(action: Runnable): Boolean {
            removedRunnables.add(action)
            return super.removeCallbacks(action)
        }

        override fun sendAccessibilityEvent(eventType: Int) {
            accessibilityEvents.add(eventType)
            super.sendAccessibilityEvent(eventType)
        }

        fun resetTracking() {
            requestFocusCalls = 0
            postedRunnables.clear()
            removedRunnables.clear()
            accessibilityEvents.clear()
        }
    }

    private lateinit var activity: AppCompatActivity
    private lateinit var container: FrameLayout
    private lateinit var softkeyBar: LinearLayout
    private lateinit var softkeyManager: SoftkeyManager
    private lateinit var fallbackButton: TrackingButton
    private lateinit var triggerButton: TrackingButton
    private lateinit var flow: DialogFocusFlow
    private var topTargetFallbackCalls = 0

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        container = FrameLayout(activity)
        softkeyBar = LinearLayout(activity)
        val tvLeft = TextView(activity)
        val tvCenter = TextView(activity)
        val tvRight = TextView(activity)
        softkeyBar.addView(tvLeft)
        softkeyBar.addView(tvCenter)
        softkeyBar.addView(tvRight)
        softkeyManager = SoftkeyManager(softkeyBar, tvLeft, tvCenter, tvRight)

        fallbackButton =
            TrackingButton(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        triggerButton =
            TrackingButton(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        container.addView(fallbackButton)
        container.addView(triggerButton)
        root.addView(container)
        root.addView(softkeyBar)
        activity.setContentView(root)

        topTargetFallbackCalls = 0
        flow =
            DialogFocusFlow(
                activity = activity,
                softkeyManager = { softkeyManager },
                mainContainer = { container },
                focusCurrentScreenTopTarget = {
                    topTargetFallbackCalls++
                    fallbackButton.requestFocus()
                },
            )

        triggerButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(triggerButton.hasFocus())
        triggerButton.resetTracking()
        fallbackButton.resetTracking()
    }

    @Test
    fun singleDialogRestore_focusesSavedViewAndSendsAccessibilityEvent() {
        flow.captureFocusForDialog()
        flow.onDialogShown()

        assertEquals(1, flow.activeDialogCount)
        assertSame(triggerButton, flow.savedFocusView)
        assertEquals(View.GONE, softkeyBar.visibility)

        triggerButton.clearFocus()
        triggerButton.resetTracking()

        flow.onDialogDismissed()
        assertEquals(0, flow.activeDialogCount)
        assertNull(flow.savedFocusView)
        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertEquals(1, triggerButton.postedRunnables.size)

        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(triggerButton.hasFocus())
        assertEquals(1, triggerButton.requestFocusCalls)
        assertTrue(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))
    }

    @Test
    fun chainedDialogHandoff_cancelsPendingRestoreAndInheritsOriginalSavedFocusView() {
        // Dialog A opens
        flow.captureFocusForDialog()
        flow.onDialogShown()
        assertSame(triggerButton, flow.savedFocusView)
        assertEquals(1, flow.activeDialogCount)

        triggerButton.clearFocus()
        triggerButton.resetTracking()

        // Dialog A dismisses synchronously before Dialog B opens
        flow.onDialogDismissed()
        assertEquals(0, flow.activeDialogCount)
        assertNull(flow.savedFocusView)
        assertEquals(1, triggerButton.postedRunnables.size)
        val queuedRunnable = triggerButton.postedRunnables.single()

        // Dialog B opens synchronously before the looper drains
        flow.captureFocusForDialog()
        flow.onDialogShown()

        assertTrue("Pending restore runnable must be cancelled via removeCallbacks", triggerButton.removedRunnables.contains(queuedRunnable))
        assertEquals(1, flow.activeDialogCount)
        assertSame("Dialog B must inherit original pre-menu savedFocusView", triggerButton, flow.savedFocusView)
        assertEquals(View.GONE, softkeyBar.visibility)

        // Draining the looper while Dialog B is active must not restore focus or emit TYPE_VIEW_FOCUSED
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(triggerButton.hasFocus())
        assertEquals(0, triggerButton.requestFocusCalls)
        assertFalse(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))

        // Dismissing Dialog B restores focus to the original trigger view
        flow.onDialogDismissed()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, flow.activeDialogCount)
        assertNull(flow.savedFocusView)
        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertTrue(triggerButton.hasFocus())
        assertEquals(1, triggerButton.requestFocusCalls)
        assertTrue(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))
    }

    @Test
    fun chainedDialogHandoff_withoutCaptureFocusForDialog_inheritsPendingTargetInOnDialogShown() {
        flow.captureFocusForDialog()
        flow.onDialogShown()
        triggerButton.clearFocus()
        triggerButton.resetTracking()

        flow.onDialogDismissed()
        val queuedRunnable = triggerButton.postedRunnables.single()

        // Simulate a caller invoking onDialogShown() directly without captureFocusForDialog()
        flow.onDialogShown()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(triggerButton.removedRunnables.contains(queuedRunnable))
        assertEquals(1, flow.activeDialogCount)
        assertSame(triggerButton, flow.savedFocusView)
        assertEquals(0, triggerButton.requestFocusCalls)
        assertFalse(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))

        flow.onDialogDismissed()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(triggerButton.hasFocus())
        assertTrue(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))
    }

    @Test
    fun staleRestoreRunnable_returnsEarlyWhenActiveDialogOrGenerationMismatch() {
        // Case 1: activeDialogCount > 0 when stale runnable executes manually
        flow.captureFocusForDialog()
        flow.onDialogShown()
        triggerButton.clearFocus()
        triggerButton.resetTracking()

        flow.onDialogDismissed()
        val staleRunnableA = triggerButton.postedRunnables.single()

        flow.captureFocusForDialog()
        flow.onDialogShown()

        // Manually invoke stale runnable to verify guard independent of removeCallbacks()
        staleRunnableA.run()
        assertEquals(0, triggerButton.requestFocusCalls)
        assertFalse(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))

        // Case 2: Dialog B also dismisses synchronously before staleRunnableA runs (activeDialogCount == 0, generation mismatch)
        flow.onDialogDismissed()
        assertEquals(0, flow.activeDialogCount)
        assertEquals(2, triggerButton.postedRunnables.size)

        staleRunnableA.run()
        assertEquals(
            "Stale runnable must return early when generation token no longer matches",
            0,
            triggerButton.requestFocusCalls,
        )
        assertFalse(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))

        // Draining looper executes only Dialog B's current runnable
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(triggerButton.hasFocus())
        assertEquals(1, triggerButton.requestFocusCalls)
        assertTrue(triggerButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))
    }

    @Test
    fun chainedDialogHandoff_whenOriginalDetached_fallsBackToTopTargetOnFinalDismiss() {
        flow.captureFocusForDialog()
        flow.onDialogShown()
        triggerButton.clearFocus()
        triggerButton.resetTracking()
        fallbackButton.resetTracking()

        // Dialog A dismisses -> Dialog B opens synchronously
        flow.onDialogDismissed()
        flow.captureFocusForDialog()
        flow.onDialogShown()
        shadowOf(Looper.getMainLooper()).idle()

        assertSame(triggerButton, flow.savedFocusView)
        assertEquals(0, topTargetFallbackCalls)

        // Detach original trigger before Dialog B closes
        container.removeView(triggerButton)
        flow.onDialogDismissed()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, flow.activeDialogCount)
        assertNull(flow.savedFocusView)
        assertEquals(1, topTargetFallbackCalls)
        assertTrue(fallbackButton.hasFocus())
        assertTrue(fallbackButton.accessibilityEvents.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))
    }
}
