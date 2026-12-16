// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.JsPromptResult
import android.webkit.JsResult
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
class BrowserJsDialogTest {
    @Test
    fun `message is trimmed`() {
        assertEquals("Delete this?", BrowserJsDialog.messageText("  Delete this?  "))
    }

    @Test
    fun `blank message is empty for plain wording`() {
        assertEquals("", BrowserJsDialog.messageText(null))
        assertEquals("", BrowserJsDialog.messageText("   "))
    }

    @Test
    fun `long message is capped with an ellipsis`() {
        val shown = BrowserJsDialog.messageText("x".repeat(600))
        assertEquals(BrowserJsDialog.MAX_MESSAGE_LENGTH + 1, shown.length)
        assertTrue(shown.endsWith("…"))
    }

    @Test
    fun `message at the cap is shown whole`() {
        val message = "x".repeat(BrowserJsDialog.MAX_MESSAGE_LENGTH)
        assertEquals(message, BrowserJsDialog.messageText(message))
    }

    @Test
    fun `prompt default is kept and capped`() {
        assertEquals("Joe", BrowserJsDialog.defaultText("Joe"))
        assertEquals("", BrowserJsDialog.defaultText(null))
        assertEquals(
            BrowserJsDialog.MAX_DEFAULT_LENGTH,
            BrowserJsDialog.defaultText("y".repeat(600)).length,
        )
    }

    @Test
    fun `leave page wording keeps the page's own message`() {
        assertEquals("Your draft is unsaved.", BrowserJsDialog.leavePageText("  Your draft is unsaved.  "))
    }

    @Test
    fun `generic leave warning is dropped for plain wording`() {
        assertEquals("", BrowserJsDialog.leavePageText("Changes you made may not be saved."))
        assertEquals("", BrowserJsDialog.leavePageText("Are you sure you want to leave this page?"))
        assertEquals("", BrowserJsDialog.leavePageText(null))
        assertEquals("", BrowserJsDialog.leavePageText("   "))
    }

    @Test
    fun `site label is the host without scheme or path`() {
        assertEquals("example.com", BrowserJsDialog.siteLabel("https://example.com/page?x=1"))
        assertEquals("example.com", BrowserJsDialog.siteLabel("http://example.com"))
    }

    @Test
    fun `unusable address names no site`() {
        assertEquals("This site", BrowserJsDialog.siteLabel(null))
        assertEquals("This site", BrowserJsDialog.siteLabel("  "))
        assertEquals("This site", BrowserJsDialog.siteLabel("https:///page"))
    }

    @Test
    fun `backing out acknowledges an alert and cancels the rest`() {
        assertEquals(
            BrowserJsDialog.Choice.CONFIRM,
            BrowserJsDialog.choiceForCancel(BrowserJsDialog.Kind.ALERT),
        )
        assertEquals(
            BrowserJsDialog.Choice.CANCEL,
            BrowserJsDialog.choiceForCancel(BrowserJsDialog.Kind.CONFIRM),
        )
        assertEquals(
            BrowserJsDialog.Choice.CANCEL,
            BrowserJsDialog.choiceForCancel(BrowserJsDialog.Kind.PROMPT),
        )
        assertEquals(
            BrowserJsDialog.Choice.CANCEL,
            BrowserJsDialog.choiceForCancel(BrowserJsDialog.Kind.BEFORE_UNLOAD),
        )
    }

    @Test
    fun `only confirm says yes, sends the text, or leaves`() {
        assertTrue(BrowserJsDialog.confirms(BrowserJsDialog.Choice.CONFIRM))
        assertFalse(BrowserJsDialog.confirms(BrowserJsDialog.Choice.CANCEL))
    }

    @Test
    fun `a dialog is asked only while the browser is still there`() {
        assertTrue(BrowserJsDialog.shouldAsk(activityGone = false))
        assertFalse(BrowserJsDialog.shouldAsk(activityGone = true))
    }

    @Test
    fun `confirm says yes only while the browser is still there`() {
        assertTrue(
            BrowserJsDialog.shouldConfirm(
                activityGone = false,
                kind = BrowserJsDialog.Kind.CONFIRM,
                choice = BrowserJsDialog.Choice.CONFIRM,
            ),
        )
        assertFalse(
            BrowserJsDialog.shouldConfirm(
                activityGone = true,
                kind = BrowserJsDialog.Kind.CONFIRM,
                choice = BrowserJsDialog.Choice.CONFIRM,
            ),
        )
    }

    @Test
    fun `prompt text and leave page go only while the browser is still there`() {
        assertTrue(
            BrowserJsDialog.shouldConfirm(
                activityGone = false,
                kind = BrowserJsDialog.Kind.PROMPT,
                choice = BrowserJsDialog.Choice.CONFIRM,
            ),
        )
        assertFalse(
            BrowserJsDialog.shouldConfirm(
                activityGone = true,
                kind = BrowserJsDialog.Kind.PROMPT,
                choice = BrowserJsDialog.Choice.CONFIRM,
            ),
        )
        assertTrue(
            BrowserJsDialog.shouldConfirm(
                activityGone = false,
                kind = BrowserJsDialog.Kind.BEFORE_UNLOAD,
                choice = BrowserJsDialog.Choice.CONFIRM,
            ),
        )
        assertFalse(
            BrowserJsDialog.shouldConfirm(
                activityGone = true,
                kind = BrowserJsDialog.Kind.BEFORE_UNLOAD,
                choice = BrowserJsDialog.Choice.CONFIRM,
            ),
        )
    }

    @Test
    fun `cancel never confirms, gone or not`() {
        for (kind in listOf(
            BrowserJsDialog.Kind.CONFIRM,
            BrowserJsDialog.Kind.PROMPT,
            BrowserJsDialog.Kind.BEFORE_UNLOAD,
        )) {
            assertFalse(
                BrowserJsDialog.shouldConfirm(
                    activityGone = false,
                    kind = kind,
                    choice = BrowserJsDialog.Choice.CANCEL,
                ),
            )
            assertFalse(
                BrowserJsDialog.shouldConfirm(
                    activityGone = true,
                    kind = kind,
                    choice = BrowserJsDialog.choiceForCancel(kind),
                ),
            )
        }
    }

    @Test
    fun `an alert is acknowledged, gone or not`() {
        assertTrue(
            BrowserJsDialog.shouldConfirm(
                activityGone = false,
                kind = BrowserJsDialog.Kind.ALERT,
                choice = BrowserJsDialog.Choice.CONFIRM,
            ),
        )
        assertTrue(
            BrowserJsDialog.shouldConfirm(
                activityGone = true,
                kind = BrowserJsDialog.Kind.ALERT,
                choice = BrowserJsDialog.choiceForCancel(BrowserJsDialog.Kind.ALERT),
            ),
        )
    }

    @Test
    fun `destroy dismisses options dialog and cancels JsResult once`() {
        val activity =
            Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        val controller = BrowserJsDialogController(activity)
        val result = mock(JsResult::class.java)

        assertTrue(controller.onJsConfirm("https://example.com", "Proceed?", result))
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)

        controller.destroy()
        controller.destroy()

        assertFalse(dialog.isShowing)
        verify(result, times(1)).cancel()
        verifyNoMoreInteractions(result)
    }

    @Test
    fun `destroy dismisses prompt KeypadTextDialog and cancels JsPromptResult once`() {
        val activity =
            Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        val controller = BrowserJsDialogController(activity)
        val result = mock(JsPromptResult::class.java)

        assertTrue(controller.onJsPrompt("https://example.com", "Name?", "Joe", result))
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        assertTrue(dialog.isShowing)

        controller.destroy()
        controller.destroy()

        assertFalse(dialog.isShowing)
        verify(result, times(1)).cancel()
        verifyNoMoreInteractions(result)
    }
}
