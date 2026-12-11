// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumTopicGatePolicyTest {
    private val closed = ForumTopicModel(topicId = 7L, name = "Announcements", isClosed = true)
    private val open = ForumTopicModel(topicId = 8L, name = "Chat")

    @Test
    fun closedTopicRefusesMemberInPlainWords() {
        val refusal = ForumTopicGatePolicy.closedSendRefusal(closed, canManageTopics = false)
        assertTrue(refusal!!.contains("Announcements"))
        assertTrue(refusal.contains("closed"))
        assertTrue(refusal.contains("not sent"))
    }

    @Test
    fun closedTopicStillAllowsTopicAdmin() {
        assertNull(ForumTopicGatePolicy.closedSendRefusal(closed, canManageTopics = true))
    }

    @Test
    fun unknownRightsNeverBlock() {
        assertNull(ForumTopicGatePolicy.closedSendRefusal(closed, canManageTopics = null))
    }

    @Test
    fun openOrMissingTopicNeverBlocks() {
        assertNull(ForumTopicGatePolicy.closedSendRefusal(open, canManageTopics = false))
        assertNull(ForumTopicGatePolicy.closedSendRefusal(null, canManageTopics = false))
    }

    @Test
    fun generalFoundByFlagOrIdAndHiddenLeavesVisibleRows() {
        val general = ForumTopicModel(topicId = 1L, name = "General", isHidden = true)
        val flagged = ForumTopicModel(topicId = 5L, name = "General", isGeneral = true)
        assertEquals(general, ForumTopicGatePolicy.generalTopic(listOf(open, general)))
        assertTrue(ForumTopicGatePolicy.isGeneral(flagged))
        assertEquals(listOf(open), ForumTopicGatePolicy.visibleTopics(listOf(open, general)))
        assertNull(ForumTopicGatePolicy.generalTopic(listOf(open)))
    }

    @Test
    fun hideToggleWordingFollowsState() {
        val shown = ForumTopicModel(topicId = 1L, name = "General")
        val hidden = shown.copy(isHidden = true)
        assertTrue(ForumTopicGatePolicy.generalHideToggleLabel(shown).contains("Hide"))
        assertTrue(ForumTopicGatePolicy.generalHideToggleLabel(hidden).contains("Show"))
        assertTrue(ForumTopicGatePolicy.generalHiddenToast(nowHidden = true).contains("hidden"))
        assertTrue(ForumTopicGatePolicy.generalHiddenToast(nowHidden = false).contains("shown"))
    }
}
