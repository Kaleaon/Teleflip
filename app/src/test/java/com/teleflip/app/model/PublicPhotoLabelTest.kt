package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublicPhotoLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PublicPhotoLabel.metaSuffix(false))
        assertNull(PublicPhotoLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · public photo",
            PublicPhotoLabel.metaSuffix(true),
        )
        assertEquals(
            "public photo",
            PublicPhotoLabel.contentDescription(true),
        )
    }
}
