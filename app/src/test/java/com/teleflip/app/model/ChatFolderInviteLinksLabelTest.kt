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
            ChatFolderInviteLinksLabel.summarySuffix(true),
        )
        assertEquals(
            "has your invite links",
            ChatFolderInviteLinksLabel.contentDescription(true),
        )
    }

    @Test
    fun noOwnInviteLinksRendersNothing() {
        assertNull(ChatFolderInviteLinksLabel.summarySuffix(false))
        assertNull(ChatFolderInviteLinksLabel.contentDescription(false))
    }

    @Test
    fun folderSummaryCarriesOwnInviteLinksOnlyWhenPresent() {
        val shared = ChatFolderModel(id = 7, title = "Work", hasMyInviteLinks = true)
        assertTrue(ChatFolderPolicy.summarizeRules(shared).endsWith(" • your invite links"))
        val plain = ChatFolderModel(id = 8, title = "Play")
        assertFalse(plain.hasMyInviteLinks)
        assertFalse(ChatFolderPolicy.summarizeRules(plain).contains("invite links"))
    }
}
