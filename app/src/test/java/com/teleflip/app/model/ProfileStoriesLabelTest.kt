package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileStoriesLabelTest {
    @Test
    fun profileStoriesShowsSuffixAndSpokenHint() {
        assertEquals(
            " · profile stories",
            ProfileStoriesLabel.metaSuffix(true),
        )
        assertEquals(
            "has profile stories",
            ProfileStoriesLabel.contentDescription(true),
        )
    }

    @Test
    fun noProfileStoriesRendersNothing() {
        assertNull(ProfileStoriesLabel.metaSuffix(false))
        assertNull(ProfileStoriesLabel.contentDescription(false))
    }
}
