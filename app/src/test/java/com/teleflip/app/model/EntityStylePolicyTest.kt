package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class EntityStylePolicyTest {
    @Test
    fun namedEntitiesAreBold() {
        for (kind in listOf("bold", "mention", "hashtag", "cashtag", "botcommand")) {
            assertEquals(kind, EntityStylePolicy.Style.BOLD, EntityStylePolicy.styleFor(kind))
        }
    }

    @Test
    fun tappableEntitiesAreUnderlined() {
        val kinds = listOf("underline", "url", "email", "phone", "bankcard", "ton")
        for (kind in kinds) {
            assertEquals(kind, EntityStylePolicy.Style.UNDERLINE, EntityStylePolicy.styleFor(kind))
        }
    }

    @Test
    fun timestampsRenderPlainNotAsLinks() {
        assertEquals(EntityStylePolicy.Style.NONE, EntityStylePolicy.styleFor("timestamp"))
        assertEquals(EntityStylePolicy.Style.NONE, EntityStylePolicy.styleFor("datetime"))
    }

    @Test
    fun basicStylesKeepTheirStyle() {
        assertEquals(EntityStylePolicy.Style.ITALIC, EntityStylePolicy.styleFor("italic"))
        assertEquals(EntityStylePolicy.Style.STRIKE, EntityStylePolicy.styleFor("strike"))
        assertEquals(EntityStylePolicy.Style.CODE, EntityStylePolicy.styleFor("code"))
        assertEquals(EntityStylePolicy.Style.QUOTE, EntityStylePolicy.styleFor("blockquote"))
    }

    @Test
    fun spoilerCustomEmojiAndUnknownGetNoSpan() {
        assertEquals(EntityStylePolicy.Style.NONE, EntityStylePolicy.styleFor("spoiler"))
        assertEquals(EntityStylePolicy.Style.NONE, EntityStylePolicy.styleFor("customemoji"))
        assertEquals(EntityStylePolicy.Style.NONE, EntityStylePolicy.styleFor(""))
        assertEquals(EntityStylePolicy.Style.NONE, EntityStylePolicy.styleFor("future-kind"))
    }
}
