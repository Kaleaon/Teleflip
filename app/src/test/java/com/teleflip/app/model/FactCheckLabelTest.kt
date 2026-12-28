package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FactCheckLabelTest {
    @Test
    fun noNoteRendersNothing() {
        assertNull(FactCheckLabel.bodyBlock("", "US").resolveForTest())
        assertNull(FactCheckLabel.contentDescription("  \n ", "").resolveForTest())
    }

    @Test
    fun noteRendersWithCountryInBodyAndSpokenForm() {
        assertEquals(
            "🔎 Fact check (US): The claim is false.",
            FactCheckLabel.bodyBlock("The claim is false.", "us").resolveForTest(),
        )
        assertEquals(
            "fact check for US: The claim is false.",
            FactCheckLabel.contentDescription("The claim is false.", " US ").resolveForTest(),
        )
    }

    @Test
    fun noteWithoutCountryAndWhitespaceFlattened() {
        assertEquals(
            "🔎 Fact check: Missing context here.",
            FactCheckLabel.bodyBlock("Missing\n  context   here.", "").resolveForTest(),
        )
        assertEquals(
            "fact check: Missing context here.",
            FactCheckLabel.contentDescription("Missing context here.", " ").resolveForTest(),
        )
    }
}
