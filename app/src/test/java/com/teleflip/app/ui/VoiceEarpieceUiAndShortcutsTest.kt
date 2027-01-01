// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.media.RaiseToListenPolicy
import com.teleflip.app.media.VoiceOutputRoute
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class VoiceEarpieceUiAndShortcutsTest {
    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        appContext.getSharedPreferences(KeypadShortcutPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    @Test
    fun miniPlayerFormatterIncludesEarpieceBadgeAndContentDescription() {
        val speakerState =
            ActiveAudioPlaybackState(
                chatId = 1L,
                chatTitle = "Maya Lin",
                senderLabel = "Maya Lin",
                messageId = 10L,
                filePath = "/tmp/v.ogg",
                mediaType = MediaType.VOICE,
                elapsedMs = 14_000,
                durationMs = 42_000,
                isPaused = false,
                speed = 1.5f,
                outputRoute = VoiceOutputRoute.SPEAKER,
            )
        assertEquals("Speaker", AudioMiniPlayerFormatter.routeBadgeText(VoiceOutputRoute.SPEAKER))
        assertEquals("Earpiece", AudioMiniPlayerFormatter.routeBadgeText(VoiceOutputRoute.EARPIECE))
        assertEquals(
            "Playing Maya Lin, Voice note, 0:14 of 0:42, 1.5x speed",
            AudioMiniPlayerFormatter.contentDescription(speakerState),
        )
        assertEquals(
            "Playing Maya Lin, Voice note, 0:14 of 0:42, 1.5x speed, Earpiece",
            AudioMiniPlayerFormatter.contentDescription(speakerState.copy(outputRoute = VoiceOutputRoute.EARPIECE)),
        )
    }

    @Test
    fun activeVoiceRowDisplaysRouteBadgeAndRaiseToEarCue() {
        val activity = createActivity()
        val adapter = MessageAdapter()
        val voiceMsg =
            MessageModel(
                id = 55L,
                chatId = 10L,
                senderName = "Maya Lin",
                text = "",
                mediaType = MediaType.VOICE,
                mediaFilePath = "/tmp/voice.ogg",
                durationSeconds = 42,
                time = "14:02",
                isOutbound = false,
            )
        adapter.submitList(listOf(voiceMsg))
        val parent = FrameLayout(activity)
        val holder = adapter.onCreateViewHolder(parent, 0)

        // Idle voice row hides route status container.
        adapter.onBindViewHolder(holder, 0)
        val statusContainer = holder.itemView.findViewById<View>(R.id.layout_voice_route_status)
        val badgeView = holder.itemView.findViewById<TextView>(R.id.tv_voice_route_badge)
        val cueView = holder.itemView.findViewById<TextView>(R.id.tv_voice_raise_cue)
        assertEquals(View.GONE, statusContainer.visibility)

        // Active playing row on Earpiece shows Earpiece badge and Auto helper cue.
        adapter.setPlayingMessageId(voiceMsg.id, 1.5f)
        adapter.setOutputRoute(VoiceOutputRoute.EARPIECE)
        adapter.onBindViewHolder(holder, 0, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        assertEquals(View.VISIBLE, statusContainer.visibility)
        assertEquals("Earpiece", badgeView.text.toString())
        assertEquals("Raise to ear: Auto · Press # for Speaker", cueView.text.toString())

        // Disabling Raise to Listen updates cue to Off.
        RaiseToListenPolicy.setEnabled(activity, false)
        adapter.setOutputRoute(VoiceOutputRoute.SPEAKER)
        adapter.onBindViewHolder(holder, 0, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        assertEquals("Speaker", badgeView.text.toString())
        assertEquals("Raise to ear: Off · Press # for Earpiece", cueView.text.toString())
    }

    @Test
    fun messageOptionsMenuShowsSwitchToEarpieceAndSwitchToSpeaker() {
        val activity = createActivity()
        val voicePlayer = mock(VoicePlayer::class.java)
        val mediaHost = mock(MessageMediaHost::class.java)
        val path = "/tmp/voice.ogg"
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(true)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(false)
        `when`(voicePlayer.currentOutputRoute).thenReturn(VoiceOutputRoute.SPEAKER)

        val dialogs = createDialogs(activity, voicePlayer, mediaHost)
        val voiceMsg =
            MessageModel(
                id = 1L,
                chatId = 10L,
                senderName = "Maya Lin",
                text = "",
                mediaType = MediaType.VOICE,
                mediaFilePath = path,
                time = "14:02",
                isOutbound = false,
            )

        dialogs.showMessageOptionsMenu(voiceMsg)
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val titles = visibleOptionTitles(dialog)
        assertTrue("Expected Switch to Earpiece on page 1", titles.contains("Switch to Earpiece"))

        // Key 6 invokes Switch to Earpiece.
        dialog.onKeyDown(KeyEvent.KEYCODE_6, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6))
        ShadowLooper.idleMainLooper()
        verify(mediaHost).toggleVoiceOutputRoute(voiceMsg)

        // When already on Earpiece, menu shows Switch to Speaker.
        `when`(voicePlayer.currentOutputRoute).thenReturn(VoiceOutputRoute.EARPIECE)
        dialogs.showMessageOptionsMenu(voiceMsg)
        ShadowLooper.idleMainLooper()
        val dialog2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue("Expected Switch to Speaker on page 1", visibleOptionTitles(dialog2).contains("Switch to Speaker"))
        dialog2.dismiss()
    }

    @Test
    fun focusNavigationMiniPlayerPoundShortcutRespectsKeypadShortcutPolicy() {
        var toggleCount = 0
        var shortcutsEnabled = true
        val flow =
            FocusNavigationFlow(
                views =
                    FocusNavigationViews(
                        rvChats = { null },
                        chatListAdapter = { null },
                        rvMessages = { null },
                        messageAdapter = { null },
                        profileFocusControls = { emptyList() },
                        settingsFocusControls = { emptyList() },
                        selectedTabView = { null },
                        decorFindFocus = { null },
                        currentFocus = { null },
                    ),
                state =
                    FocusNavigationState(
                        currentScreen = { com.teleflip.app.Screen.CHAT_LIST },
                        setFocusedChatId = {},
                        setFocusedMessageId = {},
                        currentChatTypeFilter = { null },
                        isArchivedTabSelected = { false },
                        isFoldersTabSelected = { false },
                        activeFolderId = { null },
                        setActiveFolder = { _, _ -> },
                        visibleChatFolders = { emptyList() },
                    ),
                actions =
                    FocusNavigationActions(
                        isActiveCallOverlayFocused = { false },
                        focusCurrentScreenTopTarget = {},
                        syncCurrentScreenSoftkeys = {},
                        focusActiveCallOverlayIfVisible = { false },
                        loadFolderChats = {},
                        applyChatFilterAndDebounce = { _, _, _, _ -> },
                        audioMiniPlayer =
                            AudioMiniPlayerDpadActions(
                                isFocused = { true },
                                toggleActiveAudioRoute = {
                                    toggleCount++
                                    true
                                },
                                isSingleKeyShortcutsEnabled = { shortcutsEnabled },
                            ),
                    ),
            )

        assertTrue(flow.handleAudioMiniPlayerDpad(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertEquals(1, toggleCount)

        shortcutsEnabled = false
        assertFalse(flow.handleAudioMiniPlayerDpad(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertEquals(1, toggleCount)
    }

    @Test
    fun conversationKeypadPoundShortcutTogglesRouteAndRespectsPolicy() {
        val activity = createActivity()
        var toggleCount = 0
        val flow =
            ConversationKeypadSoftkeyFlow(
                activity = activity,
                state =
                    ConversationKeypadState(
                        audioCaptureMode = { AudioCaptureMode.NONE },
                        etComposeInput = { null },
                        composeInputEngine = { null },
                        inlineDrawerVisible = { false },
                        replyOrEditActive = { false },
                    ),
                actions =
                    ConversationKeypadActions(
                        seekFocusedVoiceMessage = { false },
                        softkeyManager = { mock(SoftkeyManager::class.java) },
                        showAttachMenu = {},
                        dispatchOutbound = {},
                        jumpToQuotedMessage = { false },
                        handleTranscribeVoiceMessage = {},
                        showReactionPickerDialog = {},
                        showMessageOptionsMenu = {},
                        toggleVoiceOutputRoute = {
                            toggleCount++
                            true
                        },
                    ),
            )

        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals(1, toggleCount)

        KeypadShortcutPolicy.setEnabled(activity, false)
        assertFalse(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertEquals(1, toggleCount)
    }

    private fun visibleOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        }
    }

    private fun createDialogs(
        activity: AppCompatActivity,
        voicePlayer: VoicePlayer,
        mediaHost: MessageMediaHost,
    ): MessageOptionsDialogs {
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) {}

                override fun showReactionPicker(msg: MessageModel) {}

                override fun startReply(msg: MessageModel) {}

                override fun jumpToQuotedMessage(quotedMessageId: Long) {}

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) {}

                override fun currentChat(): ChatModel? = null

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) {}
            }
        return MessageOptionsDialogs(
            activity = activity,
            telegramManager = mock(TelegramManager::class.java),
            notify = { _, _ -> },
            commitInputEngines = {},
            forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
            featureMenus = mock(TelegramFeatureMenus::class.java),
            reportStatsDialogs = mock(ReportStatsDialogs::class.java),
            voicePlayer = { voicePlayer },
            hosts =
                MessageOptionsHosts(
                    compose = composeHost,
                    assist = mock(MessageAssistHost::class.java),
                    media = mediaHost,
                ),
        )
    }
}
