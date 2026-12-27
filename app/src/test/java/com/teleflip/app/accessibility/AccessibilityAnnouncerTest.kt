package com.teleflip.app.accessibility

import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AccessibilityAnnouncerTest {
    @Test
    fun attachesSingleNonFocusablePoliteLiveRegionAndReusesIt() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        val root = FrameLayout(activity)
        val button = Button(activity)
        root.addView(button)
        activity.setContentView(root)

        AccessibilityAnnouncer.announce(button, "Searching")
        val first = AccessibilityAnnouncer.findAnnouncerView(button)
        assertNotNull(first)
        assertEquals(R.id.accessibility_live_region_announcer, first?.id)
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, first?.accessibilityLiveRegion)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, first?.importantForAccessibility)
        assertFalse(first?.isFocusable ?: true)
        assertFalse(first?.isFocusableInTouchMode ?: true)
        assertEquals(View.NOT_FOCUSABLE, first?.focusable)
        assertEquals("Searching", first?.text?.toString())

        AccessibilityAnnouncer.announce(root, "Filters cleared")
        val second = AccessibilityAnnouncer.findAnnouncerView(button)
        assertSame("Expected announcer view to be reused", first, second)
        assertEquals("Filters cleared", second?.text?.toString())

        controller.destroy()
    }

    @Test
    fun repeatedIdenticalMessageEmitsFreshLiveRegionUpdate() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val accessibilityManager = activity.getSystemService(AccessibilityManager::class.java)
        val shadowAm = shadowOf(accessibilityManager)
        shadowAm.setEnabled(true)

        AccessibilityAnnouncer.announce(root, "Retrying search")
        val countAfterFirst =
            shadowAm.sentAccessibilityEvents.count {
                it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            }
        assertTrue("Expected initial TYPE_WINDOW_CONTENT_CHANGED event", countAfterFirst > 0)

        AccessibilityAnnouncer.announce(root, "Retrying search")
        val countAfterRepeat =
            shadowAm.sentAccessibilityEvents.count {
                it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            }
        assertTrue(
            "Expected fresh TYPE_WINDOW_CONTENT_CHANGED event on repeated message",
            countAfterRepeat > countAfterFirst,
        )
        assertEquals("Retrying search", AccessibilityAnnouncer.findAnnouncerView(root)?.text?.toString())

        controller.destroy()
    }

    @Test
    fun ignoresNullBlankAndNonHostableContainers() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        val standaloneScrollView = ScrollView(activity)

        AccessibilityAnnouncer.announce(null, "Ignored")
        AccessibilityAnnouncer.announce(standaloneScrollView, "   ")
        AccessibilityAnnouncer.announce(standaloneScrollView, "No crash on ScrollView")
        assertNull(AccessibilityAnnouncer.findAnnouncerView(standaloneScrollView))

        controller.destroy()
    }
}
