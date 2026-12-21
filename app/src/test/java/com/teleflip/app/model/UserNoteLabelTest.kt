package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserNoteLabelTest {
    @Test
    fun noteShowsSuffixAndSpokenForm() {
        assertEquals(" · you have a note", UserNoteLabel.metaSuffix(true))
        assertEquals("you have a note on this contact", UserNoteLabel.contentDescription(true))
    }

    @Test
    fun noNoteRendersNothing() {
        assertNull(UserNoteLabel.metaSuffix(false))
        assertNull(UserNoteLabel.contentDescription(false))
    }
}
