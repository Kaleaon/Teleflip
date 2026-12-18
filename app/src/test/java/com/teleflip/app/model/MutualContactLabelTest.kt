package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MutualContactLabelTest {
    @Test
    fun mutualContactShowsSuffixAndSpokenHint() {
        assertEquals(" · mutual contact", MutualContactLabel.metaSuffix(true))
        assertEquals("mutual contact", MutualContactLabel.contentDescription(true))
    }

    @Test
    fun nonMutualStaysSilent() {
        assertNull(MutualContactLabel.metaSuffix(false))
        assertNull(MutualContactLabel.contentDescription(false))
    }
}
