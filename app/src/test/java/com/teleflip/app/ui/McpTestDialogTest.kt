package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.FocusFinder
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.mcp.McpConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class McpTestDialogTest {
    private val scope = CoroutineScope(Job() + Dispatchers.Main)

    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    @Test
    fun testNotConfiguredOpensSettingsInsteadOfRecording() {
        val context = appContext()
        var settingsOpened = false
        val dialog = McpTestDialog(context, scope, McpConfig("", "", false)) { settingsOpened = true }
        dialog.show()

        val btnRecord = dialog.findViewById<Button>(R.id.btn_mcp_record)
        assertEquals("Open speech server settings", btnRecord.text.toString())
        val status = dialog.findViewById<TextView>(R.id.tv_mcp_test_status)
        assertTrue(status.text.toString().contains("not set up", ignoreCase = true))

        btnRecord.performClick()
        assertTrue(settingsOpened)
    }

    @Test
    fun testConfiguredShowsRecordButton() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        dialog.show()

        val btnRecord = dialog.findViewById<Button>(R.id.btn_mcp_record)
        assertEquals(context.getString(R.string.mcp_record_clip), btnRecord.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testSendLastWithNoRecordingExplainsItself() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        dialog.show()

        dialog.findViewById<Button>(R.id.btn_mcp_send_last).performClick()

        val status = dialog.findViewById<TextView>(R.id.tv_mcp_test_status)
        assertEquals(context.getString(R.string.mcp_no_recording), status.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testVisionButtonPresentWhenConfigured() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        dialog.show()

        val btnVision = dialog.findViewById<Button>(R.id.btn_mcp_vision_test)
        assertEquals(View.VISIBLE, btnVision.visibility)
        assertEquals(context.getString(R.string.mcp_vision_test), btnVision.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testVisionButtonHiddenWhenNotConfigured() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("", "", false))
        dialog.show()

        val btnVision = dialog.findViewById<Button>(R.id.btn_mcp_vision_test)
        assertEquals(View.GONE, btnVision.visibility)
        dialog.dismiss()
    }

    @Test
    fun testTranslateButtonPresentWhenConfigured() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        dialog.show()

        val btnTranslate = dialog.findViewById<Button>(R.id.btn_mcp_translate_test)
        assertEquals(View.VISIBLE, btnTranslate.visibility)
        assertEquals(context.getString(R.string.mcp_translate_test), btnTranslate.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testTranslateButtonHiddenWhenNotConfigured() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("", "", false))
        dialog.show()

        val btnTranslate = dialog.findViewById<Button>(R.id.btn_mcp_translate_test)
        assertEquals(View.GONE, btnTranslate.visibility)
        dialog.dismiss()
    }

    @Test
    fun testInitialFocusStartsOnFirstVisibleButton() {
        val context = appContext()

        val unconfiguredDialog = McpTestDialog(context, scope, McpConfig("", "", false))
        unconfiguredDialog.show()
        assertEquals(unconfiguredDialog.findViewById<Button>(R.id.btn_mcp_record), unconfiguredDialog.currentFocus)
        unconfiguredDialog.dismiss()

        val configuredDialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        configuredDialog.show()
        assertEquals(configuredDialog.findViewById<Button>(R.id.btn_mcp_record), configuredDialog.currentFocus)
        configuredDialog.dismiss()
    }

    @Test
    fun testUnconfiguredModeHidesSendLastAndBuildsCircularFocusChain() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("", "", false))
        dialog.show()

        listOf(
            R.id.btn_mcp_send_last,
            R.id.btn_mcp_tts_test,
            R.id.btn_mcp_tts_device_test,
            R.id.btn_mcp_vision_test,
            R.id.btn_mcp_translate_test,
            R.id.btn_mcp_summarize_test,
        ).forEach { id ->
            val button = dialog.findViewById<Button>(id)
            assertEquals(View.GONE, button.visibility)
            assertEquals(View.NO_ID, button.nextFocusUpId)
            assertEquals(View.NO_ID, button.nextFocusDownId)
        }

        assertCircularFocusChain(
            dialog,
            listOf(
                R.id.btn_mcp_record,
                R.id.btn_mcp_close,
            ),
        )
        dialog.dismiss()
    }

    @Test
    fun testConfiguredModeWithoutDeviceTtsBuildsCircularFocusChain() {
        val context = appContext()
        val dialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        dialog.show()

        val btnTtsDevice = dialog.findViewById<Button>(R.id.btn_mcp_tts_device_test)
        assertEquals(View.GONE, btnTtsDevice.visibility)

        assertCircularFocusChain(
            dialog,
            listOf(
                R.id.btn_mcp_record,
                R.id.btn_mcp_send_last,
                R.id.btn_mcp_tts_test,
                R.id.btn_mcp_vision_test,
                R.id.btn_mcp_translate_test,
                R.id.btn_mcp_summarize_test,
                R.id.btn_mcp_close,
            ),
        )
        dialog.dismiss()
    }

    @Test
    fun testConfiguredModeRebuildsFocusChainWhenDeviceTtsBecomesVisible() {
        val context = appContext()
        ShadowTextToSpeech.addLanguageAvailability(Locale.ENGLISH)
        val dialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        dialog.show()

        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val btnTtsTest = dialog.findViewById<Button>(R.id.btn_mcp_tts_test)
        btnTtsTest.requestFocus()
        shadowOf(tts).onInitListener.onInit(TextToSpeech.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        val btnTtsDevice = dialog.findViewById<Button>(R.id.btn_mcp_tts_device_test)
        assertEquals(View.VISIBLE, btnTtsDevice.visibility)
        assertEquals(btnTtsTest, dialog.currentFocus)

        assertCircularFocusChain(
            dialog,
            listOf(
                R.id.btn_mcp_record,
                R.id.btn_mcp_send_last,
                R.id.btn_mcp_tts_test,
                R.id.btn_mcp_tts_device_test,
                R.id.btn_mcp_vision_test,
                R.id.btn_mcp_translate_test,
                R.id.btn_mcp_summarize_test,
                R.id.btn_mcp_close,
            ),
        )
        dialog.dismiss()
    }

    @Test
    fun testLateDeviceTtsCallbackAfterDismissDoesNotShowDeviceButton() {
        val context = appContext()
        ShadowTextToSpeech.addLanguageAvailability(Locale.ENGLISH)
        val dialog = McpTestDialog(context, scope, McpConfig("https://example.com", "", true))
        dialog.show()

        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val listener = shadowOf(tts).onInitListener
        dialog.dismiss()

        listener.onInit(TextToSpeech.SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, dialog.findViewById<Button>(R.id.btn_mcp_tts_device_test).visibility)
    }

    private fun assertCircularFocusChain(
        dialog: McpTestDialog,
        expectedIds: List<Int>,
    ) {
        val root = dialog.window!!.decorView as ViewGroup
        val finder = FocusFinder.getInstance()
        val buttons = expectedIds.map { dialog.findViewById<Button>(it) }
        val count = buttons.size

        buttons.forEachIndexed { index, button ->
            assertEquals(View.VISIBLE, button.visibility)
            assertEquals(buttons[(index - 1 + count) % count].id, button.nextFocusUpId)
            assertEquals(buttons[(index + 1) % count].id, button.nextFocusDownId)
        }

        fun stepFocus(
            from: View,
            direction: Int,
        ): View? {
            val next = finder.findNextFocus(root, from, direction)
            next?.requestFocus(direction)
            return root.findFocus()
        }

        buttons.first().requestFocus()
        for (i in 0 until count) {
            val current = buttons[i]
            val expectedNext = buttons[(i + 1) % count]
            assertEquals(expectedNext, stepFocus(current, View.FOCUS_DOWN))
        }

        buttons.first().requestFocus()
        for (i in count downTo 1) {
            val current = buttons[i % count]
            val expectedPrev = buttons[(i - 1) % count]
            assertEquals(expectedPrev, stepFocus(current, View.FOCUS_UP))
        }
    }
}
