package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublicPhotoLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PublicPhotoLabel.metaSuffix(false).resolveForTest())
        assertNull(PublicPhotoLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · public photo",
            PublicPhotoLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "public photo",
            PublicPhotoLabel.contentDescription(true).resolveForTest(),
        )
    }
}
