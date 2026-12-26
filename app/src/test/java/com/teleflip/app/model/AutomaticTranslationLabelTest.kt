package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutomaticTranslationLabelTest {
    @Test
    fun autoTranslatedChatShowsSuffixAndSpokenHint() {
        assertEquals(
            " · auto-translated",
            AutomaticTranslationLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "messages here are automatically translated",
            AutomaticTranslationLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(AutomaticTranslationLabel.metaSuffix(false).resolveForTest())
        assertNull(AutomaticTranslationLabel.contentDescription(false).resolveForTest())
    }
}
