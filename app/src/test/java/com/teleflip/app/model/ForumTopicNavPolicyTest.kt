// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumTopicNavPolicyTest {
    @Test
    fun forumWithNoTopicChosenOpensTopicList() {
        assertEquals(
            ForumTopicNavPolicy.Entry.TOPIC_LIST,
            ForumTopicNavPolicy.entryFor(isForum = true, activeTopicId = 0L, hasTargetMessage = false),
        )
    }

    @Test
    fun forumWithChosenTopicOpensConversation() {
        assertEquals(
            ForumTopicNavPolicy.Entry.CONVERSATION,
            ForumTopicNavPolicy.entryFor(isForum = true, activeTopicId = 7L, hasTargetMessage = false),
        )
    }

    @Test
    fun targetMessageBypassesTopicList() {
        assertEquals(
            ForumTopicNavPolicy.Entry.CONVERSATION,
            ForumTopicNavPolicy.entryFor(isForum = true, activeTopicId = 0L, hasTargetMessage = true),
        )
    }

    @Test
    fun nonForumAlwaysOpensConversation() {
        assertEquals(
            ForumTopicNavPolicy.Entry.CONVERSATION,
            ForumTopicNavPolicy.entryFor(isForum = false, activeTopicId = 0L, hasTargetMessage = false),
        )
    }

    @Test
    fun belongsToTopicFiltersExactly() {
        assertTrue(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 7L, activeTopicId = 7L))
        assertFalse(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 8L, activeTopicId = 7L))
        // Topic-less service messages no longer leak into every topic.
        assertFalse(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 0L, activeTopicId = 7L))
    }

    @Test
    fun generalTopicKeepsTopicLessMessages() {
        assertTrue(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 0L, activeTopicId = 1L))
        assertTrue(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 1L, activeTopicId = 1L))
        assertFalse(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 2L, activeTopicId = 1L))
    }

    @Test
    fun allTopicsShowsEverything() {
        assertTrue(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 0L, activeTopicId = 0L))
        assertTrue(ForumTopicNavPolicy.belongsToTopic(messageThreadId = 9L, activeTopicId = 0L))
    }

    @Test
    fun historyTopicIdScopesChosenForumTopicOnly() {
        assertEquals(7L, ForumTopicNavPolicy.historyTopicId(isForum = true, activeTopicId = 7L))
        assertEquals(1L, ForumTopicNavPolicy.historyTopicId(isForum = true, activeTopicId = 1L))
        // All-topics / no topic chosen: whole-chat history.
        assertEquals(0L, ForumTopicNavPolicy.historyTopicId(isForum = true, activeTopicId = 0L))
        // A stale topic id on a non-forum chat never scopes history.
        assertEquals(0L, ForumTopicNavPolicy.historyTopicId(isForum = false, activeTopicId = 7L))
    }

    @Test
    fun sortTopicsPutsPinnedFirstKeepingServerOrder() {
        val topics =
            listOf(
                ForumTopicModel(topicId = 2L, name = "B"),
                ForumTopicModel(topicId = 3L, name = "C", isPinned = true),
                ForumTopicModel(topicId = 4L, name = "D"),
                ForumTopicModel(topicId = 5L, name = "E", isPinned = true),
            )
        assertEquals(
            listOf(3L, 5L, 2L, 4L),
            ForumTopicNavPolicy.sortTopics(topics).map { it.topicId },
        )
    }

    @Test
    fun topicLabelShowsUnreadClosedPinnedAndActive() {
        val topic =
            ForumTopicModel(
                topicId = 7L,
                name = "Announcements",
                unreadCount = 3,
                isClosed = true,
                isPinned = true,
            )
        assertEquals(
            "✓ 📌 💬 Announcements (3 unread) 🔒",
            ForumTopicNavPolicy.topicLabel(topic, activeTopicId = 7L),
        )
        assertEquals(
            "💬 General",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 1L, name = "General"),
                activeTopicId = 7L,
            ),
        )
    }

    @Test
    fun allTopicsLabelMarksActive() {
        assertEquals("✓ 🧵 All Topics (flattened)", ForumTopicNavPolicy.allTopicsLabel(activeTopicId = 0L))
        assertEquals("🧵 All Topics (flattened)", ForumTopicNavPolicy.allTopicsLabel(activeTopicId = 7L))
    }
}
