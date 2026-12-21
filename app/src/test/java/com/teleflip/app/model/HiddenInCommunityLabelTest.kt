package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HiddenInCommunityLabelTest {
    @Test
    fun hiddenShowsSuffixAndSpokenHint() {
        assertEquals(
            " · hidden in community",
            HiddenInCommunityLabel.metaSuffix(true),
        )
        assertEquals(
            "hidden in community",
            HiddenInCommunityLabel.contentDescription(true),
        )
    }

    @Test
    fun listedOrUnknownRendersNothing() {
        assertNull(HiddenInCommunityLabel.metaSuffix(false))
        assertNull(HiddenInCommunityLabel.contentDescription(false))
    }
}
