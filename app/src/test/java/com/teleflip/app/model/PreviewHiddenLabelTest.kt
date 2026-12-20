package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewHiddenLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PreviewHiddenLabel.metaSuffix(false))
        assertNull(PreviewHiddenLabel.contentDescription(false))
    }

    @Test
    fun hiddenRendersSuffixAndSpokenForm() {
        assertEquals(
            " · preview hidden",
            PreviewHiddenLabel.metaSuffix(true),
        )
        assertEquals(
            "notification previews are hidden",
            PreviewHiddenLabel.contentDescription(true),
        )
    }
}
