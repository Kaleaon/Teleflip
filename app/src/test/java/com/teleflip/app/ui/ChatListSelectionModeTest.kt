// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatListSelectionModeTest {
    private lateinit var context: Context
    private var controller: ActivityController<MainActivity>? = null

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        ShadowLooper.idleMainLooper()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        TelegramManager.resetInstanceForTesting()
    }

    private fun sampleChat(
        id: Long,
        title: String,
        unreadCount: Int = 0,
        isArchived: Boolean = false,
        chatType: ChatType = ChatType.DIRECT,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "Last message from $title",
            time = "12:00",
            unreadCount = unreadCount,
            chatType = chatType,
            avatarLetters = title.take(2).uppercase(),
            isArchived = isArchived,
        )

    private fun launchReadyActivity(chats: List<ChatModel>): MainActivity {
        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        controller = ctrl
        val activity = ctrl.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        activity.telegramManager.setChatsForTesting(chats)
        flushMainLooper()
        layoutChatRecycler(activity)
        return activity
    }

    private fun flushMainLooper() {
        repeat(5) {
            ShadowLooper.idleMainLooper()
        }
    }

    private fun layoutChatRecycler(activity: MainActivity) {
        val rv = activity.findViewById<RecyclerView>(R.id.rv_chats)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 480)
        flushMainLooper()
    }

    private fun extractOptionsDialogs(activity: MainActivity): ChatListOptionsDialogs {
        val field = MainActivity::class.java.getDeclaredField("chatListOptionsDialogs\$delegate")
        field.isAccessible = true
        val lazy = field.get(activity) as Lazy<*>
        return lazy.value as ChatListOptionsDialogs
    }

    private fun extractSelectionFlow(activity: MainActivity): ChatListSelectionFlow {
        val field = MainActivity::class.java.getDeclaredField("chatListSelectionFlow\$delegate")
        field.isAccessible = true
        val lazy = field.get(activity) as Lazy<*>
        return lazy.value as ChatListSelectionFlow
    }

    private fun extractCurrentScreenName(activity: MainActivity): String {
        val field = MainActivity::class.java.getDeclaredField("currentScreen")
        field.isAccessible = true
        return field.get(activity)?.toString().orEmpty()
    }

    private fun extractUndoController(activity: MainActivity): PendingActionUndoController {
        val field = MainActivity::class.java.getDeclaredField("undoFlow\$delegate")
        field.isAccessible = true
        val lazy = field.get(activity) as Lazy<*>
        return (lazy.value as UndoFlow).controller
    }

    private fun pressKey(
        activity: MainActivity,
        keyCode: Int,
    ) {
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0))
        flushMainLooper()
    }

    @Test
    fun enteringSelectionModeAndTogglingWithKeypadUpdatesHeaderCheckboxesAndSoftkeys() {
        val chats =
            listOf(
                sampleChat(1L, "Alice", unreadCount = 2),
                sampleChat(2L, "Bob", unreadCount = 1),
                sampleChat(3L, "Charlie", unreadCount = 0),
            )
        val activity = launchReadyActivity(chats)

        // Enter selection mode via Chat Options -> slot 4 ("☑ Select Chats")
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        flushMainLooper()
        val menu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        menu.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        flushMainLooper()

        val selectionFlow = extractSelectionFlow(activity)
        assertTrue(selectionFlow.isSelectionMode)
        assertEquals("0 selected", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())
        assertEquals(ChatListSelectionPolicy.SELECTION_HINT_TEXT, activity.findViewById<TextView>(R.id.tv_chat_list_hint).text.toString())
        assertEquals("Actions", activity.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Toggle", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Cancel", activity.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        // Press keypad 1 and 3 to toggle selection without leaving the chat list
        pressKey(activity, KeyEvent.KEYCODE_1)
        pressKey(activity, KeyEvent.KEYCODE_3)
        assertEquals(setOf(1L, 3L), selectionFlow.selectedChatIds)
        assertEquals("2 selected", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())
        assertEquals("CHAT_LIST", extractCurrentScreenName(activity))

        // Verify visible checkboxes and activated state on rows
        val rv = activity.findViewById<RecyclerView>(R.id.rv_chats)
        layoutChatRecycler(activity)
        val vh0 = rv.findViewHolderForAdapterPosition(0)!!
        val vh1 = rv.findViewHolderForAdapterPosition(1)!!
        val vh2 = rv.findViewHolderForAdapterPosition(2)!!
        assertEquals(View.VISIBLE, vh0.itemView.findViewById<View>(R.id.tv_selection_checkbox).visibility)
        assertEquals("✓", vh0.itemView.findViewById<TextView>(R.id.tv_selection_checkbox).text.toString())
        assertTrue(vh0.itemView.isActivated)
        assertEquals("", vh1.itemView.findViewById<TextView>(R.id.tv_selection_checkbox).text.toString())
        assertFalse(vh1.itemView.isActivated)
        assertEquals("✓", vh2.itemView.findViewById<TextView>(R.id.tv_selection_checkbox).text.toString())
        assertTrue(vh2.itemView.isActivated)

        // Press keypad 1 again to deselect
        pressKey(activity, KeyEvent.KEYCODE_1)
        assertEquals(setOf(3L), selectionFlow.selectedChatIds)
        assertEquals("1 selected", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())

        // Right Softkey (Cancel) exits selection mode and restores default header & softkeys
        activity.findViewById<TextView>(R.id.tv_softkey_right).performClick()
        flushMainLooper()
        assertFalse(selectionFlow.isSelectionMode)
        assertTrue(selectionFlow.selectedChatIds.isEmpty())
        assertEquals("TeleFlip", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())
        assertEquals("Options", activity.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Open", activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Exit", activity.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
    }

    @Test
    fun normalKeypadShortcutStillOpensConversationWhenSelectionModeIsInactive() {
        val chats = listOf(sampleChat(10L, "Alice"), sampleChat(20L, "Bob"))
        val activity = launchReadyActivity(chats)

        pressKey(activity, KeyEvent.KEYCODE_1)
        assertEquals("CONVERSATION", extractCurrentScreenName(activity))
        assertFalse(extractSelectionFlow(activity).isSelectionMode)
    }

    @Test
    fun backKeyExitsSelectionModeCleanly() {
        val chats = listOf(sampleChat(10L, "Alice"), sampleChat(20L, "Bob"))
        val activity = launchReadyActivity(chats)
        val selectionFlow = extractSelectionFlow(activity)

        selectionFlow.enterSelectionMode(chats[0])
        flushMainLooper()
        assertTrue(selectionFlow.isSelectionMode)
        assertEquals("1 selected", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())

        pressKey(activity, KeyEvent.KEYCODE_BACK)
        assertFalse(selectionFlow.isSelectionMode)
        assertEquals("TeleFlip", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())
        assertEquals("CHAT_LIST", extractCurrentScreenName(activity))
    }

    @Test
    fun batchArchiveSchedulesSingleUndoBannerAndClearsSelection() {
        val chats =
            listOf(
                sampleChat(101L, "Alice", unreadCount = 1),
                sampleChat(102L, "Bob", unreadCount = 2),
                sampleChat(103L, "Charlie", unreadCount = 0),
            )
        val activity = launchReadyActivity(chats)
        val selectionFlow = extractSelectionFlow(activity)

        selectionFlow.enterSelectionMode(chats[0])
        selectionFlow.toggleChatSelection(chats[1])
        flushMainLooper()
        assertEquals(setOf(101L, 102L), selectionFlow.selectedChatIds)

        // Open batch Actions menu via Left Softkey
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        flushMainLooper()
        val actionsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(actionsDialog)
        assertEquals("Actions (2 selected)", actionsDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())

        // Slot 4 is Archive (2)
        actionsDialog.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        flushMainLooper()

        // Selection mode exited and a single batch ArchiveChats undo action is active
        assertFalse(selectionFlow.isSelectionMode)
        val undoController = extractUndoController(activity)
        val pending = undoController.state.value?.action
        assertTrue("Expected ArchiveChats undo action, got $pending", pending is PendingUndoAction.ArchiveChats)
        assertEquals(listOf(101L, 102L), (pending as PendingUndoAction.ArchiveChats).chats.map { it.chatId })
    }

    @Test
    fun batchMarkReadExitsSelectionMode() {
        val chats =
            listOf(
                sampleChat(201L, "Alice", unreadCount = 3),
                sampleChat(202L, "Bob", unreadCount = 1),
            )
        val activity = launchReadyActivity(chats)
        val selectionFlow = extractSelectionFlow(activity)

        selectionFlow.enterSelectionMode(chats[0])
        selectionFlow.toggleChatSelection(chats[1])
        flushMainLooper()

        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        flushMainLooper()
        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Slot 3 is Mark Read (2)
        actionsDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        flushMainLooper()

        assertFalse(selectionFlow.isSelectionMode)
        assertTrue(selectionFlow.selectedChatIds.isEmpty())
    }

    @Test
    fun tdlibUpdateRemovingChatPrunesSelectedIds() {
        val chats =
            listOf(
                sampleChat(301L, "Alice"),
                sampleChat(302L, "Bob"),
                sampleChat(303L, "Charlie"),
            )
        val activity = launchReadyActivity(chats)
        val selectionFlow = extractSelectionFlow(activity)

        selectionFlow.enterSelectionMode(chats[0])
        selectionFlow.toggleChatSelection(chats[1])
        flushMainLooper()
        assertEquals(setOf(301L, 302L), selectionFlow.selectedChatIds)

        // Simulate TDLib update where chat 302 disappears from the active list
        activity.telegramManager.setChatsForTesting(listOf(chats[0], chats[2]))
        repeat(10) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        flushMainLooper()

        assertEquals(setOf(301L), selectionFlow.selectedChatIds)
        assertEquals("1 selected", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())
    }

    @Test
    fun selectMultipleChatsPreselectsFocusedChatAndCenterSoftkeyToggles() {
        val chats =
            listOf(
                sampleChat(401L, "Alice"),
                sampleChat(402L, "Bob"),
            )
        val activity = launchReadyActivity(chats)

        // Open Chat Options -> 3 (This Chat: Alice) -> 8 (Select Multiple Chats)
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        flushMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onKeyDown(
            KeyEvent.KEYCODE_3,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3),
        )
        flushMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onKeyDown(
            KeyEvent.KEYCODE_8,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_8),
        )
        flushMainLooper()

        val selectionFlow = extractSelectionFlow(activity)
        assertTrue(selectionFlow.isSelectionMode)
        assertEquals(setOf(401L), selectionFlow.selectedChatIds)
        assertEquals("1 selected", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())

        // Center softkey ("Toggle") deselects focused chat (Alice)
        activity.findViewById<TextView>(R.id.tv_softkey_center).performClick()
        flushMainLooper()
        assertTrue(selectionFlow.selectedChatIds.isEmpty())
        assertEquals("0 selected", activity.findViewById<TextView>(R.id.tv_app_title).text.toString())
    }
}
