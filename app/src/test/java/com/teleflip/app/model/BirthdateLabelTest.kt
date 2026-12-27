package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BirthdateLabelTest {
    @Test
    fun noneOrInvalidRendersNothing() {
        assertEquals(0, BirthdateLabel.codeOf(null))
        assertEquals(0, BirthdateLabel.codeOf(TdApi.Birthdate(0, 0, 0)))
        assertEquals(0, BirthdateLabel.codeOf(TdApi.Birthdate(1, 13, 1992)))
        assertNull(BirthdateLabel.metaSuffix(0, 6, 1).resolveForTest())
        assertNull(BirthdateLabel.metaSuffix(19921301, 6, 1).resolveForTest())
        assertNull(BirthdateLabel.contentDescription(0, 6, 1).resolveForTest())
    }

    @Test
    fun sharedBirthdateRendersDateAndToday() {
        val code = BirthdateLabel.codeOf(TdApi.Birthdate(1, 6, 1992))
        assertEquals(19920601, code)
        assertEquals(" · birthday Jun 1, 1992", BirthdateLabel.metaSuffix(code, 12, 20).resolveForTest())
        assertEquals("birthday June 1, 1992", BirthdateLabel.contentDescription(code, 12, 20).resolveForTest())
        assertEquals(" · birthday today", BirthdateLabel.metaSuffix(code, 6, 1).resolveForTest())
        assertEquals(
            "birthday today, June 1, 1992",
            BirthdateLabel.contentDescription(code, 6, 1).resolveForTest(),
        )
        val noYear = BirthdateLabel.codeOf(TdApi.Birthdate(29, 2, 0))
        assertEquals(229, noYear)
        assertEquals(" · birthday Feb 29", BirthdateLabel.metaSuffix(noYear, 12, 20).resolveForTest())
    }
}
