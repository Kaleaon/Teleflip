package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublicUsernameLabelTest {
    @Test
    fun firstActiveUsernameShowsSuffixAndSpokenHint() {
        assertEquals(
            "linkpoint_flip",
            PublicUsernameLabel.normalize(arrayOf("linkpoint_flip", "other_name")),
        )
        assertEquals(
            "linkpoint_flip",
            PublicUsernameLabel.normalize(arrayOf("  ", "@linkpoint_flip")),
        )
        assertEquals(" \u00b7 @linkpoint_flip", PublicUsernameLabel.metaSuffix("linkpoint_flip").resolveForTest())
        assertEquals(
            "public username @linkpoint_flip",
            PublicUsernameLabel.contentDescription("linkpoint_flip").resolveForTest(),
        )
    }

    @Test
    fun collectibleUsernameRendersSuffixAndSpokenHint() {
        assertEquals(true, PublicUsernameLabel.hasCollectible(arrayOf("rare_name")))
        assertEquals(false, PublicUsernameLabel.hasCollectible(null))
        assertEquals(false, PublicUsernameLabel.hasCollectible(arrayOf("", "bad name")))
        assertEquals(" \u00b7 collectible username", PublicUsernameLabel.collectibleMetaSuffix(true).resolveForTest())
        assertEquals("has a collectible username", PublicUsernameLabel.collectibleContentDescription(true).resolveForTest())
        assertNull(PublicUsernameLabel.collectibleMetaSuffix(false).resolveForTest())
        assertNull(PublicUsernameLabel.collectibleContentDescription(false).resolveForTest())
    }

    @Test
    fun disabledUsernameRendersSuffixAndSpokenHint() {
        assertEquals(true, PublicUsernameLabel.hasDisabled(arrayOf("old_name")))
        assertEquals(false, PublicUsernameLabel.hasDisabled(null))
        assertEquals(false, PublicUsernameLabel.hasDisabled(arrayOf("", "bad name")))
        assertEquals(" \u00b7 disabled username", PublicUsernameLabel.disabledMetaSuffix(true).resolveForTest())
        assertEquals("has a disabled username", PublicUsernameLabel.disabledContentDescription(true).resolveForTest())
        assertNull(PublicUsernameLabel.disabledMetaSuffix(false).resolveForTest())
        assertNull(PublicUsernameLabel.disabledContentDescription(false).resolveForTest())
    }

    @Test
    fun secondaryUsernameRendersSuffixAndSpokenHint() {
        assertEquals(true, SecondaryUsernameLabel.hasSecondary("second_name"))
        assertEquals(false, SecondaryUsernameLabel.hasSecondary(null))
        assertEquals(false, SecondaryUsernameLabel.hasSecondary(""))
        assertEquals(false, SecondaryUsernameLabel.hasSecondary("bad name"))
        assertEquals(" \u00b7 secondary username", SecondaryUsernameLabel.metaSuffix(true).resolveForTest())
        assertEquals("has a secondary username", SecondaryUsernameLabel.contentDescription(true).resolveForTest())
        assertNull(SecondaryUsernameLabel.metaSuffix(false).resolveForTest())
        assertNull(SecondaryUsernameLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun privateChatRendersNothing() {
        assertEquals("", PublicUsernameLabel.normalize(null))
        assertEquals("", PublicUsernameLabel.normalize(emptyArray()))
        assertEquals("", PublicUsernameLabel.normalize(arrayOf("", "bad name")))
        assertNull(PublicUsernameLabel.metaSuffix("").resolveForTest())
        assertNull(PublicUsernameLabel.contentDescription("  ").resolveForTest())
    }
}
