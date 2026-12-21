package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotDescriptionPhotoLabelTest {
    @Test
    fun botWithDescriptionPhotoShowsSuffixAndSpokenForm() {
        assertEquals(" · bot has description photo", BotDescriptionPhotoLabel.metaSuffix(true))
        assertEquals("bot has description photo", BotDescriptionPhotoLabel.contentDescription(true))
    }

    @Test
    fun unknownOrNoPhotoRendersNothing() {
        assertNull(BotDescriptionPhotoLabel.metaSuffix(false))
        assertNull(BotDescriptionPhotoLabel.contentDescription(false))
    }
}
