package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.mcp.TranslationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
}
