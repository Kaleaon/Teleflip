package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatActionFormatterTest {
    @Test
    fun formatChatActionLabel_mapsAllSupportedSubtypes() {
        assertEquals("typing…", formatChatActionLabel(TdApi.ChatActionTyping()))
        assertEquals("recording voice…", formatChatActionLabel(TdApi.ChatActionRecordingVoiceNote()))
        assertEquals("sending voice…", formatChatActionLabel(TdApi.ChatActionUploadingVoiceNote(25)))
        assertEquals("recording video note…", formatChatActionLabel(TdApi.ChatActionRecordingVideoNote()))
        assertEquals("sending video note…", formatChatActionLabel(TdApi.ChatActionUploadingVideoNote(50)))
        assertEquals("recording video…", formatChatActionLabel(TdApi.ChatActionRecordingVideo()))
        assertEquals("sending video…", formatChatActionLabel(TdApi.ChatActionUploadingVideo(75)))
        assertEquals("sending photo…", formatChatActionLabel(TdApi.ChatActionUploadingPhoto(10)))
        assertEquals("sending file…", formatChatActionLabel(TdApi.ChatActionUploadingDocument(90)))
        assertEquals("choosing sticker…", formatChatActionLabel(TdApi.ChatActionChoosingSticker()))
        assertEquals("choosing location…", formatChatActionLabel(TdApi.ChatActionChoosingLocation()))
        assertEquals("choosing contact…", formatChatActionLabel(TdApi.ChatActionChoosingContact()))
        assertEquals("playing game…", formatChatActionLabel(TdApi.ChatActionStartPlayingGame()))
        assertEquals("watching animation…", formatChatActionLabel(TdApi.ChatActionWatchingAnimations("🔥")))
        assertNull(formatChatActionLabel(TdApi.ChatActionCancel()))
        assertNull(formatChatActionLabel(null))
    }

    @Test
    fun formatActiveChatActions_formatsDirectAndGroupPeers() {
        val alice = ActivePeerAction("u:1", "Alice", "typing…")
        val bob = ActivePeerAction("u:2", "Bob", "typing…")
        val carol = ActivePeerAction("u:3", "Carol", "typing…")
        val bobRecording = ActivePeerAction("u:2", "Bob", "recording voice…")

        assertEquals("", formatActiveChatActions(emptyList(), isGroup = false))
        assertEquals("typing…", formatActiveChatActions(listOf(alice), isGroup = false))
        assertEquals("Alice is typing…", formatActiveChatActions(listOf(alice), isGroup = true))
        assertEquals("Alice, Bob are typing…", formatActiveChatActions(listOf(alice, bob), isGroup = true))
        assertEquals("3 people are typing…", formatActiveChatActions(listOf(alice, bob, carol), isGroup = true))
        assertEquals("2 people are active…", formatActiveChatActions(listOf(alice, bobRecording), isGroup = true))
    }

    @Test
    fun chatActionHelpers_extractSenderKeyAndFilterForumTopics() {
        assertEquals("u:42", chatActionSenderKey(TdApi.MessageSenderUser(42L)))
        assertEquals("c:-1001", chatActionSenderKey(TdApi.MessageSenderChat(-1001L)))
        assertNull(chatActionSenderKey(null))

        assertEquals(77L, chatActionTopicThreadId(TdApi.MessageTopicForum(77)))
        assertEquals(99L, chatActionTopicThreadId(TdApi.MessageTopicThread(99L)))
        assertEquals(0L, chatActionTopicThreadId(null))

        val topicA = ActivePeerAction("u:1", "Alice", "typing…", messageThreadId = 77L)
        val topicB = ActivePeerAction("u:2", "Bob", "recording voice…", messageThreadId = 88L)
        assertEquals(listOf(topicA, topicB), filterActionsForTopic(listOf(topicA, topicB), activeTopicId = 0L))
        assertEquals(listOf(topicA), filterActionsForTopic(listOf(topicA, topicB), activeTopicId = 77L))
        assertEquals(emptyList<ActivePeerAction>(), filterActionsForTopic(listOf(topicA, topicB), activeTopicId = 99L))
    }
}
