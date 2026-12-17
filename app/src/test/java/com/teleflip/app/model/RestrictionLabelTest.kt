package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictionLabelTest {
    @Test
    fun unrestrictedRendersNothing() {
        assertNull(RestrictionLabel.metaSuffix(false, ""))
        assertNull(RestrictionLabel.metaSuffix(false, "   "))
        assertNull(RestrictionLabel.contentDescription(false, ""))
    }

    @Test
    fun sensitiveRendersInMetaAndSpokenForm() {
        assertEquals(" · sensitive", RestrictionLabel.metaSuffix(true, ""))
        assertEquals(
            "sensitive content",
            RestrictionLabel.contentDescription(true, ""),
        )
    }

    @Test
    fun reasonOnlyRendersRestrictedWithReasonSpoken() {
        assertEquals(
            " · restricted",
            RestrictionLabel.metaSuffix(false, "Copyright claim"),
        )
        assertEquals(
            "restricted: Copyright claim",
            RestrictionLabel.contentDescription(false, "Copyright\n  claim"),
        )
        assertEquals(
            "sensitive content: Graphic violence",
            RestrictionLabel.contentDescription(true, "Graphic violence"),
        )
    }

    @Test
    fun longReasonIsCappedInSpokenForm() {
        val spoken =
            RestrictionLabel.contentDescription(false, "x".repeat(200))
        assertTrue(spoken!!.length < 140)
        assertTrue(spoken.endsWith("…"))
    }
}
