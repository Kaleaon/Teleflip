package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestrictsNewChatsLabelTest {
    @Test
    fun restrictingUserShowsSuffixAndSpokenHint() {
        assertEquals(" · restricts new chats", RestrictsNewChatsLabel.metaSuffix(true).resolveForTest())
        assertEquals("restricts new chats", RestrictsNewChatsLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unrestrictedUserStaysSilent() {
        assertNull(RestrictsNewChatsLabel.metaSuffix(false).resolveForTest())
        assertNull(RestrictsNewChatsLabel.contentDescription(false).resolveForTest())
    }
}
