package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FactCheckLabelTest {
    @Test
    fun noNoteRendersNothing() {
        assertNull(FactCheckLabel.bodyBlock("", "US"))
        assertNull(FactCheckLabel.contentDescription("  \n ", ""))
    }

    @Test
    fun noteRendersWithCountryInBodyAndSpokenForm() {
        assertEquals(
            "🔎 Fact check (US): The claim is false.",
            FactCheckLabel.bodyBlock("The claim is false.", "us"),
        )
        assertEquals(
            "fact check for US: The claim is false.",
            FactCheckLabel.contentDescription("The claim is false.", " US "),
        )
    }

    @Test
    fun noteWithoutCountryAndWhitespaceFlattened() {
        assertEquals(
            "🔎 Fact check: Missing context here.",
            FactCheckLabel.bodyBlock("Missing\n  context   here.", ""),
        )
        assertEquals(
            "fact check: Missing context here.",
            FactCheckLabel.contentDescription("Missing context here.", " "),
        )
    }
}
