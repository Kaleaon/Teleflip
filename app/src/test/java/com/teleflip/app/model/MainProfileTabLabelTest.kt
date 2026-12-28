package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainProfileTabLabelTest {
    @Test
    fun deliberateTabShowsSuffixAndSpokenHint() {
        assertEquals(1, MainProfileTabLabel.stateOf(TdApi.ProfileTabGifts()))
        assertEquals(7, MainProfileTabLabel.stateOf(TdApi.ProfileTabMusic()))
        assertEquals(
            " · profile opens on gifts",
            MainProfileTabLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            "profile opens on media",
            MainProfileTabLabel.contentDescription(2).resolveForTest(),
        )
    }

    @Test
    fun postsOrUnknownRendersNothing() {
        assertEquals(0, MainProfileTabLabel.stateOf(TdApi.ProfileTabPosts()))
        assertEquals(0, MainProfileTabLabel.stateOf(null))
        assertNull(MainProfileTabLabel.metaSuffix(0).resolveForTest())
        assertNull(MainProfileTabLabel.contentDescription(0).resolveForTest())
        assertNull(MainProfileTabLabel.metaSuffix(99).resolveForTest())
    }
}
