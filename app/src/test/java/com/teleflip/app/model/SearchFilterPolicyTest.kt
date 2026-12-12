package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class SearchFilterPolicyTest {
    private val utc = TimeZone.getTimeZone("UTC")

    // 2026-06-15 12:00:00 UTC
    private val nowMillis = 1781524800_000L

    @Test
    fun canExecuteSearch_blocksBlankQueryWhenNoFiltersActive() {
        assertFalse(SearchFilterPolicy.canExecuteSearch(""))
        assertFalse(SearchFilterPolicy.canExecuteSearch("   "))
    }

    @Test
    fun canExecuteSearch_allowsBlankQueryWhenAnyFilterActive() {
        assertTrue(
            SearchFilterPolicy.canExecuteSearch(
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.MEDIA,
            ),
        )
        assertTrue(
            SearchFilterPolicy.canExecuteSearch(
                query = "",
                senderUserId = 42L,
            ),
        )
        assertTrue(
            SearchFilterPolicy.canExecuteSearch(
                query = "",
                minDateSec = 1700000000,
            ),
        )
        assertTrue(
            SearchFilterPolicy.canExecuteSearch(
                query = "",
                maxDateSec = 1750000000,
            ),
        )
    }

    @Test
    fun singleDayBounds_parsesValidPastDateAndRejectsInvalidOrFuture() {
        val bounds = SearchFilterPolicy.singleDayBounds("20260115", nowMillis, utc)
        assertNotNull(bounds)
        assertTrue(bounds!!.isActive)
        assertEquals("2026-01-15", bounds.chipLabel)
        assertEquals(86_399, bounds.maxDateSec - bounds.minDateSec)

        assertNull(SearchFilterPolicy.singleDayBounds("20260230", nowMillis, utc))
        assertNull(SearchFilterPolicy.singleDayBounds("20270101", nowMillis, utc))
        assertNull(SearchFilterPolicy.singleDayBounds("abc", nowMillis, utc))
    }

    @Test
    fun dateBoundsForPreset_returnsBoundedWindowForPresetsAndEmptyForAny() {
        val any = SearchFilterPolicy.dateBoundsForPreset(SearchFilterPolicy.DatePreset.ANY, nowMillis, utc)
        assertFalse(any.isActive)
        assertEquals(0, any.minDateSec)

        val week = SearchFilterPolicy.dateBoundsForPreset(SearchFilterPolicy.DatePreset.LAST_7_DAYS, nowMillis, utc)
        assertTrue(week.isActive)
        assertTrue(week.minDateSec > 0)
        assertEquals("7d", week.chipLabel)
    }

    @Test
    fun matchesOfflineMessage_filtersByAttachmentSenderAndOptionalKeyword() {
        val photoMsg =
            MessageModel(
                id = 1L,
                chatId = 10L,
                senderName = "Alice",
                text = "",
                time = "10:00",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Beach sunset",
            )
        val linkMsg =
            MessageModel(
                id = 2L,
                chatId = 10L,
                senderName = "Bob",
                text = "Check https://telegram.org/blog",
                time = "10:05",
                isOutbound = false,
            )
        val voiceMsg =
            MessageModel(
                id = 3L,
                chatId = 10L,
                senderName = "Alice",
                text = "",
                time = "10:10",
                isOutbound = false,
                mediaType = MediaType.VOICE,
                durationSeconds = 24,
            )

        assertTrue(
            SearchFilterPolicy.matchesOfflineMessage(
                photoMsg,
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.MEDIA,
            ),
        )
        assertFalse(
            SearchFilterPolicy.matchesOfflineMessage(
                linkMsg,
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.MEDIA,
            ),
        )
        assertTrue(
            SearchFilterPolicy.matchesOfflineMessage(
                linkMsg,
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.LINKS,
            ),
        )
        assertTrue(
            SearchFilterPolicy.matchesOfflineMessage(
                voiceMsg,
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.VOICE,
                senderNameFilter = "Alice",
            ),
        )
        assertFalse(
            SearchFilterPolicy.matchesOfflineMessage(
                voiceMsg,
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.VOICE,
                senderNameFilter = "Bob",
            ),
        )
        assertEquals("🎤 Voice note · 0:24", SearchFilterPolicy.offlineAttachmentSummary(voiceMsg))
        assertEquals("📷 Photo", SearchFilterPolicy.offlineAttachmentSummary(photoMsg))
        assertEquals("🔗 Link", SearchFilterPolicy.offlineAttachmentSummary(linkMsg))
    }

    @Test
    fun buildFilterAnnouncementAndEmptyMessage_includeActiveFilters() {
        val dateBounds = SearchFilterPolicy.DateBounds(minDateSec = 100, chipLabel = "7d", spokenLabel = "Last 7 days")
        val announcement =
            SearchFilterPolicy.buildFilterAnnouncement(
                SearchFilterPolicy.AttachmentFilter.FILES,
                dateBounds,
                "Alice",
            )
        assertTrue(announcement.contains("Files"))
        assertTrue(announcement.contains("Last 7 days"))
        assertTrue(announcement.contains("Alice"))

        val empty =
            SearchFilterPolicy.buildEmptyResultsMessage(
                query = "",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.VOICE,
                dateBounds = dateBounds,
                senderName = "Alice",
            )
        assertTrue(empty.contains("voice notes"))
        assertTrue(empty.contains("Last 7 days"))
        assertTrue(empty.contains("Alice"))
    }
}
