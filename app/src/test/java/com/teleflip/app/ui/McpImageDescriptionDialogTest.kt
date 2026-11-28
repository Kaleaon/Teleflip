package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class McpImageDescriptionDialogTest {
    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    @Test
    fun testDescriptionIsShown() {
        val dialog =
            McpImageDescriptionDialog(appContext(), "a red house under a yellow sun", { _, _, _ -> }, {})
        dialog.show()

        val tvDescription = dialog.findViewById<TextView>(R.id.tv_mcp_image_description)
        assertEquals("a red house under a yellow sun", tvDescription.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testReadAloudFiresOnSoftLeftAndLabelToggles() {
        var readText: String? = null
        val dialog =
            McpImageDescriptionDialog(appContext(), "a red house", { text, _, _ -> readText = text }, {})
        dialog.show()

        val lsk = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Read aloud", lsk.text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals("a red house", readText)
        assertEquals("Stop", lsk.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testDismissStopsReading() {
        var stopped = false
        val dialog =
            McpImageDescriptionDialog(appContext(), "a red house", { _, _, _ -> }, { stopped = true })
        dialog.show()

        dialog.dismiss()
        assertTrue(stopped)
    }
}
