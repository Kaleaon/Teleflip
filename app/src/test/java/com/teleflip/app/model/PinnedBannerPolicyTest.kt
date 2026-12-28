package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PinnedBannerPolicyTest {
    @Test
    fun formatBannerTextFormatsSingleAndMultiPinCounters() {
        assertEquals(
            "📌 Pinned: Release checklist",
            PinnedBannerPolicy.formatBannerText("Release checklist", index = 0, total = 1),
        )
        assertEquals(
            "📌 Pinned (1/3): Release checklist",
            PinnedBannerPolicy.formatBannerText("Release checklist", index = 0, total = 3),
        )
        assertEquals(
            "📌 Pinned (2/3): Staging credentials",
            PinnedBannerPolicy.formatBannerText("Staging credentials", index = 1, total = 3),
        )
        assertEquals(
            "📌 Pinned (3/3): Weekly standup",
            PinnedBannerPolicy.formatBannerText("Weekly standup", index = 2, total = 3),
        )
    }

    @Test
    fun resolveSnippetPrefersLoadedThenCacheThenReadableFallbackNeverRawId() {
        val loadedText =
            MessageModel(
                id = 12345L,
                chatId = 1L,
                senderName = "Alex",
                text = "Line 1\nLine 2",
                time = "14:20",
                isOutbound = false,
                status = MessageStatus.READ,
            )
        val cached = PinnedMessagePreview(12345L, "Alex", "Cached snippet", 1700000000)
        assertEquals("Line 1 Line 2", PinnedBannerPolicy.resolveSnippet(loadedText, cached))

        val loadedCaption =
            loadedText.copy(
                text = "",
                mediaType = MediaType.PHOTO,
                mediaCaption = "Q4 roadmap whiteboard",
            )
        assertEquals("Q4 roadmap whiteboard", PinnedBannerPolicy.resolveSnippet(loadedCaption, cached))

        val loadedMediaOnly = loadedText.copy(text = "", mediaType = MediaType.VOICE, mediaCaption = "")
        assertEquals("Voice note", PinnedBannerPolicy.resolveSnippet(loadedMediaOnly, cached))

        assertEquals("Cached snippet", PinnedBannerPolicy.resolveSnippet(null, cached))

        val fallback = PinnedBannerPolicy.resolveSnippet(null, null)
        assertEquals(PinnedBannerPolicy.DEFAULT_PINNED_SNIPPET, fallback)
        assertFalse(fallback.contains("#"))
    }

    @Test
    fun formatPinSubtitleFormatsTodayYesterdayAndOlderDates() {
        val nowCal =
            Calendar.getInstance().apply {
                set(2026, Calendar.DECEMBER, 20, 16, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
        val todayCal =
            Calendar.getInstance().apply {
                set(2026, Calendar.DECEMBER, 20, 14, 20, 0)
                set(Calendar.MILLISECOND, 0)
            }
        val yesterdayCal =
            Calendar.getInstance().apply {
                set(2026, Calendar.DECEMBER, 19, 10, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
        val olderCal =
            Calendar.getInstance().apply {
                set(2026, Calendar.DECEMBER, 15, 9, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }

        assertEquals(
            "Alex · Today 14:20",
            PinnedBannerPolicy.formatPinSubtitle(
                senderName = "Alex",
                timestampSeconds = (todayCal.timeInMillis / 1000L).toInt(),
                is24Hour = true,
                nowMillis = nowCal.timeInMillis,
            ),
        )
        assertEquals(
            "Priya · Yesterday",
            PinnedBannerPolicy.formatPinSubtitle(
                senderName = "Priya",
                timestampSeconds = (yesterdayCal.timeInMillis / 1000L).toInt(),
                is24Hour = true,
                nowMillis = nowCal.timeInMillis,
            ),
        )
        val olderSubtitle =
            PinnedBannerPolicy.formatPinSubtitle(
                senderName = "Sam",
                timestampSeconds = (olderCal.timeInMillis / 1000L).toInt(),
                is24Hour = true,
                nowMillis = nowCal.timeInMillis,
            )
        assertTrue("Expected sender prefix in $olderSubtitle", olderSubtitle.startsWith("Sam · "))
        assertTrue("Expected Dec 15 in $olderSubtitle", olderSubtitle.contains("15"))
    }

    @Test
    fun canUnpinAllEnforcesPermissionMatrix() {
        val directChat = ChatModel(1L, "Alice", "Hi", "10:00", 0, ChatType.DIRECT, "AL")
        val savedChat = directChat.copy(id = 2L, title = "Saved Messages", isSavedMessages = true)
        val botChat = directChat.copy(id = 3L, title = "HelperBot", chatType = ChatType.BOT)
        assertTrue(PinnedBannerPolicy.canUnpinAll(directChat, isSavedMessages = false, adminRights = null))
        assertTrue(PinnedBannerPolicy.canUnpinAll(savedChat, isSavedMessages = true, adminRights = null))
        assertTrue(PinnedBannerPolicy.canUnpinAll(botChat, isSavedMessages = false, adminRights = null))

        val openGroup = directChat.copy(id = 4L, chatType = ChatType.GROUP)
        assertTrue(PinnedBannerPolicy.canUnpinAll(openGroup, isSavedMessages = false, adminRights = null))

        val lockedGroup =
            directChat.copy(
                id = 5L,
                chatType = ChatType.GROUP,
                secondaryMetadata = ChatSecondaryMetadata(isPinningOffGroup = true),
            )
        assertFalse(PinnedBannerPolicy.canUnpinAll(lockedGroup, isSavedMessages = false, adminRights = null))
        assertFalse(
            PinnedBannerPolicy.canUnpinAll(
                lockedGroup.withSecondaryMetadata { it.copy(myRoleState = 1) },
                isSavedMessages = false,
                adminRights = ChatAdminPinRights(canPinMessages = false),
            ),
        )
        assertTrue(
            PinnedBannerPolicy.canUnpinAll(
                lockedGroup.withSecondaryMetadata { it.copy(myRoleState = 1) },
                isSavedMessages = false,
                adminRights = ChatAdminPinRights(canPinMessages = true),
            ),
        )
        assertTrue(
            PinnedBannerPolicy.canUnpinAll(
                lockedGroup.withSecondaryMetadata { it.copy(myRoleState = 2) },
                isSavedMessages = false,
                adminRights = null,
            ),
        )

        val channel = directChat.copy(id = 6L, chatType = ChatType.CHANNEL)
        assertFalse(PinnedBannerPolicy.canUnpinAll(channel, isSavedMessages = false, adminRights = null))
        assertFalse(
            PinnedBannerPolicy.canUnpinAll(
                channel.withSecondaryMetadata { it.copy(myRoleState = 1) },
                isSavedMessages = false,
                adminRights = ChatAdminPinRights(canEditMessages = false, canPinMessages = true),
            ),
        )
        assertTrue(
            PinnedBannerPolicy.canUnpinAll(
                channel.withSecondaryMetadata { it.copy(myRoleState = 1) },
                isSavedMessages = false,
                adminRights = ChatAdminPinRights(canEditMessages = true),
            ),
        )
        assertTrue(
            PinnedBannerPolicy.canUnpinAll(
                channel.withSecondaryMetadata { it.copy(myRoleState = 2) },
                isSavedMessages = false,
                adminRights = null,
            ),
        )
    }
}
