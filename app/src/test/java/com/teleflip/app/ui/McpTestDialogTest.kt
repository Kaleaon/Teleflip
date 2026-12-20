package com.teleflip.app.ui

import android.app.Application
import android.view.View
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
}
