// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessageAdapterPlaybackProgressTest {
    private lateinit var context: Context
    private lateinit var adapter: MessageAdapter

    private val voiceMsg =
        MessageModel(
            id = 201L,
            chatId = 1L,
            senderName = "Alice",
            text = "",
            time = "10:02 AM",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.VOICE,
            durationSeconds = 42,
        )

    private val audioMsg =
        MessageModel(
            id = 202L,
            chatId = 1L,
            senderName = "Alice",
            text = "",
            time = "10:03 AM",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = MediaType.AUDIO,
            durationSeconds = 296,
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // The message layout resolves ?attr/tf* colors, which only exist under
        // Theme.TeleFlip; the raw application context resolves DeviceDefault.
        context.setTheme(R.style.Theme_TeleFlip)
        adapter = MessageAdapter()
        adapter.submitList(listOf(voiceMsg, audioMsg))
    }

    private fun bindAt(position: Int = 0): MessageAdapter.MessageViewHolder {
        val parent = FrameLayout(context)
        val viewHolder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(viewHolder, position)
        return viewHolder
    }

    private fun mediaText(holder: MessageAdapter.MessageViewHolder): String {
        return holder.itemView.findViewById<TextView>(R.id.tv_media_indicator).text.toString()
    }

    @Test
    fun playingRowRendersElapsedTotal() {
        adapter.setPlayingMessageId(201L)
        adapter.setPlaybackProgress(201L, 83_000, 296_000)
        val holder = bindAt(0)
        assertEquals("🎤 [Voice Message] ⏸ Playing 1:23 / 4:56 (1.0x)", mediaText(holder))
    }

    @Test
    fun audioRowRendersElapsedTotal() {
        adapter.setPlayingMessageId(202L)
        adapter.setPlaybackProgress(202L, 83_000, 296_000)
        val holder = bindAt(1)
        assertEquals("🎵 [Audio] ⏸ Playing 1:23 / 4:56 (1.0x)", mediaText(holder))
    }

    @Test
    fun pausedRowKeepsElapsedTotal() {
        adapter.setPlayingMessageId(201L)
        adapter.setPlaybackProgress(201L, 83_000, 296_000)
        adapter.setPausedMessageId(201L)
        val holder = bindAt(0)
        assertEquals("🎤 [Voice Message] ⏸ Paused 1:23 / 4:56 (1.0x)", mediaText(holder))
    }

    @Test
    fun clearingPlayingIdClearsProgress() {
        adapter.setPlayingMessageId(201L)
        adapter.setPlaybackProgress(201L, 83_000, 296_000)
        adapter.setPlayingMessageId(null)
        val holder = bindAt(0)
        assertEquals("🎤 [Voice Message] ▶ Play (42s)", mediaText(holder))
    }

    @Test
    fun newPlaybackClearsOldProgress() {
        adapter.setPlayingMessageId(201L)
        adapter.setPlaybackProgress(201L, 83_000, 296_000)
        adapter.setPlayingMessageId(202L)
        val first = bindAt(0)
        assertEquals("🎤 [Voice Message] ▶ Play (42s)", mediaText(first))
        val second = bindAt(1)
        assertEquals("🎵 [Audio] ⏸ Playing (1.0x)", mediaText(second))
    }

    @Test
    fun unknownTotalShowsNoPosition() {
        adapter.setPlayingMessageId(201L)
        adapter.setPlaybackProgress(201L, 83_000, 0)
        val holder = bindAt(0)
        assertEquals("🎤 [Voice Message] ⏸ Playing (1.0x)", mediaText(holder))
    }

    @Test
    fun progressPayloadUpdatesOnlyMediaText() {
        adapter.setPlayingMessageId(201L)
        val holder = bindAt(0)
        assertEquals("🎤 [Voice Message] ⏸ Playing (1.0x)", mediaText(holder))

        adapter.setPlaybackProgress(201L, 83_000, 296_000)
        adapter.onBindViewHolder(holder, 0, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        assertEquals("🎤 [Voice Message] ⏸ Playing 1:23 / 4:56 (1.0x)", mediaText(holder))
    }

    @Test
    fun fullBindInvokesTranslationResolverOncePerRow() {
        var resolverCalls = 0
        val textMsg =
            MessageModel(
                id = 203L,
                chatId = 1L,
                senderName = "Alice",
                text = "Hola",
                time = "10:04 AM",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.NONE,
            )
        adapter = MessageAdapter()
        adapter.translationResolver = {
            resolverCalls++
            "Hello" to "en"
        }
        adapter.submitList(listOf(textMsg))

        val holder = bindAt(0)
        assertEquals(1, resolverCalls)
        assertEquals("Hello", holder.itemView.findViewById<TextView>(R.id.tv_message_text).text.toString())
    }

    @Test
    fun playbackPayloadSkipsTranslationResolverForVoiceAndCaptionlessAudio() {
        var resolverCalls = 0
        val captionedAudioMsg =
            audioMsg.copy(
                id = 204L,
                mediaCaption = "Cancion",
            )
        adapter = MessageAdapter()
        adapter.translationResolver = {
            resolverCalls++
            "Song" to "en"
        }
        adapter.submitList(listOf(voiceMsg, audioMsg, captionedAudioMsg))

        val voiceHolder = bindAt(0)
        val audioHolder = bindAt(1)
        val captionedHolder = bindAt(2)
        resolverCalls = 0

        adapter.setPlayingMessageId(201L)
        adapter.setPlaybackProgress(201L, 12_000, 42_000)
        adapter.onBindViewHolder(voiceHolder, 0, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        assertEquals(0, resolverCalls)

        adapter.setPlayingMessageId(202L)
        adapter.setPlaybackProgress(202L, 12_000, 296_000)
        adapter.onBindViewHolder(audioHolder, 1, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        assertEquals(0, resolverCalls)

        adapter.setPlayingMessageId(204L)
        adapter.setPlaybackProgress(204L, 12_000, 296_000)
        adapter.onBindViewHolder(captionedHolder, 2, mutableListOf(MessageAdapter.PAYLOAD_PLAYBACK_STATE))
        assertEquals(1, resolverCalls)
        assertTrue(mediaText(captionedHolder).contains("Song"))
    }
}
