package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestrictsNewChatsLabelTest {
    @Test
    fun restrictingUserShowsSuffixAndSpokenHint() {
        assertEquals(" · restricts new chats", RestrictsNewChatsLabel.metaSuffix(true))
        assertEquals("restricts new chats", RestrictsNewChatsLabel.contentDescription(true))
    }

    @Test
    fun unrestrictedUserStaysSilent() {
        assertNull(RestrictsNewChatsLabel.metaSuffix(false))
        assertNull(RestrictsNewChatsLabel.contentDescription(false))
    }
}
