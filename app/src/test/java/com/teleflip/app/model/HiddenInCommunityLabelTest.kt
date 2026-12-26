package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HiddenInCommunityLabelTest {
    @Test
    fun hiddenShowsSuffixAndSpokenHint() {
        assertEquals(
            " · hidden in community",
            HiddenInCommunityLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "hidden in community",
            HiddenInCommunityLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun listedOrUnknownRendersNothing() {
        assertNull(HiddenInCommunityLabel.metaSuffix(false).resolveForTest())
        assertNull(HiddenInCommunityLabel.contentDescription(false).resolveForTest())
    }
}
