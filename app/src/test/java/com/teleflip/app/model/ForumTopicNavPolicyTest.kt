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
    fun sortTopicsOrdersByServerOrderWithinPinGroups() {
        // Slice 527: TdApi.ForumTopic.order descending
        // within each pin group, so an appended or
        // page-merged topic lands in server order.
        // Unknown order (0) sinks below known order
        // but keeps its relative place among unknowns.
        val topics =
            listOf(
                ForumTopicModel(topicId = 2L, name = "B", order = 10L),
                ForumTopicModel(topicId = 3L, name = "C", isPinned = true, order = 5L),
                ForumTopicModel(topicId = 4L, name = "D", order = 30L),
                ForumTopicModel(topicId = 5L, name = "E", isPinned = true, order = 9L),
                ForumTopicModel(topicId = 6L, name = "F"),
                ForumTopicModel(topicId = 7L, name = "G"),
            )
        assertEquals(
            listOf(5L, 3L, 4L, 2L, 6L, 7L),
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
            ForumTopicNavPolicy.topicLabel(topic, activeTopicId = 7L).resolveForTest(),
        )
        assertEquals(
            "💬 2024 (auto-named)",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 9L, name = "2024", isNameImplicit = true),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
        assertEquals(
            "💬 Help (5 unread) (2 unread mentions)",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 10L, name = "Help", unreadCount = 5, unreadMentionCount = 2),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
        assertEquals(
            "💬 Help (1 unread mention)",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 10L, name = "Help", unreadMentionCount = 1),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
        assertEquals(
            "💬 Help (5 unread) (2 unread mentions, 1 unread reaction, 3 unread poll votes)",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(
                    topicId = 10L,
                    name = "Help",
                    unreadCount = 5,
                    unreadMentionCount = 2,
                    unreadReactionCount = 1,
                    unreadPollVoteCount = 3,
                ),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
        assertEquals(
            "💬 Help (1 unread poll vote)",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 10L, name = "Help", unreadPollVoteCount = 1),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
        assertEquals(
            "💬 General",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 1L, name = "General"),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
        assertEquals(
            "💬 Help (draft) (5 unread)",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 10L, name = "Help", unreadCount = 5, hasDraft = true),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
        assertEquals(
            "💬 Help (muted) (5 unread)",
            ForumTopicNavPolicy.topicLabel(
                ForumTopicModel(topicId = 10L, name = "Help", unreadCount = 5, isMuted = true),
                activeTopicId = 7L,
            ).resolveForTest(),
        )
    }

    @Test
    fun mergeTopicPageDedupesAndAppendsInOrder() {
        val existing =
            listOf(
                ForumTopicModel(topicId = 2L, name = "B", unreadCount = 1),
                ForumTopicModel(topicId = 3L, name = "C"),
            )
        val page =
            listOf(
                ForumTopicModel(topicId = 3L, name = "C renamed", unreadCount = 5),
                ForumTopicModel(topicId = 4L, name = "D"),
            )
        val merged = ForumTopicNavPolicy.mergeTopicPage(existing, page)
        assertEquals(listOf(2L, 3L, 4L), merged.map { it.topicId })
        // The fresher page row wins for a topic seen twice.
        assertEquals("C renamed", merged[1].name)
        assertEquals(5, merged[1].unreadCount)
    }

    @Test
    fun hasNextTopicPageNeedsMoreTopicsAndAnOffset() {
        assertTrue(
            ForumTopicNavPolicy.hasNextTopicPage(
                totalCount = 250,
                loadedCount = 100,
                nextOffsetForumTopicId = 42,
            ),
        )
        assertFalse(
            ForumTopicNavPolicy.hasNextTopicPage(
                totalCount = 250,
                loadedCount = 250,
                nextOffsetForumTopicId = 42,
            ),
        )
        // No next offset: stop even if the total looks stale.
        assertFalse(
            ForumTopicNavPolicy.hasNextTopicPage(
                totalCount = 250,
                loadedCount = 100,
                nextOffsetForumTopicId = 0,
            ),
        )
    }

    @Test
    fun applyTopicInfoRenamesKeepingUnreadAndPin() {
        val topics =
            listOf(
                ForumTopicModel(topicId = 7L, name = "Old", unreadCount = 3, isPinned = true),
                ForumTopicModel(topicId = 8L, name = "Other"),
            )
        val updated =
            ForumTopicNavPolicy.applyTopicInfo(
                topics = topics,
                topicId = 7L,
                name = "New",
                isClosed = true,
                isHidden = false,
                isNameImplicit = true,
            )
        assertEquals("New", updated[0].name)
        assertTrue(updated[0].isNameImplicit)
        assertTrue(updated[0].isClosed)
        assertEquals(3, updated[0].unreadCount)
        assertTrue(updated[0].isPinned)
        assertEquals("Other", updated[1].name)
    }

    @Test
    fun applyTopicInfoHidesAndAppendsUnknown() {
        val topics = listOf(ForumTopicModel(topicId = 7L, name = "Gone"))
        val hidden =
            ForumTopicNavPolicy.applyTopicInfo(
                topics = topics,
                topicId = 7L,
                name = "Gone",
                isClosed = false,
                isHidden = true,
            )
        assertTrue(hidden.isEmpty())
        val appended =
            ForumTopicNavPolicy.applyTopicInfo(
                topics = topics,
                topicId = 9L,
                name = "Fresh",
                isClosed = false,
                isHidden = false,
                isNameImplicit = true,
            )
        assertEquals(listOf(7L, 9L), appended.map { it.topicId })
        assertTrue(appended[1].isNameImplicit)
    }

    @Test
    fun applyTopicPinResortsPinnedFirst() {
        val topics =
            listOf(
                ForumTopicModel(topicId = 2L, name = "B"),
                ForumTopicModel(topicId = 3L, name = "C"),
            )
        val pinned = ForumTopicNavPolicy.applyTopicPin(topics, topicId = 3L, isPinned = true)
        assertEquals(listOf(3L, 2L), pinned.map { it.topicId })
        // Unknown topic: no invented blank row.
        val unchanged = ForumTopicNavPolicy.applyTopicPin(topics, topicId = 99L, isPinned = true)
        assertEquals(listOf(2L, 3L), unchanged.map { it.topicId })
        // Slice 520: live draft presence folds in and
        // clears again; omitting it keeps the cached value.
        val drafted = ForumTopicNavPolicy.applyTopicPin(topics, topicId = 2L, isPinned = false, hasDraft = true)
        assertTrue(drafted.first { it.topicId == 2L }.hasDraft)
        val kept = ForumTopicNavPolicy.applyTopicPin(drafted, topicId = 2L, isPinned = true)
        assertTrue(kept.first { it.topicId == 2L }.hasDraft)
        val cleared = ForumTopicNavPolicy.applyTopicPin(drafted, topicId = 2L, isPinned = false, hasDraft = false)
        assertEquals(false, cleared.first { it.topicId == 2L }.hasDraft)
        // Slice 521: live unread mention / reaction /
        // poll-vote counts fold in, clear to zero, and
        // clamp negatives; omitting them keeps cached.
        val counted =
            ForumTopicNavPolicy.applyTopicPin(
                topics,
                topicId = 2L,
                isPinned = false,
                unreadMentionCount = 2,
                unreadReactionCount = 1,
                unreadPollVoteCount = 3,
            )
        val countedTopic = counted.first { it.topicId == 2L }
        assertEquals(2, countedTopic.unreadMentionCount)
        assertEquals(1, countedTopic.unreadReactionCount)
        assertEquals(3, countedTopic.unreadPollVoteCount)
        val keptCounts = ForumTopicNavPolicy.applyTopicPin(counted, topicId = 2L, isPinned = true)
        assertEquals(2, keptCounts.first { it.topicId == 2L }.unreadMentionCount)
        val zeroed =
            ForumTopicNavPolicy.applyTopicPin(
                counted,
                topicId = 2L,
                isPinned = false,
                unreadMentionCount = -1,
                unreadReactionCount = 0,
                unreadPollVoteCount = 0,
            )
        val zeroedTopic = zeroed.first { it.topicId == 2L }
        assertEquals(0, zeroedTopic.unreadMentionCount)
        assertEquals(0, zeroedTopic.unreadReactionCount)
        assertEquals(0, zeroedTopic.unreadPollVoteCount)
    }

    @Test
    fun allTopicsLabelMarksActive() {
        assertEquals("✓ 🧵 All Topics (flattened)", ForumTopicNavPolicy.allTopicsLabel(activeTopicId = 0L))
        assertEquals("🧵 All Topics (flattened)", ForumTopicNavPolicy.allTopicsLabel(activeTopicId = 7L))
    }

    @Test
    fun rememberedTopicKeyIsPerSlotAndChat() {
        assertEquals(
            "pref_forum_last_topic_acct1_-100123",
            ForumTopicRecallPolicy.rememberedTopicKey(slot = 1, chatId = -100123L),
        )
        // Another account slot never shares the remembered topic.
        assertEquals(
            "pref_forum_last_topic_acct2_-100123",
            ForumTopicRecallPolicy.rememberedTopicKey(slot = 2, chatId = -100123L),
        )
    }

    @Test
    fun rememberedTopicRoundTrips() {
        val encoded = ForumTopicRecallPolicy.encodeRememberedTopic(topicId = 7L, name = "Announcements")
        assertEquals(
            ForumTopicRecallPolicy.RememberedTopic(topicId = 7L, name = "Announcements"),
            ForumTopicRecallPolicy.decodeRememberedTopic(encoded),
        )
        // Names may contain the separator; only the first splits.
        val piped = ForumTopicRecallPolicy.encodeRememberedTopic(topicId = 8L, name = "a|b")
        assertEquals("a|b", ForumTopicRecallPolicy.decodeRememberedTopic(piped)?.name)
    }

    @Test
    fun decodeRememberedTopicRejectsUnusableValues() {
        assertEquals(null, ForumTopicRecallPolicy.decodeRememberedTopic(null))
        assertEquals(null, ForumTopicRecallPolicy.decodeRememberedTopic(""))
        assertEquals(null, ForumTopicRecallPolicy.decodeRememberedTopic("no-separator"))
        assertEquals(null, ForumTopicRecallPolicy.decodeRememberedTopic("abc|Name"))
        // The all-topics id is not a remembered topic.
        assertEquals(null, ForumTopicRecallPolicy.decodeRememberedTopic("0|All"))
    }

    @Test
    fun reopenTopicOnlyForForumWithNothingChosen() {
        val remembered = ForumTopicRecallPolicy.RememberedTopic(topicId = 7L, name = "Announcements")
        assertEquals(
            remembered,
            ForumTopicRecallPolicy.reopenTopic(
                isForum = true,
                activeTopicId = 0L,
                hasTargetMessage = false,
                remembered = remembered,
            ),
        )
        // Nothing remembered: topic list (null), as before.
        assertEquals(
            null,
            ForumTopicRecallPolicy.reopenTopic(
                isForum = true,
                activeTopicId = 0L,
                hasTargetMessage = false,
                remembered = null,
            ),
        )
        // A chosen topic, a target message, and non-forum chats
        // never get overridden by the remembered topic.
        assertEquals(
            null,
            ForumTopicRecallPolicy.reopenTopic(
                isForum = true,
                activeTopicId = 9L,
                hasTargetMessage = false,
                remembered = remembered,
            ),
        )
        assertEquals(
            null,
            ForumTopicRecallPolicy.reopenTopic(
                isForum = true,
                activeTopicId = 0L,
                hasTargetMessage = true,
                remembered = remembered,
            ),
        )
        assertEquals(
            null,
            ForumTopicRecallPolicy.reopenTopic(
                isForum = false,
                activeTopicId = 0L,
                hasTargetMessage = false,
                remembered = remembered,
            ),
        )
    }

    @Test
    fun backFromForumConversationReturnsToTopicList() {
        assertEquals(
            ForumTopicRecallPolicy.BackTarget.TOPIC_LIST,
            ForumTopicRecallPolicy.backTarget(isForum = true),
        )
        assertEquals(
            ForumTopicRecallPolicy.BackTarget.CHAT_LIST,
            ForumTopicRecallPolicy.backTarget(isForum = false),
        )
    }

    @Test
    fun pinLabelsNameTheAction() {
        assertEquals("📌 Pin / Unpin a Topic...", ForumTopicRecallPolicy.pinMenuLabel())
        assertEquals(
            "📌 Pin 'General'",
            ForumTopicRecallPolicy.pinToggleLabel(ForumTopicModel(topicId = 1L, name = "General")),
        )
        assertEquals(
            "📌 Unpin 'General'",
            ForumTopicRecallPolicy.pinToggleLabel(
                ForumTopicModel(topicId = 1L, name = "General", isPinned = true),
            ),
        )
    }
}
