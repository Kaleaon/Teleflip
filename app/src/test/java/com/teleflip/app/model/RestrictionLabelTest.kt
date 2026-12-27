package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictionLabelTest {
    @Test
    fun unrestrictedRendersNothing() {
        assertNull(RestrictionLabel.metaSuffix(false, "").resolveForTest())
        assertNull(RestrictionLabel.metaSuffix(false, "   ").resolveForTest())
        assertNull(RestrictionLabel.contentDescription(false, "").resolveForTest())
    }

    @Test
    fun sensitiveRendersInMetaAndSpokenForm() {
        assertEquals(" · sensitive", RestrictionLabel.metaSuffix(true, "").resolveForTest())
        assertEquals(
            "sensitive content",
            RestrictionLabel.contentDescription(true, "").resolveForTest(),
        )
    }

    @Test
    fun reasonOnlyRendersRestrictedWithReasonSpoken() {
        assertEquals(
            " · restricted",
            RestrictionLabel.metaSuffix(false, "Copyright claim").resolveForTest(),
        )
        assertEquals(
            "restricted: Copyright claim",
            RestrictionLabel.contentDescription(false, "Copyright\n  claim").resolveForTest(),
        )
        assertEquals(
            "sensitive content: Graphic violence",
            RestrictionLabel.contentDescription(true, "Graphic violence").resolveForTest(),
        )
    }

    @Test
    fun longReasonIsCappedInSpokenForm() {
        val spoken =
            RestrictionLabel.contentDescription(false, "x".repeat(200)).resolveForTest()
        assertTrue(spoken!!.length < 140)
        assertTrue(spoken.endsWith("…"))
    }
}
