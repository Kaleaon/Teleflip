package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileAccentColorLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(ProfileAccentColorLabel.metaSuffix(false).resolveForTest())
        assertNull(ProfileAccentColorLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · profile accent color",
            ProfileAccentColorLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has profile accent color",
            ProfileAccentColorLabel.contentDescription(true).resolveForTest(),
        )
    }
}
