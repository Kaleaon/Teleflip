package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestrictedVoiceNotesLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(RestrictedVoiceNotesLabel.metaSuffix(false).resolveForTest())
        assertNull(RestrictedVoiceNotesLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · voice notes restricted",
            RestrictedVoiceNotesLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "voice and video notes restricted",
            RestrictedVoiceNotesLabel.contentDescription(true).resolveForTest(),
        )
    }
}
