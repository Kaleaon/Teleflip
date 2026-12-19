// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class PinnedChatsReorderDialogTest {
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client
    private val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
    private var nextSetPinnedError: TdApi.Error? = null
    private var holdPendingHandler: Boolean = false
    private var heldHandler: Client.ResultHandler? = null

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        mockClient = mock(Client::class.java)
        sentQueries.clear()
        nextSetPinnedError = null
        holdPendingHandler = false
        heldHandler = null

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            if (query is TdApi.SetPinnedChats) {
                if (holdPendingHandler) {
                    heldHandler = handler
                } else {
                    val err = nextSetPinnedError
                    if (err != null) {
                        handler?.onResult(err)
                    } else {
                        handler?.onResult(TdApi.Ok())
                    }
                }
            } else {
                handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        telegramManager =
            TelegramManager(activity).apply {
                setTdClientForTesting(mockClient)
                setChatsForTesting(
                    listOf(
                        pinnedChat(1L, "Mom", 400L),
                        pinnedChat(2L, "Work Team", 300L),
                        pinnedChat(3L, "Saved Messages", 200L),
                        pinnedChat(4L, "Family Group", 100L),
                    ),
                )
            }
    }

    private fun pinnedChat(
        id: Long,
        title: String,
        order: Long,
        isArchived: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "Hi",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = title.take(2).uppercase(),
            isPinned = true,
            isArchived = isArchived,
            order = order,
        )

    private fun extractTelegramManager(act: MainActivity): TelegramManager {
        val field = MainActivity::class.java.getDeclaredField("telegramManager")
        field.isAccessible = true
        return field.get(act) as TelegramManager
    }

    private fun extractOptionsDialogs(act: MainActivity): ChatListOptionsDialogs {
        val field = MainActivity::class.java.getDeclaredField("chatListOptionsDialogs\$delegate")
        field.isAccessible = true
        val lazy = field.get(act) as Lazy<*>
        return lazy.value as ChatListOptionsDialogs
    }

    private fun extractTabFilter(act: MainActivity): ChatListTabFilter {
        val field = MainActivity::class.java.getDeclaredField("chatListTabFilter\$delegate")
        field.isAccessible = true
        val lazy = field.get(act) as Lazy<*>
        return lazy.value as ChatListTabFilter
    }

    private fun showChatList(act: MainActivity) {
        val method = MainActivity::class.java.getDeclaredMethod("showChatListScreen")
        method.isAccessible = true
        method.invoke(act)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitForChatList(
        act: MainActivity,
        expectedIds: List<Long>,
    ) {
        val rv = act.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rv_chats)
        val adapter = rv.adapter as ChatListAdapter
        val deadline = System.currentTimeMillis() + 2_000L
        while (adapter.currentList.map { it.id } != expectedIds && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractMenuOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    private fun openThisChatSubmenu(optionsDialogs: ChatListOptionsDialogs): OptionsMenuDialog {
        optionsDialogs.showChatListOptionsMenu()
        shadowOf(Looper.getMainLooper()).idle()
        val rootDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val thisChatOption = extractMenuOptions(rootDialog).first { it.title.startsWith("💬 This Chat:") }
        rootDialog.dismiss()
        thisChatOption.action.invoke()
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog() as OptionsMenuDialog
    }

    @Test
    fun optionsMenuShowsReorderPinnedChatsOnlyWhenAtLeastTwoPinnedChatsExist() {
        val tm = extractTelegramManager(activity)
        val optionsDialogs = extractOptionsDialogs(activity)

        // With 1 pinned chat: option must not appear
        tm.setChatsForTesting(listOf(pinnedChat(1L, "Mom", 400L)))
        showChatList(activity)
        waitForChatList(activity, listOf(1L))

        val singleDialog = openThisChatSubmenu(optionsDialogs)
        val singleTitles = extractMenuOptions(singleDialog).map { it.title }
        assertFalse("Reorder pinned chats must be hidden for 1 pinned chat", singleTitles.any { it.contains("Reorder pinned chats") })
        singleDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        // With 2 pinned chats: option appears right below Pin/Unpin and opens PinnedChatsReorderDialog
        tm.setChatsForTesting(listOf(pinnedChat(1L, "Mom", 400L), pinnedChat(2L, "Work Team", 300L)))
        showChatList(activity)
        waitForChatList(activity, listOf(1L, 2L))

        val multiDialog = openThisChatSubmenu(optionsDialogs)
        val multiOptions = extractMenuOptions(multiDialog)
        val multiTitles = multiOptions.map { it.title }
        val pinIdx = multiTitles.indexOfFirst { it.contains("Unpin Mom") || it.contains("Pin Mom") }
        val reorderIdx = multiTitles.indexOfFirst { it == "📌 Reorder pinned chats" }
        assertTrue("Pin option should be present", pinIdx >= 0)
        assertEquals("Reorder pinned chats should be directly below Pin/Unpin", pinIdx + 1, reorderIdx)

        multiDialog.dismiss()
        multiOptions[reorderIdx].action.invoke()
        shadowOf(Looper.getMainLooper()).idle()
        val reorderDialog = ShadowDialog.getLatestDialog()
        assertTrue("Selecting menu option should open PinnedChatsReorderDialog", reorderDialog is PinnedChatsReorderDialog)
        reorderDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        // On All Folders aggregate tab (no resolved folder ID): option must be hidden
        val tabFilter = extractTabFilter(activity)
        tabFilter.isFoldersTabSelected = true
        tabFilter.activeFolderId = null
        tabFilter.activeFolderFilter = null

        val aggDialog = openThisChatSubmenu(optionsDialogs)
        val aggTitles = extractMenuOptions(aggDialog).map { it.title }
        assertFalse("Reorder pinned chats must be hidden on All Folders aggregate tab", aggTitles.any { it.contains("Reorder pinned chats") })
        aggDialog.dismiss()
    }

    @Test
    fun dialogShowsSpeedDialBadgesDisablesEndButtonsReordersAndRestoresFocus() {
        val dialog = PinnedChatsReorderDialog(activity, telegramManager, ChatListTarget.Main)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val container = dialog.findViewById<LinearLayout>(R.id.layout_pinned_chats_container)
        assertEquals(4, container.childCount)

        // Verify row 0 (Mom): badge "1", Up disabled, Down enabled
        val row0 = container.getChildAt(0) as LinearLayout
        val row0Header = row0.getChildAt(0) as LinearLayout
        val row0Actions = row0.getChildAt(1) as LinearLayout
        assertEquals("1", (row0Header.getChildAt(0) as TextView).text.toString())
        assertEquals("Mom", (row0Header.getChildAt(1) as TextView).text.toString())
        assertFalse((row0Actions.getChildAt(0) as Button).isEnabled)
        assertTrue((row0Actions.getChildAt(1) as Button).isEnabled)

        // Verify row 3 (Family Group): badge "4", Up enabled, Down disabled
        val row3 = container.getChildAt(3) as LinearLayout
        val row3Actions = row3.getChildAt(1) as LinearLayout
        assertTrue((row3Actions.getChildAt(0) as Button).isEnabled)
        assertFalse((row3Actions.getChildAt(1) as Button).isEnabled)

        // Move "Work Team" (index 1) up to index 0
        val row1 = container.getChildAt(1) as LinearLayout
        val row1Actions = row1.getChildAt(1) as LinearLayout
        val workUpBtn = row1Actions.getChildAt(0) as Button
        workUpBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val req = sentQueries.filterIsInstance<TdApi.SetPinnedChats>().lastOrNull()
        assertNotNull("SetPinnedChats should be sent", req)
        assertTrue(req?.chatList is TdApi.ChatListMain)
        assertEquals(listOf(2L, 1L, 3L, 4L), req?.chatIds?.toList())

        // Verify updated order, status banner, and focus restoration to Work Team's Down button (since Up is now disabled at index 0)
        val newRow0 = container.getChildAt(0) as LinearLayout
        val newRow0Header = newRow0.getChildAt(0) as LinearLayout
        val newRow0Actions = newRow0.getChildAt(1) as LinearLayout
        assertEquals("1", (newRow0Header.getChildAt(0) as TextView).text.toString())
        assertEquals("Work Team", (newRow0Header.getChildAt(1) as TextView).text.toString())
        val newRow0DownBtn = newRow0Actions.getChildAt(1) as Button
        assertTrue("Focus must move to opposite enabled button when reaching top", newRow0DownBtn.hasFocus())

        val statusTv = dialog.findViewById<TextView>(R.id.tv_pinned_reorder_status)
        assertEquals(View.VISIBLE, statusTv.visibility)
        assertEquals("Moved 'Work Team' to key 1", statusTv.text.toString())

        dialog.dismiss()
    }

    @Test
    fun inFlightRequestGuardsAgainstRapidRepeatedMoves() {
        holdPendingHandler = true
        val dialog = PinnedChatsReorderDialog(activity, telegramManager, ChatListTarget.Main)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val container = dialog.findViewById<LinearLayout>(R.id.layout_pinned_chats_container)
        val row1Actions = (container.getChildAt(1) as LinearLayout).getChildAt(1) as LinearLayout
        val upBtn = row1Actions.getChildAt(0) as Button

        // Trigger two rapid clicks before TDLib responds
        upBtn.performClick()
        upBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            "Second move while SetPinnedChats is in flight must be ignored",
            1,
            sentQueries.filterIsInstance<TdApi.SetPinnedChats>().size,
        )

        // Complete the first request
        heldHandler?.onResult(TdApi.Ok())
        shadowOf(Looper.getMainLooper()).idle()

        val newRow0Header = (container.getChildAt(0) as LinearLayout).getChildAt(0) as LinearLayout
        assertEquals("Work Team", (newRow0Header.getChildAt(1) as TextView).text.toString())

        dialog.dismiss()
    }

    @Test
    fun errorResponseShowsDialogErrorAndPreservesOrder() {
        nextSetPinnedError = TdApi.Error(400, "SERVER_REFUSED")
        val dialog = PinnedChatsReorderDialog(activity, telegramManager, ChatListTarget.Main)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val container = dialog.findViewById<LinearLayout>(R.id.layout_pinned_chats_container)
        val row1Actions = (container.getChildAt(1) as LinearLayout).getChildAt(1) as LinearLayout
        (row1Actions.getChildAt(0) as Button).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val errorTv = dialog.findViewById<TextView>(R.id.tv_pinned_reorder_error)
        assertEquals(View.VISIBLE, errorTv.visibility)
        assertEquals("SERVER_REFUSED", errorTv.text.toString())

        val row0Header = (container.getChildAt(0) as LinearLayout).getChildAt(0) as LinearLayout
        assertEquals("Mom", (row0Header.getChildAt(1) as TextView).text.toString())

        dialog.dismiss()
    }
}
