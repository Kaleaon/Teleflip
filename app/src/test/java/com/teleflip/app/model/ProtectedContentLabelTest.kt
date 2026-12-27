package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProtectedContentLabelTest {
    @Test
    fun savableRendersNothing() {
        assertNull(ProtectedContentLabel.metaSuffix(true).resolveForTest())
        assertNull(ProtectedContentLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun protectedIsNamed() {
        assertEquals(
            " · protected",
            ProtectedContentLabel.metaSuffix(false).resolveForTest(),
        )
        assertEquals(
            "protected content that cannot be saved",
            ProtectedContentLabel.contentDescription(false).resolveForTest(),
        )
    }
}
