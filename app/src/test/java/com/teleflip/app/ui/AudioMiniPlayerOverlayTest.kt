package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AudioMiniPlayerOverlayTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val androidNs = "http://schemas.android.com/apk/res/android"
    private var activeTestActivity: MainActivity? = null

    @After
    fun tearDown() {
        activeTestActivity?.let { activity ->
            getVoicePlaybackFlow(activity).stopActivePlayback()
            emitActiveCall(activity, null)
            seedChatsAndMessages(activity, emptyList(), emptyMap())
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
        activeTestActivity = null
        FallbackMediaResolver.ioDispatcher = Dispatchers.IO
        FallbackMediaResolver.clearResolvedPathCache()
    }

    @Test
    fun layoutPlacementAndAttributesMatchSpec() {
        val mainDoc = parseLayout("activity_main.xml")
        val rootChildren = mainDoc.documentElement.childNodes
        var callOverlayIndex = -1
        var audioMiniIndex = -1
        var containerIndex = -1
        for (i in 0 until rootChildren.length) {
            val child = rootChildren.item(i)
            val layoutAttr = child.attributes?.getNamedItem("layout")?.nodeValue
            val idAttr = child.attributes?.getNamedItemNS(androidNs, "id")?.nodeValue
            if (child.nodeName == "include" && layoutAttr == "@layout/view_active_call_overlay") {
                callOverlayIndex = i
            }
            if (child.nodeName == "include" && layoutAttr == "@layout/view_audio_mini_player") {
                audioMiniIndex = i
            }
            if (idAttr == "@+id/main_container") {
                containerIndex = i
            }
        }
        assertTrue("view_active_call_overlay include should exist", callOverlayIndex >= 0)
        assertTrue("view_audio_mini_player include should exist", audioMiniIndex >= 0)
        assertTrue("main_container should exist", containerIndex >= 0)
        assertTrue("view_audio_mini_player must sit below view_active_call_overlay", callOverlayIndex < audioMiniIndex)
        assertTrue("view_audio_mini_player must sit above main_container", audioMiniIndex < containerIndex)

        val miniDoc = parseLayout("view_audio_mini_player.xml")
        val root = miniDoc.documentElement
        assertEquals("true", root.attributes.getNamedItemNS(androidNs, "focusable")?.nodeValue)
        assertEquals("true", root.attributes.getNamedItemNS(androidNs, "clickable")?.nodeValue)
        assertEquals("@style/Widget.TeleFlip.HeaderBar.Bar32", root.attributes.getNamedItem("style")?.nodeValue)
        assertEquals("@drawable/bg_item_selector", root.attributes.getNamedItemNS(androidNs, "background")?.nodeValue)
    }

    @Test
    fun formatterRendersTitleTimeSpeedBadgeAndContentDescription() {
        val playing =
            ActiveAudioPlaybackState(
                chatId = 10L,
                chatTitle = "Maya Lin",
                senderLabel = "Maya Lin",
                messageId = 101L,
                filePath = "/tmp/v.ogg",
                mediaType = MediaType.VOICE,
                elapsedMs = 42_000,
                durationMs = 135_000,
                isPaused = false,
                speed = 1.5f,
            )
        assertEquals("▶", AudioMiniPlayerFormatter.iconText(isPaused = false))
        assertEquals("⏸", AudioMiniPlayerFormatter.iconText(isPaused = true))
        assertEquals("Maya Lin · Voice note", AudioMiniPlayerFormatter.titleText(playing))
        assertEquals("0:42 / 2:15 · 1.5x", AudioMiniPlayerFormatter.timeAndSpeedText(playing))
        assertEquals(
            "Playing Maya Lin, Voice note, 0:42 of 2:15, 1.5x speed",
            AudioMiniPlayerFormatter.contentDescription(playing),
        )

        val at125x = playing.copy(speed = 1.25f)
        assertEquals("1.25x", AudioMiniPlayerFormatter.speedBadge(1.25f))
        assertEquals("0:42 / 2:15 · 1.25x", AudioMiniPlayerFormatter.timeAndSpeedText(at125x))
        assertEquals(
            "Playing Maya Lin, Voice note, 0:42 of 2:15, 1.25x speed",
            AudioMiniPlayerFormatter.contentDescription(at125x),
        )

        val at1x = playing.copy(speed = 1.0f, isPaused = true)
        assertEquals("0:42 / 2:15", AudioMiniPlayerFormatter.timeAndSpeedText(at1x))
        assertEquals("Paused Maya Lin, Voice note, 0:42 of 2:15", AudioMiniPlayerFormatter.contentDescription(at1x))
    }

    @Test
    fun persistsAcrossHostScreensHandlesSoftkeysSeekSpeedStopAndReEntrySync() {
        val activity = createActivityWithMockPlayer()
        val audioFile = tempFolder.newFile("note.ogg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val chatA = testChat(id = 42L, title = "Maya Lin")
        val chatB = testChat(id = 99L, title = "Design Team")
        val voiceMsg =
            MessageModel(
                id = 501L,
                chatId = chatA.id,
                senderName = "Maya Lin",
                text = "",
                time = "2:14 PM",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.VOICE,
                mediaFilePath = audioFile.absolutePath,
                durationSeconds = 135,
            )
        seedChatsAndMessages(activity, listOf(chatA, chatB), mapOf(chatA.id to listOf(voiceMsg)))

        // Start playback in Chat A, then leave to Chat List.
        activity.openConversation(chatA)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        getVoicePlaybackFlow(activity).handlePlayVoiceMessage(voiceMsg)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val miniBar = activity.findViewById<View>(R.id.layout_audio_mini_player)
        assertEquals(View.VISIBLE, miniBar.visibility)
        assertEquals(
            "Maya Lin · Voice note",
            activity.findViewById<TextView>(R.id.tv_audio_mini_title).text.toString(),
        )

        // Also visible on another conversation, CALLS, SETTINGS, and PROFILE; hidden on IN_CALL.
        activity.openConversation(chatB)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.VISIBLE, miniBar.visibility)

        activity.callsScreen.showCallsScreen(onlyMissed = false)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.VISIBLE, miniBar.visibility)

        invokeNoArg(activity, "renderSettingsScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.VISIBLE, miniBar.visibility)

        invokeWithChat(activity, "renderProfileScreen", chatB)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.VISIBLE, miniBar.visibility)

        // Hidden on LOGIN and PASSCODE_LOCK (playback stays alive across lock/auth overlays).
        val loginMethod = MainActivity::class.java.getDeclaredMethod("renderLoginScreen", AuthState::class.java)
        loginMethod.isAccessible = true
        loginMethod.invoke(activity, AuthState.WaitPhoneNumber())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.GONE, miniBar.visibility)

        val passcodeMethod = MainActivity::class.java.getDeclaredMethod("getPasscodeLockDialogs")
        passcodeMethod.isAccessible = true
        (passcodeMethod.invoke(activity) as PasscodeLockDialogs).renderPasscodeUnlockScreen()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.GONE, miniBar.visibility)

        // Return to Chat List, focus mini-player bar, verify softkeys and keypad controls.
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(miniBar.requestFocus() || miniBar.requestFocusFromTouch())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertSoftkeys(activity, "Go to Chat", "Pause", "Stop")

        // Keypad 6 seeks +5s and * cycles speed to 1.5x.
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(
            activity.findViewById<TextView>(R.id.tv_audio_mini_time).text.toString().contains("1.5x"),
        )

        // Center softkey pauses -> softkey updates to Resume.
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertSoftkeys(activity, "Go to Chat", "Resume", "Stop")

        // Left softkey (Go to Chat) opens source chat and syncs paused state into fresh MessageAdapter.
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(Screen.CONVERSATION, getCurrentScreen(activity))
        val adapter = getMessageAdapter(activity)
        assertNotNull(adapter)
        assertEquals(501L, getAdapterField<Long?>(adapter!!, "pausedMessageId"))
        assertEquals(1.5f, getAdapterField<Float>(adapter, "currentSpeed"))

        // Leave to Chat List, focus bar, press Stop -> bar hides and focus/softkeys restore.
        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.VISIBLE, miniBar.visibility)
        assertTrue(miniBar.requestFocus() || miniBar.requestFocusFromTouch())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.GONE, miniBar.visibility)
        assertFalse(miniBar.hasFocus())
        assertTrue(activity.findViewById<View>(R.id.tab_all).hasFocus())
        assertFalse(activity.findViewById<View>(R.id.tv_connection_status).hasFocus())
        assertSoftkeys(activity, "Options", "Open", "Exit")
    }

    @Test
    fun dpadMovesCleanlyBetweenTopControlAudioMiniPlayerAndActiveCallOverlay() {
        val activity = createActivityWithMockPlayer()
        val audioFile = tempFolder.newFile("note2.ogg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val chatA = testChat(id = 42L, title = "Maya Lin")
        val voiceMsg =
            MessageModel(
                id = 601L,
                chatId = chatA.id,
                senderName = "Maya Lin",
                text = "",
                time = "2:14 PM",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.VOICE,
                mediaFilePath = audioFile.absolutePath,
                durationSeconds = 60,
            )
        seedChatsAndMessages(activity, listOf(chatA), mapOf(chatA.id to listOf(voiceMsg)))

        activity.openConversation(chatA)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        getVoicePlaybackFlow(activity).handlePlayVoiceMessage(voiceMsg)

        val call =
            ActiveCall(
                callId = 700,
                userId = 77L,
                userName = "Alex",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 15,
                isMuted = false,
            )
        setLastHandledCallId(activity, call.callId)
        emitActiveCall(activity, call)

        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val callBar = activity.findViewById<View>(R.id.layout_active_call_overlay)
        val miniBar = activity.findViewById<View>(R.id.layout_audio_mini_player)
        assertEquals(View.VISIBLE, callBar.visibility)
        assertEquals(View.VISIBLE, miniBar.visibility)

        // From mini-player, DPAD_UP focuses active call overlay; DPAD_DOWN returns to mini-player.
        assertTrue(miniBar.requestFocus() || miniBar.requestFocusFromTouch())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("callBar should have focus after DPAD_UP", callBar.hasFocus())

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("miniBar should regain focus after DPAD_DOWN", miniBar.hasFocus())

        // Entering IN_CALL hides both overlays.
        val inCallMethod = MainActivity::class.java.getDeclaredMethod("getInCallScreen")
        inCallMethod.isAccessible = true
        (inCallMethod.invoke(activity) as InCallScreen).renderInCallScreen(call)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(View.GONE, miniBar.visibility)
        assertEquals(View.GONE, callBar.visibility)
    }

    @Test
    fun hidingFocusedAudioMiniPlayerOnChatListFocusesSelectedTabWhileDpadDownTargetsStatus() {
        val activity = createActivityWithMockPlayer()
        val audioFile = tempFolder.newFile("note3.ogg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val chatA = testChat(id = 43L, title = "Maya Lin")
        val voiceMsg =
            MessageModel(
                id = 602L,
                chatId = chatA.id,
                senderName = "Maya Lin",
                text = "",
                time = "2:15 PM",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.VOICE,
                mediaFilePath = audioFile.absolutePath,
                durationSeconds = 60,
            )
        seedChatsAndMessages(activity, listOf(chatA), mapOf(chatA.id to listOf(voiceMsg)))

        activity.openConversation(chatA)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        getVoicePlaybackFlow(activity).handlePlayVoiceMessage(voiceMsg)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        invokeNoArg(activity, "renderChatListScreen")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val miniBar = activity.findViewById<View>(R.id.layout_audio_mini_player)
        val status = activity.findViewById<View>(R.id.tv_connection_status)
        val tabAll = activity.findViewById<View>(R.id.tab_all)
        val tabUnread = activity.findViewById<View>(R.id.tab_unread)
        assertEquals(View.VISIBLE, miniBar.visibility)

        // Explicit DPAD_DOWN from focused audio mini-player still steps down to tv_connection_status.
        assertTrue(miniBar.requestFocus() || miniBar.requestFocusFromTouch())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("DPAD_DOWN from audio mini-player should still focus tv_connection_status", status.hasFocus())
        assertSoftkeys(activity, "Options", "Status", "Exit")

        // Stopping playback while audio mini-player is focused hides it and focuses the selected tab.
        assertTrue(miniBar.requestFocus() || miniBar.requestFocusFromTouch())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(View.GONE, miniBar.visibility)
        assertFalse("tv_connection_status must not receive focus when mini-player hides", status.hasFocus())
        assertTrue("Selected tab should receive focus when mini-player hides", tabAll.hasFocus())
        assertSoftkeys(activity, "Options", "Open", "Exit")

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("DPAD_RIGHT should switch to Unread tab after mini-player hides", tabUnread.hasFocus())
    }

    private fun createActivityWithMockPlayer(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activeTestActivity = activity

        val mockPlayer = mock(VoicePlayer::class.java)
        var playingPath: String? = null
        var pausedPath: String? = null
        var speed = 1.0f
        var positionMs = 0

        `when`(mockPlayer.currentSpeed).thenAnswer { speed }
        `when`(mockPlayer.isPlayingPath(anyString())).thenAnswer { inv ->
            playingPath != null && playingPath == inv.getArgument<String>(0)
        }
        `when`(mockPlayer.isPausedPath(anyString())).thenAnswer { inv ->
            pausedPath != null && pausedPath == inv.getArgument<String>(0)
        }
        doAnswer {
            if (playingPath != null) {
                pausedPath = playingPath
                playingPath = null
            }
            null
        }.`when`(mockPlayer).pause()
        `when`(mockPlayer.resume()).thenAnswer {
            if (pausedPath != null) {
                playingPath = pausedPath
                pausedPath = null
                true
            } else {
                false
            }
        }
        doAnswer {
            playingPath = null
            pausedPath = null
            null
        }.`when`(mockPlayer).stop()
        `when`(mockPlayer.seekBy(anyInt())).thenAnswer { inv ->
            positionMs = (positionMs + inv.getArgument<Int>(0)).coerceAtLeast(0)
            positionMs
        }
        `when`(mockPlayer.cyclePlaybackSpeed()).thenAnswer {
            speed =
                when (speed) {
                    1.0f -> 1.5f
                    1.5f -> 2.0f
                    else -> 1.0f
                }
            speed
        }
        `when`(
            mockPlayer.playResolved(
                originalPath = anyKotlin(),
                resolvedPath = anyKotlin(),
                fileExists = anyBoolean(),
                onProgress = anyNullable(),
                onStateChanged = anyNullable(),
                onError = anyNullable(),
                onCompletion = anyKotlin(),
            ),
        ).thenAnswer { inv ->
            playingPath = inv.getArgument(0)
            pausedPath = null
            true
        }

        val playerField = MainActivity::class.java.getDeclaredField("voicePlayer")
        playerField.isAccessible = true
        playerField.set(activity, mockPlayer)

        val testDispatcher = UnconfinedTestDispatcher()
        FallbackMediaResolver.ioDispatcher = testDispatcher
        val playbackFlow = getVoicePlaybackFlow(activity)
        playbackFlow.playbackScopeProvider = { CoroutineScope(testDispatcher) }
        playbackFlow.ioDispatcher = testDispatcher
        return activity
    }

    private fun seedChatsAndMessages(
        activity: MainActivity,
        chats: List<ChatModel>,
        messagesByChat: Map<Long, List<MessageModel>>,
    ) {
        val chatsField = TelegramManager::class.java.getDeclaredField("_chats")
        chatsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (chatsField.get(activity.telegramManager) as MutableStateFlow<List<ChatModel>>).value = chats

        val msgsField = TelegramManager::class.java.getDeclaredField("_messages")
        msgsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (msgsField.get(activity.telegramManager) as MutableStateFlow<Map<Long, List<MessageModel>>>).value = messagesByChat
    }

    private fun getVoicePlaybackFlow(activity: MainActivity): VoicePlaybackFlow {
        val method = MainActivity::class.java.getDeclaredMethod("getVoicePlaybackFlow")
        method.isAccessible = true
        return method.invoke(activity) as VoicePlaybackFlow
    }

    private fun getMessageAdapter(activity: MainActivity): MessageAdapter? {
        val method = MainActivity::class.java.getDeclaredMethod("getMessageAdapter")
        method.isAccessible = true
        return method.invoke(activity) as? MessageAdapter
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> getAdapterField(
        adapter: MessageAdapter,
        fieldName: String,
    ): T {
        val field = MessageAdapter::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        return field.get(adapter) as T
    }

    private fun assertSoftkeys(
        activity: MainActivity,
        left: String,
        center: String,
        right: String,
    ) {
        assertEquals(left, activity.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals(center, activity.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals(right, activity.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
    }

    private fun emitActiveCall(
        activity: MainActivity,
        call: ActiveCall?,
    ) {
        val field = TelegramManager::class.java.getDeclaredField("_activeCall")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(activity.telegramManager) as MutableStateFlow<ActiveCall?>
        flow.value = call
        invokeNoArg(activity, "updateActiveCallOverlay")
    }

    private fun setLastHandledCallId(
        activity: MainActivity,
        callId: Int?,
    ) {
        val field = MainActivity::class.java.getDeclaredField("lastHandledCallId")
        field.isAccessible = true
        field.set(activity, callId)
    }

    private fun getCurrentScreen(activity: MainActivity): Screen {
        val field = MainActivity::class.java.getDeclaredField("currentScreen")
        field.isAccessible = true
        return field.get(activity) as Screen
    }

    private fun invokeNoArg(
        activity: MainActivity,
        methodName: String,
    ) {
        val method = MainActivity::class.java.getDeclaredMethod(methodName)
        method.isAccessible = true
        method.invoke(activity)
    }

    private fun invokeWithChat(
        activity: MainActivity,
        methodName: String,
        chat: ChatModel,
    ) {
        val method = MainActivity::class.java.getDeclaredMethod(methodName, ChatModel::class.java)
        method.isAccessible = true
        method.invoke(activity, chat)
    }

    private fun testChat(
        id: Long,
        title: String,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            avatarLetters = title.take(2).uppercase(),
            chatType = ChatType.DIRECT,
        )

    private fun parseLayout(filename: String): org.w3c.dom.Document {
        val path = "src/main/res/layout/$filename"
        val file = File(path).takeIf { it.exists() } ?: File("app/$path")
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    private fun <T> anyNullable(): T? = org.mockito.Mockito.any()
}
