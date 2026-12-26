// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowserProgressControllerTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private class RecordingProgressView(
        context: Context,
    ) : TextView(context) {
        data class TextUpdate(
            val text: String,
            val liveRegion: Int,
        )

        val updates = mutableListOf<TextUpdate>()
        val announcements = mutableListOf<String>()

        override fun setText(
            text: CharSequence?,
            type: BufferType?,
        ) {
            super.setText(text, type)
            updates?.add(TextUpdate(text?.toString().orEmpty(), accessibilityLiveRegion))
        }

        @Suppress("DEPRECATION")
        override fun announceForAccessibility(text: CharSequence?) {
            super.announceForAccessibility(text)
            announcements.add(text?.toString().orEmpty())
        }
    }

    @Test
    fun pageLoadThrottlesIntermediateTicksAndAnnouncesMilestonesAndCompletion() {
        val view = RecordingProgressView(context)
        val controller = BrowserProgressController(view)
        view.updates.clear()

        controller.onPageStarted()
        controller.onProgressChanged(20)
        controller.onProgressChanged(45)
        controller.onProgressChanged(50)
        controller.onProgressChanged(75)
        controller.onProgressChanged(100)
        controller.onLoadEnded()

        assertEquals(
            listOf(
                RecordingProgressView.TextUpdate("0%", View.ACCESSIBILITY_LIVE_REGION_POLITE),
                RecordingProgressView.TextUpdate("20%", View.ACCESSIBILITY_LIVE_REGION_NONE),
                RecordingProgressView.TextUpdate("45%", View.ACCESSIBILITY_LIVE_REGION_NONE),
                RecordingProgressView.TextUpdate("50%", View.ACCESSIBILITY_LIVE_REGION_POLITE),
                RecordingProgressView.TextUpdate("75%", View.ACCESSIBILITY_LIVE_REGION_NONE),
                RecordingProgressView.TextUpdate("", View.ACCESSIBILITY_LIVE_REGION_NONE),
                RecordingProgressView.TextUpdate("", View.ACCESSIBILITY_LIVE_REGION_POLITE),
            ),
            view.updates,
        )
        assertEquals(listOf(context.getString(R.string.browser_page_loaded)), view.announcements)
    }

    @Test
    fun redundantLoadEndedDoesNotAnnounceAgain() {
        val view = RecordingProgressView(context)
        val controller = BrowserProgressController(view)

        controller.onLoadEnded()
        assertTrue(view.announcements.isEmpty())

        controller.onPageStarted()
        controller.onLoadEnded()
        controller.onLoadEnded()
        assertEquals(listOf(context.getString(R.string.browser_page_loaded)), view.announcements)
    }

    @Test
    fun downloadProgressThrottlesUpdatesAndAnnouncesStartAndCompletion() {
        var nowMs = 1_000L
        val view = RecordingProgressView(context)
        val controller = BrowserProgressController(view, clockMs = { nowMs })
        view.updates.clear()

        controller.onDownloadProgress("Downloading report.pdf — 10%")
        nowMs = 2_000L
        controller.onDownloadProgress("Downloading report.pdf — 25%")
        nowMs = 4_000L
        controller.onDownloadProgress("Downloading report.pdf — 60%")
        nowMs = 8_000L
        controller.onDownloadProgress("Downloading report.pdf — 60%")
        controller.onDownloadComplete()

        assertEquals(
            listOf(
                RecordingProgressView.TextUpdate("Downloading report.pdf — 10%", View.ACCESSIBILITY_LIVE_REGION_POLITE),
                RecordingProgressView.TextUpdate("Downloading report.pdf — 25%", View.ACCESSIBILITY_LIVE_REGION_NONE),
                RecordingProgressView.TextUpdate("Downloading report.pdf — 60%", View.ACCESSIBILITY_LIVE_REGION_POLITE),
                RecordingProgressView.TextUpdate("Downloading report.pdf — 60%", View.ACCESSIBILITY_LIVE_REGION_NONE),
                RecordingProgressView.TextUpdate("", View.ACCESSIBILITY_LIVE_REGION_POLITE),
            ),
            view.updates,
        )
        assertEquals(listOf(context.getString(R.string.browser_download_complete)), view.announcements)
    }

    @Test
    fun activeDownloadSuppressesPageLoadAnnouncementsUntilDownloadCompletes() {
        var nowMs = 1_000L
        val view = RecordingProgressView(context)
        val controller = BrowserProgressController(view, clockMs = { nowMs })
        view.updates.clear()

        controller.onDownloadProgress("Downloading file.bin — 20%")
        controller.onPageStarted()
        controller.onProgressChanged(60)
        assertEquals("Downloading file.bin — 20%", view.text.toString())
        assertEquals(1, view.updates.size)
        assertTrue(view.announcements.isEmpty())

        // Download ends while the page is still at 60%: ownership returns to the page label.
        controller.onDownloadComplete()
        assertEquals("60%", view.text.toString())
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, view.accessibilityLiveRegion)
        assertTrue(view.announcements.isEmpty())

        // Further intermediate tick stays silent because midpoint was already passed on handoff.
        controller.onProgressChanged(80)
        assertEquals("80%", view.text.toString())
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, view.accessibilityLiveRegion)

        controller.onLoadEnded()
        assertEquals("", view.text.toString())
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, view.accessibilityLiveRegion)
        assertEquals(listOf(context.getString(R.string.browser_page_loaded)), view.announcements)
    }
}
