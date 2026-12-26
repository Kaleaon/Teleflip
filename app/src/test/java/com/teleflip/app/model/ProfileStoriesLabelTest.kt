package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileStoriesLabelTest {
    @Test
    fun profileStoriesShowsSuffixAndSpokenHint() {
        assertEquals(
            " · profile stories",
            ProfileStoriesLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has profile stories",
            ProfileStoriesLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noProfileStoriesRendersNothing() {
        assertNull(ProfileStoriesLabel.metaSuffix(false).resolveForTest())
        assertNull(ProfileStoriesLabel.contentDescription(false).resolveForTest())
    }
}
