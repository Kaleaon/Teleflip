package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.mcp.SummaryResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class McpReadAloudResultDialogTest {
    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    @Test
    fun testOnDoneCallbackResetsReadingStateAndRestoresReadAloudLabel() {
        var readCount = 0
        var capturedOnDone: (() -> Unit)? = null
        val dialog =
            McpSummaryDialog(
                appContext(),
                SummaryResult("Short summary text.", false, null),
                { _, onDone, _ ->
                    readCount++
                    capturedOnDone = onDone
                },
                {},
            )
        dialog.show()

        val lsk = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Read aloud", lsk.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(1, readCount)
        assertEquals("Stop", lsk.text.toString())
        assertNotNull(capturedOnDone)

        capturedOnDone?.invoke()
        assertEquals("Read aloud", lsk.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(2, readCount)
        assertEquals("Stop", lsk.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testOnErrorCallbackResetsReadingStateAndRestoresReadAloudLabel() {
        var readCount = 0
        var capturedOnError: ((String) -> Unit)? = null
        val dialog =
            McpSummaryDialog(
                appContext(),
                SummaryResult("Short summary text.", false, null),
                { _, _, onError ->
                    readCount++
                    capturedOnError = onError
                },
                {},
            )
        dialog.show()

        val lsk = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(1, readCount)
        assertEquals("Stop", lsk.text.toString())
        assertNotNull(capturedOnError)

        capturedOnError?.invoke("TTS unavailable")
        assertEquals("Read aloud", lsk.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(2, readCount)
        assertEquals("Stop", lsk.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testSoftLeftWhileReadingStopsPlaybackAndRestoresReadAloudLabel() {
        var readCount = 0
        var stopCount = 0
        val dialog =
            McpSummaryDialog(
                appContext(),
                SummaryResult("Short summary text.", false, null),
                { _, _, _ -> readCount++ },
                { stopCount++ },
            )
        dialog.show()

        val lsk = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Read aloud", lsk.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(1, readCount)
        assertEquals(0, stopCount)
        assertEquals("Stop", lsk.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(1, readCount)
        assertEquals(1, stopCount)
        assertEquals("Read aloud", lsk.text.toString())
        assertTrue(dialog.isShowing)

        dialog.dismiss()
        assertFalse(dialog.isShowing)
        assertEquals(2, stopCount)
    }

    @Test
    fun testOnBindExtraViewsRunsBeforeBodyTextIsSet() {
        var bodyTextDuringHook: String? = null
        val dialog =
            object : McpReadAloudResultDialog(
                context = appContext(),
                layoutResId = R.layout.dialog_mcp_summary,
                bodyTextViewId = R.id.tv_mcp_summary,
                scrollViewId = R.id.scroll_mcp_summary,
                bodyText = "Expected body text",
                onReadAloud = { _, _, _ -> },
                onStopReading = {},
            ) {
                override fun onBindExtraViews() {
                    bodyTextDuringHook = findViewById<TextView>(R.id.tv_mcp_summary)?.text?.toString()
                }
            }
        dialog.show()

        assertEquals("", bodyTextDuringHook)
        assertEquals("Expected body text", dialog.findViewById<TextView>(R.id.tv_mcp_summary).text.toString())
        dialog.dismiss()
    }
}
