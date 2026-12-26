// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.ChatHydration
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class FolderInviteDialogsTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var manager: TelegramManager
    private lateinit var mockClient: Client
    private val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
    private val notifications = mutableListOf<Pair<String, Boolean>>()
    private var checkResponse: (TdApi.CheckChatFolderInviteLink) -> TdApi.Object = {
        TdApi.ChatFolderInviteLinkInfo(
            TdApi.ChatFolderInfo(0, TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false), null, -1, true, false),
            longArrayOf(201L, 202L),
            longArrayOf(101L),
        )
    }

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        mockClient = mock(Client::class.java)
        sentQueries.clear()
        notifications.clear()

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            when (query) {
                is TdApi.CheckChatFolderInviteLink -> handler?.onResult(checkResponse(query))
                is TdApi.GetChat -> {
                    val chat =
                        TdApi.Chat().apply {
                            id = query.chatId
                            title = "Remote Chat ${query.chatId}"
                        }
                    handler?.onResult(chat)
                }
                is TdApi.AddChatFolderByInviteLink -> handler?.onResult(TdApi.Ok())
                else -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        manager =
            TelegramManager(activity).apply {
                setTdClientForTesting(mockClient)
                setChatsForTesting(
                    listOf(
                        ChatModel(101L, "Engineering", "hi", "12:00", 0, ChatType.GROUP, "E"),
                        ChatModel(201L, "Announcements", "yo", "12:01", 0, ChatType.CHANNEL, "A"),
                    ),
                )
            }
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        TelegramManager.resetInstanceForTesting()
    }

    private fun createFeatureMenus(): TelegramFeatureMenus =
        TelegramFeatureMenus(
            activity = activity,
            manager = manager,
            notify = { msg, isErr -> notifications.add(msg to isErr) },
            openChat = {},
            openMessage = { _, _ -> },
            shareLocation = {},
            openBrowserUrl = {},
        )

    @Test
    fun openingHttpsAddlistLinkShowsPreviewAllowsTogglingAndAddsFolder() {
        val menus = createFeatureMenus()
        menus.openTelegramLink("https://t.me/addlist/workTeam26")
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Folder invite preview dialog should open", dialog)
        val titleText = dialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(titleText.contains("Add Folder: Work"))
        assertTrue(titleText.contains("1 joined"))
        assertTrue(titleText.contains("2 new"))

        // Toggle off the first new chat (201L = Announcements) at index 1, then click Add Folder at index 0
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.layout(0, 0, 480, 800)
        rv.findViewHolderForAdapterPosition(1)?.itemView?.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val updatedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(updatedDialog)
        val updatedRv = updatedDialog!!.findViewById<RecyclerView>(R.id.rv_menu_options)
        updatedRv.layout(0, 0, 480, 800)
        updatedRv.findViewHolderForAdapterPosition(0)?.itemView?.performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val addCall = sentQueries.filterIsInstance<TdApi.AddChatFolderByInviteLink>().firstOrNull()
        assertNotNull("AddChatFolderByInviteLink should be sent", addCall)
        assertEquals("https://t.me/addlist/workTeam26", addCall?.inviteLink)
        assertEquals(listOf(202L), addCall?.chatIds?.toList())
        assertTrue(notifications.any { it.first.contains("Added folder 'Work'") && !it.second })
    }

    @Test
    fun openingTgAddlistLinkForExistingFolderShowsUpdateMode() {
        checkResponse = {
            TdApi.ChatFolderInviteLinkInfo(
                TdApi.ChatFolderInfo(5, TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false), null, -1, true, false),
                longArrayOf(202L),
                longArrayOf(101L, 201L),
            )
        }
        val menus = createFeatureMenus()
        menus.openTelegramLink("tg://addlist?slug=workTeam26")
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val titleText = dialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(titleText.contains("Update Folder: Work"))
        assertTrue(titleText.contains("2 joined"))
        assertTrue(titleText.contains("1 new"))

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        // Update mode should show only: Update Folder (+1 new), the 1 new chat toggle, and Close (3 items total)
        assertEquals(3, rv.adapter?.itemCount)
    }

    @Test
    fun malformedOrExpiredLinkShowsInAppErrorDialogWithClose() {
        val menus = createFeatureMenus()
        menus.openTelegramLink("https://t.me/addlist/")
        shadowOf(Looper.getMainLooper()).idle()

        val malformedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(malformedDialog)
        val malformedTitle = malformedDialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(malformedTitle.contains("invalid", ignoreCase = true))
        malformedDialog.dismiss()

        checkResponse = { TdApi.Error(400, "INVITE_SLUG_EXPIRED") }
        menus.openTelegramLink("https://t.me/addlist/expiredSlug")
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val expiredDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(expiredDialog)
        val expiredTitle = expiredDialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(expiredTitle.contains("expired", ignoreCase = true))
    }

    @Test
    fun togglingChatUpdatesPreviewInPlaceAndPreservesFocusOnToggledRow() {
        val menus = createFeatureMenus()
        menus.openTelegramLink("https://t.me/addlist/workTeam26")
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.layout(0, 0, 480, 800)

        // Focus second missing chat row (index 2 -> chat 202L) and toggle it with Center softkey
        val secondChatItem = rv.findViewHolderForAdapterPosition(2)!!.itemView
        secondChatItem.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        shadowOf(Looper.getMainLooper()).idle()
        rv.layout(0, 0, 480, 800)
        shadowOf(Looper.getMainLooper()).idle()

        assertSame("Toggling a chat must update the existing OptionsMenuDialog in place", dialog, ShadowDialog.getLatestDialog())
        assertTrue("Dialog should remain open after toggling a chat", dialog.isShowing)

        val confirmLabel =
            rv.findViewHolderForAdapterPosition(0)!!
                .itemView
                .findViewById<TextView>(R.id.tv_option_label)
                .text
                .toString()
        val toggledLabel =
            rv.findViewHolderForAdapterPosition(2)!!
                .itemView
                .findViewById<TextView>(R.id.tv_option_label)
                .text
                .toString()
        assertTrue("Confirm label should reflect updated selection count", confirmLabel.contains("(+1 new)"))
        assertTrue("Toggled chat row should be unchecked", toggledLabel.startsWith("☐"))

        val focusedPos = dialog.currentFocus?.let { rv.findContainingViewHolder(it)?.adapterPosition }
        assertEquals("Focus must stay on toggled row index 2 instead of resetting to row 0", 2, focusedPos)

        // Confirm at index 0 dismisses the dialog cleanly and submits only the remaining selected chat (201L)
        rv.findViewHolderForAdapterPosition(0)?.itemView?.performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Confirming should dismiss the preview dialog", dialog.isShowing)
        val addCall = sentQueries.filterIsInstance<TdApi.AddChatFolderByInviteLink>().firstOrNull()
        assertNotNull(addCall)
        assertEquals(listOf(201L), addCall?.chatIds?.toList())
    }

    @Test
    fun closeOptionAndBackDismissPreviewDialogWithoutAddingFolder() {
        val menus = createFeatureMenus()
        menus.openTelegramLink("https://t.me/addlist/workTeam26")
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val firstDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val firstRv = firstDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        firstRv.layout(0, 0, 480, 800)
        val closePos = firstRv.adapter!!.itemCount - 1
        firstRv.findViewHolderForAdapterPosition(closePos)?.itemView?.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Clicking Close should dismiss the preview dialog", firstDialog.isShowing)
        assertTrue(sentQueries.filterIsInstance<TdApi.AddChatFolderByInviteLink>().isEmpty())

        // Open again and dismiss with Back key
        menus.openTelegramLink("https://t.me/addlist/workTeam26")
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val secondDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(secondDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Pressing Back should dismiss the preview dialog", secondDialog.isShowing)
        assertTrue(sentQueries.filterIsInstance<TdApi.AddChatFolderByInviteLink>().isEmpty())
    }

    @Test
    fun folderInvitePreviewCapsConcurrentGetChatCallsAtSixAcross100UncachedChats() {
        val uncachedIds = LongArray(100) { (1000L + it) }
        val pendingGetChats = ArrayDeque<Pair<Long, Client.ResultHandler>>()
        val fetchedIds = mutableListOf<Long>()
        val inFlight = AtomicInteger(0)
        var peakInFlight = 0

        val deferredClient = mock(Client::class.java)
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            when (query) {
                is TdApi.CheckChatFolderInviteLink ->
                    handler?.onResult(
                        TdApi.ChatFolderInviteLinkInfo(
                            TdApi.ChatFolderInfo(
                                0,
                                TdApi.ChatFolderName(TdApi.FormattedText("Large Folder", emptyArray()), false),
                                null,
                                -1,
                                true,
                                false,
                            ),
                            uncachedIds,
                            longArrayOf(101L),
                        ),
                    )
                is TdApi.GetChat -> {
                    fetchedIds.add(query.chatId)
                    val current = inFlight.incrementAndGet()
                    if (current > peakInFlight) peakInFlight = current
                    if (handler != null) pendingGetChats.addLast(query.chatId to handler)
                }
                else -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(deferredClient).send(any(), any())
        manager.setTdClientForTesting(deferredClient)

        val menus = createFeatureMenus()
        menus.openTelegramLink("https://t.me/addlist/largeFolder")
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, pendingGetChats.size)
        assertFalse("Cached chat 101L must not trigger GetChat", fetchedIds.contains(101L))

        while (pendingGetChats.isNotEmpty()) {
            val (chatId, handler) = pendingGetChats.removeFirst()
            inFlight.decrementAndGet()
            handler.onResult(
                TdApi.Chat().apply {
                    id = chatId
                    title = "Folder Chat $chatId"
                },
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(
                "In-flight GetChat RPCs must stay <= ${ChatHydration.DEFAULT_MAX_CONCURRENCY}",
                inFlight.get() <= ChatHydration.DEFAULT_MAX_CONCURRENCY,
            )
        }

        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, peakInFlight)
        assertEquals(100, fetchedIds.size)
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Folder invite preview dialog should open after bounded hydration", dialog)
        val titleText = dialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertTrue(titleText.contains("Add Folder: Large Folder"))
    }
}
