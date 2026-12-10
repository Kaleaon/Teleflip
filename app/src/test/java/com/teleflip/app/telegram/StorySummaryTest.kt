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
}
