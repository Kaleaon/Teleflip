package com.teleflip.app.search

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.MessageSearchResultAdapter
import com.teleflip.app.ui.SearchDialog
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class UnifiedSearchAndProfileMediaTest {
    private lateinit var context: Context
    private lateinit var telegramManager: TelegramManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)

        val mockContext = mock(Context::class.java)
        val mockPrefs = mock(SharedPreferences::class.java)
        val mockEditor = mock(SharedPreferences.Editor::class.java)
        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)

        telegramManager = TelegramManager(mockContext)
        telegramManager.setChatsForTesting(
            listOf(
                ChatModel(1L, "Alice", "Hi", "10:00", 0, ChatType.DIRECT, "A"),
                ChatModel(2L, "Dev Group", "Standup", "11:00", 0, ChatType.GROUP, "DG"),
            ),
        )
    }

    @Test
    fun globalSearchWithAttachmentFilterAndEmptyQuerySendsTdlibFilterAndDateBounds() {
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)

        var capturedReq: TdApi.SearchMessages? = null
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (req is TdApi.SearchMessages) {
                capturedReq = req
                val doc =
                    TdApi.Document().apply {
                        fileName = "budget.pdf"
                        document = TdApi.File().apply { size = 2048L }
                    }
                val found =
                    TdApi.FoundMessages().apply {
                        totalCount = 1
                        nextOffset = "page2"
                        messages =
                            arrayOf(
                                TdApi.Message().apply {
                                    id = 501L
                                    chatId = 1L
                                    date = 1768478400 // 2026-01-15
                                    isOutgoing = true
                                    content =
                                        TdApi.MessageDocument().apply {
                                            document = doc
                                            caption = TdApi.FormattedText("Q1 plan", emptyArray())
                                        }
                                },
                            )
                    }
                handler.onResult(found)
            }
            null
        }.`when`(mockClient).send(any(), any())

        var results: List<MessageSearchResult> = emptyList()
        var nextOffset = ""
        telegramManager.searchMessages(
            query = "",
            attachmentFilter = SearchFilterPolicy.AttachmentFilter.FILES,
            minDate = 1767225600,
            maxDate = 1769904000,
        ) { outcome ->
            results = outcome.items
            nextOffset = outcome.nextOffset
        }
        ShadowLooper.idleMainLooper()

        assertNotNull(capturedReq)
        assertEquals("", capturedReq!!.query)
        assertTrue(capturedReq!!.filter is TdApi.SearchMessagesFilterDocument)
        assertEquals(1767225600, capturedReq!!.minDate)
        assertEquals(1769904000, capturedReq!!.maxDate)

        assertEquals(1, results.size)
        assertEquals("page2", nextOffset)
        assertEquals("2026-01-15", results[0].dateLabel)
        assertTrue(results[0].attachmentSummary.contains("budget.pdf"))
    }

    @Test
    fun chatScopedSearchSupportsEmptyQueryWithAttachmentAndSenderFiltersAndPagination() {
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)

        var capturedReq: TdApi.SearchChatMessages? = null
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (req is TdApi.SearchChatMessages) {
                capturedReq = req
                val found =
                    TdApi.FoundChatMessages().apply {
                        totalCount = 12
                        nextFromMessageId = 700L
                        messages =
                            arrayOf(
                                TdApi.Message().apply {
                                    id = 701L
                                    chatId = req.chatId
                                    date = 1768478400
                                    isOutgoing = false
                                    content =
                                        TdApi.MessageVoiceNote().apply {
                                            voiceNote = TdApi.VoiceNote().apply { duration = 45 }
                                            caption = TdApi.FormattedText("", emptyArray())
                                        }
                                },
                            )
                    }
                handler.onResult(found)
            }
            null
        }.`when`(mockClient).send(any(), any())

        var results: List<MessageSearchResult> = emptyList()
        var nextCursor = 0L
        telegramManager.searchChatMessagesFiltered(
            TelegramManager.ChatMessageSearchParams(
                chatId = 2L,
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.VOICE,
                senderUserId = 99L,
                fromMessageId = 0L,
                limit = 20,
            ),
        ) { outcome ->
            results = outcome.items
            nextCursor = outcome.nextFromMessageId
        }
        ShadowLooper.idleMainLooper()

        assertNotNull(capturedReq)
        assertEquals(2L, capturedReq!!.chatId)
        assertTrue(capturedReq!!.filter is TdApi.SearchMessagesFilterVoiceNote)
        assertTrue(capturedReq!!.senderId is TdApi.MessageSenderUser)
        assertEquals(99L, (capturedReq!!.senderId as TdApi.MessageSenderUser).userId)
        assertEquals(700L, nextCursor)
        assertEquals(1, results.size)
        assertTrue(results[0].attachmentSummary.contains("0:45"))
    }

    @Test
    fun jumpToMessageFetchesBoundedSurroundingHistoryWindow() {
        val mockClient = mock(Client::class.java)
        telegramManager.setTdClientForTesting(mockClient)

        var capturedHistoryReq: TdApi.GetChatHistory? = null
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (req) {
                is TdApi.GetMessage -> {
                    val targetMsg =
                        TdApi.Message().apply {
                            id = req.messageId
                            chatId = req.chatId
                            date = 1768478400
                            content = TdApi.MessageText(TdApi.FormattedText("Old message", emptyArray()), null, null)
                        }
                    handler.onResult(targetMsg)
                }
                is TdApi.GetChatHistory -> {
                    capturedHistoryReq = req
                }
            }
            null
        }.`when`(mockClient).send(any(), any())

        var jumpSucceeded = false
        telegramManager.jumpToMessage(1L, 9001L) { ok ->
            jumpSucceeded = ok
        }
        ShadowLooper.idleMainLooper()

        assertTrue(jumpSucceeded)
        assertNotNull("jumpToMessage should fetch surrounding history window", capturedHistoryReq)
        assertEquals(9001L, capturedHistoryReq!!.fromMessageId)
        assertEquals(-15, capturedHistoryReq!!.offset)
        assertEquals(30, capturedHistoryReq!!.limit)
    }

    @Test
    fun searchDialogChatScopedModeShowsFiltersSupportsMultiTapAndCommitsOnDpadDown() {
        val groupChat = ChatModel(2L, "Dev Group", "Hi", "10:00", 0, ChatType.GROUP, "DG")
        telegramManager.setMessagesForTesting(
            mapOf(
                2L to
                    listOf(
                        MessageModel(
                            id = 10L,
                            chatId = 2L,
                            senderName = "Alice",
                            text = "",
                            time = "09:15",
                            isOutbound = false,
                            mediaType = MediaType.PHOTO,
                            mediaCaption = "Whiteboard notes",
                        ),
                    ),
            ),
        )

        val dialog =
            SearchDialog(
                context = context,
                telegramManager = telegramManager,
                onChatSelected = {},
                onMessageSelected = { _, _ -> },
                scopedChat = groupChat,
                initialAttachmentFilter = SearchFilterPolicy.AttachmentFilter.MEDIA,
            )
        dialog.show()

        val title = dialog.findViewById<TextView>(R.id.tv_search_title)
        val tabBar = dialog.findViewById<View>(R.id.layout_search_tabs)
        val filterBar = dialog.findViewById<View>(R.id.layout_search_filters)
        val btnType = dialog.findViewById<TextView>(R.id.btn_search_filter_type)
        val btnSender = dialog.findViewById<TextView>(R.id.btn_search_filter_sender)
        val rvResults = dialog.findViewById<RecyclerView>(R.id.rv_search_results)
        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText

        assertTrue(title.text.toString().contains("Dev Group"))
        assertEquals(View.GONE, tabBar.visibility)
        assertEquals(View.VISIBLE, filterBar.visibility)
        assertEquals(View.VISIBLE, btnSender.visibility)
        assertEquals("Type: Media", btnType.text.toString())
        assertEquals(1, rvResults.adapter?.itemCount)

        // Type 'A' via 12-key keypad (KEYCODE_2 in default Abc mode), switch case with '#', type 'a',
        // and press DPAD_DOWN -> commits pending char and moves focus to filter bar
        etInput.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0))
        assertEquals("A", etInput.text.toString())
        assertTrue("DPAD_DOWN from input in chat-scoped mode should focus filter bar", btnType.hasFocus())

        // Pressing '#' switches input mode (Abc -> abc) and focuses input; next KEYCODE_2 inserts lowercase 'a'
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0))
        assertEquals("Aa", etInput.text.toString())

        dialog.dismiss()
    }

    @Test
    fun messageSearchResultAdapterBindsSenderCalendarDateAndAttachmentSummary() {
        val adapter = MessageSearchResultAdapter(onItemClick = {}, isChatScoped = true)
        adapter.submitList(
            listOf(
                MessageSearchResult(
                    messageId = 1L,
                    chatId = 2L,
                    chatTitle = "Dev Group",
                    senderName = "Alice",
                    text = "See attached specs",
                    time = "14:30",
                    dateLabel = "2026-01-15",
                    attachmentSummary = "📄 specs.pdf · 1.2 MB",
                ),
            ),
        )

        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(holder, 0)

        val tvTitle = holder.itemView.findViewById<TextView>(R.id.tv_search_chat_title)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_search_message_time)
        val tvAttachment = holder.itemView.findViewById<TextView>(R.id.tv_search_message_attachment)
        val tvSnippet = holder.itemView.findViewById<TextView>(R.id.tv_search_message_snippet)

        assertEquals("Alice", tvTitle.text.toString())
        assertEquals("2026-01-15 14:30", tvTime.text.toString())
        assertEquals(View.VISIBLE, tvAttachment.visibility)
        assertEquals("📄 specs.pdf · 1.2 MB", tvAttachment.text.toString())
        assertEquals("See attached specs", tvSnippet.text.toString())
        assertTrue(holder.itemView.contentDescription.toString().contains("Alice"))
        assertTrue(holder.itemView.contentDescription.toString().contains("2026-01-15"))
        assertTrue(holder.itemView.contentDescription.toString().contains("specs.pdf"))
    }

    @Test
    fun profileLayoutIncludesSharedMediaHeadingAndAllFiveFocusableControls() {
        val view = LayoutInflater.from(context).inflate(R.layout.view_profile, FrameLayout(context), false)
        val heading = view.findViewById<TextView>(R.id.tv_profile_shared_media_header)
        assertNotNull("Shared Media section header should exist", heading)
        assertEquals("Shared Media", heading.text.toString())

        val mediaIds =
            listOf(
                R.id.btn_profile_media_photos_videos,
                R.id.btn_profile_media_files,
                R.id.btn_profile_media_links,
                R.id.btn_profile_media_music,
                R.id.btn_profile_media_voice,
            )
        for (id in mediaIds) {
            val button = view.findViewById<View>(id)
            assertNotNull("Shared media control $id should exist in view_profile.xml", button)
            assertTrue("Shared media control $id must be focusable", button.isFocusable)
        }
    }
}
