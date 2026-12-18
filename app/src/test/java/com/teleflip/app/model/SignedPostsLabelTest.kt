package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignedPostsLabelTest {
    @Test
    fun signedChannelShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 signed posts",
            SignedPostsLabel.metaSuffix(true),
        )
        assertEquals(
            "signed posts",
            SignedPostsLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(SignedPostsLabel.metaSuffix(false))
        assertNull(SignedPostsLabel.contentDescription(false))
    }
}
