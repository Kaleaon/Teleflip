package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActiveStoryLabelTest {
    @Test
    fun unreadAndLiveStoriesShowSuffixAndSpokenHint() {
        assertEquals(
            ActiveStoryLabel.UNREAD,
            ActiveStoryLabel.stateOf(isUnread = true, isRead = false, isLive = false),
        )
        assertEquals(
            ActiveStoryLabel.LIVE,
            ActiveStoryLabel.stateOf(isUnread = true, isRead = false, isLive = true),
        )
        assertEquals(" \u00b7 active story", ActiveStoryLabel.metaSuffix(ActiveStoryLabel.UNREAD).resolveForTest())
        assertEquals(" \u00b7 live story", ActiveStoryLabel.metaSuffix(ActiveStoryLabel.LIVE).resolveForTest())
        assertEquals(
            "unread active story",
            ActiveStoryLabel.contentDescription(ActiveStoryLabel.UNREAD).resolveForTest(),
        )
        assertEquals("live story", ActiveStoryLabel.contentDescription(ActiveStoryLabel.LIVE).resolveForTest())
    }

    @Test
    fun storyListDerivationAndSilentStates() {
        assertEquals(
            ActiveStoryLabel.NONE,
            ActiveStoryLabel.stateOfStories(hasStories = false, hasUnread = false, hasLive = false),
        )
        assertEquals(
            ActiveStoryLabel.READ,
            ActiveStoryLabel.stateOfStories(hasStories = true, hasUnread = false, hasLive = false),
        )
        assertEquals(
            ActiveStoryLabel.UNREAD,
            ActiveStoryLabel.stateOfStories(hasStories = true, hasUnread = true, hasLive = false),
        )
        assertEquals(
            ActiveStoryLabel.READ,
            ActiveStoryLabel.stateOf(isUnread = false, isRead = true, isLive = false),
        )
        assertNull(ActiveStoryLabel.metaSuffix(ActiveStoryLabel.NONE).resolveForTest())
        assertNull(ActiveStoryLabel.metaSuffix(ActiveStoryLabel.READ).resolveForTest())
        assertNull(ActiveStoryLabel.contentDescription(ActiveStoryLabel.NONE).resolveForTest())
        assertNull(ActiveStoryLabel.contentDescription(99).resolveForTest())
    }
}
