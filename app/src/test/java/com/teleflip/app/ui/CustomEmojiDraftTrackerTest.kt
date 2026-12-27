// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.text.SpannableStringBuilder
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CustomEmojiDraftTrackerTest {
    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun insertCustomEmojiTracksUtf16SurrogatePairAndBuildsEntity() {
        val tracker = CustomEmojiDraftTracker()

        val inserted = tracker.insertCustomEmoji("Hi ", 3, "🔥", 5550001L)
        assertEquals("Hi 🔥", inserted.newText)
        assertEquals(5, inserted.newCursor)

        val entities = tracker.buildEntitiesForTrimmedText(inserted.newText)
        assertEquals(1, entities.size)
        assertEquals(3, entities[0].offset)
        assertEquals(2, entities[0].length)
        val type = entities[0].type as TdApi.TextEntityTypeCustomEmoji
        assertEquals(5550001L, type.customEmojiId)
    }

    @Test
    fun editsBeforeShiftSpanAndOverlappingEditsDropSpan() {
        val tracker = CustomEmojiDraftTracker()

        val inserted = tracker.insertCustomEmoji("Go ", 3, "🎉", 7770002L)
        assertEquals("Go 🎉", inserted.newText)

        // Insert prefix before custom emoji
        val prefixed = "Hey! " + inserted.newText
        tracker.onTextChanged(start = 0, deletedCount = 0, insertedCount = 5, currentText = prefixed)
        val shifted = tracker.buildEntitiesForTrimmedText(prefixed)
        assertEquals(1, shifted.size)
        assertEquals(8, shifted[0].offset)
        assertEquals(2, shifted[0].length)

        // Append after custom emoji
        val appended = prefixed + " now"
        tracker.onTextChanged(start = prefixed.length, deletedCount = 0, insertedCount = 4, currentText = appended)
        val stillTracked = tracker.buildEntitiesForTrimmedText(appended)
        assertEquals(1, stillTracked.size)
        assertEquals(8, stillTracked[0].offset)

        // Delete part of the emoji span
        val edited = appended.removeRange(8, 10)
        tracker.onTextChanged(start = 8, deletedCount = 2, insertedCount = 0, currentText = edited)
        assertTrue(tracker.buildEntitiesForTrimmedText(edited).isEmpty())
    }

    @Test
    fun buildEntitiesAdjustsForLeadingAndTrailingWhitespaceAndSnapshotRestores() {
        val tracker = CustomEmojiDraftTracker()

        val inserted = tracker.insertCustomEmoji("  ", 2, "⭐", 9990003L)
        val rawText = inserted.newText + " ok  "
        val snapshot = tracker.snapshot()

        val entities = tracker.buildEntitiesForTrimmedText(rawText)
        assertEquals(1, entities.size)
        assertEquals(0, entities[0].offset)
        assertEquals("⭐".length, entities[0].length)

        tracker.clear()
        assertTrue(tracker.trackedSpans().isEmpty())

        tracker.restore(snapshot)
        val restoredEntities = tracker.buildEntitiesForTrimmedText(rawText)
        assertEquals(1, restoredEntities.size)
        assertEquals(9990003L, (restoredEntities[0].type as TdApi.TextEntityTypeCustomEmoji).customEmojiId)
    }

    @Test
    fun applyHighlightsMarksTrackedSpansAndReplacesPreviousHighlights() {
        val tracker = CustomEmojiDraftTracker()
        val inserted = tracker.insertCustomEmoji("Yo ", 3, "😎", 123456L)
        val editable = SpannableStringBuilder(inserted.newText)

        tracker.applyHighlights(editable)
        val spans = editable.getSpans(0, editable.length, CustomEmojiHighlightSpan::class.java)
        assertEquals(1, spans.size)
        assertEquals(3, editable.getSpanStart(spans[0]))
        assertEquals(5, editable.getSpanEnd(spans[0]))

        tracker.clear()
        tracker.applyHighlights(editable)
        assertEquals(0, editable.getSpans(0, editable.length, CustomEmojiHighlightSpan::class.java).size)
    }

    @Test
    fun composeFlowCombinesEntitiesAndPreservesDraftOnCustomEmojiSendError() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = TelegramManager.getInstance(app)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        val sentRequests = mutableListOf<TdApi.SendMessage>()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            if (query is TdApi.SendMessage) {
                sentRequests.add(query)
                handler?.onResult(TdApi.Error(400, "PREMIUM_ACCOUNT_REQUIRED"))
            }
            null
        }.`when`(client).send(any(), any())

        val editText = EditText(app)
        val mentionTracker = MentionDraftTracker()
        val customEmojiTracker = CustomEmojiDraftTracker()

        val bob = GroupMember(userId = 202L, name = "Bob", username = "")
        val afterMention = mentionTracker.insertMention("Hi @", 4, bob, MentionTrigger(3, 4, ""))
        val afterEmoji = customEmojiTracker.insertCustomEmoji(afterMention.newText, afterMention.newCursor, "🔥", 88888L)
        editText.setText(afterEmoji.newText)
        editText.setSelection(afterEmoji.newCursor)

        val flow =
            ReplyEditComposeFlow(
                telegramManager = manager,
                notify = { _, _ -> },
                commitInputEngines = {},
                views =
                    object : ReplyEditComposeViews {
                        override fun etComposeInput(): EditText? = editText

                        override fun layoutReplyEditBar(): View? = null

                        override fun tvReplyEditPreview(): TextView? = null

                        override fun layoutSlowModeBanner(): View? = null
                    },
                host =
                    object : ReplyEditComposeHost {
                        override fun activeChat(): ChatModel? = null

                        override fun activeReplyMessage(): MessageModel? = null

                        override fun setActiveReplyMessage(msg: MessageModel?) {}

                        override fun activeEditMessage(): MessageModel? = null

                        override fun setActiveEditMessage(msg: MessageModel?) {}

                        override fun updateComposeSoftkeys(chat: ChatModel) {}

                        override fun cancelDraftSync() {}

                        override fun showFormattingMenu(onInsertTag: (prefix: String, suffix: String) -> Unit) {}

                        override fun showLargePasteOptions(
                            charCount: Int,
                            onSendAsTxt: () -> Unit,
                            onKeepEditing: () -> Unit,
                        ) {}
                    },
                mentionDraftTracker = mentionTracker,
                customEmojiDraftTracker = customEmojiTracker,
            )

        val chat = ChatModel(1001L, "Alice", "Hello", "10:00", 0, ChatType.DIRECT, "A")
        flow.dispatchOutboundMessageWithOptions(chat)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, sentRequests.size)
        val formatted = (sentRequests[0].inputMessageContent as TdApi.InputMessageText).text
        assertEquals(2, formatted.entities.size)
        assertTrue(formatted.entities[0].type is TdApi.TextEntityTypeMentionName)
        assertTrue(formatted.entities[1].type is TdApi.TextEntityTypeCustomEmoji)
        assertEquals(88888L, (formatted.entities[1].type as TdApi.TextEntityTypeCustomEmoji).customEmojiId)

        // Because TDLib returned an error on a message with custom emoji, draft text and tracked custom emoji are preserved.
        assertEquals(afterEmoji.newText, editText.text.toString())
        assertEquals(1, customEmojiTracker.trackedSpans().size)
        assertEquals(88888L, customEmojiTracker.trackedSpans()[0].customEmojiId)
    }
}
