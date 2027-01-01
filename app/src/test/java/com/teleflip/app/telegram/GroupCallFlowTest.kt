package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallAudioState
import com.teleflip.app.calls.GroupCallJoinOffer
import com.teleflip.app.calls.GroupCallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.model.ActiveGroupCall
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupCallConnectionState
import com.teleflip.app.model.GroupCallParticipantModel
import com.teleflip.app.model.GroupCallPolicy
import com.teleflip.app.model.GroupCallSummary
import com.teleflip.app.ui.GroupVoiceChatMenuHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class GroupCallFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeGroupCallTransport : GroupCallTransport {
        var preparedGroupCallId: Int? = null
        var preparedListenOnly: Boolean? = null
        var connectedPayload: String? = null
        var lastMuted: Boolean? = null
        var stoppedGroupCallId: Int? = null
        var released: Boolean = false
        var stateCallback: ((TransportState) -> Unit)? = null

        override fun prepareJoin(
            groupCallId: Int,
            listenOnly: Boolean,
            initiallyMuted: Boolean,
            onState: (TransportState) -> Unit,
        ): GroupCallJoinOffer {
            preparedGroupCallId = groupCallId
            preparedListenOnly = listenOnly
            lastMuted = initiallyMuted
            stateCallback = onState
            return GroupCallJoinOffer(
                audioSourceId = 4242,
                payload = """{"ufrag":"abc","pwd":"xyz","ssrc":4242}""",
            )
        }

        override fun connect(
            groupCallId: Int,
            joinResponsePayload: String,
        ) {
            connectedPayload = joinResponsePayload
            stateCallback?.invoke(TransportState.CONNECTED)
        }

        override fun setMuted(
            groupCallId: Int,
            muted: Boolean,
        ) {
            lastMuted = muted
        }

        override fun stop(groupCallId: Int) {
            stoppedGroupCallId = groupCallId
        }

        override fun release() {
            released = true
        }
    }

    private class FakeCallAudioSession : CallAudioSession {
        var started = false
        var stopped = false
        private var current = CallAudioRoute.EARPIECE
        private val routes = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)

        override fun start(
            onFocusLost: () -> Unit,
            onRoutesChanged: (CallAudioState) -> Unit,
        ) {
            started = true
            onRoutesChanged(CallAudioState(activeRoute = current, availableRoutes = routes))
        }

        override fun selectRoute(route: CallAudioRoute) {
            current = route
        }

        override fun availableRoutes(): List<CallAudioRoute> = routes

        override fun activeRoute(): CallAudioRoute = current

        override fun refreshRoutes() = Unit

        override fun stop() {
            stopped = true
        }
    }

    @Test
    fun `GroupCallPolicy upsertParticipant sorts speaking and hand-raised first and bounds to 100`() {
        var participants = emptyList<GroupCallParticipantModel>()
        for (i in 1..110) {
            participants =
                GroupCallPolicy.upsertParticipant(
                    current = participants,
                    incoming =
                        GroupCallParticipantModel(
                            key = "u:$i",
                            senderUserId = i.toLong(),
                            displayName = "User $i",
                            avatarLetters = "U",
                            isSpeaking = i == 50,
                            isMutedForAllUsers = i != 50,
                            isHandRaised = i == 80,
                            order = i.toString().padStart(4, '0'),
                        ),
                    removed = false,
                )
        }
        assertEquals(GroupCallPolicy.MAX_PARTICIPANTS, participants.size)
        assertEquals("u:50", participants[0].key)
        assertEquals("u:80", participants[1].key)
    }

    @Test
    fun `ChatModelFlow extracts videoChatGroupCallId and stores in ChatSecondaryMetadata`() {
        val tdChat =
            TdApi.Chat().apply {
                id = -100123L
                videoChat =
                    TdApi.VideoChat().apply {
                        groupCallId = 777
                        hasParticipants = true
                    }
            }
        assertEquals(777, videoChatGroupCallIdOf(tdChat.videoChat))
        val model =
            ChatModel(
                id = -100123L,
                title = "Engineers",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                avatarLetters = "EN",
                chatType = ChatType.GROUP,
                secondaryMetadata = ChatSecondaryMetadata(videoChatGroupCallId = 777),
            )
        assertEquals(777, model.videoChatGroupCallId)
    }

    @Test
    fun `joinGroupCall exchanges NTgCalls payload with TDLib JoinVideoChat and connects`() {
        val scope = TestScope(testDispatcher)
        val activeGroupCall = MutableStateFlow<ActiveGroupCall?>(null)
        val summaries = MutableStateFlow<Map<Int, GroupCallSummary>>(emptyMap())
        val transport = FakeGroupCallTransport()
        val audio = FakeCallAudioSession()
        val sentFunctions = mutableListOf<TdApi.Function<*>>()
        val client = mock(Client::class.java)
        doAnswer { inv ->
            val fn = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler?>(1)
            sentFunctions.add(fn)
            when (fn) {
                is TdApi.JoinVideoChat -> handler?.onResult(TdApi.Text("""{"transport":"server-json"}"""))
                is TdApi.GetGroupCall ->
                    handler?.onResult(
                        TdApi.GroupCall().apply {
                            id = 55
                            title = "Team Sync"
                            isActive = true
                            participantCount = 3
                            canBeManaged = true
                            muteNewParticipants = true
                        },
                    )
                is TdApi.LoadGroupCallParticipants -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(client).send(any(), any())

        val flow =
            GroupCallFlow(
                context = mock(Context::class.java),
                scope = scope,
                tag = "Test",
                activeGroupCall = activeGroupCall,
                groupCallSummaries = summaries,
                userCache = BoundedCache(16),
                chatMap = ConcurrentHashMap(),
                tdClient = { client },
                currentUserId = { 99L },
                hasOngoingOneToOneCall = { false },
                reportOperationError = {},
                transportFactory = { transport },
                audioFactory = { audio },
                callTaskDispatcher = testDispatcher,
            )

        var joinSuccess = false
        flow.joinGroupCall(
            chatId = -1001L,
            chatTitle = "Team Sync",
            groupCallId = 55,
            listenOnly = true,
        ) { ok, _ -> joinSuccess = ok }

        assertTrue(joinSuccess)
        assertEquals(55, transport.preparedGroupCallId)
        assertEquals(true, transport.preparedListenOnly)
        assertEquals("""{"transport":"server-json"}""", transport.connectedPayload)
        assertTrue(audio.started)
        val joinCall = sentFunctions.filterIsInstance<TdApi.JoinVideoChat>().single()
        assertEquals(55, joinCall.groupCallId)
        assertEquals(4242, joinCall.joinParameters.audioSourceId)
        assertTrue(joinCall.joinParameters.isMuted)
        assertTrue(sentFunctions.any { it is TdApi.LoadGroupCallParticipants })
        val active = activeGroupCall.value
        assertNotNull(active)
        assertEquals(GroupCallConnectionState.CONNECTED, active?.state)
        assertTrue(active?.canBeManaged == true)
    }

    @Test
    fun `joinGroupCall rejects when a 1-to-1 call is active`() {
        val scope = TestScope(testDispatcher)
        val activeGroupCall = MutableStateFlow<ActiveGroupCall?>(null)
        val flow =
            GroupCallFlow(
                context = mock(Context::class.java),
                scope = scope,
                tag = "Test",
                activeGroupCall = activeGroupCall,
                groupCallSummaries = MutableStateFlow(emptyMap()),
                userCache = BoundedCache(16),
                chatMap = ConcurrentHashMap(),
                tdClient = { mock(Client::class.java) },
                currentUserId = { 99L },
                hasOngoingOneToOneCall = { true },
                reportOperationError = {},
                transportFactory = { FakeGroupCallTransport() },
                audioFactory = { FakeCallAudioSession() },
                callTaskDispatcher = testDispatcher,
            )

        var resultOk = true
        var resultErr: String? = null
        flow.joinGroupCall(-1001L, "Team", 55, listenOnly = true) { ok, err ->
            resultOk = ok
            resultErr = err
        }

        assertFalse(resultOk)
        assertNotNull(resultErr)
        assertNull(activeGroupCall.value)
    }

    @Test
    fun `handleGroupCallParticipantUpdate adds updates and removes participants and updates self state`() {
        val scope = TestScope(testDispatcher)
        val activeGroupCall =
            MutableStateFlow<ActiveGroupCall?>(
                ActiveGroupCall(
                    groupCallId = 77,
                    chatId = -1001L,
                    chatTitle = "Dev",
                    state = GroupCallConnectionState.CONNECTED,
                ),
            )
        val users = BoundedCache<Long, TdApi.User>(16)
        users[101L] =
            TdApi.User().apply {
                id = 101L
                firstName = "Alice"
                lastName = "Smith"
            }
        users[99L] =
            TdApi.User().apply {
                id = 99L
                firstName = "Me"
            }

        val flow =
            GroupCallFlow(
                context = mock(Context::class.java),
                scope = scope,
                tag = "Test",
                activeGroupCall = activeGroupCall,
                groupCallSummaries = MutableStateFlow(emptyMap()),
                userCache = users,
                chatMap = ConcurrentHashMap(),
                tdClient = { null },
                currentUserId = { 99L },
                hasOngoingOneToOneCall = { false },
                reportOperationError = {},
                transportFactory = { FakeGroupCallTransport() },
                audioFactory = { FakeCallAudioSession() },
                callTaskDispatcher = testDispatcher,
            )

        val aliceSpeaking =
            TdApi.GroupCallParticipant().apply {
                participantId = TdApi.MessageSenderUser(101L)
                order = "100"
                isSpeaking = true
                isMutedForAllUsers = false
                canUnmuteSelf = true
            }
        flow.handleGroupCallParticipantUpdate(77, aliceSpeaking)
        assertEquals(1, activeGroupCall.value?.participants?.size)
        assertEquals("Alice Smith", activeGroupCall.value?.participants?.first()?.displayName)
        assertTrue(activeGroupCall.value?.participants?.first()?.isSpeaking == true)

        val selfMutedByAdmin =
            TdApi.GroupCallParticipant().apply {
                participantId = TdApi.MessageSenderUser(99L)
                order = "50"
                isCurrentUser = true
                isMutedForAllUsers = true
                canUnmuteSelf = false
                isHandRaised = true
            }
        flow.handleGroupCallParticipantUpdate(77, selfMutedByAdmin)
        assertEquals(2, activeGroupCall.value?.participants?.size)
        assertTrue(activeGroupCall.value?.isMuted == true)
        assertFalse(activeGroupCall.value?.canUnmuteSelf == true)
        assertTrue(activeGroupCall.value?.isHandRaised == true)

        val aliceLeft =
            TdApi.GroupCallParticipant().apply {
                participantId = TdApi.MessageSenderUser(101L)
                order = ""
            }
        flow.handleGroupCallParticipantUpdate(77, aliceLeft)
        assertEquals(1, activeGroupCall.value?.participants?.size)
        assertEquals("u:99", activeGroupCall.value?.participants?.first()?.key)
    }

    @Test
    fun `toggleSelfMute toggleSelfHandRaised leaveGroupCall and endGroupCall send expected TDLib calls`() {
        val scope = TestScope(testDispatcher)
        val activeGroupCall =
            MutableStateFlow<ActiveGroupCall?>(
                ActiveGroupCall(
                    groupCallId = 88,
                    chatId = -1002L,
                    chatTitle = "Ops",
                    state = GroupCallConnectionState.CONNECTED,
                    isMuted = true,
                    canUnmuteSelf = true,
                    isHandRaised = false,
                    canBeManaged = true,
                ),
            )
        val sent = mutableListOf<TdApi.Function<*>>()
        val client = mock(Client::class.java)
        doAnswer { inv ->
            sent.add(inv.getArgument(0))
            inv.getArgument<Client.ResultHandler?>(1)?.onResult(TdApi.Ok())
            null
        }.`when`(client).send(any(), any())

        val flow =
            GroupCallFlow(
                context = mock(Context::class.java),
                scope = scope,
                tag = "Test",
                activeGroupCall = activeGroupCall,
                groupCallSummaries = MutableStateFlow(emptyMap()),
                userCache = BoundedCache(16),
                chatMap = ConcurrentHashMap(),
                tdClient = { client },
                currentUserId = { 99L },
                hasOngoingOneToOneCall = { false },
                reportOperationError = {},
                transportFactory = { FakeGroupCallTransport() },
                audioFactory = { FakeCallAudioSession() },
                callTaskDispatcher = testDispatcher,
            )

        flow.toggleSelfMute()
        assertTrue(sent.last() is TdApi.ToggleGroupCallParticipantIsMuted)
        assertFalse((sent.last() as TdApi.ToggleGroupCallParticipantIsMuted).isMuted)

        flow.toggleSelfHandRaised()
        assertTrue(sent.last() is TdApi.ToggleGroupCallParticipantIsHandRaised)
        assertTrue((sent.last() as TdApi.ToggleGroupCallParticipantIsHandRaised).isHandRaised)

        flow.leaveGroupCall()
        assertTrue(sent.any { it is TdApi.LeaveGroupCall && it.groupCallId == 88 })
        assertNull(activeGroupCall.value)

        activeGroupCall.value =
            ActiveGroupCall(
                groupCallId = 88,
                chatId = -1002L,
                chatTitle = "Ops",
                state = GroupCallConnectionState.CONNECTED,
                canBeManaged = true,
            )
        flow.endGroupCall()
        assertTrue(sent.any { it is TdApi.EndGroupCall && it.groupCallId == 88 })
        assertNull(activeGroupCall.value)
    }

    @Test
    fun `GroupVoiceChatMenuHelper buildOptions gates Start and Schedule by canManageVideoChats`() {
        val activeNonAdmin =
            GroupVoiceChatMenuHelper.buildOptions(
                groupCallId = 10,
                summary = GroupCallSummary(groupCallId = 10, isActive = true),
                canManageVideoChats = false,
            )
        assertEquals(1, activeNonAdmin.size)

        val idleAdmin =
            GroupVoiceChatMenuHelper.buildOptions(
                groupCallId = 0,
                summary = null,
                canManageVideoChats = true,
            )
        assertEquals(2, idleAdmin.size)

        val scheduledAdmin =
            GroupVoiceChatMenuHelper.buildOptions(
                groupCallId = 11,
                summary = GroupCallSummary(groupCallId = 11, isActive = false, scheduledStartDate = 1700000000),
                canManageVideoChats = true,
            )
        assertEquals(2, scheduledAdmin.size)

        val idleNonAdmin =
            GroupVoiceChatMenuHelper.buildOptions(
                groupCallId = 0,
                summary = null,
                canManageVideoChats = false,
            )
        assertTrue(idleNonAdmin.isEmpty())
    }
}
