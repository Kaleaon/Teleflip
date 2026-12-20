package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserRatingLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(UserRatingLabel.metaSuffix(0, false))
        assertNull(UserRatingLabel.contentDescription(0, false))
        assertNull(UserRatingLabel.metaSuffix(-1, false))
        assertNull(UserRatingLabel.contentDescription(-1, false))
        assertNull(UserRatingLabel.metaSuffix(0, true))
        assertNull(UserRatingLabel.contentDescription(0, true))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · rating level 3",
            UserRatingLabel.metaSuffix(3, false),
        )
        assertEquals(
            "Telegram rating level 3",
            UserRatingLabel.contentDescription(3, false),
        )
        assertEquals(
            " · rating level 3 (maximum)",
            UserRatingLabel.metaSuffix(3, true),
        )
        assertEquals(
            "Telegram rating level 3, maximum level reached",
            UserRatingLabel.contentDescription(3, true),
        )
    }
}
