package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestrictedVoiceNotesLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(RestrictedVoiceNotesLabel.metaSuffix(false))
        assertNull(RestrictedVoiceNotesLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · voice notes restricted",
            RestrictedVoiceNotesLabel.metaSuffix(true),
        )
        assertEquals(
            "voice and video notes restricted",
            RestrictedVoiceNotesLabel.contentDescription(true),
        )
    }
}
