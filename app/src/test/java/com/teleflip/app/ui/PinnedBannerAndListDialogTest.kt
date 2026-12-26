package com.teleflip.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatAdminPinRights
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PinnedMessagePreview
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
class PinnedBannerAndListDialogTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        mockClient = mock(Client::class.java)

        val tgField = MainActivity::class.java.getDeclaredField("telegramManager")
        tgField.isAccessible = true
        telegramManager = tgField.get(activity) as TelegramManager
        telegramManager.setTdClientForTesting(mockClient)
        telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        TelegramManager.resetInstanceForTesting()
    }

    private fun openConversation(
        chat: ChatModel,
        messages: List<MessageModel>,
    ) {
        telegramManager.setChatsForTesting(listOf(chat))
        telegramManager.setMessagesForTesting(mapOf(chat.id to messages))
        telegramManager.flushChatListNowForTesting()

        val renderMethod =
            MainActivity::class.java.getDeclaredMethod(
                "renderConversation",
                ChatModel::class.java,
                java.lang.Long::class.java,
            )
        renderMethod.isAccessible = true
        renderMethod.invoke(activity, chat, null)
        ShadowLooper.idleMainLooper()

        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 320, 640)
    }

    private fun getDialogOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return field.get(dialog) as List<MenuOption>
    }

    private fun dispatchDown(keyCode: Int): Boolean {
        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ShadowLooper.idleMainLooper()
        return handled
    }

    @Test
    fun bannerDisplaysCounterAndCyclesThroughThreePins() {
        val chatId = 1001L
        val messages =
            listOf(
                MessageModel(101L, chatId, "Alex", "First pin note", "09:00", false, MessageStatus.READ, isPinned = true),
                MessageModel(102L, chatId, "Priya", "Second pin note", "10:00", false, MessageStatus.READ, isPinned = true),
                MessageModel(103L, chatId, "Sam", "Third pin note", "11:00", false, MessageStatus.READ, isPinned = true),
            )
        val chat =
            ChatModel(
                id = chatId,
                title = "Design Team",
                lastMessage = "Third pin note",
                time = "11:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "DT",
                pinnedMessageIds = listOf(101L, 102L, 103L),
            )

        openConversation(chat, messages)

        val tvBanner = activity.findViewById<TextView>(R.id.tv_pinned_banner_text)
        val layoutBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        assertEquals("📌 Pinned (1/3): First pin note", tvBanner.text.toString())

        assertTrue(layoutBanner.performClick())
        ShadowLooper.idleMainLooper()
        assertEquals("📌 Pinned (2/3): Second pin note", tvBanner.text.toString())

        assertTrue(layoutBanner.performClick())
        ShadowLooper.idleMainLooper()
        assertEquals("📌 Pinned (3/3): Third pin note", tvBanner.text.toString())

        assertTrue(layoutBanner.performClick())
        ShadowLooper.idleMainLooper()
        assertEquals("📌 Pinned (1/3): First pin note", tvBanner.text.toString())
    }

    @Test
    fun offPagePinDisplaysSeededPreviewInsteadOfNumericId() {
        val chatId = 1002L
        telegramManager.putPinnedMessagePreviewForTesting(
            chatId,
            PinnedMessagePreview(
                messageId = 55555L,
                senderName = "Alex",
                snippet = "Release checklist for v1.4 is finalized",
                timestampSeconds = 1700001000,
            ),
        )
        val chat =
            ChatModel(
                id = chatId,
                title = "Design Team",
                lastMessage = "Recent chat",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "DT",
                pinnedMessageIds = listOf(55555L),
            )
        val loadedRecent =
            listOf(
                MessageModel(99999L, chatId, "Bob", "Recent chat", "12:00", false, MessageStatus.READ),
            )

        openConversation(chat, loadedRecent)

        val tvBanner = activity.findViewById<TextView>(R.id.tv_pinned_banner_text)
        assertEquals("📌 Pinned: Release checklist for v1.4 is finalized", tvBanner.text.toString())
        assertFalse(tvBanner.text.toString().contains("55555"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    fun focusingPinnedBannerSetsListJumpBackSoftkeysAndOpensNewestFirstList() {
        val chatId = 1003L
        val messages =
            listOf(
                MessageModel(101L, chatId, "Admin", "Welcome to Design Team! Read rules first", "Dec 01", false, MessageStatus.READ, isPinned = true),
                MessageModel(
                    id = 102L,
                    chatId = chatId,
                    senderName = "Alex",
                    text = "Photo: Q4 roadmap whiteboard",
                    time = "Dec 12",
                    isOutbound = false,
                    status = MessageStatus.READ,
                    mediaType = MediaType.PHOTO,
                    isPinned = true,
                ),
                MessageModel(103L, chatId, "Sam", "Weekly standup moved to 10:30 AM", "Dec 15", false, MessageStatus.READ, isPinned = true),
                MessageModel(104L, chatId, "Priya", "Staging credentials rotated — check vault", "Yesterday", false, MessageStatus.READ, isPinned = true),
                MessageModel(105L, chatId, "Alex", "Release checklist for v1.4 is finalized", "14:20", false, MessageStatus.READ, isPinned = true),
            )
        val chat =
            ChatModel(
                id = chatId,
                title = "Design Team",
                lastMessage = "Release checklist for v1.4 is finalized",
                time = "14:20",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "DT",
                pinnedMessageIds = listOf(101L, 102L, 103L, 104L, 105L),
            )

        openConversation(chat, messages)

        val layoutBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        layoutBanner.isFocusableInTouchMode = true
        layoutBanner.requestFocusFromTouch()
        layoutBanner.requestFocus()
        ShadowLooper.idleMainLooper()

        assertEquals("List", tvLeft.text.toString())
        assertEquals("Jump", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        // Capture conversation banner screenshot
        captureViewScreenshot(activity.window.decorView, 320, 640, "/tmp/pinned_banner_conversation.png")

        // Press Left Softkey -> opens Pinned Messages (5) dialog
        assertTrue(dispatchDown(KeyEvent.KEYCODE_SOFT_LEFT))

        val dialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialog.isShowing)
        val options = getDialogOptions(dialog)
        assertEquals("Expected 5 pins + Unpin All row", 6, options.size)
        // Newest-first ordering
        assertEquals("Release checklist for v1.4 is finalized", options[0].title)
        assertTrue(options[0].subtitle.startsWith("Alex"))
        assertEquals("Welcome to Design Team! Read rules first", options[4].title)
        assertEquals("Unpin All (5)", options[5].title)
        assertTrue(options[5].isDestructive)

        // Capture pinned list dialog screenshot
        captureViewScreenshot(dialog.window!!.decorView, 320, 640, "/tmp/pinned_list_dialog.png")

        // Selecting pin row jumps to message and records jump-back
        options[2].action.invoke()
        ShadowLooper.idleMainLooper()
        val focusedField = MainActivity::class.java.getDeclaredField("focusedMessageId")
        focusedField.isAccessible = true
        assertEquals(103L, focusedField.get(activity))
        val btnJumpBack = activity.findViewById<Button>(R.id.btn_jump_back)
        assertEquals(View.VISIBLE, btnJumpBack.visibility)
    }

    @Test
    fun unpinAllOpensDestructiveConfirmationAndHandlesSuccessAndError() {
        val chatId = 1004L
        val messages =
            listOf(
                MessageModel(201L, chatId, "Alex", "Pin A", "10:00", false, MessageStatus.READ, isPinned = true),
                MessageModel(202L, chatId, "Bob", "Pin B", "11:00", false, MessageStatus.READ, isPinned = true),
            )
        val chat =
            ChatModel(
                id = chatId,
                title = "Team Chat",
                lastMessage = "Pin B",
                time = "11:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "TC",
                pinnedMessageIds = listOf(201L, 202L),
            )

        openConversation(chat, messages)
        val layoutBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        layoutBanner.requestFocus()
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_SOFT_LEFT))
        val listDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val unpinAllRow = getDialogOptions(listDialog).last()
        assertEquals("Unpin All (2)", unpinAllRow.title)

        Mockito.reset(mockClient)
        unpinAllRow.action.invoke()
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowAlertDialog.getLatestDialog() as DestructiveActionDialog
        assertTrue(confirmDialog.isShowing)
        val btnConfirm = confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm)
        assertNotNull(btnConfirm)
        btnConfirm!!.performClick()
        ShadowLooper.idleMainLooper()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, Mockito.atLeastOnce()).send(fnCaptor.capture(), handlerCaptor.capture())
        val unpinIdx = fnCaptor.allValues.indexOfFirst { it is TdApi.UnpinAllChatMessages }
        assertTrue("Expected TdApi.UnpinAllChatMessages request", unpinIdx >= 0)
        val req = fnCaptor.allValues[unpinIdx] as TdApi.UnpinAllChatMessages
        assertEquals(chatId, req.chatId)

        // Banner hides optimistically
        telegramManager.flushChatListNowForTesting()
        ShadowLooper.idleMainLooper()
        assertEquals(View.GONE, layoutBanner.visibility)

        // Error response rolls back pins and restores banner
        handlerCaptor.allValues[unpinIdx].onResult(TdApi.Error(403, "Forbidden"))
        telegramManager.flushChatListNowForTesting()
        ShadowLooper.idleMainLooper()

        val restoredChat = telegramManager.chats.value.first { it.id == chatId }
        assertEquals(listOf(201L, 202L), restoredChat.getEffectivePinnedMessageIds())
        assertEquals(View.VISIBLE, layoutBanner.visibility)
    }

    @Test
    fun unauthorizedGroupAndChannelHideUnpinAllRowAndAction() {
        val channelId = 1005L
        val messages =
            listOf(
                MessageModel(301L, channelId, "News", "Breaking update", "10:00", false, MessageStatus.READ, isPinned = true),
            )
        val channel =
            ChatModel(
                id = channelId,
                title = "Announcements",
                lastMessage = "Breaking update",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.CHANNEL,
                avatarLetters = "AN",
                pinnedMessageIds = listOf(301L),
                secondaryMetadata = ChatSecondaryMetadata(myRoleState = 1),
            )
        telegramManager.setChatAdminPinRightsForTesting(
            channelId,
            ChatAdminPinRights(isCreator = false, canPinMessages = true, canEditMessages = false),
        )

        openConversation(channel, messages)
        val layoutBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        layoutBanner.requestFocus()
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_SOFT_LEFT))
        val listDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val options = getDialogOptions(listDialog)
        assertEquals(1, options.size)
        assertFalse(options.any { it.title.startsWith("Unpin All") })

        // Left Softkey Actions on focused pin row should show only Unpin Message (no Unpin All)
        listDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()
        val actionsDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val actionOptions = getDialogOptions(actionsDialog)
        assertEquals(1, actionOptions.size)
        assertEquals("Unpin Message", actionOptions[0].title)
    }

    private fun captureViewScreenshot(
        view: View,
        width: Int,
        height: Int,
        outputPath: String,
    ) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        val file = File(outputPath)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot $outputPath must exist", file.exists())
        assertTrue("Screenshot $outputPath must not be empty", file.length() > 0)
    }
}
