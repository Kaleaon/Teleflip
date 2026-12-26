package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnimatedChatPhotoLabelTest {
    @Test
    fun animatedPhotoShowsSuffixAndSpokenForm() {
        assertEquals(" · animated chat photo", AnimatedChatPhotoLabel.metaSuffix(true).resolveForTest())
        assertEquals("animated chat photo", AnimatedChatPhotoLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun stillOrUnknownPhotoRendersNothing() {
        assertNull(AnimatedChatPhotoLabel.metaSuffix(false).resolveForTest())
        assertNull(AnimatedChatPhotoLabel.contentDescription(false).resolveForTest())
    }
}
