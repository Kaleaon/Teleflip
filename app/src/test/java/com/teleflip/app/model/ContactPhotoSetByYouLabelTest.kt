package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactPhotoSetByYouLabelTest {
    @Test
    fun photoByYouShowsSuffixAndSpokenForm() {
        assertEquals(" · photo set by you", ContactPhotoSetByYouLabel.metaSuffix(true).resolveForTest())
        assertEquals("photo set by you", ContactPhotoSetByYouLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun ownOrUnknownPhotoRendersNothing() {
        assertNull(ContactPhotoSetByYouLabel.metaSuffix(false).resolveForTest())
        assertNull(ContactPhotoSetByYouLabel.contentDescription(false).resolveForTest())
    }
}
