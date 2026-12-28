package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PollOptionAddedLabelTest {
    @Test
    fun knownAdditionDateShowsLabelAndSuffix() {
        val epoch = 1_700_000_000
        val date =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(epoch * 1000L))
        assertEquals("added $date", PollOptionAddedLabel.addedLabel(epoch).resolveForTest())
        assertEquals(" · added $date", PollOptionAddedLabel.lineSuffix(epoch).resolveForTest())
    }

    @Test
    fun unknownAdditionDateRendersNothing() {
        assertNull(PollOptionAddedLabel.addedLabel(0).resolveForTest())
        assertEquals("", PollOptionAddedLabel.lineSuffix(0).resolveForTest())
        assertNull(PollOptionAddedLabel.addedLabel(-5).resolveForTest())
        assertEquals("", PollOptionAddedLabel.lineSuffix(-5).resolveForTest())
    }

    @Test
    fun pollOptionDefaultsToUnknownAdditionDate() {
        val option = PollOption(text = "Red")
        assertEquals(0, option.additionDate)
        val dated = option.copy(additionDate = 1_700_000_000)
        assertTrue(PollOptionAddedLabel.lineSuffix(dated.additionDate).resolveForTest().startsWith(" · added "))
    }
}
