package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalPhotoLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PersonalPhotoLabel.metaSuffix(false))
        assertNull(PersonalPhotoLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · personal photo",
            PersonalPhotoLabel.metaSuffix(true),
        )
        assertEquals(
            "personal photo",
            PersonalPhotoLabel.contentDescription(true),
        )
    }
}
