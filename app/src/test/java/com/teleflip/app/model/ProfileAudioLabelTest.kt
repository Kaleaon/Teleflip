package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileAudioLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(ProfileAudioLabel.metaSuffix(false))
        assertNull(ProfileAudioLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · profile audio",
            ProfileAudioLabel.metaSuffix(true),
        )
        assertEquals(
            "profile audio",
            ProfileAudioLabel.contentDescription(true),
        )
    }
}
