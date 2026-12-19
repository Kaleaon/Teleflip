package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagEditableLabelTest {
    @Test
    fun tagEditableGroupShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can edit tag",
            TagEditableLabel.metaSuffix(true),
        )
        assertEquals(
            "you can edit your member tag",
            TagEditableLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryGroupRendersNothing() {
        assertNull(TagEditableLabel.metaSuffix(false))
        assertNull(TagEditableLabel.contentDescription(false))
    }
}
