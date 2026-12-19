package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileAccentColorLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(ProfileAccentColorLabel.metaSuffix(false))
        assertNull(ProfileAccentColorLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · profile accent color",
            ProfileAccentColorLabel.metaSuffix(true),
        )
        assertEquals(
            "has profile accent color",
            ProfileAccentColorLabel.contentDescription(true),
        )
    }
}
