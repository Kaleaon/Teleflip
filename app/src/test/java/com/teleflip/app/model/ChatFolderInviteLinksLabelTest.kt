package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatFolderInviteLinksLabelTest {
    @Test
    fun ownInviteLinksShowSuffixAndSpokenHint() {
        assertEquals(
            " • your invite links",
            ChatFolderInviteLinksLabel.summarySuffix(true).resolveForTest(),
        )
        assertEquals(
            "has your invite links",
            ChatFolderInviteLinksLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noOwnInviteLinksRendersNothing() {
        assertNull(ChatFolderInviteLinksLabel.summarySuffix(false).resolveForTest())
        assertNull(ChatFolderInviteLinksLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun folderSummaryCarriesOwnInviteLinksOnlyWhenPresent() {
        val shared = ChatFolderModel(id = 7, title = "Work", hasMyInviteLinks = true)
        assertTrue(ChatFolderPolicy.summarizeRules(shared).resolveForTest().endsWith(" • your invite links"))
        val plain = ChatFolderModel(id = 8, title = "Play")
        assertFalse(plain.hasMyInviteLinks)
        assertFalse(ChatFolderPolicy.summarizeRules(plain).resolveForTest().contains("invite links"))
    }
}
