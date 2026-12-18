package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserAccessLabelTest {
    @Test
    fun inaccessibleUserShowsSuffixAndSpokenHint() {
        assertEquals(" · no access", UserAccessLabel.metaSuffix(isInaccessibleUser = true))
        assertEquals(
            "user not accessible",
            UserAccessLabel.contentDescription(isInaccessibleUser = true),
        )
    }

    @Test
    fun accessibleUserStaysSilent() {
        assertNull(UserAccessLabel.metaSuffix(isInaccessibleUser = false))
        assertNull(UserAccessLabel.contentDescription(isInaccessibleUser = false))
    }
}
