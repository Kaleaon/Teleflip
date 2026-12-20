// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatFolderInvitePolicyTest {
    @Test
    fun parsesValidHttpsAndHttpAddlistLinks() {
        assertEquals(
            "https://t.me/addlist/workTeam26",
            ChatFolderInvitePolicy.parseInviteLink("https://t.me/addlist/workTeam26"),
        )
        assertEquals(
            "https://t.me/addlist/work_News-1",
            ChatFolderInvitePolicy.parseInviteLink("http://telegram.me/addlist/work_News-1"),
        )
        assertEquals(
            "https://t.me/addlist/abc123",
            ChatFolderInvitePolicy.parseInviteLink("https://www.t.me/addlist/abc123?utm=1#top"),
        )
        assertEquals(
            "https://t.me/addlist/XYZ_99",
            ChatFolderInvitePolicy.parseInviteLink("https://www.telegram.me/ADDLIST/XYZ_99/"),
        )
    }

    @Test
    fun parsesSchemelessAndTgAddlistLinks() {
        assertEquals(
            "https://t.me/addlist/workTeam26",
            ChatFolderInvitePolicy.parseInviteLink("t.me/addlist/workTeam26"),
        )
        assertEquals(
            "https://t.me/addlist/workTeam26",
            ChatFolderInvitePolicy.parseInviteLink("telegram.me/addlist/workTeam26"),
        )
        assertEquals(
            "https://t.me/addlist/workTeam26",
            ChatFolderInvitePolicy.parseInviteLink("tg://addlist?slug=workTeam26"),
        )
        assertEquals(
            "https://t.me/addlist/aB_1-2",
            ChatFolderInvitePolicy.parseInviteLink("TG://ADDLIST?foo=bar&SLUG=aB_1-2#frag"),
        )
    }

    @Test
    fun rejectsMalformedAndNonFolderLinks() {
        val invalid =
            listOf(
                null,
                "",
                "   ",
                "t.me/addlist",
                "t.me/addlist/",
                "https://t.me/addlist/slug/extra",
                "https://t.me/addlist/bad!slug",
                "tg://addlist",
                "tg://addlist?slug=",
                "tg://addlist?slug=bad%20slug",
                "https://example.com/addlist/workTeam26",
                "ftp://t.me/addlist/workTeam26",
                "https://t.me/someuser",
                "https://t.me/addlist/a b",
            )
        invalid.forEach { raw ->
            assertNull("Expected null for '$raw'", ChatFolderInvitePolicy.parseInviteLink(raw))
        }
    }

    @Test
    fun identifiesFolderInviteRoutesEvenWhenMalformed() {
        assertTrue(ChatFolderInvitePolicy.isFolderInviteRoute("https://t.me/addlist/"))
        assertTrue(ChatFolderInvitePolicy.isFolderInviteRoute("t.me/addlist"))
        assertTrue(ChatFolderInvitePolicy.isFolderInviteRoute("telegram.me/addlist/bad!slug"))
        assertTrue(ChatFolderInvitePolicy.isFolderInviteRoute("tg://addlist"))
        assertTrue(ChatFolderInvitePolicy.isFolderInviteRoute("TG://ADDLIST?slug="))

        assertFalse(ChatFolderInvitePolicy.isFolderInviteRoute("https://t.me/someuser"))
        assertFalse(ChatFolderInvitePolicy.isFolderInviteRoute("tg://resolve?domain=addlist"))
        assertFalse(ChatFolderInvitePolicy.isFolderInviteRoute("https://example.com/addlist/abc"))
        assertFalse(ChatFolderInvitePolicy.isFolderInviteRoute(""))
    }

    @Test
    fun formatsDisplayUrlAndLinkSummary() {
        assertEquals(
            "t.me/addlist/workTeam26",
            ChatFolderInvitePolicy.displayUrl("https://t.me/addlist/workTeam26"),
        )
        assertEquals(
            "t.me/addlist/workTeam26 · 1 chat",
            ChatFolderInvitePolicy.formatLinkSummary("https://t.me/addlist/workTeam26", 1),
        )
        assertEquals(
            "t.me/addlist/workTeam26 · 4 chats",
            ChatFolderInvitePolicy.formatLinkSummary("https://t.me/addlist/workTeam26", 4),
        )
    }

    @Test
    fun checksShareabilityEligibilityRules() {
        val eligible = ChatFolderModel(id = 1, title = "Work", includedChatIds = setOf(101L, 102L))
        assertNull(ChatFolderInvitePolicy.checkShareabilityIssue(eligible))

        val withCategory = ChatFolderModel(id = 2, title = "Groups", rules = ChatFolderRules(includeGroups = true))
        assertNotNull(ChatFolderInvitePolicy.checkShareabilityIssue(withCategory))

        val withExcludeRule =
            ChatFolderModel(
                id = 3,
                title = "Work",
                includedChatIds = setOf(101L),
                rules = ChatFolderRules(excludeMuted = true),
            )
        assertNotNull(ChatFolderInvitePolicy.checkShareabilityIssue(withExcludeRule))

        val withExcludedChat =
            ChatFolderModel(
                id = 4,
                title = "Work",
                includedChatIds = setOf(101L),
                excludedChatIds = setOf(102L),
            )
        assertNotNull(ChatFolderInvitePolicy.checkShareabilityIssue(withExcludedChat))
    }

    @Test
    fun formatsTdLibErrorsToPlainTextMessages() {
        assertTrue(ChatFolderInvitePolicy.formatError("INVITE_SLUG_EXPIRED").contains("expired", ignoreCase = true))
        assertTrue(ChatFolderInvitePolicy.formatError("INVITE_SLUG_INVALID").contains("invalid", ignoreCase = true))
        assertTrue(ChatFolderInvitePolicy.formatError("CHATLISTS_TOO_MUCH").contains("maximum", ignoreCase = true))
        assertTrue(ChatFolderInvitePolicy.formatError("FILTER_NOT_SUPPORTED").contains("cannot be shared", ignoreCase = true))
        assertTrue(ChatFolderInvitePolicy.formatError("CHAT_ADMIN_REQUIRED").contains("permission", ignoreCase = true))
        assertEquals("Could not complete folder link action.", ChatFolderInvitePolicy.formatError(""))
        assertEquals("Could not complete folder link action.", ChatFolderInvitePolicy.formatError("CUSTOM_ERR"))
    }
}
