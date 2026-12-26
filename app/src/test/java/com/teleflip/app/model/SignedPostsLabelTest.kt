package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignedPostsLabelTest {
    @Test
    fun signedChannelShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 signed posts",
            SignedPostsLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "signed posts",
            SignedPostsLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(SignedPostsLabel.metaSuffix(false).resolveForTest())
        assertNull(SignedPostsLabel.contentDescription(false).resolveForTest())
    }
}
