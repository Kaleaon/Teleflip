package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ActiveGroupCall
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupCallConnectionState
import com.teleflip.app.model.GroupCallParticipantModel
import com.teleflip.app.telegram.GroupCallFlow
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class GroupVoiceChatScreenTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var mainContainer: FrameLayout
    private lateinit var softkeyManager: SoftkeyManager
    private lateinit var telegramManager: TelegramManager
    private lateinit var groupCallFlow: GroupCallFlow
    private val activeGroupCallFlow = MutableStateFlow<ActiveGroupCall?>(null)
    private var isGroupVoiceChatScreen = false

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        app.setTheme(R.style.Theme_TeleFlip)
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        mainContainer = FrameLayout(activity)
        activity.setContentView(mainContainer)

        softkeyManager =
            SoftkeyManager(
                softkeyBar = View(activity),
                tvLeft = TextView(activity),
                tvCenter = TextView(activity),
                tvRight = TextView(activity),
            )

        telegramManager = mock(TelegramManager::class.java)
        groupCallFlow = mock(GroupCallFlow::class.java)
        `when`(telegramManager.activeGroupCall).thenReturn(activeGroupCallFlow)
        `when`(telegramManager.groupCalls).thenReturn(groupCallFlow)
    }

    private fun createScreen(): GroupVoiceChatScreen =
        GroupVoiceChatScreen(
            activity = activity,
            telegramManager = telegramManager,
            notify = { _, _ -> },
            softkeyManager = { softkeyManager },
            permissionRequestCode = 999,
            host =
                object : GroupVoiceChatHost {
                    override fun navigateToGroupVoiceChat(render: () -> Unit) {
                        render()
                    }

                    override fun cancelVoiceOperations(targetChat: ChatModel?) = Unit

                    override fun clearScreenBinding() = Unit

                    override fun mainContainer(): FrameLayout = mainContainer

                    override fun markGroupVoiceChatScreen() {
                        isGroupVoiceChatScreen = true
                    }

                    override fun isGroupVoiceChatScreen(): Boolean = isGroupVoiceChatScreen

                    override fun activeChat(): ChatModel? = null

                    override fun openConversation(chat: ChatModel) = Unit

                    override fun showChatList() = Unit
                },
        )

    @Test
    fun `renders participants header status and mute or raise hand button states`() {
        val call =
            ActiveGroupCall(
                groupCallId = 42,
                chatId = -1001L,
                chatTitle = "Design Standup",
                state = GroupCallConnectionState.CONNECTED,
                participantCount = 3,
                participants =
                    listOf(
                        GroupCallParticipantModel(
                            key = "u:1",
                            senderUserId = 1L,
                            displayName = "Alice",
                            avatarLetters = "A",
                            isSpeaking = true,
                            isMutedForAllUsers = false,
                        ),
                        GroupCallParticipantModel(
                            key = "u:2",
                            senderUserId = 2L,
                            displayName = "Bob",
                            avatarLetters = "B",
                            isMutedForAllUsers = true,
                            isHandRaised = true,
                        ),
                        GroupCallParticipantModel(
                            key = "u:3",
                            senderUserId = 3L,
                            displayName = "Charlie",
                            avatarLetters = "C",
                            isMutedForAllUsers = true,
                        ),
                    ),
                isMuted = true,
                canUnmuteSelf = true,
                isSpeakerOn = true,
                audioRoute = CallAudioRoute.SPEAKER,
                durationSec = 65,
            )
        activeGroupCallFlow.value = call

        val screen = createScreen()
        screen.showGroupVoiceChatScreen(call)

        val tvTitle = mainContainer.findViewById<TextView>(R.id.tv_group_call_title)
        val tvSubtitle = mainContainer.findViewById<TextView>(R.id.tv_group_call_subtitle)
        val tvMicStatus = mainContainer.findViewById<TextView>(R.id.tv_group_call_mic_status)
        val tvRouteStatus = mainContainer.findViewById<TextView>(R.id.tv_group_call_route_status)
        val rv = mainContainer.findViewById<RecyclerView>(R.id.rv_group_call_participants)
        val btnMute = mainContainer.findViewById<Button>(R.id.btn_group_call_mute)
        val btnLeave = mainContainer.findViewById<Button>(R.id.btn_group_call_leave)

        assertEquals("Design Standup", tvTitle.text.toString())
        assertTrue(tvSubtitle.text.toString().contains("3 participants"))
        assertTrue(tvSubtitle.text.toString().contains("01:05"))
        assertEquals(activity.getString(R.string.group_voice_chat_mic_muted), tvMicStatus.text.toString())
        assertEquals(CallAudioRoute.SPEAKER.indicatorLabel(), tvRouteStatus.text.toString())
        assertEquals(3, rv.adapter?.itemCount)
        assertEquals(activity.getString(R.string.group_voice_chat_btn_unmute), btnMute.text.toString())
        assertTrue(btnMute.isFocusable)
        assertTrue(btnLeave.isFocusable)

        btnMute.performClick()
        verify(groupCallFlow).toggleSelfMute(any())

        val mutedByAdmin = call.copy(canUnmuteSelf = false, isHandRaised = false)
        activeGroupCallFlow.value = mutedByAdmin
        screen.updateGroupVoiceChatUI(mutedByAdmin)
        assertEquals(activity.getString(R.string.group_voice_chat_btn_raise_hand), btnMute.text.toString())
        btnMute.performClick()
        verify(groupCallFlow).toggleSelfHandRaised(any())

        btnLeave.performClick()
        verify(groupCallFlow).leaveGroupCall(any())
    }

    @Test
    fun `ConversationBannerCoordinator displays VOICE_CHAT banner in top slot`() {
        val convView = LayoutInflater.from(activity).inflate(R.layout.view_chat_conversation, mainContainer, false)
        mainContainer.addView(convView)
        val binding = ConversationBinding(convView, chatId = -1001L)
        val coordinator =
            ConversationBannerCoordinator(
                views =
                    ConversationBannerViews(
                        layoutTopBannerSlot = { binding.layoutTopBannerSlot },
                        tvTopBannerCounter = { binding.tvTopBannerCounter },
                        layoutChatActionBanner = { binding.layoutChatActionBanner },
                        btnActionBannerDismiss = { binding.btnActionBannerDismiss },
                        layoutSavedFilterBanner = { binding.layoutSavedFilterBanner },
                        layoutTranslationBanner = { binding.layoutTranslationBanner },
                        layoutPinnedBanner = { binding.layoutPinnedBanner },
                        layoutVoiceChatBanner = { binding.layoutVoiceChatBanner },
                        layoutJumpControls = { binding.layoutJumpControls },
                        layoutUnreadJumpBar = { binding.layoutUnreadJumpBar },
                        btnJumpBack = { binding.btnJumpBack },
                        btnJumpUnreadMention = { binding.btnJumpUnreadMention },
                        btnJumpUnreadReaction = { binding.btnJumpUnreadReaction },
                        btnJumpToBottom = { binding.btnJumpToBottom },
                        layoutBottomContextSlot = { binding.layoutBottomContextSlot },
                        layoutReplyEditBar = { binding.layoutReplyEditBar },
                        tvReplyEditPreview = { binding.tvReplyEditPreview },
                        layoutSlowModeBanner = { binding.layoutSlowModeBanner },
                        tvSlowModeBannerText = { binding.tvSlowModeBannerText },
                        layoutPaidMessageBanner = { binding.layoutPaidMessageBanner },
                        tvPaidMessageBannerText = { binding.tvPaidMessageBannerText },
                    ),
                host =
                    ConversationBannerHost(
                        isCompactWidth240Dp = { false },
                        isCompactLandscape320x240 = { false },
                        currentFocus = { activity.currentFocus },
                        focusChatActionPrimary = { false },
                        clearFocusedMessageId = {},
                        restoreFocusAfterTopBannerHidden = {},
                        restoreFocusAfterJumpPillHidden = {},
                        onInvokeJumpBack = {},
                        onInvokeJumpUnreadMention = {},
                        onInvokeJumpUnreadReaction = {},
                        onInvokeJumpToBottom = {},
                    ),
            )

        coordinator.setTopBannerActive(TopBannerSlot.VOICE_CHAT, true)
        assertEquals(View.VISIBLE, binding.layoutTopBannerSlot?.visibility)
        assertEquals(View.VISIBLE, binding.layoutVoiceChatBanner?.visibility)
        assertTrue(binding.layoutVoiceChatBanner?.isFocusable == true)
    }
}
