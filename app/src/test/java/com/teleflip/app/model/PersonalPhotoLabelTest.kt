package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalPhotoLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PersonalPhotoLabel.metaSuffix(false).resolveForTest())
        assertNull(PersonalPhotoLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · personal photo",
            PersonalPhotoLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "personal photo",
            PersonalPhotoLabel.contentDescription(true).resolveForTest(),
        )
    }
}
