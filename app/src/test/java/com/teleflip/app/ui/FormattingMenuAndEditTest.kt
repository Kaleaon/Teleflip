package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.EditText
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class FormattingMenuAndEditTest {
    private lateinit var activity: MainActivity
    private lateinit var chat: ChatModel

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        chat =
            ChatModel(
                id = 1L,
                title = "Test Chat",
                lastMessage = "Hi",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "T",
            )
        activity.openConversation(chat)
    }

    @Test
    fun keypadFormattingMenuInsertsPairedDelimitersAtCursorForKeys1Through7() {
        val input = activity.findViewById<EditText>(R.id.et_message_input)
        val expectedCases =
            listOf(
                Triple(KeyEvent.KEYCODE_1, "Hi **", 4),
                Triple(KeyEvent.KEYCODE_2, "Hi __", 4),
                Triple(KeyEvent.KEYCODE_3, "Hi ``", 4),
                Triple(KeyEvent.KEYCODE_4, "Hi ||||", 5),
                Triple(KeyEvent.KEYCODE_5, "Hi ____", 5),
                Triple(KeyEvent.KEYCODE_6, "Hi ~~", 4),
                Triple(KeyEvent.KEYCODE_7, "Hi [](https://)", 4),
            )

        expectedCases.forEach { (keyCode, expectedText, expectedCursor) ->
            input.setText("Hi ")
            input.setSelection(3)

            activity.showFormattingMenu()
            val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull("Expected formatting OptionsMenuDialog", dialog)
            assertTrue(dialog!!.isShowing)

            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))

            assertEquals(expectedText, input.text.toString())
            assertEquals(expectedCursor, input.selectionStart)
            assertEquals(expectedCursor, input.selectionEnd)
        }
    }

    @Test
    fun formattingMenuWorksWhileEditingFormattedMessageAndKeepsEditModeActive() {
        val input = activity.findViewById<EditText>(R.id.et_message_input)
        val formattedMsg =
            MessageModel(
                id = 201L,
                chatId = 1L,
                senderName = "You",
                text = "👋 secret message",
                time = "12:05",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                formatting = listOf(MessageFormatting(3, 6, "spoiler")),
            )

        activity.startEditingMessage(formattedMsg)
        assertEquals("👋 ||secret|| message", input.text.toString())

        // Insert bold delimiters at the end while still editing
        activity.showFormattingMenu()
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        dialog!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))

        assertEquals("👋 ||secret|| message**", input.text.toString())
        assertEquals(input.text.length - 1, input.selectionStart)

        // Verify edit mode remained active
        val editField = MainActivity::class.java.getDeclaredField("activeEditMessage").apply { isAccessible = true }
        val activeEdit = editField.get(activity) as? MessageModel
        assertEquals(201L, activeEdit?.id)
    }

    @Test
    fun startEditingFormattedPhotoCaptionPrefillsMarkdownMarkers() {
        val input = activity.findViewById<EditText>(R.id.et_message_input)
        val photoMsg =
            MessageModel(
                id = 202L,
                chatId = 1L,
                senderName = "You",
                text = "📷 [Photo] Check docs",
                time = "12:06",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Check docs",
                formatting =
                    listOf(
                        MessageFormatting(0, 5, "bold"),
                        MessageFormatting(6, 4, "url", "https://example.com"),
                    ),
            )

        activity.startEditingMessage(photoMsg)
        assertEquals("*Check* [docs](https://example.com)", input.text.toString())
    }
}
