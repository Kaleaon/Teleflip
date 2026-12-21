package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BasicGroupCreatorLabelTest {
    @Test
    fun ownGroupShowsSuffixAndSpokenHint() {
        assertTrue(BasicGroupCreatorLabel.isCreator(42L, 42L))
        assertEquals(" · created by you", BasicGroupCreatorLabel.metaSuffix(true))
        assertEquals("created by you", BasicGroupCreatorLabel.contentDescription(true))
    }

    @Test
    fun otherOrUnknownCreatorRendersNothing() {
        assertFalse(BasicGroupCreatorLabel.isCreator(42L, 7L))
        assertFalse(BasicGroupCreatorLabel.isCreator(42L, null))
        assertFalse(BasicGroupCreatorLabel.isCreator(0L, 0L))
        assertNull(BasicGroupCreatorLabel.metaSuffix(false))
        assertNull(BasicGroupCreatorLabel.contentDescription(false))
    }
}
