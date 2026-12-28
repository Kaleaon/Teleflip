package com.teleflip.app

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.StatusMessageDispatcher
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class MainActivityReadInfoMenuTest {
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client

    @Before
    fun setUp() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        mockClient = mock(Client::class.java)

        val tgField = MainActivity::class.java.getDeclaredField("telegramManager")
        tgField.isAccessible = true
        telegramManager = tgField.get(activity) as TelegramManager
        telegramManager.setTdClientForTesting(mockClient)
    }

    private fun openMessageMenu(msg: MessageModel): OptionsMenuDialog {
        val showOptionsMenuMethod =
            MainActivity::class.java.getDeclaredMethod("showMessageOptionsMenu", MessageModel::class.java)
        showOptionsMenuMethod.isAccessible = true
        showOptionsMenuMethod.invoke(activity, msg)
        ShadowLooper.idleMainLooper()
        return ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
    }

    private fun getDialogOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return optionsField.get(dialog) as List<MenuOption>
    }

    private fun getDialogTitle(dialog: OptionsMenuDialog): String {
        val titleField = OptionsMenuDialog::class.java.getDeclaredField("title")
        titleField.isAccessible = true
        return titleField.get(dialog) as String
    }

    private fun stubTdResponses(responder: (TdApi.Function<*>) -> TdApi.Object) {
        Mockito.doAnswer { invocation ->
            val request = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            handler?.onResult(responder(request))
            null
        }.`when`(mockClient).send(Mockito.any(), Mockito.any())
    }

    private fun sampleChat(
        id: Long,
        type: ChatType,
    ) = ChatModel(
        id = id,
        title = "Test Chat",
        lastMessage = "Hi",
        time = "10:00",
        unreadCount = 0,
        chatType = type,
        avatarLetters = "TC",
    )

    private fun sampleMessage(
        chatId: Long = 1001L,
        messageId: Long = 201L,
        isOutbound: Boolean = true,
        status: MessageStatus = MessageStatus.READ,
    ) = MessageModel(
        id = messageId,
        chatId = chatId,
        senderName = "You",
        text = "Hello there",
        time = "10:30",
        isOutbound = isOutbound,
        status = status,
        mediaType = MediaType.NONE,
    )

    @Test
    fun testReadInfoOptionVisibilityRules() {
        // Shown for outbound SENT and READ in GROUP and DIRECT chats
        for (chatType in listOf(ChatType.GROUP, ChatType.DIRECT)) {
            activity.activeChat = sampleChat(1001L, chatType)
            for (status in listOf(MessageStatus.SENT, MessageStatus.READ)) {
                val dialog = openMessageMenu(sampleMessage(isOutbound = true, status = status))
                val option = getDialogOptions(dialog).find { it.title == "Seen by / Read Info" }
                assertNotNull("Expected read info option for $chatType / $status", option)
            }
        }

        // Hidden for inbound messages
        activity.activeChat = sampleChat(1001L, ChatType.GROUP)
        val inboundDialog = openMessageMenu(sampleMessage(isOutbound = false, status = MessageStatus.READ))
        assertNull(getDialogOptions(inboundDialog).find { it.title == "Seen by / Read Info" })

        // Hidden for SENDING and FAILED outbound messages
        for (status in listOf(MessageStatus.SENDING, MessageStatus.FAILED)) {
            val dialog = openMessageMenu(sampleMessage(isOutbound = true, status = status))
            assertNull("Expected no read info option for $status", getDialogOptions(dialog).find { it.title == "Seen by / Read Info" })
        }

        // Hidden for CHANNEL, BOT, and null activeChat
        for (chatType in listOf(ChatType.CHANNEL, ChatType.BOT)) {
            activity.activeChat = sampleChat(1001L, chatType)
            val dialog = openMessageMenu(sampleMessage(isOutbound = true, status = MessageStatus.READ))
            assertNull("Expected no read info option for $chatType", getDialogOptions(dialog).find { it.title == "Seen by / Read Info" })
        }
        activity.activeChat = null
        val noChatDialog = openMessageMenu(sampleMessage(isOutbound = true, status = MessageStatus.READ))
        assertNull(getDialogOptions(noChatDialog).find { it.title == "Seen by / Read Info" })
    }

    @Test
    fun testGroupViewersShowsCachedAndFallbackNames() {
        activity.activeChat = sampleChat(1001L, ChatType.GROUP)
        telegramManager.userCache[10L] =
            TdApi.User().apply {
                id = 10L
                firstName = "Alice"
                lastName = "Smith"
            }

        stubTdResponses { req ->
            when (req) {
                is TdApi.GetMessageProperties ->
                    TdApi.MessageProperties().apply {
                        canGetViewers = true
                    }
                is TdApi.GetMessageViewers ->
                    TdApi.MessageViewers(
                        arrayOf(
                            TdApi.MessageViewer(10L, 1_700_000_100),
                            TdApi.MessageViewer(20L, 1_700_000_200),
                        ),
                    )
                else -> TdApi.Error(400, "Unexpected request: $req")
            }
        }

        val rootDialog = openMessageMenu(sampleMessage(chatId = 1001L, messageId = 301L))
        val readInfoOption = getDialogOptions(rootDialog).first { it.title == "Seen by / Read Info" }
        readInfoOption.action.invoke()
        ShadowLooper.idleMainLooper()

        val viewersDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Seen by (2)", getDialogTitle(viewersDialog))
        val options = getDialogOptions(viewersDialog)
        assertEquals(2, options.size)
        assertTrue(options[0].title.startsWith("Alice Smith • "))
        assertTrue(options[1].title.startsWith("User 20 • "))
    }

    @Test
    fun testGroupViewersEmptyShowsToast() {
        activity.activeChat = sampleChat(1001L, ChatType.GROUP)
        stubTdResponses { req ->
            when (req) {
                is TdApi.GetMessageProperties ->
                    TdApi.MessageProperties().apply {
                        canGetViewers = true
                    }
                is TdApi.GetMessageViewers -> TdApi.MessageViewers(emptyArray())
                else -> TdApi.Error(400, "Unexpected request: $req")
            }
        }

        val rootDialog = openMessageMenu(sampleMessage(chatId = 1001L, messageId = 302L))
        val readInfoOption = getDialogOptions(rootDialog).first { it.title == "Seen by / Read Info" }
        readInfoOption.action.invoke()
        ShadowLooper.idleMainLooper()

        assertEquals("Not seen by anyone yet", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }

    @Test
    fun testPrivateReadDateFormatsAllStates() {
        activity.activeChat = sampleChat(2002L, ChatType.DIRECT)
        val cases =
            listOf<Pair<TdApi.MessageReadDate, String>>(
                TdApi.MessageReadDateRead(1_700_000_500) to "Read at ",
                TdApi.MessageReadDateUnread() to "Not read yet",
                TdApi.MessageReadDateTooOld() to "Read time unavailable (message is too old)",
                TdApi.MessageReadDateUserPrivacyRestricted() to "Read time hidden by recipient's privacy settings",
                TdApi.MessageReadDateMyPrivacyRestricted() to "Read time hidden by your privacy settings",
            )

        for ((index, pair) in cases.withIndex()) {
            val (readState, expectedSnippet) = pair
            stubTdResponses { req ->
                when (req) {
                    is TdApi.GetMessageProperties ->
                        TdApi.MessageProperties().apply {
                            canGetReadDate = true
                        }
                    is TdApi.GetMessageReadDate -> readState
                    else -> TdApi.Error(400, "Unexpected request: $req")
                }
            }

            val rootDialog = openMessageMenu(sampleMessage(chatId = 2002L, messageId = 400L + index))
            val readInfoOption = getDialogOptions(rootDialog).first { it.title == "Seen by / Read Info" }
            readInfoOption.action.invoke()
            ShadowLooper.idleMainLooper()

            val infoDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
            val title = getDialogTitle(infoDialog)
            assertTrue("Expected '$expectedSnippet' in '$title'", title.contains(expectedSnippet))
            assertEquals(listOf("Close"), getDialogOptions(infoDialog).map { it.title })
        }
    }

    @Test
    fun testUnavailablePropertiesAndErrorNotifyUser() {
        activity.activeChat = sampleChat(2002L, ChatType.DIRECT)

        stubTdResponses { req ->
            when (req) {
                is TdApi.GetMessageProperties -> TdApi.MessageProperties()
                else -> TdApi.Error(400, "Unexpected request: $req")
            }
        }
        val rootDialog = openMessageMenu(sampleMessage(chatId = 2002L, messageId = 501L))
        getDialogOptions(rootDialog).first { it.title == "Seen by / Read Info" }.action.invoke()
        ShadowLooper.idleMainLooper()
        assertEquals("Read info is not available for this message", StatusMessageDispatcher.latestDispatchedMessageForTesting())

        stubTdResponses { TdApi.Error(403, "READ_DATE_FORBIDDEN") }
        val errorDialog = openMessageMenu(sampleMessage(chatId = 2002L, messageId = 502L))
        getDialogOptions(errorDialog).first { it.title == "Seen by / Read Info" }.action.invoke()
        ShadowLooper.idleMainLooper()
        assertEquals("Something went wrong. Please try again.", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }
}
