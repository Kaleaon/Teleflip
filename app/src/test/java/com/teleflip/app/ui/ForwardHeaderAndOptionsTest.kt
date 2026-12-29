package com.teleflip.app.ui

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doAnswer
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
class ForwardHeaderAndOptionsTest {
    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        any<T>()
        return null as T
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> eqKotlin(value: T): T {
        eq(value)
        return value
    }

    private fun forwardedMessage(
        id: Long = 10L,
        forwardedFrom: String = "Tech News Daily",
        sourceChatId: Long = 0L,
        sourceMessageId: Long = 0L,
        originUserId: Long = 0L,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 1L,
            senderName = "You",
            text = "TDLib 1.8.40 release notes",
            time = "14:22",
            isOutbound = true,
            status = MessageStatus.READ,
            mediaType = MediaType.NONE,
            forwardedFrom = forwardedFrom,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    forwardSourceChatId = sourceChatId,
                    forwardSourceMessageId = sourceMessageId,
                    forwardOriginUserId = originUserId,
                ).orNullIfEmpty(),
        )

    @Test
    fun adapterMakesNavigableForwardHeaderFocusableAndKeepsHiddenSenderStatic() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val clicked = mutableListOf<MessageModel>()
        val adapter =
            MessageAdapter(
                onForwardHeaderClick = { clicked.add(it) },
            )
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, 0)
        val tvForwarded = holder.itemView.findViewById<TextView>(R.id.tv_forwarded_header)

        val navigable =
            forwardedMessage(
                id = 1L,
                forwardedFrom = "Tech News Daily",
                sourceChatId = -100123L,
                sourceMessageId = 456L,
            )
        val hidden =
            forwardedMessage(
                id = 2L,
                forwardedFrom = "Hidden User",
            )
        adapter.submitList(listOf(navigable, hidden))

        adapter.onBindViewHolder(holder, 0)
        assertEquals(View.VISIBLE, tvForwarded.visibility)
        assertTrue(tvForwarded.text.toString().contains("Tech News Daily"))
        assertTrue(tvForwarded.text.toString().endsWith("›"))
        assertTrue(tvForwarded.isFocusable)
        assertTrue(tvForwarded.isClickable)
        assertNotNull(tvForwarded.background)
        tvForwarded.performClick()
        assertEquals(listOf(navigable), clicked)

        // Recycle same holder to hidden-sender forward: must become static and non-focusable.
        adapter.onBindViewHolder(holder, 1)
        assertEquals(View.VISIBLE, tvForwarded.visibility)
        assertEquals("↪ Forwarded from Hidden User", tvForwarded.text.toString())
        assertFalse(tvForwarded.isFocusable)
        assertFalse(tvForwarded.isClickable)
        assertNull(tvForwarded.background)
    }

    private fun buildOptionsHarness(
        telegramManager: TelegramManager,
        opened: MutableList<Pair<ChatModel, Long?>>,
        notifications: MutableList<Pair<String, Boolean>>,
    ): Pair<AppCompatActivity, MessageOptionsDialogs> {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val savedChat =
            ChatModel(
                id = 1L,
                title = "Saved Messages",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "SM",
                isSavedMessages = true,
            )
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) = Unit

                override fun showReactionPicker(msg: MessageModel) = Unit

                override fun startReply(msg: MessageModel) = Unit

                override fun startQuotedReply(
                    msg: MessageModel,
                    quote: QuoteChunk,
                ) = Unit

                override fun jumpToQuotedMessage(quotedMessageId: Long) = Unit

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) = Unit

                override fun currentChat(): ChatModel = savedChat

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) {
                    opened.add(chat to targetMessageId)
                }
            }
        val dialogs =
            MessageOptionsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { text, isError -> notifications.add(text to isError) },
                commitInputEngines = {},
                forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
                featureMenus = mock(TelegramFeatureMenus::class.java),
                reportStatsDialogs = mock(ReportStatsDialogs::class.java),
                voicePlayer = { mock(VoicePlayer::class.java) },
                hosts =
                    MessageOptionsHosts(
                        compose = composeHost,
                        assist = mock(MessageAssistHost::class.java),
                        media = mock(MessageMediaHost::class.java),
                    ),
            )
        return activity to dialogs
    }

    private fun shownOptionLabels(): List<Pair<String, View>> {
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            val label = holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
            label to holder.itemView
        }
    }

    @Test
    fun optionsMenuShowsContextualForwardJumpRowsAndNavigatesOrNotifies() {
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.isSavedMessagesChat(1L)).thenReturn(true)
        val sourceChannel =
            ChatModel(
                id = -100555L,
                title = "Tech News Daily",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.CHANNEL,
                avatarLetters = "TN",
            )
        val aliceDm =
            ChatModel(
                id = 77L,
                title = "Alice",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "AL",
            )
        doAnswer { inv ->
            val chatId = inv.getArgument<Long>(0)

            @Suppress("UNCHECKED_CAST")
            val cb = inv.getArgument<(ChatModel?, String?) -> Unit>(1)
            if (chatId == -100555L) {
                cb(sourceChannel, null)
            } else {
                cb(null, "Channel is private")
            }
            null
        }.`when`(telegramManager).resolveChatById(anyLong(), anyKotlin())
        doAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            val cb = inv.getArgument<(ChatModel?, String?) -> Unit>(1)
            cb(aliceDm, null)
            null
        }.`when`(telegramManager).openDirectChat(eq(42L), anyKotlin())

        val opened = mutableListOf<Pair<ChatModel, Long?>>()
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val (_, dialogs) = buildOptionsHarness(telegramManager, opened, notifications)

        // 1. Exact chat + message jump
        val channelPost =
            forwardedMessage(
                forwardedFrom = "Tech News Daily",
                sourceChatId = -100555L,
                sourceMessageId = 9001L,
            )
        dialogs.showMessageOptionsMenu(channelPost)
        val jumpRow = shownOptionLabels().find { it.first.contains("Jump to Original Message") }
        assertNotNull("Expected Jump to Original Message row", jumpRow)
        jumpRow!!.second.performClick()
        assertEquals(listOf(sourceChannel to 9001L), opened)

        // 2. Chat-only jump (inaccessible chat shows error toast)
        val chatOnly =
            forwardedMessage(
                forwardedFrom = "Private Group",
                sourceChatId = -100999L,
                sourceMessageId = 0L,
            )
        dialogs.showMessageOptionsMenu(chatOnly)
        val openChatRow = shownOptionLabels().find { it.first.contains("Open Original Chat") }
        assertNotNull("Expected Open Original Chat row", openChatRow)
        openChatRow!!.second.performClick()
        assertEquals(listOf("Channel is private" to true), notifications)

        // 3. User-only origin opens direct chat
        val userOrigin =
            forwardedMessage(
                forwardedFrom = "Alice",
                originUserId = 42L,
            )
        dialogs.showMessageOptionsMenu(userOrigin)
        val dmRow = shownOptionLabels().find { it.first.contains("Message Alice") }
        assertNotNull("Expected Message Alice row", dmRow)
        dmRow!!.second.performClick()
        assertEquals(aliceDm to null, opened.last())

        // 4. Hidden user has no forward jump row
        val hidden = forwardedMessage(forwardedFrom = "Hidden User")
        dialogs.showMessageOptionsMenu(hidden)
        val labels = shownOptionLabels().map { it.first }
        assertFalse(labels.any { it.contains("Jump to Original Message") || it.contains("Open Original Chat") || it.contains("Message Hidden User") })
    }

    @Test
    fun softkeyFlowShowsJumpWhenForwardHeaderFocused() {
        val activity = mock(AppCompatActivity::class.java)
        val softkeyManager = mock(SoftkeyManager::class.java)
        val jumped = mutableListOf<MessageModel>()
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
                        softkeyManager = { softkeyManager },
                        showAttachMenu = {},
                        dispatchOutbound = {},
                        jumpToQuotedMessage = { false },
                        handleTranscribeVoiceMessage = {},
                        showReactionPickerDialog = {},
                        showMessageOptionsMenu = {},
                        jumpToForwardedSource = { jumped.add(it) },
                    ),
            )

        val msg =
            forwardedMessage(
                forwardedFrom = "Tech News Daily",
                sourceChatId = -100555L,
                sourceMessageId = 9001L,
            )
        var capturedCenter: (() -> Unit)? = null
        doAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            capturedCenter = inv.getArgument<() -> Unit>(4)
            null
        }.`when`(softkeyManager).update(
            eqKotlin("Options"),
            eqKotlin("Jump"),
            eqKotlin("Back"),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyBoolean(),
        )

        flow.updateSoftkeysForInlineControl(msg, R.id.tv_forwarded_header)
        verify(softkeyManager).update(
            eqKotlin("Options"),
            eqKotlin("Jump"),
            eqKotlin("Back"),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyBoolean(),
        )
        capturedCenter?.invoke()
        assertEquals(listOf(msg), jumped)
    }
}
