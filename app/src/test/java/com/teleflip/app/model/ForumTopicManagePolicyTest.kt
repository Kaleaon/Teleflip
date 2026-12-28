// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.model.ForumTopicManagePolicy.ChatRights
import com.teleflip.app.model.ForumTopicManagePolicy.TopicAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumTopicManagePolicyTest {
    private val regularTopic = ForumTopicModel(topicId = 42L, name = "Bug Reports")
    private val ownTopic = ForumTopicModel(topicId = 43L, name = "My Thread", isOutgoing = true)
    private val generalByFlag = ForumTopicModel(topicId = 5L, name = "General", isGeneral = true)
    private val generalById = ForumTopicModel(topicId = 1L, name = "General")

    @Test
    fun adminWithAllRightsGetsAllFourActionsOnRegularTopic() {
        val rights = ChatRights(canManageTopics = true, canDeleteMessages = true)
        assertEquals(
            listOf(
                TopicAction.RENAME,
                TopicAction.TOGGLE_CLOSED,
                TopicAction.TOGGLE_PIN,
                TopicAction.DELETE,
            ),
            ForumTopicManagePolicy.eligibleActions(regularTopic, rights),
        )
    }

    @Test
    fun adminWithoutDeleteRightsCannotDeleteOthersTopic() {
        val rights = ChatRights(canManageTopics = true, canDeleteMessages = false)
        assertEquals(
            listOf(
                TopicAction.RENAME,
                TopicAction.TOGGLE_CLOSED,
                TopicAction.TOGGLE_PIN,
            ),
            ForumTopicManagePolicy.eligibleActions(regularTopic, rights),
        )
        assertTrue(rights.canDelete(ownTopic))
    }

    @Test
    fun adminWithOnlyDeleteRightsGetsOnlyDeleteOnNonGeneralTopic() {
        val rights = ChatRights(canManageTopics = false, canDeleteMessages = true)
        assertEquals(
            listOf(TopicAction.DELETE),
            ForumTopicManagePolicy.eligibleActions(regularTopic, rights),
        )
        assertEquals(
            emptyList<TopicAction>(),
            ForumTopicManagePolicy.eligibleActions(generalById, rights),
        )
    }

    @Test
    fun topicCreatorGetsRenameCloseAndDeleteButNotPin() {
        val rights = ChatRights(canManageTopics = false, canDeleteMessages = false)
        assertEquals(
            listOf(
                TopicAction.RENAME,
                TopicAction.TOGGLE_CLOSED,
                TopicAction.DELETE,
            ),
            ForumTopicManagePolicy.eligibleActions(ownTopic, rights),
        )
    }

    @Test
    fun nonAdminNonCreatorGetsNoActions() {
        val rights = ChatRights(canManageTopics = false, canDeleteMessages = false)
        assertEquals(
            emptyList<TopicAction>(),
            ForumTopicManagePolicy.eligibleActions(regularTopic, rights),
        )
    }

    @Test
    fun unknownRightsStayNonBlockingForTdlibToJudge() {
        val unknown = ChatRights(canManageTopics = null, canDeleteMessages = null)
        assertEquals(
            listOf(
                TopicAction.RENAME,
                TopicAction.TOGGLE_CLOSED,
                TopicAction.TOGGLE_PIN,
                TopicAction.DELETE,
            ),
            ForumTopicManagePolicy.eligibleActions(regularTopic, unknown),
        )
    }

    @Test
    fun generalTopicNeverOffersDeleteEvenForAdminOrUnknownRights() {
        val admin = ChatRights(canManageTopics = true, canDeleteMessages = true)
        val unknown = ChatRights(canManageTopics = null, canDeleteMessages = null)
        val expected =
            listOf(
                TopicAction.RENAME,
                TopicAction.TOGGLE_CLOSED,
                TopicAction.TOGGLE_PIN,
            )

        assertFalse(admin.canDelete(generalByFlag))
        assertFalse(admin.canDelete(generalById))
        assertFalse(admin.canDelete(generalByFlag.copy(isOutgoing = true)))
        assertEquals(expected, ForumTopicManagePolicy.eligibleActions(generalByFlag, admin))
        assertEquals(expected, ForumTopicManagePolicy.eligibleActions(generalById, unknown))
    }

    @Test
    fun pollVoteClearOfferedOnlyWithUnreadVotesAndNeedsNoRights() {
        // Slice 567: personal unread clear, so a
        // non-admin non-creator still gets it, and
        // only while votes are actually unread.
        val noRights = ChatRights(canManageTopics = false, canDeleteMessages = false)
        val withVotes = regularTopic.copy(unreadPollVoteCount = 3)
        assertEquals(
            listOf(TopicAction.MARK_POLL_VOTES_READ),
            ForumTopicManagePolicy.eligibleActions(withVotes, noRights),
        )
        assertEquals(
            emptyList<TopicAction>(),
            ForumTopicManagePolicy.eligibleActions(regularTopic, noRights),
        )
        val admin = ChatRights(canManageTopics = true, canDeleteMessages = true)
        assertEquals(
            listOf(
                TopicAction.RENAME,
                TopicAction.TOGGLE_CLOSED,
                TopicAction.TOGGLE_PIN,
                TopicAction.MARK_POLL_VOTES_READ,
                TopicAction.DELETE,
            ),
            ForumTopicManagePolicy.eligibleActions(withVotes, admin),
        )
        assertEquals(
            "🗳 Mark poll votes read (3)",
            ForumTopicManagePolicy.actionLabel(TopicAction.MARK_POLL_VOTES_READ, withVotes),
        )
        assertEquals(
            "Marked poll votes read: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.MARK_POLL_VOTES_READ, "Bug Reports"),
        )
    }

    @Test
    fun mentionClearOfferedOnlyWithUnreadMentionsAndNeedsNoRights() {
        // Slice 568: mentions sibling of slice
        // 567's poll-vote clear.
        val noRights = ChatRights(canManageTopics = false, canDeleteMessages = false)
        val withMentions = regularTopic.copy(unreadMentionCount = 2)
        assertEquals(
            listOf(TopicAction.MARK_MENTIONS_READ),
            ForumTopicManagePolicy.eligibleActions(withMentions, noRights),
        )
        assertEquals(
            "@ Mark mentions read (2)",
            ForumTopicManagePolicy.actionLabel(TopicAction.MARK_MENTIONS_READ, withMentions),
        )
        assertEquals(
            "Marked mentions read: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.MARK_MENTIONS_READ, "Bug Reports"),
        )
    }

    @Test
    fun reactionClearOfferedOnlyWithUnreadReactionsAndNeedsNoRights() {
        // Slice 569: reactions sibling of slices
        // 567/568's poll-vote/mention clears.
        val noRights = ChatRights(canManageTopics = false, canDeleteMessages = false)
        val withReactions = regularTopic.copy(unreadReactionCount = 4)
        assertEquals(
            listOf(TopicAction.MARK_REACTIONS_READ),
            ForumTopicManagePolicy.eligibleActions(withReactions, noRights),
        )
        assertEquals(
            "❤ Mark reactions read (4)",
            ForumTopicManagePolicy.actionLabel(TopicAction.MARK_REACTIONS_READ, withReactions),
        )
        assertEquals(
            "Marked reactions read: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.MARK_REACTIONS_READ, "Bug Reports"),
        )
    }

    @Test
    fun labelsAndConfirmationCopyMatchSpec() {
        assertEquals("Topic Actions: Bug Reports", ForumTopicManagePolicy.topicActionsTitle(regularTopic).resolveForTest())
        // Slice 524: only Joe's own topic says so;
        // someone else's (or unknown) stays silent.
        assertEquals("Topic Actions: My Thread (your topic)", ForumTopicManagePolicy.topicActionsTitle(ownTopic).resolveForTest())
        // Slice 528: last-activity date in title;
        // unknown (0) stays silent above.
        assertEquals(
            "Topic Actions: Bug Reports ${ForumTopicLastMessageLabel.label(1797940800).resolveForTest()}",
            ForumTopicManagePolicy.topicActionsTitle(
                regularTopic.copy(lastMessageDateSeconds = 1797940800),
            ).resolveForTest(),
        )
        // Slice 530: own-last-message-read in
        // title; false stays silent above.
        assertEquals(
            "Topic Actions: Bug Reports (your last message was read)",
            ForumTopicManagePolicy.topicActionsTitle(
                regularTopic.copy(isOwnLastMessageRead = true),
            ).resolveForTest(),
        )
        assertEquals("Rename topic", ForumTopicManagePolicy.actionLabel(TopicAction.RENAME, regularTopic))
        assertEquals("Close topic", ForumTopicManagePolicy.actionLabel(TopicAction.TOGGLE_CLOSED, regularTopic))
        assertEquals(
            "Reopen topic",
            ForumTopicManagePolicy.actionLabel(TopicAction.TOGGLE_CLOSED, regularTopic.copy(isClosed = true)),
        )
        assertEquals("Pin topic", ForumTopicManagePolicy.actionLabel(TopicAction.TOGGLE_PIN, regularTopic))
        assertEquals(
            "Unpin topic",
            ForumTopicManagePolicy.actionLabel(TopicAction.TOGGLE_PIN, regularTopic.copy(isPinned = true)),
        )
        assertEquals("Delete topic", ForumTopicManagePolicy.actionLabel(TopicAction.DELETE, regularTopic))
        val copy = ForumTopicManagePolicy.deletePromptCopy("Bug Reports")
        assertEquals("Delete Topic?", copy.title)
        assertTrue(copy.message.contains("Bug Reports"))
        assertTrue(ForumTopicManagePolicy.deletePromptCopy("   ").message.contains("this topic"))
        assertEquals(
            "Renamed topic to Fixed Name",
            ForumTopicManagePolicy.actionToast(TopicAction.RENAME, "  Fixed Name  "),
        )
        assertEquals(
            "Closed topic: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.TOGGLE_CLOSED, "Bug Reports", true),
        )
        assertEquals(
            "Reopened topic: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.TOGGLE_CLOSED, "Bug Reports", false),
        )
        assertEquals(
            "Pinned topic: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.TOGGLE_PIN, "Bug Reports", true),
        )
        assertEquals(
            "Unpinned topic: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.TOGGLE_PIN, "Bug Reports", false),
        )
        assertEquals(
            "Deleted topic: Bug Reports",
            ForumTopicManagePolicy.actionToast(TopicAction.DELETE, "Bug Reports"),
        )
    }

    @Test
    fun cacheUpdateHelpersMutateTargetTopicOnly() {
        val topics =
            listOf(
                ForumTopicModel(topicId = 1L, name = "General"),
                ForumTopicModel(topicId = 42L, name = "Bug Reports", isClosed = false, isPinned = true),
            )

        val renamed = ForumTopicManagePolicy.applyRename(topics, 42L, "  Known Issues  ")
        assertEquals("General", renamed[0].name)
        assertEquals("Known Issues", renamed[1].name)
        assertTrue(renamed[1].isPinned)

        val closed = ForumTopicManagePolicy.applyClosed(topics, 42L, true)
        assertFalse(closed[0].isClosed)
        assertTrue(closed[1].isClosed)

        val deleted = ForumTopicManagePolicy.applyDelete(topics, 42L)
        assertEquals(listOf(1L), deleted.map { it.topicId })
    }

    @Test
    fun deleteMemoryAndActiveTopicHelpersResetOnlyWhenMatched() {
        val matched =
            ForumTopicManagePolicy.cleanupAfterDelete(
                activeTopicId = 42L,
                rememberedTopicId = 42L,
                deletedTopicId = 42L,
            )
        assertTrue(matched.forgetRemembered)
        assertEquals(ForumTopicNavPolicy.ALL_TOPICS_ID, matched.nextActiveTopicId)

        val unmatched =
            ForumTopicManagePolicy.cleanupAfterDelete(
                activeTopicId = 99L,
                rememberedTopicId = 99L,
                deletedTopicId = 42L,
            )
        assertFalse(unmatched.forgetRemembered)
        assertEquals(99L, unmatched.nextActiveTopicId)

        val noMemory =
            ForumTopicManagePolicy.cleanupAfterDelete(
                activeTopicId = 42L,
                rememberedTopicId = null,
                deletedTopicId = 42L,
            )
        assertFalse(noMemory.forgetRemembered)
        assertEquals(ForumTopicNavPolicy.ALL_TOPICS_ID, noMemory.nextActiveTopicId)
    }
}
