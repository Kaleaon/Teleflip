package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ChatEventLogPolicyTest {
    @Test
    fun accessGating_allowsSupergroupCreatorAndAdminOnly() {
        assertTrue(ChatEventLogPolicy.canViewEventLog(true, GroupInfoEditPolicy.SelfStatus.CREATOR))
        assertTrue(ChatEventLogPolicy.canViewEventLog(true, GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR))
        assertNull(ChatEventLogPolicy.accessRefusalReason(true, GroupInfoEditPolicy.SelfStatus.CREATOR))
        assertNull(ChatEventLogPolicy.accessRefusalReason(true, GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR))

        assertFalse(ChatEventLogPolicy.canViewEventLog(true, GroupInfoEditPolicy.SelfStatus.MEMBER))
        assertFalse(ChatEventLogPolicy.canViewEventLog(true, GroupInfoEditPolicy.SelfStatus.OTHER))
        assertNotNull(ChatEventLogPolicy.accessRefusalReason(true, GroupInfoEditPolicy.SelfStatus.MEMBER))
        assertTrue(
            ChatEventLogPolicy.accessRefusalReason(true, GroupInfoEditPolicy.SelfStatus.MEMBER)
                .orEmpty()
                .contains("Administrator"),
        )

        assertFalse(ChatEventLogPolicy.canViewEventLog(false, GroupInfoEditPolicy.SelfStatus.CREATOR))
        assertFalse(ChatEventLogPolicy.canViewEventLog(false, GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR))
        assertTrue(
            ChatEventLogPolicy.accessRefusalReason(false, GroupInfoEditPolicy.SelfStatus.CREATOR)
                .orEmpty()
                .contains("supergroups and channels"),
        )
    }

    @Test
    fun filterMapping_roundTripsAllFifteenTdlibFlags() {
        assertEquals(15, ChatEventLogPolicy.FilterKey.values().size)
        for (key in ChatEventLogPolicy.FilterKey.values()) {
            val single = ChatEventLogPolicy.FilterState.only(key)
            val td = ChatEventLogActionFormatter.toTdFilters(single)
            val roundTripped = ChatEventLogActionFormatter.fromTdFilters(td)
            assertEquals("Round-trip mismatch for $key", single, roundTripped)
            assertEquals(1, roundTripped.enabledCount())
            assertTrue("Expected $key enabled", roundTripped.isEnabled(key))
        }
    }

    @Test
    fun filterState_labelsAndHeaderReflectActiveFilters() {
        val all = ChatEventLogPolicy.FilterState.allEnabled()
        assertTrue(all.isAllEnabled())
        assertEquals("Recent Actions", ChatEventLogPolicy.headerTitle(all, null, ""))
        assertEquals("Filter Events: All", ChatEventLogPolicy.filterEventsRowLabel(all))
        assertEquals("Filter by Admin: All Admins", ChatEventLogPolicy.filterAdminRowLabel(null))
        assertEquals("Search Log...", ChatEventLogPolicy.searchRowLabel(""))

        val two =
            ChatEventLogPolicy.FilterState.only(
                ChatEventLogPolicy.FilterKey.MESSAGE_DELETIONS,
                ChatEventLogPolicy.FilterKey.MESSAGE_EDITS,
            )
        assertEquals("Recent Actions (2 filters)", ChatEventLogPolicy.headerTitle(two, null, ""))
        assertEquals("Filter Events: Deletions, Edits", ChatEventLogPolicy.filterEventsRowLabel(two))

        val admin = ChatEventLogPolicy.AdminOption(42L, "Maya", "Admin")
        assertEquals("Filter by Admin: Maya", ChatEventLogPolicy.filterAdminRowLabel(admin))
        assertEquals("Search Log: \"crypto\"", ChatEventLogPolicy.searchRowLabel("crypto"))
        assertEquals("Recent Actions (3 filters)", ChatEventLogPolicy.headerTitle(two, admin, "crypto"))
    }

    @Test
    fun formatAction_handlesDeletedAndEditedMessagesWithFullText() {
        val deletedMsg = textMessage("Free crypto giveaway link http://spam.example")
        val deleted =
            ChatEventLogActionFormatter.formatAction(
                TdApi.ChatEventMessageDeleted(deletedMsg, false),
            )
        assertTrue(deleted.summary.startsWith("deleted message — Free crypto"))
        assertEquals("Deleted a message", deleted.fullDescription)
        assertEquals("Free crypto giveaway link http://spam.example", deleted.deletedMessageText)

        val edited =
            ChatEventLogActionFormatter.formatAction(
                TdApi.ChatEventMessageEdited(
                    textMessage("Meeting at 3pm"),
                    textMessage("Meeting at 4pm"),
                ),
            )
        assertEquals("edited message — Meeting at 4pm", edited.summary)
        assertEquals("Meeting at 3pm", edited.oldMessageText)
        assertEquals("Meeting at 4pm", edited.newMessageText)
    }

    @Test
    fun formatAction_handlesMemberSettingForumAndUnknownSubclasses() {
        val promoted =
            ChatEventLogActionFormatter.formatAction(
                TdApi.ChatEventMemberPromoted(
                    7L,
                    TdApi.ChatMemberStatusMember(),
                    TdApi.ChatMemberStatusAdministrator(),
                ),
            ) { "Sam" }
        assertEquals("promoted Sam to admin", promoted.summary)

        val banned =
            ChatEventLogActionFormatter.formatAction(
                TdApi.ChatEventMemberRestricted(
                    TdApi.MessageSenderUser(8L),
                    TdApi.ChatMemberStatusMember(),
                    TdApi.ChatMemberStatusBanned(0),
                ),
            ) { "Spammer" }
        assertEquals("banned Spammer", banned.summary)

        val slowMode =
            ChatEventLogActionFormatter.formatAction(
                TdApi.ChatEventSlowModeDelayChanged(0, 60),
            )
        assertEquals("set slow mode to 1 minute", slowMode.summary)

        val topic =
            ChatEventLogActionFormatter.formatAction(
                TdApi.ChatEventForumTopicCreated(
                    TdApi.ForumTopicInfo().apply { name = "Announcements" },
                ),
            )
        assertEquals("created topic \"Announcements\"", topic.summary)

        val unknownAction =
            object : TdApi.ChatEventAction() {
                override fun getConstructor(): Int = 0
            }
        val fallback = ChatEventLogActionFormatter.formatAction(unknownAction)
        assertTrue(fallback.summary.isNotBlank())
        assertTrue(fallback.fullDescription.isNotBlank())
    }

    @Test
    fun formatDetailHeader_includesActorTimeDeletedAndEditedSections() {
        val tz = TimeZone.getTimeZone("UTC")
        val editedItem =
            ChatEventLogPolicy.EventItem(
                id = 101L,
                dateSeconds = 1_700_000_000,
                actorUserId = 10L,
                actorName = "Maya",
                summary = "edited message — Meeting at 4pm",
                fullDescription = "Edited a message",
                oldMessageText = "Meeting at 3pm",
                newMessageText = "Meeting at 4pm",
            )
        val detail = ChatEventLogPolicy.formatDetailHeader(editedItem, timeZone = tz)
        assertTrue(detail.contains("Actor: Maya"))
        assertTrue(detail.contains("Action: Edited a message"))
        assertTrue(detail.contains("Before:\nMeeting at 3pm"))
        assertTrue(detail.contains("After:\nMeeting at 4pm"))

        val row = ChatEventLogPolicy.formatRowLabel(editedItem, nowMillis = 1_700_000_000_000L, timeZone = tz)
        assertTrue(row.contains("Maya edited message — Meeting at 4pm"))
    }

    private fun textMessage(text: String): TdApi.Message =
        TdApi.Message().apply {
            content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
        }
}
