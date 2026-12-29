package com.teleflip.app.ui

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.resolveForTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class MessageAdapterTest {
    private lateinit var context: Context
    private lateinit var adapter: MessageAdapter
    private lateinit var mockObserver: RecyclerView.AdapterDataObserver

    private val msg1Text =
        MessageModel(
            id = 101L,
            chatId = 1L,
            senderName = "Alice",
            text = "Hello world",
            time = "10:00 AM",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.NONE,
        )

    private val msg2Voice =
        MessageModel(
            id = 102L,
            chatId = 1L,
            senderName = "Bob",
            text = "",
            time = "10:01 AM",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.VOICE,
            durationSeconds = 15,
        )

    private val msg3Photo =
        MessageModel(
            id = 103L,
            chatId = 1L,
            senderName = "Alice",
            text = "Photo caption",
            time = "10:02 AM",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.PHOTO,
        )

    private val msg4Voice =
        MessageModel(
            id = 104L,
            chatId = 1L,
            senderName = "Bob",
            text = "",
            time = "10:03 AM",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.VOICE,
            durationSeconds = 30,
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // The message layout resolves ?attr/tf* colors, which only exist under
        // Theme.TeleFlip; the raw application context resolves DeviceDefault.
        context.setTheme(R.style.Theme_TeleFlip)
        adapter = MessageAdapter()
        mockObserver = mock(RecyclerView.AdapterDataObserver::class.java)
        adapter.registerAdapterDataObserver(mockObserver)
        adapter.submitList(listOf(msg1Text, msg2Voice, msg3Photo, msg4Voice))
        clearInvocations(mockObserver)
    }

    @Test
    fun testPayloadPlaybackStateConstant() {
        assertEquals("PAYLOAD_PLAYBACK_STATE", MessageAdapter.PAYLOAD_PLAYBACK_STATE)
    }

    @Test
    fun testSetPlayingMessageIdNotifiesOnlyAffectedPosition() {
        // Start playing msg2Voice (position 1)
        adapter.setPlayingMessageId(102L)

        verify(mockObserver).onItemRangeChanged(eq(1), eq(1), eq(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        verifyNoMoreInteractions(mockObserver)

        clearInvocations(mockObserver)

        // Switch playback from msg2Voice (position 1) to msg4Voice (position 3)
        adapter.setPlayingMessageId(104L)

        verify(mockObserver).onItemRangeChanged(eq(1), eq(1), eq(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        verify(mockObserver).onItemRangeChanged(eq(3), eq(1), eq(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        verifyNoMoreInteractions(mockObserver)

        clearInvocations(mockObserver)

        // Stop playback
        adapter.setPlayingMessageId(null)

        verify(mockObserver).onItemRangeChanged(eq(3), eq(1), eq(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        verifyNoMoreInteractions(mockObserver)
    }

    @Test
    fun testSetPlaybackSpeedNotifiesOnlyActivePlayingPosition() {
        // When no message is playing, speed change should not notify any item
        adapter.setPlaybackSpeed(1.5f)
        verifyNoInteractions(mockObserver)

        // Start playing msg2Voice (position 1)
        adapter.setPlayingMessageId(102L, 1.0f)
        clearInvocations(mockObserver)

        // Change speed while msg2Voice is active
        adapter.setPlaybackSpeed(1.5f)

        verify(mockObserver).onItemRangeChanged(eq(1), eq(1), eq(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        verifyNoMoreInteractions(mockObserver)
    }

    @Test
    fun testOnBindViewHolderPartialRebindUpdatesOnlyMediaIndicator() {
        val parent = FrameLayout(context)
        val viewHolder = adapter.onCreateViewHolder(parent, 0)

        // Initial full bind for msg2Voice (position 1)
        adapter.onBindViewHolder(viewHolder, 1)

        val tvMedia = viewHolder.itemView.findViewById<TextView>(R.id.tv_media_indicator)
        assertNotNull(tvMedia)
        assertEquals("🎤 [Voice Message] ▶ Play (15s)", tvMedia.text.toString())

        // Set playing message ID and run partial rebind via onBindViewHolder with payload
        adapter.setPlayingMessageId(102L, 1.5f)
        adapter.onBindViewHolder(viewHolder, 1, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))

        assertEquals("🎤 [Voice Message] ⏸ Playing (1.5x)", tvMedia.text.toString())

        // Verify 1.25x formats as 1.25x rather than rounding to 1.3x
        adapter.setPlaybackSpeed(1.25f)
        adapter.onBindViewHolder(viewHolder, 1, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))

        assertEquals("🎤 [Voice Message] ⏸ Playing (1.25x)", tvMedia.text.toString())
    }

    @Test
    fun testNonVoiceMessagePartialRebindIsIgnored() {
        val parent = FrameLayout(context)
        val viewHolder = adapter.onCreateViewHolder(parent, 0)

        // Full bind for msg1Text (position 0)
        adapter.onBindViewHolder(viewHolder, 0)

        val tvText = viewHolder.itemView.findViewById<TextView>(R.id.tv_message_text)
        assertEquals("Hello world", tvText.text.toString())

        // Partial rebind on non-voice message
        adapter.onBindViewHolder(viewHolder, 0, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))

        // Text remains unaffected
        assertEquals("Hello world", tvText.text.toString())
    }

    @Test
    fun testMediaCaptionRenderingAndEditedBadge() {
        val parent = FrameLayout(context)

        val photoMsg =
            MessageModel(
                id = 201L,
                chatId = 1L,
                senderName = "You",
                text = "📷 [Photo] Updated photo caption",
                time = "10:10 AM",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Updated photo caption",
                isEdited = true,
            )
        val viewHolderPhoto = adapter.onCreateViewHolder(parent, 0)
        adapter.submitList(listOf(photoMsg)) {
            adapter.onBindViewHolder(viewHolderPhoto, 0)

            val tvMediaPhoto = viewHolderPhoto.itemView.findViewById<TextView>(R.id.tv_media_indicator)
            val tvTimePhoto = viewHolderPhoto.itemView.findViewById<TextView>(R.id.tv_message_time)
            assertEquals("📷 Updated photo caption", tvMediaPhoto.text.toString())
            assertEquals("edited 10:10 AM", tvTimePhoto.text.toString())
        }

        val videoMsg =
            MessageModel(
                id = 202L,
                chatId = 1L,
                senderName = "You",
                text = "📹 [Video]",
                time = "10:11 AM",
                isOutbound = true,
                status = MessageStatus.SENT,
                mediaType = MediaType.VIDEO,
                mediaCaption = "Sunset clip",
                durationSeconds = 12,
                isEdited = true,
            )
        val viewHolderVideo = adapter.onCreateViewHolder(parent, 0)
        adapter.submitList(listOf(videoMsg)) {
            adapter.onBindViewHolder(viewHolderVideo, 0)

            val tvMediaVideo = viewHolderVideo.itemView.findViewById<TextView>(R.id.tv_media_indicator)
            assertEquals("📹 [Video (12s)] Sunset clip", tvMediaVideo.text.toString())
        }
    }

    @Test
    fun testQuotePreviewClickTriggersCallback() {
        var clickedQuoteId: Long? = null
        val customAdapter = MessageAdapter(onQuoteClick = { clickedQuoteId = it })
        val parent = FrameLayout(context)
        val viewHolder = customAdapter.onCreateViewHolder(parent, 0)

        val msgWithReply = msg1Text.copy(id = 105L, replyToMessageId = 101L, replyToPreview = "Quoted text")
        customAdapter.submitList(listOf(msgWithReply))
        customAdapter.onBindViewHolder(viewHolder, 0)

        val tvQuote = viewHolder.itemView.findViewById<TextView>(R.id.tv_reply_quote)
        assertNotNull(tvQuote)
        assertEquals(android.view.View.VISIBLE, tvQuote.visibility)
        assertEquals(true, tvQuote.isFocusable)
        assertEquals(true, tvQuote.isClickable)

        tvQuote.performClick()
        assertEquals(101L, clickedQuoteId)
    }

    @Test
    fun testTranscribeButtonIsFocusable() {
        val parent = FrameLayout(context)
        val viewHolder = adapter.onCreateViewHolder(parent, 0)

        adapter.onBindViewHolder(viewHolder, 1) // msg2Voice

        val btnTranscribe = viewHolder.itemView.findViewById<TextView>(R.id.btn_transcribe)
        assertNotNull(btnTranscribe)
        assertEquals(android.view.View.VISIBLE, btnTranscribe.visibility)
        assertEquals(true, btnTranscribe.isFocusable)
    }

    @Test
    fun testReplyQuoteAndReactionsCallbacksAndFocusability() {
        val clickedQuoteIds = mutableListOf<Long>()
        var reactionsClickedMsg: MessageModel? = null

        val customAdapter =
            MessageAdapter(
                onQuoteClick = { clickedQuoteIds.add(it) },
                onReactionsClick = { reactionsClickedMsg = it },
            )

        val msgWithReplyAndReactions =
            MessageModel(
                id = 201L,
                chatId = 1L,
                senderName = "Alice",
                text = "Replying with reactions",
                time = "11:00 AM",
                isOutbound = false,
                replyToMessageId = 101L,
                replyToPreview = "Original quote",
                reactions =
                    listOf(
                        MessageReactionSummary("👍", totalCount = 2, isChosen = true),
                        MessageReactionSummary("❤️", totalCount = 1, isChosen = false),
                    ),
            )

        customAdapter.submitList(listOf(msgWithReplyAndReactions))

        val parent = FrameLayout(context)
        val viewHolder = customAdapter.onCreateViewHolder(parent, 0)
        customAdapter.onBindViewHolder(viewHolder, 0)

        val tvReplyQuote = viewHolder.itemView.findViewById<TextView>(R.id.tv_reply_quote)
        val tvReactions = viewHolder.itemView.findViewById<TextView>(R.id.tv_reactions)

        assertNotNull(tvReplyQuote)
        assertNotNull(tvReactions)

        assertEquals(android.view.View.VISIBLE, tvReplyQuote.visibility)
        assertEquals(android.view.View.VISIBLE, tvReactions.visibility)

        org.junit.Assert.assertTrue("tv_reply_quote should be focusable", tvReplyQuote.isFocusable)
        org.junit.Assert.assertTrue("tv_reply_quote should be clickable", tvReplyQuote.isClickable)
        org.junit.Assert.assertTrue("tv_reactions should be focusable", tvReactions.isFocusable)
        org.junit.Assert.assertTrue("tv_reactions should be clickable", tvReactions.isClickable)

        assertEquals("Quoted reply: Original quote", tvReplyQuote.contentDescription.toString())
        assertEquals("Reactions: 👍 2 (chosen), ❤️ 1", tvReactions.contentDescription.toString())

        tvReplyQuote.performClick()
        assertEquals(listOf(101L), clickedQuoteIds)

        tvReactions.performClick()
        assertEquals(201L, reactionsClickedMsg?.id)
    }

    @Test
    fun testInlineControlFocusCallbackAndTranscribeRecyclingCleanup() {
        val focusedEvents = mutableListOf<Pair<Long, Int>>()
        val customAdapter =
            MessageAdapter(
                onInlineControlFocused = { msg, viewId ->
                    focusedEvents.add(msg.id to viewId)
                },
            )

        val voiceMsgWithControls =
            MessageModel(
                id = 301L,
                chatId = 1L,
                senderName = "Alice",
                text = "🎤 [Voice Note]",
                time = "11:05 AM",
                isOutbound = false,
                mediaType = MediaType.VOICE,
                durationSeconds = 4,
                replyToMessageId = 101L,
                replyToPreview = "Quoted text",
                reactions = listOf(MessageReactionSummary("👍", totalCount = 1, isChosen = false)),
            )

        val parent = FrameLayout(context)
        val viewHolder = customAdapter.onCreateViewHolder(parent, 0)
        customAdapter.submitList(listOf(voiceMsgWithControls, msg1Text))
        customAdapter.onBindViewHolder(viewHolder, 0)

        val tvReplyQuote = viewHolder.itemView.findViewById<TextView>(R.id.tv_reply_quote)
        val btnTranscribe = viewHolder.itemView.findViewById<TextView>(R.id.btn_transcribe)
        val tvReactions = viewHolder.itemView.findViewById<TextView>(R.id.tv_reactions)

        tvReplyQuote.onFocusChangeListener?.onFocusChange(tvReplyQuote, true)
        btnTranscribe.onFocusChangeListener?.onFocusChange(btnTranscribe, true)
        tvReactions.onFocusChangeListener?.onFocusChange(tvReactions, true)

        assertEquals(
            listOf(
                301L to R.id.tv_reply_quote,
                301L to R.id.btn_transcribe,
                301L to R.id.tv_reactions,
            ),
            focusedEvents,
        )

        // Recycle the same ViewHolder for a plain non-voice message
        customAdapter.onBindViewHolder(viewHolder, 1)

        assertEquals(android.view.View.GONE, btnTranscribe.visibility)
        assertEquals(false, btnTranscribe.isFocusable)
        assertEquals(false, btnTranscribe.isFocusableInTouchMode)
        assertEquals(false, btnTranscribe.isClickable)
        assertEquals(false, btnTranscribe.hasOnClickListeners())
        assertEquals(null, btnTranscribe.onFocusChangeListener)
        assertEquals(null, tvReplyQuote.onFocusChangeListener)
        assertEquals(null, tvReactions.onFocusChangeListener)
    }

    @Test
    fun testOnBindViewHolderReusesMemoizedFormattedTextAndInvalidatesOnEdit() {
        val freshAdapter = MessageAdapter()
        val formattedMsg =
            MessageModel(
                id = 301L,
                chatId = 1L,
                senderName = "Alice",
                text = "Hello bold world",
                time = "11:05 AM",
                isOutbound = false,
                formatting = listOf(MessageFormatting(offset = 6, length = 4, kind = "bold")),
            )
        val parent = FrameLayout(context)
        val viewHolder = freshAdapter.onCreateViewHolder(parent, 0)

        freshAdapter.submitList(listOf(formattedMsg))
        freshAdapter.onBindViewHolder(viewHolder, 0)

        val firstCached = formattedMsg.formattedText
        assertNotNull(firstCached)
        val tvText = viewHolder.itemView.findViewById<TextView>(R.id.tv_message_text)
        assertEquals("Hello bold world", tvText.text.toString())

        // Re-binding the same message (as during RecyclerView scroll) reuses the memoized CharSequence.
        freshAdapter.onBindViewHolder(viewHolder, 0)
        assertSame(firstCached, formattedMsg.formattedText)

        // Editing the message via copy invalidates the cache and renders the updated body.
        val editedMsg =
            formattedMsg.copy(
                text = "Edited italic body",
                formatting = listOf(MessageFormatting(offset = 7, length = 6, kind = "italic")),
                isEdited = true,
            )
        freshAdapter.submitList(emptyList())
        freshAdapter.submitList(listOf(editedMsg))
        freshAdapter.onBindViewHolder(viewHolder, 0)

        assertNotNull(editedMsg.formattedText)
        assertNotSame(firstCached, editedMsg.formattedText)
        assertEquals("Edited italic body", tvText.text.toString())
    }

    @Test
    fun testSpoilerMediaMaskedUntilRevealedAndRecycledCleanly() {
        val spoilerAdapter = MessageAdapter()
        val observer = mock(RecyclerView.AdapterDataObserver::class.java)
        spoilerAdapter.registerAdapterDataObserver(observer)

        val spoilerPhoto =
            MessageModel(
                id = 401L,
                chatId = 1L,
                senderName = "Alice",
                text = "",
                time = "11:10 AM",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = "/tmp/nonexistent-spoiler.jpg",
                hasSpoiler = true,
            )
        val outboundSpoilerVideo =
            MessageModel(
                id = 402L,
                chatId = 1L,
                senderName = "You",
                text = "",
                time = "11:11 AM",
                isOutbound = true,
                mediaType = MediaType.VIDEO,
                durationSeconds = 12,
                hasSpoiler = true,
            )
        val plainText =
            MessageModel(
                id = 403L,
                chatId = 1L,
                senderName = "Bob",
                text = "Plain text",
                time = "11:12 AM",
                isOutbound = false,
            )

        spoilerAdapter.submitList(listOf(spoilerPhoto, outboundSpoilerVideo, plainText))
        clearInvocations(observer)

        val parent = FrameLayout(context)
        val viewHolder = spoilerAdapter.onCreateViewHolder(parent, 0)
        val tvMedia = viewHolder.itemView.findViewById<TextView>(R.id.tv_media_indicator)
        val ivPhoto = viewHolder.itemView.findViewById<ImageView>(R.id.iv_message_photo)

        // Unrevealed spoiler photo shows static mask and spoiler label
        spoilerAdapter.onBindViewHolder(viewHolder, 0)
        assertFalse(spoilerAdapter.isMediaSpoilerRevealed(401L))
        assertEquals("🙈 [Spoiler Photo • Press OK to Reveal]", tvMedia.text.toString())
        assertEquals(View.VISIBLE, ivPhoto.visibility)
        assertEquals("Spoiler photo, press OK to reveal", ivPhoto.contentDescription)

        // Reveal notifies position 0 and unmasks on rebind
        spoilerAdapter.revealMediaSpoiler(401L)
        assertTrue(spoilerAdapter.isMediaSpoilerRevealed(401L))
        verify(observer).onItemRangeChanged(eq(0), eq(1), eq(null))

        spoilerAdapter.onBindViewHolder(viewHolder, 0)
        assertEquals("📷 [Photo • OK to Zoom]", tvMedia.text.toString())

        // Outbound spoiler video stays masked until revealed
        spoilerAdapter.onBindViewHolder(viewHolder, 1)
        assertEquals("🙈 [Spoiler Video (12s) • Press OK to Reveal]", tvMedia.text.toString())
        assertEquals(View.VISIBLE, ivPhoto.visibility)

        spoilerAdapter.revealMediaSpoiler(402L)
        spoilerAdapter.onBindViewHolder(viewHolder, 1)
        assertEquals("📹 [Video (12s)] ▶ Press OK to Play", tvMedia.text.toString())
        assertEquals(View.GONE, ivPhoto.visibility)

        // Recycling from a masked spoiler row to plain text clears ivPhoto cleanly
        spoilerAdapter.onBindViewHolder(viewHolder, 2)
        assertEquals(View.GONE, ivPhoto.visibility)
        assertNull(ivPhoto.drawable)
    }

    @Test
    fun testMetaLineFormattingAndContentDescriptionOutput() {
        // Plain message skips prefix/suffix concatenation and returns time directly
        assertSame(msg1Text.time, formatMessageMetaLine(context, msg1Text))
        assertEquals("", metaLineSuffixes(context, msg1Text))
        assertNull(metaContentDescription(context, msg1Text))

        val rich =
            msg1Text.copy(
                isPinned = true,
                isEdited = true,
                viewCount = 12,
            ).withSecondaryMetadata {
                it.copy(
                    viaBotUsername = "gif",
                    containsUnreadMention = true,
                    canBeSaved = false,
                    isEphemeral = true,
                )
            }
        assertEquals("📌 edited 10:00 AM 👁️ 12 · via @gif · @ mention · protected · only visible to you", formatMessageMetaLine(context, rich))
        assertEquals(
            listOfNotNull(
                com.teleflip.app.model.ViewCountLabel.contentDescription(rich.viewCount, rich.forwardCount, rich.replyCount).resolveForTest(),
                com.teleflip.app.model.ViaBotLabel.contentDescription(rich.viaBotUsername).resolveForTest(),
                com.teleflip.app.model.BooleanMetadataLabel.UNREAD_MENTION.contentDescription(rich.containsUnreadMention).resolveForTest(),
                com.teleflip.app.model.ProtectedContentLabel.contentDescription(rich.canBeSaved).resolveForTest(),
                com.teleflip.app.model.BooleanMetadataLabel.EPHEMERAL.contentDescription(rich.isEphemeral).resolveForTest(),
            ).joinToString(", "),
            metaContentDescription(context, rich),
        )
    }

    @Test
    fun testMessageListenersDispatchAfterRecyclingAndNotAfterOnViewRecycled() {
        val focusedIds = mutableListOf<Long>()
        val clickedIds = mutableListOf<Long>()
        val customAdapter =
            MessageAdapter(
                onMessageFocused = { focusedIds.add(it.id) },
                onMessageAction = { clickedIds.add(it.id) },
            )
        customAdapter.submitList(listOf(msg1Text, msg2Voice))

        val parent = FrameLayout(context)
        val holder = customAdapter.onCreateViewHolder(parent, 0)

        customAdapter.onBindViewHolder(holder, 0)
        holder.itemView.onFocusChangeListener?.onFocusChange(holder.itemView, true)
        holder.itemView.performClick()

        // Rebind same holder to msg2Voice (recycling)
        customAdapter.onBindViewHolder(holder, 1)
        holder.itemView.onFocusChangeListener?.onFocusChange(holder.itemView, true)
        holder.itemView.performClick()

        assertEquals(listOf(101L, 102L), focusedIds)
        assertEquals(listOf(101L, 102L), clickedIds)

        // After onViewRecycled, stale message must never dispatch
        customAdapter.onViewRecycled(holder)
        holder.itemView.onFocusChangeListener?.onFocusChange(holder.itemView, true)
        holder.itemView.performClick()

        assertEquals(listOf(101L, 102L), focusedIds)
        assertEquals(listOf(101L, 102L), clickedIds)
    }

    @Test
    fun testDateContextCacheReusesSameDayAndRefreshesAcrossMidnightDstTimezoneAndLocale() {
        var currentZone = ZoneId.of("America/Chicago")
        var currentLocale = Locale.US
        var nowMillis = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, currentZone).toInstant().toEpochMilli()

        val cache =
            DateContextCache(
                nowMillisProvider = { nowMillis },
                zoneProvider = { currentZone },
                localeProvider = { currentLocale },
            )

        val first = cache.current()
        assertEquals(LocalDate.of(2026, 3, 8), first.today)

        // Later on same DST spring-forward day (23-hour day): exact same cached snapshot reused
        nowMillis = ZonedDateTime.of(2026, 3, 8, 23, 59, 59, 0, currentZone).toInstant().toEpochMilli()
        val sameDay = cache.current()
        assertSame(first, sameDay)

        // Midnight rollover after 23-hour DST day refreshes cached today
        nowMillis = ZonedDateTime.of(2026, 3, 9, 0, 0, 0, 0, currentZone).toInstant().toEpochMilli()
        val afterMidnight = cache.current()
        assertNotSame(first, afterMidnight)
        assertEquals(LocalDate.of(2026, 3, 9), afterMidnight.today)

        // Timezone shift refreshes snapshot and recomputes calendar day
        nowMillis = ZonedDateTime.of(2026, 3, 9, 20, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        currentZone = ZoneId.of("Asia/Tokyo")
        val afterZoneShift = cache.current()
        assertEquals(LocalDate.of(2026, 3, 10), afterZoneShift.today)
        assertEquals(ZoneId.of("Asia/Tokyo"), afterZoneShift.zone)

        // Locale change refreshes snapshot
        currentLocale = Locale.FRANCE
        val afterLocaleShift = cache.current()
        assertNotSame(afterZoneShift, afterLocaleShift)
        assertEquals(Locale.FRANCE, afterLocaleShift.locale)
    }
}
