package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InfoLockedLabelTest {
    @Test
    fun infoLockedAddsSuffixAndSpokenNote() {
        assertEquals(
            " · info locked",
            InfoLockedLabel.metaSuffix(true),
        )
        assertEquals(
            "you cannot change this group's name, photo or description",
            InfoLockedLabel.contentDescription(true),
        )
    }

    @Test
    fun infoEditableRendersNothing() {
        assertNull(InfoLockedLabel.metaSuffix(false))
        assertNull(InfoLockedLabel.contentDescription(false))
    }
}
