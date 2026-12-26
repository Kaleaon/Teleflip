package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileAudioLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(ProfileAudioLabel.metaSuffix(false).resolveForTest())
        assertNull(ProfileAudioLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · profile audio",
            ProfileAudioLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "profile audio",
            ProfileAudioLabel.contentDescription(true).resolveForTest(),
        )
    }
}
