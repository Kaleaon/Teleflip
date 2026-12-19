package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserRatingLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(UserRatingLabel.metaSuffix(0))
        assertNull(UserRatingLabel.contentDescription(0))
        assertNull(UserRatingLabel.metaSuffix(-1))
        assertNull(UserRatingLabel.contentDescription(-1))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · rating level 3",
            UserRatingLabel.metaSuffix(3),
        )
        assertEquals(
            "Telegram rating level 3",
            UserRatingLabel.contentDescription(3),
        )
    }
}
