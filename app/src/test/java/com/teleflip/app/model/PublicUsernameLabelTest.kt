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
    fun privateChatRendersNothing() {
        assertEquals("", PublicUsernameLabel.normalize(null))
        assertEquals("", PublicUsernameLabel.normalize(emptyArray()))
        assertEquals("", PublicUsernameLabel.normalize(arrayOf("", "bad name")))
        assertNull(PublicUsernameLabel.metaSuffix(""))
        assertNull(PublicUsernameLabel.contentDescription("  "))
    }
}
