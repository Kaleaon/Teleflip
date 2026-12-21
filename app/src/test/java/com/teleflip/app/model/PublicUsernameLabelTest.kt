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
        assertEquals(" \u00b7 @linkpoint_flip", PublicUsernameLabel.metaSuffix("linkpoint_flip"))
        assertEquals(
            "public username @linkpoint_flip",
            PublicUsernameLabel.contentDescription("linkpoint_flip"),
        )
    }

    @Test
    fun collectibleUsernameRendersSuffixAndSpokenHint() {
        assertEquals(true, PublicUsernameLabel.hasCollectible(arrayOf("rare_name")))
        assertEquals(false, PublicUsernameLabel.hasCollectible(null))
        assertEquals(false, PublicUsernameLabel.hasCollectible(arrayOf("", "bad name")))
        assertEquals(" \u00b7 collectible username", PublicUsernameLabel.collectibleMetaSuffix(true))
        assertEquals("has a collectible username", PublicUsernameLabel.collectibleContentDescription(true))
        assertNull(PublicUsernameLabel.collectibleMetaSuffix(false))
        assertNull(PublicUsernameLabel.collectibleContentDescription(false))
    }

    @Test
    fun disabledUsernameRendersSuffixAndSpokenHint() {
        assertEquals(true, PublicUsernameLabel.hasDisabled(arrayOf("old_name")))
        assertEquals(false, PublicUsernameLabel.hasDisabled(null))
        assertEquals(false, PublicUsernameLabel.hasDisabled(arrayOf("", "bad name")))
        assertEquals(" \u00b7 disabled username", PublicUsernameLabel.disabledMetaSuffix(true))
        assertEquals("has a disabled username", PublicUsernameLabel.disabledContentDescription(true))
        assertNull(PublicUsernameLabel.disabledMetaSuffix(false))
        assertNull(PublicUsernameLabel.disabledContentDescription(false))
    }

    @Test
    fun privateChatRendersNothing() {
        assertEquals("", PublicUsernameLabel.normalize(null))
        assertEquals("", PublicUsernameLabel.normalize(emptyArray()))
        assertEquals("", PublicUsernameLabel.normalize(arrayOf("", "bad name")))
        assertNull(PublicUsernameLabel.metaSuffix(""))
        assertNull(PublicUsernameLabel.contentDescription("  "))
    }
}
