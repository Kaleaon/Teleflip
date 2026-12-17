package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProtectedContentLabelTest {
    @Test
    fun savableRendersNothing() {
        assertNull(ProtectedContentLabel.metaSuffix(true))
        assertNull(ProtectedContentLabel.contentDescription(true))
    }

    @Test
    fun protectedIsNamed() {
        assertEquals(
            " · protected",
            ProtectedContentLabel.metaSuffix(false),
        )
        assertEquals(
            "protected content that cannot be saved",
            ProtectedContentLabel.contentDescription(false),
        )
    }
}
