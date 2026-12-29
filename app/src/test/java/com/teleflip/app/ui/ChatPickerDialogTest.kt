// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ChatPickerDialogTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun chat(
        id: Long,
        title: String,
        type: ChatType = ChatType.DIRECT,
        isSaved: Boolean = false,
        isSecret: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = type,
            avatarLetters = title.take(1),
            isSecretChat = isSecret,
            isSavedMessages = isSaved,
        )

    @Test
    fun policyPinsSavedMessagesAtRow1AndSupportsOver20Chats() {
        val chats =
            (1L..29L).map { idx -> chat(idx, "Chat $idx") } +
                chat(999L, "Saved Messages", ChatType.DIRECT, isSaved = true)
        val ordered = ChatPickerPolicy.filterAndOrderChats(chats, emptyList(), ChatPickerFilterSpec())
        assertEquals(30, ordered.size)
        assertEquals(999L, ordered.first().id)
        assertEquals("Pinned", ChatPickerPolicy.rowSubtitle(ordered.first(), isSaved = true))
        assertEquals("Person", ChatPickerPolicy.rowSubtitle(ordered[1], isSaved = false))
    }

    @Test
    fun policyExcludesSourceChatAndSecretChatsWhenConfigured() {
        val chats =
            listOf(
                chat(1L, "Saved Messages", ChatType.DIRECT, isSaved = true),
                chat(2L, "Secret Alice", ChatType.DIRECT, isSecret = true),
                chat(3L, "Weekend Hiking", ChatType.GROUP),
            )
        val filtered =
            ChatPickerPolicy.filterAndOrderChats(
                localChats = chats,
                remoteChats = emptyList(),
                spec =
                    ChatPickerFilterSpec(
                        excludeChatId = 1L,
                        excludeSecretChats = true,
                        isSavedMessagesChatId = { it == 1L },
                    ),
            )
        assertEquals(listOf(3L), filtered.map { it.id })
    }

    @Test
    fun dialogPinsSavedMessagesRemoves20CapAndPersistsSelectionAcrossSearchAndTabs() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.isSavedMessagesChat(999L)).thenReturn(true)

        val remoteGroup = chat(500L, "Older Hiking Group", ChatType.GROUP)
        doAnswer { invocation ->
            val cb = invocation.getArgument<(SearchOutcome<ChatModel>) -> Unit>(1)
            cb(SearchOutcome.Success(listOf(remoteGroup)))
            Unit
        }.`when`(manager).searchChats(eqKotlin("Hiking"), anyKotlin())

        val initialChats =
            (1L..25L).map { idx -> chat(idx, "Contact $idx", ChatType.DIRECT) } +
                chat(999L, "Saved Messages", ChatType.DIRECT) +
                chat(300L, "Release Updates", ChatType.CHANNEL) +
                chat(400L, "ReminderBot", ChatType.BOT)

        var chosen: List<ChatModel> = emptyList()
        val dialog =
            ChatPickerDialog(
                context = activity,
                telegramManager = manager,
                config =
                    ChatPickerConfig(
                        title = "Forward Message To...",
                        chats = initialChats,
                        confirmLabel = "Next",
                        onChatsChosen = { chosen = it },
                    ),
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val initialVisible = dialog.visibleChatsForTesting()
        assertEquals(28, initialVisible.size)
        assertEquals(999L, initialVisible.first().id)

        // Toggle Saved Messages
        dialog.toggleChatSelection(initialVisible.first())
        assertEquals("1 selected", dialog.findViewById<TextView>(R.id.tv_picker_selected_count).text.toString())
        assertEquals("Next (1)", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())

        // Switch to Bots tab: only ReminderBot shown, Saved Messages still selected
        dialog.selectCategory(ForwardTargetCategory.BOTS)
        assertEquals(listOf(400L), dialog.visibleChatsForTesting().map { it.id })
        assertEquals(1, dialog.selectedChatsForTesting().size)

        // Switch back to All and search for remote group "Hiking"
        dialog.selectCategory(ForwardTargetCategory.ALL)
        dialog.etSearchInput.setText("Hiking")
        shadowOf(Looper.getMainLooper()).idleFor(ChatPickerDialog.DEBOUNCE_DELAY_MS + 50L, TimeUnit.MILLISECONDS)

        verify(manager).searchChats(eqKotlin("Hiking"), anyKotlin())
        verify(manager, never()).searchPublicChats(anyKotlin(), anyKotlin())
        assertEquals(listOf(500L), dialog.visibleChatsForTesting().map { it.id })

        // Toggle remote group, then confirm via LSK
        dialog.toggleChatSelection(remoteGroup)
        assertEquals("Next (2)", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Clear", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        dialog.handleConfirmPress()
        assertFalse(dialog.isShowing)
        assertEquals(listOf(999L, 500L), chosen.map { it.id })
    }

    @Test
    fun dialogRightSoftkeyClearsQueryFirstThenCancelsWhenEmpty() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        var cancelled = 0
        val dialog =
            ChatPickerDialog(
                context = activity,
                telegramManager = manager,
                config =
                    ChatPickerConfig(
                        title = "Share to…",
                        subtitle = "photo.jpg · 1.2 MB",
                        chats = listOf(chat(1L, "Alex Rivera"), chat(2L, "Maya Chen")),
                        confirmLabel = "Send",
                        onChatsChosen = {},
                        onCancel = { cancelled += 1 },
                    ),
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        dialog.etSearchInput.setText("Alex")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(1L), dialog.visibleChatsForTesting().map { it.id })

        // First RSK clears search query and keeps dialog open
        dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.isShowing)
        assertEquals("", dialog.etSearchInput.text.toString())
        assertEquals(2, dialog.visibleChatsForTesting().size)
        assertEquals(0, cancelled)

        // Second RSK with empty query closes dialog and invokes onCancel
        dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertEquals(1, cancelled)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun rendersCleanlyAt480x800WithPinnedSavedMessagesAndSelections() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.isSavedMessagesChat(1L)).thenReturn(true)
        val chats =
            listOf(
                chat(1L, "Saved Messages", ChatType.DIRECT, isSaved = true),
                chat(2L, "Alex Rivera", ChatType.DIRECT),
                chat(3L, "Weekend Hiking", ChatType.GROUP),
                chat(4L, "Release Updates", ChatType.CHANNEL),
                chat(5L, "ReminderBot", ChatType.BOT),
                chat(6L, "Maya Chen", ChatType.DIRECT),
            )
        val dialog =
            ChatPickerDialog(
                context = activity,
                telegramManager = manager,
                config =
                    ChatPickerConfig(
                        title = "Forward Message To...",
                        chats = chats,
                        confirmLabel = "Next",
                        onChatsChosen = {},
                    ),
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        dialog.toggleChatSelection(chats[0])
        dialog.toggleChatSelection(chats[1])
        shadowOf(Looper.getMainLooper()).idle()

        val root = dialog.window!!.decorView
        val widthSpec = android.view.View.MeasureSpec.makeMeasureSpec(480, android.view.View.MeasureSpec.EXACTLY)
        val heightSpec = android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY)
        root.measure(widthSpec, heightSpec)
        root.layout(0, 0, 480, 800)

        assertTrue(dialog.rvChats.height > 0)
        assertEquals(6, dialog.rvChats.adapter?.itemCount)

        if (System.getenv("CAPTURE_CHAT_PICKER_SCREENSHOT") == "true") {
            val bitmap = android.graphics.Bitmap.createBitmap(480, 800, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            root.draw(canvas)
            FileOutputStream(File("/tmp/chat_picker_dialog.png")).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    @Test
    fun dispatchCenterKeysOnSearchInputCommitsPendingTextAndFocusesFirstRow() {
        val chats =
            listOf(
                chat(1L, "Alex Rivera"),
                chat(2L, "Maya Chen"),
            )
        listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER).forEach { centerKey ->
            val dialog = createLaidOutDialog(chats)

            assertTrue(dialog.etSearchInput.hasFocus())
            // Press digit 2 to enter a pending multi-tap character ('A') matching "Alex Rivera".
            assertTrue(dispatchKeyPress(dialog, KeyEvent.KEYCODE_2))
            assertTrue(dialog.keypadEngine?.hasPendingInput == true)

            assertTrue(dispatchKeyPress(dialog, centerKey))
            assertFalse(dialog.keypadEngine?.hasPendingInput == true)
            assertEquals("A", dialog.etSearchInput.text.toString())

            val row0 = dialog.rvChats.findViewHolderForAdapterPosition(0)?.itemView
            assertTrue("Expected row 0 to hold focus for keyCode=$centerKey", row0?.hasFocus() == true)
            dialog.dismiss()
        }
    }

    @Test
    fun dispatchCenterKeysOnSearchInputFocusesActiveTabWhenListIsEmpty() {
        val chats = listOf(chat(1L, "Alex Rivera"))
        listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER).forEach { centerKey ->
            val dialog = createLaidOutDialog(chats)
            dialog.selectCategory(ForwardTargetCategory.GROUPS)
            dialog.etSearchInput.requestFocus()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(0, dialog.visibleChatsForTesting().size)
            assertTrue(dialog.etSearchInput.hasFocus())

            assertTrue(dispatchKeyPress(dialog, centerKey))
            val groupsTab = dialog.findViewById<TextView>(R.id.tab_picker_groups)
            assertTrue("Expected active tab to hold focus for keyCode=$centerKey", groupsTab.hasFocus())
            dialog.dismiss()
        }
    }

    @Test
    fun dispatchCenterKeySelectsFocusedTabAndTogglesFocusedChatRow() {
        val chats =
            listOf(
                chat(1L, "Alex Rivera", ChatType.DIRECT),
                chat(2L, "Weekend Hiking", ChatType.GROUP),
            )
        val dialog = createLaidOutDialog(chats)

        val groupsTab = dialog.findViewById<TextView>(R.id.tab_picker_groups)
        groupsTab.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(groupsTab.hasFocus())

        assertTrue(dispatchKeyPress(dialog, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(ForwardTargetCategory.GROUPS, dialog.currentCategory)
        assertEquals(listOf(2L), dialog.visibleChatsForTesting().map { it.id })

        layoutDialog(dialog)
        val row0 = dialog.rvChats.findViewHolderForAdapterPosition(0)!!.itemView
        row0.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(row0.hasFocus())

        assertTrue(dispatchKeyPress(dialog, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(listOf(2L), dialog.selectedChatsForTesting().map { it.id })

        assertTrue(dispatchKeyPress(dialog, KeyEvent.KEYCODE_ENTER))
        assertTrue(dialog.selectedChatsForTesting().isEmpty())
        dialog.dismiss()
    }

    private fun createLaidOutDialog(chats: List<ChatModel>): ChatPickerDialog {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val dialog =
            ChatPickerDialog(
                context = activity,
                telegramManager = manager,
                config =
                    ChatPickerConfig(
                        title = "Forward Message To...",
                        chats = chats,
                        confirmLabel = "Next",
                        onChatsChosen = {},
                    ),
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        layoutDialog(dialog)
        return dialog
    }

    private fun layoutDialog(dialog: ChatPickerDialog) {
        val root = dialog.window!!.decorView
        val widthSpec = android.view.View.MeasureSpec.makeMeasureSpec(480, android.view.View.MeasureSpec.EXACTLY)
        val heightSpec = android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY)
        root.measure(widthSpec, heightSpec)
        root.layout(0, 0, 480, 800)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun dispatchKeyPress(
        dialog: ChatPickerDialog,
        keyCode: Int,
    ): Boolean {
        val handledDown = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        shadowOf(Looper.getMainLooper()).idle()
        return handledDown
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    private fun <T> eqKotlin(value: T): T {
        org.mockito.Mockito.eq(value)
        return value
    }
}
