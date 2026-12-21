package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactPhotoSetByYouLabelTest {
    @Test
    fun photoByYouShowsSuffixAndSpokenForm() {
        assertEquals(" · photo set by you", ContactPhotoSetByYouLabel.metaSuffix(true))
        assertEquals("photo set by you", ContactPhotoSetByYouLabel.contentDescription(true))
    }

    @Test
    fun ownOrUnknownPhotoRendersNothing() {
        assertNull(ContactPhotoSetByYouLabel.metaSuffix(false))
        assertNull(ContactPhotoSetByYouLabel.contentDescription(false))
    }
}
