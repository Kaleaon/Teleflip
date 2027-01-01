package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.resolveForTest
import com.teleflip.app.ui.MediaMessageActions
import com.teleflip.app.ui.MenuOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.mockito.Mockito.mock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class TelegramParityFeaturesTest {
    private lateinit var telegramManager: TelegramManager

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        Mockito.`when`(context.getSharedPreferences(Mockito.anyString(), Mockito.anyInt())).thenReturn(prefs)
        Mockito.`when`(prefs.edit()).thenReturn(editor)
        Mockito.`when`(editor.putStringSet(Mockito.anyString(), Mockito.any())).thenReturn(editor)
        telegramManager = TelegramManager(context)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun clientWithResponse(response: TdApi.Object): Client {
        val client = mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            invocation.getArgument<Client.ResultHandler>(1).onResult(response)
            null
        }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())
        telegramManager.setTdClientForTesting(client)
        return client
    }

    @Test
    fun sendsUseTdlibReplyAndTopicWithoutSyntheticBubbles() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        telegramManager.setChatsForTesting(listOf(ChatModel(10L, "Forum", "", "", 0, ChatType.GROUP, "F", activeTopicId = 42L)))
        telegramManager.sendMessage(10L, "Reply", replyToMessageId = 501L)
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client, Mockito.atLeastOnce()).send(captor.capture(), Mockito.any())
        val request = captor.allValues.filterIsInstance<TdApi.SendMessage>().single()
        assertEquals(501L, (request.replyTo as TdApi.InputMessageReplyToMessage).messageId)
        assertEquals(42, (request.topicId as TdApi.MessageTopicForum).forumTopicId)
        assertTrue(telegramManager.messages.value.isEmpty())
    }

    @Test
    fun everyMediaSendUsesTdlibWithoutSyntheticBubbles() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        telegramManager.sendPhoto(10L, "/photo.jpg")
        telegramManager.sendDocument(10L, "/document.pdf")
        telegramManager.sendSticker(10L, 12)
        telegramManager.sendStickerEmoji(10L, "🚀")
        telegramManager.sendSavedAnimation(10L, 13)
        telegramManager.sendVideo(10L, "/video.mp4", 5)
        telegramManager.sendAnimation(10L, "/animation.gif")
        telegramManager.sendVoiceNote(10L, "/voice.m4a", 5)
        telegramManager.sendPoll(10L, "Question", listOf("One", "Two"))
        telegramManager.sendLocation(10L, 1.0, 2.0, 3f)
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client, Mockito.times(14)).send(captor.capture(), Mockito.any())
        assertEquals(9, captor.allValues.filterIsInstance<TdApi.SendMessage>().size)
        assertEquals(1, captor.allValues.filterIsInstance<TdApi.GetStickers>().size)
        assertEquals(4, captor.allValues.filterIsInstance<TdApi.SendChatAction>().size)
        assertTrue(telegramManager.messages.value.isEmpty())
    }

    @Test
    fun noClientDoesNotFabricateMessagesChatsMembersTopicsOrEmoji() {
        telegramManager.saveChatDraft(10L, "Keep this draft")
        telegramManager.sendMessage(10L, "Keep this draft")
        assertEquals("Keep this draft", telegramManager.getChatDraft(10L))
        assertTrue(telegramManager.messages.value.isEmpty())
        assertNotNull(telegramManager.operationError.value)
        telegramManager.resolveAndCreateChat("@example") { chat, error ->
            assertNull(chat)
            assertNotNull(error)
        }
        telegramManager.createGroupOrChannel("Group", false) { chat, error ->
            assertNull(chat)
            assertNotNull(error)
        }
        telegramManager.startSecretChat("Name", 12L) { chat, error ->
            assertNull(chat)
            assertNotNull(error)
        }
        telegramManager.loadForumTopics(10L) { assertTrue(it.isEmpty()) }
        telegramManager.fetchCustomEmojiStickers { assertTrue(it.isEmpty()) }
        assertTrue(telegramManager.getGroupMembers(10L).isEmpty())
        assertTrue(telegramManager.chats.value.isEmpty())
    }

    @Test
    fun failedRemoteEditDoesNotChangeCachedMessage() {
        clientWithResponse(TdApi.Error(400, "MESSAGE_EDIT_TIME_EXPIRED"))
        val message = MessageModel(11L, 10L, "You", "Original", "", true)
        telegramManager.setMessagesForTesting(mapOf(10L to listOf(message)))
        var success = true
        telegramManager.editMessageText(10L, 11L, "Edited") { success = it }
        assertFalse(success)
        assertEquals(listOf(message), telegramManager.messages.value[10L])
    }

    @Test
    fun failedPinAndArchiveRequestsRestoreCachedState() {
        clientWithResponse(TdApi.Error(400, "CHAT_ADMIN_REQUIRED"))
        val chat = ChatModel(10L, "Group", "", "", 0, ChatType.GROUP, "G")
        telegramManager.setChatsForTesting(listOf(chat))
        telegramManager.toggleChatPin(10L, false)
        assertEquals(chat, telegramManager.chats.value.single())
        telegramManager.toggleChatArchived(10L, false)
        assertEquals(chat, telegramManager.chats.value.single())
    }

    @Test
    fun savedMessagesErrorDoesNotCreateTelegramServiceChat() {
        clientWithResponse(TdApi.Error(500, "Unavailable"))
        val finished = CountDownLatch(1)
        telegramManager.openSavedMessages { chat, error ->
            assertNull(chat)
            assertNotNull(error)
            finished.countDown()
        }
        assertTrue(finished.await(3, TimeUnit.SECONDS))
        assertTrue(telegramManager.chats.value.isEmpty())
    }

    @Test
    fun topicCreationUsesServerIdentity() {
        val info =
            TdApi.ForumTopicInfo().apply {
                forumTopicId = 921
                name = "Hardware"
            }
        val client = clientWithResponse(info)
        val finished = CountDownLatch(1)
        telegramManager.createForumTopic(10L, "Hardware") { topic, error ->
            assertNull(error)
            assertEquals(921L, topic?.topicId)
            finished.countDown()
        }
        assertTrue(finished.await(3, TimeUnit.SECONDS))
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        assertTrue(captor.value is TdApi.CreateForumTopic)
    }

    @Test
    fun testSaveAndClearChatDraftTriggersTdLibSync() {
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)
        val chat = ChatModel(5L, "Charlie", "Hello", "09:00", 2, ChatType.DIRECT, "CH")
        telegramManager.setChatsForTesting(listOf(chat))

        telegramManager.saveChatDraft(5L, "Working on reply...")
        assertEquals("Working on reply...", telegramManager.getChatDraft(5L))

        val captor = ArgumentCaptor.forClass(TdApi.SetChatDraftMessage::class.java)
        Mockito.verify(mockClient).send(captor.capture(), Mockito.any())
        assertEquals(5L, captor.value.chatId)
        assertNotNull(captor.value.draftMessage)
        val content = captor.value.draftMessage.content as TdApi.DraftMessageContentText
        assertEquals("Working on reply...", content.text.text)

        Mockito.reset(mockClient)
        telegramManager.saveChatDraft(5L, "")
        assertEquals("", telegramManager.getChatDraft(5L))
        Mockito.verify(mockClient).send(captor.capture(), Mockito.any())
        assertEquals(5L, captor.value.chatId)
        org.junit.Assert.assertNull(captor.value.draftMessage)
    }

    @Test
    fun testUpdateChatDraftMessageSyncsCloudDraftToLocal() {
        val chat = ChatModel(5L, "Charlie", "Hello", "09:00", 2, ChatType.DIRECT, "CH")
        telegramManager.setChatsForTesting(listOf(chat))

        val content = TdApi.DraftMessageContentText(TdApi.FormattedText("Synced cloud draft", emptyArray()), null)
        val draft = TdApi.DraftMessage(null, 12345, content, 0L, null)
        val update = TdApi.UpdateChatDraftMessage(5L, draft, emptyArray())

        telegramManager.onResult(update)

        assertEquals("Synced cloud draft", telegramManager.getChatDraft(5L))
        // Chat-list publication may be immediate or coalesced (120 ms flush).
        val deadline = System.currentTimeMillis() + 1_000L
        while (
            telegramManager.chats.value.first().draftText != "Synced cloud draft" &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(20)
        }
        assertEquals("Synced cloud draft", telegramManager.chats.value.first().draftText)
    }

    @Test
    fun testEditMessageCaptionUpdatesMediaCaptionAndIsEdited() {
        val chatId = 40L
        val chat = ChatModel(chatId, "Alice", "Photo msg", "12:00", 0, ChatType.DIRECT, "A")
        val msg =
            MessageModel(
                id = 901L,
                chatId = chatId,
                senderName = "You",
                text = "📷 [Photo] Initial caption",
                time = "12:00",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Initial caption",
            )
        telegramManager.setChatsForTesting(listOf(chat))
        telegramManager.setMessagesForTesting(mapOf(chatId to listOf(msg)))

        var editSuccess = false
        telegramManager.editMessageCaption(chatId, 901L, "Updated photo caption") { ok ->
            editSuccess = ok
        }
        telegramManager.flushChatListNowForTesting()

        assertTrue(editSuccess)
        val updatedMsg = telegramManager.messages.value[chatId]?.first()
        assertNotNull(updatedMsg)
        assertEquals("Updated photo caption", updatedMsg?.mediaCaption)
        assertTrue(updatedMsg?.isEdited == true)
        assertEquals("📷 [Photo] Initial caption", telegramManager.chats.value.first().lastMessage)
    }

    @Test
    fun testEditMessageCaptionWithTdClientSendsQuery() {
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)
        val chatId = 50L
        val msg =
            MessageModel(
                id = 902L,
                chatId = chatId,
                senderName = "You",
                text = "📄 doc.pdf",
                time = "12:00",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.DOCUMENT,
                mediaCaption = "",
            )
        telegramManager.setMessagesForTesting(mapOf(chatId to listOf(msg)))

        telegramManager.editMessageCaption(chatId, 902L, "Quarterly Report Q3")

        val queryCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(mockClient).send(queryCaptor.capture(), Mockito.any())
        val query = queryCaptor.value
        assertTrue(query is TdApi.EditMessageCaption)
        val editReq = query as TdApi.EditMessageCaption
        assertEquals(chatId, editReq.chatId)
        assertEquals(902L, editReq.messageId)
        assertEquals("Quarterly Report Q3", editReq.caption.text)
    }

    @Test
    fun testSendQuizPollWithExplanationAndMultipleAnswers() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)

        // Send Quiz poll
        telegramManager.sendPoll(
            chatId = 55L,
            question = "Which primary key toggles case?",
            options = listOf("Key 1", "Key 0", "Key #"),
            isAnonymous = false,
            isQuiz = true,
            correctOptionIndex = 2,
            explanation = "Key # switches between Abc, abc, ABC, and 123",
        )

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val req = captor.value as TdApi.SendMessage
        val pollContent = req.inputMessageContent as TdApi.InputMessagePoll
        assertFalse(pollContent.isAnonymous)
        val quizType = pollContent.type as TdApi.InputPollTypeQuiz
        assertEquals(2, quizType.correctOptionIds[0])
        assertEquals("Key # switches between Abc, abc, ABC, and 123", quizType.explanation.text)

        Mockito.reset(client)

        // Send Regular Poll with multiple answers
        telegramManager.sendPoll(
            chatId = 55L,
            question = "Select favorite colors",
            options = listOf("Red", "Blue", "Green"),
            isAnonymous = true,
            isQuiz = false,
            allowsMultipleAnswers = true,
        )

        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val regReq = captor.value as TdApi.SendMessage
        val regContent = regReq.inputMessageContent as TdApi.InputMessagePoll
        assertTrue(regContent.isAnonymous)
        assertTrue(regContent.allowsMultipleAnswers)
        assertTrue(regContent.type is TdApi.InputPollTypeRegular)
    }

    @Test
    fun testParseIncomingQuizPollMessage() {
        val quizType =
            TdApi.PollTypeQuiz().apply {
                correctOptionIds = intArrayOf(2)
                explanation = TdApi.FormattedText("Key # switches between Abc, abc, ABC, and 123", emptyArray())
            }
        val poll =
            TdApi.Poll().apply {
                id = 100L
                question = TdApi.FormattedText("Which primary key toggles case?", emptyArray())
                options =
                    arrayOf(
                        TdApi.PollOption().apply { text = TdApi.FormattedText("Key 1", emptyArray()) },
                        TdApi.PollOption().apply { text = TdApi.FormattedText("Key 0", emptyArray()) },
                        TdApi.PollOption().apply { text = TdApi.FormattedText("Key #", emptyArray()) },
                    )
                type = quizType
                isAnonymous = false
            }
        val msg =
            TdApi.Message().apply {
                id = 1234L
                chatId = 55L
                isOutgoing = false
                date = 1000000
                content = TdApi.MessagePoll().apply { this.poll = poll }
            }
        telegramManager.onResult(TdApi.UpdateNewMessage(msg))
        val messages = telegramManager.messages.value[55L]
        assertNotNull(messages)
        assertEquals(1, messages?.size)
        val quizMsg = messages?.first()
        assertTrue(quizMsg?.pollIsQuiz == true)
        assertEquals(2, quizMsg?.pollCorrectOptionIndex)
        assertEquals("Key # switches between Abc, abc, ABC, and 123", quizMsg?.pollExplanation)
    }

    @Test
    fun testVotePollWithMultipleOptionIdsAndSingleIndexOverload() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)

        telegramManager.votePoll(chatId = 55L, messageId = 900L, optionIds = intArrayOf(0, 2))
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val multiReq = captor.value as TdApi.SetPollAnswer
        assertEquals(55L, multiReq.chatId)
        assertEquals(900L, multiReq.messageId)
        assertArrayEquals(intArrayOf(0, 2), multiReq.optionIds)

        Mockito.reset(client)
        telegramManager.votePoll(chatId = 55L, messageId = 900L, optionIndex = 1)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val singleReq = captor.value as TdApi.SetPollAnswer
        assertArrayEquals(intArrayOf(1), singleReq.optionIds)
    }

    @Test
    fun testRetractPollVoteSendsEmptyOptionIds() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)

        telegramManager.retractPollVote(chatId = 55L, messageId = 901L)
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val req = captor.value as TdApi.SetPollAnswer
        assertEquals(55L, req.chatId)
        assertEquals(901L, req.messageId)
        assertEquals(0, req.optionIds.size)
    }

    @Test
    fun testGetPollVotersResolvesSendersAndHandlesErrors() =
        runBlocking {
            val client = mock(Client::class.java)
            Mockito.doAnswer { invocation ->
                val fn = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                when (fn) {
                    is TdApi.GetPollVoters -> {
                        assertEquals(55L, fn.chatId)
                        assertEquals(902L, fn.messageId)
                        assertEquals(1, fn.optionId)
                        handler.onResult(
                            TdApi.PollVoters(
                                2,
                                arrayOf(
                                    TdApi.PollVoter(TdApi.MessageSenderUser(101L), 1000),
                                    TdApi.PollVoter(TdApi.MessageSenderChat(202L), 1001),
                                ),
                            ),
                        )
                    }
                    is TdApi.GetUser -> {
                        val user =
                            TdApi.User().apply {
                                id = 101L
                                firstName = "Alice"
                                lastName = "Smith"
                            }
                        handler.onResult(user)
                    }
                    is TdApi.GetChat -> {
                        val chat =
                            TdApi.Chat().apply {
                                id = 202L
                                title = "Team Chat"
                            }
                        handler.onResult(chat)
                    }
                }
                null
            }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())
            telegramManager.setTdClientForTesting(client)

            val result = telegramManager.getPollVoters(chatId = 55L, messageId = 902L, optionId = 1)
            assertTrue(result.isSuccess)
            assertEquals(listOf("Alice Smith", "Team Chat"), result.getOrNull())

            clientWithResponse(TdApi.Error(400, "POLL_RESULTS_HIDDEN"))
            val errorResult = telegramManager.getPollVoters(chatId = 55L, messageId = 902L, optionId = 1)
            assertTrue(errorResult.isFailure)
        }

    @Test
    fun testShowPollVoteMenuMultiChoiceToggleSubmitAndRetract() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        val dialogs = mutableListOf<Triple<String, List<MenuOption>, Int>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val actions =
            MediaMessageActions(
                activity = mock(AppCompatActivity::class.java),
                telegramManager = telegramManager,
                notify = { msg, isErr -> toasts.add(msg to isErr) },
                commitInputEngines = {},
                saveMessageToDevice = {},
                requestVideoNotePermissions = {},
                showOptionsDialog = { title, opts, page -> dialogs.add(Triple(title, opts, page)) },
            )
        val multiPoll =
            MessageModel(
                id = 910L,
                chatId = 55L,
                senderName = "You",
                text = "",
                time = "12:00",
                isOutbound = true,
                mediaType = MediaType.POLL,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        pollQuestion = "Favorite colors?",
                        pollOptions =
                            listOf(
                                PollOption("Red", voterCount = 2, votePercentage = 50, isChosen = true),
                                PollOption("Blue", voterCount = 1, votePercentage = 25, isChosen = false),
                                PollOption("Green", voterCount = 1, votePercentage = 25, isChosen = false),
                            ),
                        pollIsAnonymous = false,
                        pollIsClosed = false,
                        pollIsQuiz = false,
                        pollAllowsMultipleAnswers = true,
                    ),
            )

        actions.showPollVoteMenu(multiPoll)
        assertEquals(1, dialogs.size)
        val firstTitles = dialogs.last().second.map { it.titleText?.resolveForTest() ?: it.title }
        assertTrue(firstTitles.any { it.startsWith("☑ Red") })
        assertTrue(firstTitles.any { it.startsWith("☐ Green") })
        assertTrue(firstTitles.any { it == "✓ Submit Vote (1 selected)" })
        assertTrue(firstTitles.any { it == "↩ Retract Vote" })
        assertTrue(firstTitles.any { it == "👥 View Voters" })
        assertTrue(firstTitles.any { it == "🛑 Close / Stop Poll" })

        dialogs.last().second.first { (it.titleText?.resolveForTest() ?: it.title).startsWith("☐ Green") }.action()
        assertEquals(2, dialogs.size)
        assertTrue(dialogs.last().second.any { (it.titleText?.resolveForTest() ?: it.title).startsWith("☑ Green") })
        assertTrue(dialogs.last().second.any { (it.titleText?.resolveForTest() ?: it.title) == "✓ Submit Vote (2 selected)" })

        dialogs.last().second.first { (it.titleText?.resolveForTest() ?: it.title) == "✓ Submit Vote (2 selected)" }.action()
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        assertArrayEquals(intArrayOf(0, 2), (captor.value as TdApi.SetPollAnswer).optionIds)

        Mockito.reset(client)
        dialogs.last().second.first { (it.titleText?.resolveForTest() ?: it.title) == "↩ Retract Vote" }.action()
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        assertEquals(0, (captor.value as TdApi.SetPollAnswer).optionIds.size)
    }

    @Test
    fun testShowPollVoteMenuActionVisibilityForQuizAndClosedPolls() {
        val dialogs = mutableListOf<Triple<String, List<MenuOption>, Int>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val actions =
            MediaMessageActions(
                activity = mock(AppCompatActivity::class.java),
                telegramManager = telegramManager,
                notify = { msg, isErr -> toasts.add(msg to isErr) },
                commitInputEngines = {},
                saveMessageToDevice = {},
                requestVideoNotePermissions = {},
                showOptionsDialog = { title, opts, page -> dialogs.add(Triple(title, opts, page)) },
            )
        val basePoll =
            MessageModel(
                id = 911L,
                chatId = 55L,
                senderName = "Alice",
                text = "",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.POLL,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        pollQuestion = "Quiz?",
                        pollOptions =
                            listOf(
                                PollOption("A", voterCount = 2, votePercentage = 100, isChosen = true),
                                PollOption("B", voterCount = 0, votePercentage = 0, isChosen = false),
                            ),
                    ),
            )

        // Open anonymous quiz: no retract, no voters, no multi-select submit
        actions.showPollVoteMenu(
            basePoll.withSecondaryMetadata { it.copy(pollIsQuiz = true, pollIsAnonymous = true, pollIsClosed = false) },
        )
        val quizTitles = dialogs.last().second.map { it.titleText?.resolveForTest() ?: it.title }
        assertTrue(quizTitles.any { it.startsWith("✓ Vote: A") })
        assertFalse(quizTitles.any { it.contains("Retract") })
        assertFalse(quizTitles.any { it.contains("Voters") })
        assertFalse(quizTitles.any { it.contains("Submit") })

        // Closed anonymous poll: toast only, no new dialog
        val countBeforeClosedAnon = dialogs.size
        actions.showPollVoteMenu(
            basePoll.withSecondaryMetadata { it.copy(pollIsClosed = true, pollIsAnonymous = true) },
        )
        assertEquals(countBeforeClosedAnon, dialogs.size)
        assertEquals("This poll is closed", toasts.last().first)

        // Closed public poll: opens voter option list instead of closed toast
        val toastCountBeforeClosedPublic = toasts.size
        actions.showPollVoteMenu(
            basePoll.withSecondaryMetadata { it.copy(pollIsClosed = true, pollIsAnonymous = false) },
        )
        assertEquals(toastCountBeforeClosedPublic, toasts.size)
        assertEquals(countBeforeClosedAnon + 1, dialogs.size)
        assertEquals("Voters: Quiz?", dialogs.last().first)
        assertEquals(
            listOf("👥 A (2 voters)", "👥 B (0 voters)"),
            dialogs.last().second.map { it.titleText?.resolveForTest() ?: it.title },
        )
    }

    @Test
    fun testTogglePinMessageWithDisableNotificationFalse() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        telegramManager.togglePinMessage(chatId = 77L, messageId = 888L, currentPinned = false, disableNotification = false)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val pinRequest = captor.value as TdApi.PinChatMessage
        assertEquals(77L, pinRequest.chatId)
        assertEquals(888L, pinRequest.messageId)
        assertFalse(pinRequest.disableNotification)
    }

    @Test
    fun testTogglePinMessageWithDisableNotificationTrue() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        telegramManager.togglePinMessage(chatId = 77L, messageId = 888L, currentPinned = false, disableNotification = true)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val pinRequest = captor.value as TdApi.PinChatMessage
        assertEquals(77L, pinRequest.chatId)
        assertEquals(888L, pinRequest.messageId)
        assertTrue(pinRequest.disableNotification)
    }

    @Test
    fun testTogglePinMessageDefaultDisableNotification() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        telegramManager.togglePinMessage(chatId = 77L, messageId = 888L, currentPinned = false)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val pinRequest = captor.value as TdApi.PinChatMessage
        assertEquals(77L, pinRequest.chatId)
        assertEquals(888L, pinRequest.messageId)
        assertFalse(pinRequest.disableNotification)
    }

    @Test
    fun testTogglePinMessageUnpinMessage() {
        val client = mock(Client::class.java)
        telegramManager.setTdClientForTesting(client)
        telegramManager.togglePinMessage(chatId = 77L, messageId = 888L, currentPinned = true)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val unpinRequest = captor.value as TdApi.UnpinChatMessage
        assertEquals(77L, unpinRequest.chatId)
        assertEquals(888L, unpinRequest.messageId)
    }
}
