// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorySummaryTest {
    private val now = 1_800_000_000

    private fun story(
        id: Int,
        ageSeconds: Int = 3600,
        closeFriends: Boolean = false,
        live: Boolean = false,
    ) = StorySummary.StoryInput(
        storyId = id,
        dateSeconds = now - ageSeconds,
        isForCloseFriends = closeFriends,
        isLive = live,
    )

    private fun poster(
        chatId: Long,
        order: Long = 0,
        maxRead: Int = 0,
        stories: List<StorySummary.StoryInput>,
        archived: Boolean = false,
    ) = StorySummary.PosterInput(
        chatId = chatId,
        order = order,
        maxReadStoryId = maxRead,
        stories = stories,
        isArchivedList = archived,
    )

    @Test
    fun unseenFirstThenTdlibOrder() {
        val seen = poster(1, order = 900, maxRead = 5, stories = listOf(story(5)))
        val unseenLow = poster(2, order = 10, maxRead = 0, stories = listOf(story(1)))
        val unseenHigh = poster(3, order = 50, maxRead = 0, stories = listOf(story(1)))
        val result = StorySummary.summarize(listOf(seen, unseenLow, unseenHigh), now)
        assertEquals(listOf(3L, 2L, 1L), result.map { it.chatId })
    }

    @Test
    fun storiesOldestFirstAndFirstUnseenIsOpenTarget() {
        val p =
            poster(
                7,
                maxRead = 2,
                stories = listOf(story(3, ageSeconds = 100), story(1, ageSeconds = 7200), story(2, ageSeconds = 3600)),
            )
        val summary = StorySummary.summarizePoster(p, now)!!
        assertEquals(listOf(1, 2, 3), summary.stories.map { it.storyId })
        assertEquals(1, summary.unseenCount)
        assertEquals(3, summary.firstUnseenStoryId)
        assertTrue(summary.hasUnseen)
    }

    @Test
    fun allSeenOpensAtOldest() {
        val p = poster(7, maxRead = 9, stories = listOf(story(2, ageSeconds = 100), story(1, ageSeconds = 200)))
        val summary = StorySummary.summarizePoster(p, now)!!
        assertEquals(0, summary.unseenCount)
        assertFalse(summary.hasUnseen)
        assertEquals(1, summary.firstUnseenStoryId)
    }

    @Test
    fun expiredDroppedLiveExemptEmptyPosterDropped() {
        val ttl = StorySummary.STORY_TTL_SECONDS
        val p =
            poster(
                7,
                stories =
                    listOf(
                        story(1, ageSeconds = ttl),
                        story(2, ageSeconds = ttl - 1),
                        story(3, ageSeconds = ttl * 2, live = true),
                    ),
            )
        val summary = StorySummary.summarizePoster(p, now)!!
        assertEquals(listOf(3, 2), summary.stories.map { it.storyId })
        assertTrue(summary.hasLive)
        assertEquals(StorySummary.StoryKind.LIVE, summary.stories.first().kind)
        assertEquals(StorySummary.StoryKind.UNKNOWN, summary.stories.last().kind)

        val empty = poster(8, stories = listOf(story(1, ageSeconds = ttl + 5)))
        assertNull(StorySummary.summarizePoster(empty, now))
        assertTrue(StorySummary.summarize(listOf(empty), now).isEmpty())
    }

    @Test
    fun duplicateStoryIdsCollapseToNewestReport() {
        val p =
            poster(
                7,
                stories =
                    listOf(
                        story(1, ageSeconds = 7200),
                        story(1, ageSeconds = 60, closeFriends = true),
                    ),
            )
        val summary = StorySummary.summarizePoster(p, now)!!
        assertEquals(1, summary.stories.size)
        assertTrue(summary.hasCloseFriends)
        assertEquals(now - 60, summary.latestDateSeconds)
    }

    @Test
    fun applyUpdateAddsReplacesAndRemovesPosters() {
        val first = poster(1, stories = listOf(story(1)))
        var map = StorySummary.applyUpdate(emptyMap(), first)
        assertEquals(setOf(1L), map.keys)
        // Newest report replaces wholesale (maxRead advanced).
        val refreshed = poster(1, maxRead = 5, stories = listOf(story(5)))
        map = StorySummary.applyUpdate(map, refreshed)
        assertEquals(5, map.getValue(1L).maxReadStoryId)
        // Empty story list removes the poster; unknown removal is a no-op.
        map = StorySummary.applyUpdate(map, poster(1, stories = emptyList()))
        assertTrue(map.isEmpty())
        assertTrue(StorySummary.applyUpdate(map, poster(9, stories = emptyList())).isEmpty())
    }

    @Test
    fun rowAndStoryLabelsCarryMarkersCountsAndAge() {
        val p =
            poster(
                3,
                maxRead = 1,
                stories =
                    listOf(
                        story(1, ageSeconds = 7200),
                        story(2, ageSeconds = 1800, closeFriends = true),
                    ),
            )
        val summary = StorySummary.summarizePoster(p, now)!!
        assertEquals("● 💚 Ada — 2 stories, 1 new, 30m", StorySummary.rowLabel(summary, "Ada", now))
        assertEquals(
            "Story 2/2 — 30m, new, 💚 close friends",
            StorySummary.storyLabel(summary.stories[1], 1, 2, now),
        )
        assertEquals("Story 1/2 — 2h, seen", StorySummary.storyLabel(summary.stories[0], 0, 2, now))
        val live = StorySummary.summarizePoster(poster(4, stories = listOf(story(9, live = true))), now)!!
        assertEquals("● 🔴 LIVE Bo — 1 story, 1 new, 1h", StorySummary.rowLabel(live, "Bo", now))
        assertEquals("now", StorySummary.ageLabel(now - 30, now))
        assertEquals("1d", StorySummary.ageLabel(now - 90000, now))
    }

    @Test
    fun pickPhotoFileIdTakesLargestUsableSize() {
        val sizes =
            listOf(
                StorySummary.PhotoSizeInput(fileId = 11, width = 90, height = 160),
                StorySummary.PhotoSizeInput(fileId = 0, width = 4000, height = 4000),
                StorySummary.PhotoSizeInput(fileId = 12, width = 720, height = 1280),
                StorySummary.PhotoSizeInput(fileId = 13, width = 1280, height = 720),
            )
        // 12 and 13 tie on area; the wider one (13) wins.
        assertEquals(13, StorySummary.pickPhotoFileId(sizes))
        assertEquals(0, StorySummary.pickPhotoFileId(emptyList()))
        assertEquals(0, StorySummary.pickPhotoFileId(listOf(StorySummary.PhotoSizeInput(0, 10, 10))))
    }

    @Test
    fun openIndexAndNeighborStepping() {
        val summary =
            StorySummary.summarizePoster(
                poster(1, maxRead = 2, stories = listOf(story(1), story(2), story(3))),
                now,
            )!!
        // First unseen is story 3, the last row.
        assertEquals(2, StorySummary.openIndex(summary))
        val allSeen =
            StorySummary.summarizePoster(
                poster(1, maxRead = 9, stories = listOf(story(1), story(2))),
                now,
            )!!
        assertEquals(0, StorySummary.openIndex(allSeen))
        assertEquals(1, StorySummary.neighborIndex(0, 3, 1))
        assertEquals(0, StorySummary.neighborIndex(1, 3, -1))
        assertEquals(null, StorySummary.neighborIndex(0, 3, -1))
        assertEquals(null, StorySummary.neighborIndex(2, 3, 1))
        assertEquals(null, StorySummary.neighborIndex(0, 0, 1))
    }

    @Test
    fun archivedListExcludedUnlessAsked() {
        val main = poster(1, stories = listOf(story(1)))
        val archived = poster(2, stories = listOf(story(1)), archived = true)
        assertEquals(listOf(1L), StorySummary.summarize(listOf(main, archived), now).map { it.chatId })
        assertEquals(
            setOf(1L, 2L),
            StorySummary
                .summarize(listOf(main, archived), now, includeArchived = true)
                .map { it.chatId }
                .toSet(),
        )
    }

    @Test
    fun postKindFromMimeThenExtension() {
        assertEquals(StorySummary.StoryKind.PHOTO, StorySummary.postKind("image/jpeg", null))
        assertEquals(StorySummary.StoryKind.VIDEO, StorySummary.postKind("video/mp4", "x.bin"))
        // Generic MIME falls back to the file name.
        assertEquals(StorySummary.StoryKind.PHOTO, StorySummary.postKind("application/octet-stream", "IMG_1.JPG"))
        assertEquals(StorySummary.StoryKind.VIDEO, StorySummary.postKind(null, "clip.mov"))
        assertNull(StorySummary.postKind("application/pdf", "notes.pdf"))
        assertNull(StorySummary.postKind(null, null))
        assertTrue(StorySummary.PostPrivacy.CLOSE_FRIENDS.label.contains("Close friends"))
    }

    @Test
    fun storyDetailCarriesPermissionsCountsAndReaction() {
        val defaults = StorySummary.StoryDetail(StorySummary.StoryKind.PHOTO, null, now)
        assertFalse(defaults.canBeDeleted)
        assertFalse(defaults.canBeReplied)
        assertFalse(defaults.canBeEdited)
        assertFalse(defaults.canGetInteractions)
        assertNull(defaults.chosenReactionKey)
        assertEquals(0, defaults.viewCount)
        assertEquals(0, defaults.reactionCount)
        assertFalse(defaults.isVisibleOnlyForSelf)
        assertNull(StoryActionsHelper.selfOnlySuffix(false))
        assertEquals("\n\n🔒 Visible only to you", StoryActionsHelper.selfOnlySuffix(true))
        assertFalse(defaults.hasExpiredViewers)
        assertEquals("", StoryActionsHelper.expiredViewersSuffix(false))
        assertEquals(" · some viewers expired", StoryActionsHelper.expiredViewersSuffix(true))
        assertFalse(defaults.isPostedToChatPage)
        assertNull(StoryActionsHelper.postedToChatPageSuffix(false))
        assertEquals("\n\n📌 Posted to chat page", StoryActionsHelper.postedToChatPageSuffix(true))
        assertFalse(defaults.isBeingPosted)
        assertFalse(defaults.isBeingEdited)
        assertNull(StoryActionsHelper.postingStateSuffix(false, false))
        assertEquals("\n\n⏳ Posting…", StoryActionsHelper.postingStateSuffix(true, false))
        assertEquals("\n\n✏️ Editing…", StoryActionsHelper.postingStateSuffix(false, true))
        assertEquals("\n\n⏳ Posting…\n\n✏️ Editing…", StoryActionsHelper.postingStateSuffix(true, true))
        assertFalse(defaults.isRepost)
        assertNull(defaults.repostOriginName)
        assertFalse(defaults.repostContentModified)
        assertNull(StoryActionsHelper.repostSuffix(false, "Alice", true))
        assertEquals("\n\n🔁 Reposted", StoryActionsHelper.repostSuffix(true, null, false))
        assertEquals("\n\n🔁 Reposted from Alice", StoryActionsHelper.repostSuffix(true, " Alice ", false))
        assertEquals("\n\n🔁 Reposted from Alice · content modified", StoryActionsHelper.repostSuffix(true, "Alice", true))
        assertFalse(defaults.isEdited)
        assertNull(defaults.musicLabel)
        assertEquals(0, defaults.albumCount)
        assertNull(defaults.privacyLabel)
        assertNull(defaults.areasLabel)
        assertTrue(!defaults.canBeForwarded && !defaults.canToggleIsPostedToChatPage)
        assertTrue(!defaults.canSetPrivacySettings && defaults.privacy == null && defaults.privacyExceptUserIds.isEmpty())
        assertEquals("", StoryActionsHelper.detailCaption(null, defaults))
        assertEquals("Sunset", StoryActionsHelper.detailCaption("Sunset", defaults))
        val rich =
            StorySummary.StoryDetail(
                kind = StorySummary.StoryKind.PHOTO,
                caption = "Sunset",
                dateSeconds = now,
                canBeDeleted = true,
                canBeReplied = true,
                canBeEdited = true,
                canGetInteractions = true,
                chosenReactionKey = "❤️",
                viewCount = 12,
                reactionCount = 3,
                isVisibleOnlyForSelf = true,
                hasExpiredViewers = true,
                isPostedToChatPage = true,
                isBeingPosted = true,
                isRepost = true,
                repostOriginName = "Alice",
                repostContentModified = true,
                isEdited = true,
                musicLabel = "Blue Sky — The Band",
                albumCount = 2,
                privacyLabel = "👥 Contacts only",
                areasLabel = "🧩 Stickers: link",
                canGetStatistics = true,
                canBeForwarded = true,
                canToggleIsPostedToChatPage = true,
            )
        assertTrue(rich.canBeDeleted && rich.canBeReplied && rich.canBeEdited && rich.canGetInteractions)
        assertEquals("❤️", rich.chosenReactionKey)
        assertEquals(12, rich.viewCount)
        assertEquals(3, rich.reactionCount)
        assertTrue(rich.isVisibleOnlyForSelf && rich.hasExpiredViewers && rich.isPostedToChatPage && rich.isBeingPosted)
        assertFalse(rich.isBeingEdited)
        assertTrue(rich.isRepost)
        assertEquals("Alice", rich.repostOriginName)
        assertTrue(rich.repostContentModified)
        assertTrue(rich.isEdited)
        assertEquals("Blue Sky — The Band", rich.musicLabel)
        assertEquals(2, rich.albumCount)
        assertEquals("👥 Contacts only", rich.privacyLabel)
        assertEquals("🧩 Stickers: link", rich.areasLabel)
        assertTrue(rich.canGetStatistics)
        assertTrue(rich.canBeForwarded && rich.canToggleIsPostedToChatPage)
        assertEquals(
            "Sunset\n\n⏳ Posting…\n\n🔒 Visible only to you\n\n📌 Posted to chat page" +
                "\n\n🔁 Reposted from Alice · content modified\n\n✏️ Edited" +
                "\n\n🎵 Blue Sky — The Band\n\n📚 In 2 albums\n\n👥 Contacts only" +
                "\n\n🧩 Stickers: link\n\n📊 Statistics available\n\n➡️ Can be forwarded",
            StoryActionsHelper.detailCaption("Sunset", rich),
        )
        assertEquals("\n\n📚 In album", StoryActionsHelper.detailCaption(null, defaults.copy(albumCount = 1)))
    }

    @Test
    fun removeStoryPrunesSingleAndDropsEmptyPoster() {
        val initial =
            mapOf(
                10L to poster(10L, stories = listOf(story(1), story(2))),
                20L to poster(20L, stories = listOf(story(9))),
            )
        val afterOne = StoryActionsHelper.removeStory(initial, 10L, 1)
        assertEquals(listOf(2), afterOne.getValue(10L).stories.map { it.storyId })
        assertEquals(setOf(10L, 20L), afterOne.keys)

        val afterLast = StoryActionsHelper.removeStory(afterOne, 20L, 9)
        assertFalse(afterLast.containsKey(20L))
        assertEquals(setOf(10L), afterLast.keys)

        val unchanged = StoryActionsHelper.removeStory(afterLast, 999L, 1)
        assertEquals(afterLast, unchanged)
    }

    @Test
    fun formatInteractionLabelAndSharedStoryLabels() {
        assertEquals(
            "Alice ❤️",
            StoryActionsHelper.formatInteractionLabel(
                StorySummary.StoryInteractionItem(actorName = "Alice", reactionKey = "❤️"),
            ),
        )
        assertEquals(
            "Bob ↪ Forwarded",
            StoryActionsHelper.formatInteractionLabel(
                StorySummary.StoryInteractionItem(actorName = "Bob", isForward = true),
            ),
        )
        assertEquals(
            "Cara 🔁 Reposted",
            StoryActionsHelper.formatInteractionLabel(
                StorySummary.StoryInteractionItem(actorName = "Cara", isRepost = true),
            ),
        )
        assertEquals(
            "Unknown",
            StoryActionsHelper.formatInteractionLabel(
                StorySummary.StoryInteractionItem(actorName = ""),
            ),
        )
        assertEquals("📖 [Story]", StoryActionsHelper.sharedStoryLabel(viaMention = false))
        assertEquals("📖 [Mentioned in story]", StoryActionsHelper.sharedStoryLabel(viaMention = true))
        assertEquals(
            "Story has expired or is no longer available",
            StoryActionsHelper.expiredStoryMessage("Story not found"),
        )
        assertEquals("Network error", StoryActionsHelper.expiredStoryMessage("Network error"))
        assertTrue(StorySummary.PostOptions().activePeriodSeconds == StorySummary.STORY_TTL_SECONDS)
    }

    @Test
    fun postOptionsCyclesPeriodsAndNormalizesUnknownValues() {
        val defaultOpt = StorySummary.PostOptions()
        assertEquals("24 hours", defaultOpt.periodLabel())
        val p48 = defaultOpt.nextPeriod()
        assertEquals(48 * 3600, p48.activePeriodSeconds)
        assertEquals("48 hours", p48.periodLabel())
        val p6 = p48.nextPeriod()
        assertEquals(6 * 3600, p6.activePeriodSeconds)
        assertEquals("6 hours", p6.periodLabel())
        val p12 = p6.nextPeriod()
        assertEquals(12 * 3600, p12.activePeriodSeconds)
        assertEquals("12 hours", p12.periodLabel())
        assertEquals(24 * 3600, p12.nextPeriod().activePeriodSeconds)
        assertEquals(StorySummary.STORY_TTL_SECONDS, StorySummary.PostOptions(activePeriodSeconds = 999).normalizedPeriodSeconds())
    }

    @Test
    fun postPrivacyViewerLabelsIncludeSelectedUsers() {
        val labels = StorySummary.PostPrivacy.values().map { it.viewerLabel(if (it == StorySummary.PostPrivacy.EVERYONE) 2 else 1) }
        assertEquals(
            listOf(
                "🌍 Everyone except 2 people",
                "👥 Contacts only · except 1 person",
                "💚 Close friends only",
                "👤 Selected users",
            ),
            labels,
        )
        assertEquals("👤 Selected users (3)", StorySummary.PostPrivacy.SELECTED_USERS.viewerLabel(0, 3))
        assertNull(StorySummary.PostPrivacy.EVERYONE.viewerLabel(0))
    }
}
