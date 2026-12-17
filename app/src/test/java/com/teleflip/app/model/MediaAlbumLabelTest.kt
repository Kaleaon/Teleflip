package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaAlbumLabelTest {
    @Test
    fun noAlbumRendersNothing() {
        assertNull(MediaAlbumLabel.metaSuffix(0L))
        assertNull(MediaAlbumLabel.contentDescription(0L))
    }

    @Test
    fun albumIsNamed() {
        assertEquals(
            " \u00b7 album",
            MediaAlbumLabel.metaSuffix(123456789L),
        )
        assertEquals(
            "part of a media album",
            MediaAlbumLabel.contentDescription(123456789L),
        )
    }
}
