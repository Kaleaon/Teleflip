package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserAccessLabelTest {
    @Test
    fun inaccessibleUserShowsSuffixAndSpokenHint() {
        assertEquals(" · no access", UserAccessLabel.metaSuffix(isInaccessibleUser = true).resolveForTest())
        assertEquals(
            "user not accessible",
            UserAccessLabel.contentDescription(isInaccessibleUser = true).resolveForTest(),
        )
    }

    @Test
    fun accessibleUserStaysSilent() {
        assertNull(UserAccessLabel.metaSuffix(isInaccessibleUser = false).resolveForTest())
        assertNull(UserAccessLabel.contentDescription(isInaccessibleUser = false).resolveForTest())
    }
}
