package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SupergroupCreatedLabelTest {
    @Test
    fun datedChatShowsSuffixAndSpokenHint() {
        // 2020-01-01T00:00:00Z
        assertEquals(
            " \u00b7 since 2020",
            SupergroupCreatedLabel.metaSuffix(1577836800),
        )
        assertEquals(
            "created in 2020",
            SupergroupCreatedLabel.contentDescription(1577836800),
        )
    }

    @Test
    fun unknownDateRendersNothing() {
        assertNull(SupergroupCreatedLabel.metaSuffix(0))
        assertNull(SupergroupCreatedLabel.contentDescription(0))
        assertNull(SupergroupCreatedLabel.metaSuffix(-1))
        assertNull(SupergroupCreatedLabel.contentDescription(-1))
    }
}
