package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotPrivacyPolicyLabelTest {
    @Test
    fun botWithPolicyShowsUrlSuffixAndSpokenForm() {
        assertEquals(" \u00b7 privacy policy: https://example.com/privacy", BotPrivacyPolicyLabel.metaSuffix("https://example.com/privacy").resolveForTest())
        assertEquals("privacy policy: https://example.com/privacy", BotPrivacyPolicyLabel.contentDescription(" https://example.com/privacy ").resolveForTest())
        assertEquals("https://example.com/privacy", BotPrivacyPolicyLabel.normalize(" https://example.com/privacy\n"))
    }

    @Test
    fun unknownOrBlankUrlRendersNothing() {
        assertNull(BotPrivacyPolicyLabel.metaSuffix("").resolveForTest())
        assertNull(BotPrivacyPolicyLabel.contentDescription("  ").resolveForTest())
        assertEquals("", BotPrivacyPolicyLabel.normalize(null))
        assertEquals("", BotPrivacyPolicyLabel.normalize(" \t "))
    }
}
