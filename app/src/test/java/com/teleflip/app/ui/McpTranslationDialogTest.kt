package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.mcp.TranslationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class McpTranslationDialogTest {
    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    private fun result(
        translation: String = "Hello, how are you?",
        sourceLanguage: String? = "es",
    ): TranslationResult = TranslationResult(translation, sourceLanguage, false, null)

    @Test
    fun testTranslationIsShown() {
        val dialog =
            McpTranslationDialog(appContext(), result(), { _, _, _ -> }, {})
        dialog.show()

        val tvTranslation = dialog.findViewById<TextView>(R.id.tv_mcp_translation)
        assertEquals("Hello, how are you?", tvTranslation.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testSourceLanguageShownWhenReported() {
        val dialog =
            McpTranslationDialog(appContext(), result(), { _, _, _ -> }, {})
        dialog.show()

        val tvSource = dialog.findViewById<TextView>(R.id.tv_mcp_translation_source)
        assertEquals(View.VISIBLE, tvSource.visibility)
        assertEquals("Translated from Spanish", tvSource.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testSourceLineHiddenWhenLanguageUnknown() {
        val dialog =
            McpTranslationDialog(appContext(), result(sourceLanguage = null), { _, _, _ -> }, {})
        dialog.show()

        val tvSource = dialog.findViewById<TextView>(R.id.tv_mcp_translation_source)
        assertEquals(View.GONE, tvSource.visibility)
        dialog.dismiss()
    }

    @Test
    fun testUnknownLanguageCodeShowsCode() {
        val dialog =
            McpTranslationDialog(appContext(), result(sourceLanguage = "xx"), { _, _, _ -> }, {})
        dialog.show()

        val tvSource = dialog.findViewById<TextView>(R.id.tv_mcp_translation_source)
        assertEquals("Translated from XX", tvSource.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testReadAloudFiresOnSoftLeftAndLabelToggles() {
        var readText: String? = null
        val dialog =
            McpTranslationDialog(appContext(), result(), { text, _, _ -> readText = text }, {})
        dialog.show()

        val lsk = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Read aloud", lsk.text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals("Hello, how are you?", readText)
        assertEquals("Stop", lsk.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testDismissStopsReading() {
        var stopped = false
        val dialog =
            McpTranslationDialog(appContext(), result(), { _, _, _ -> }, { stopped = true })
        dialog.show()

        dialog.dismiss()
        assertTrue(stopped)
    }

    @Test
    fun testOverflowingTranslationFocusesScrollViewScrollsWithDpadAndKeepsSoftkeys() {
        var readText: String? = null
        val longTranslation = (1..25).joinToString("\n") { "Translated line $it with extra text." }
        val dialog =
            McpTranslationDialog(appContext(), result(translation = longTranslation), { text, _, _ -> readText = text }, {})
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_mcp_translation)
        assertNotNull(scrollView)
        assertTrue(scrollView.isFocused)
        assertTrue(scrollView.isFocusable)
        assertTrue(scrollView.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollView.descendantFocusability)
        assertNotNull(scrollView.background)

        scrollView.layout(0, 0, 240, 180)
        scrollView.getChildAt(0).layout(0, 0, 240, 600)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected translation ScrollView to scroll down", scrollView.scrollY > 0)

        scrollView.scrollTo(0, 220)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected translation ScrollView to scroll up", scrollView.scrollY < 220)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(longTranslation, readText)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(dialog.isShowing)
    }
}
