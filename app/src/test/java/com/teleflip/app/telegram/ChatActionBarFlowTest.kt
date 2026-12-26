package com.teleflip.app.telegram

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.model.ChatActionBarInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ChatActionBarFlowTest {
    private lateinit var scope: CoroutineScope
    private lateinit var context: Context

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun chatActionBarInfo_mapsAllSevenVariantsAndNull() {
        val reportSpam = chatActionBarInfo(TdApi.ChatActionBarReportSpam(true))
        assertEquals(ChatActionBarInfo(state = 1, canUnarchive = true), reportSpam)
        assertEquals(1, chatActionBarState(TdApi.ChatActionBarReportSpam(false)))

        assertEquals(ChatActionBarInfo(state = 2), chatActionBarInfo(TdApi.ChatActionBarAddContact()))
        assertEquals(ChatActionBarInfo(state = 3), chatActionBarInfo(TdApi.ChatActionBarSharePhoneNumber()))

        val reportAddBlock = chatActionBarInfo(TdApi.ChatActionBarReportAddBlock(true, null))
        assertEquals(ChatActionBarInfo(state = 4, canUnarchive = true), reportAddBlock)

        assertEquals(ChatActionBarInfo(state = 5), chatActionBarInfo(TdApi.ChatActionBarInviteMembers()))

        val joinReq = chatActionBarInfo(TdApi.ChatActionBarJoinRequest("Flip Group", true, 1_700_000_000))
        assertEquals(
            ChatActionBarInfo(
                state = 6,
                joinRequestTitle = "Flip Group",
                joinRequestIsChannel = true,
                joinRequestDate = 1_700_000_000,
            ),
            joinReq,
        )

        val botInvite = chatActionBarInfo(TdApi.ChatActionBarBotInvite(true, 11L, 22L))
        assertEquals(
            ChatActionBarInfo(
                state = 7,
                canUnarchive = true,
                botInviterUserId = 11L,
                botOwnerUserId = 22L,
            ),
            botInvite,
        )

        assertNull(chatActionBarInfo(null))
        assertEquals(0, chatActionBarState(null))
    }

    @Test
    fun removeChatActionBar_sendsTdLibFunctionAndClearsLocalStateOnOk() {
        val client = mock(Client::class.java)
        val sentFunctions = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            sentFunctions.add(fn)
            handler.onResult(TdApi.Ok())
            null
        }.`when`(client).send(any(), any())

        var chat =
            ChatModel(
                id = 42L,
                title = "Stranger",
                lastMessage = "Hi",
                time = "10:00",
                unreadCount = 1,
                chatType = ChatType.DIRECT,
                avatarLetters = "ST",
                actionBarInfo = ChatActionBarInfo(state = 4, canUnarchive = true),
                secondaryMetadata = ChatSecondaryMetadata(actionBarState = 4),
            )
        val flow =
            ChatOpsFlow(
                scope = scope,
                tdClient = { client },
                context = context,
                resultHandler = Client.ResultHandler {},
                tag = "Test",
                messages = MutableStateFlow(emptyMap()),
                mutateChat = { chatId, transform ->
                    if (chatId == chat.id) {
                        chat = transform(chat)
                        true
                    } else {
                        false
                    }
                },
            )

        var okResult: Boolean? = null
        var errResult: String? = "unset"
        flow.removeChatActionBar(42L) { ok, err ->
            okResult = ok
            errResult = err
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, sentFunctions.size)
        val req = sentFunctions.first() as TdApi.RemoveChatActionBar
        assertEquals(42L, req.chatId)
        assertEquals(true, okResult)
        assertNull(errResult)
        assertEquals(0, chat.actionBarState)
        assertNull(chat.actionBarInfo)
    }

    @Test
    fun removeChatActionBar_reportsErrorWhenTdLibFails() {
        val client = mock(Client::class.java)
        doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Error(400, "CHAT_NOT_FOUND"))
            null
        }.`when`(client).send(any(), any())

        val flow =
            ChatOpsFlow(
                scope = scope,
                tdClient = { client },
                context = context,
                resultHandler = Client.ResultHandler {},
                tag = "Test",
                messages = MutableStateFlow(emptyMap()),
                mutateChat = { _, _ -> false },
            )

        var okResult: Boolean? = null
        var errResult: String? = null
        flow.removeChatActionBar(42L) { ok, err ->
            okResult = ok
            errResult = err
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(okResult == true)
        assertEquals("CHAT_NOT_FOUND", errResult)
    }

    @Test
    fun sharePhoneNumber_sendsTdLibFunctionAndDeliversResult() {
        val client = mock(Client::class.java)
        val sentFunctions = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            sentFunctions.add(fn)
            handler.onResult(TdApi.Ok())
            null
        }.`when`(client).send(any(), any())

        val prefs = context.getSharedPreferences("test_action_bar", Context.MODE_PRIVATE)
        val flow =
            ContactManagementFlow(
                context = context,
                prefs = prefs,
                scope = scope,
                tdClient = { client },
                chats = { emptyList() },
                setContacts = {},
                applyUserStatus = { _, _ -> },
                syncContactsEnabled = { false },
                tag = "Test",
            )

        var okResult = false
        var errResult: String? = "unset"
        flow.sharePhoneNumber(99L) { ok, err ->
            okResult = ok
            errResult = err
        }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, sentFunctions.size)
        val req = sentFunctions.first() as TdApi.SharePhoneNumber
        assertEquals(99L, req.userId)
        assertTrue(okResult)
        assertNull(errResult)
    }
}
