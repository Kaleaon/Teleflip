package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnimatedChatPhotoLabelTest {
    @Test
    fun animatedPhotoShowsSuffixAndSpokenForm() {
        assertEquals(" · animated chat photo", AnimatedChatPhotoLabel.metaSuffix(true))
        assertEquals("animated chat photo", AnimatedChatPhotoLabel.contentDescription(true))
    }

    @Test
    fun stillOrUnknownPhotoRendersNothing() {
        assertNull(AnimatedChatPhotoLabel.metaSuffix(false))
        assertNull(AnimatedChatPhotoLabel.contentDescription(false))
    }
}
