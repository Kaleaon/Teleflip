package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PollAddOptionPolicyTest {
    @Test
    fun openRegularPollOffersAddOption() {
        assertTrue(PollAddOptionPolicy.canOffer(isQuiz = false, isClosed = false))
    }

    @Test
    fun quizAndClosedPollsNeverOfferAddOption() {
        assertFalse(PollAddOptionPolicy.canOffer(isQuiz = true, isClosed = false))
        assertFalse(PollAddOptionPolicy.canOffer(isQuiz = false, isClosed = true))
        assertFalse(PollAddOptionPolicy.canOffer(isQuiz = true, isClosed = true))
    }

    @Test
    fun blankOptionIsRefusedLocally() {
        assertEquals(
            "Option cannot be empty",
            PollAddOptionPolicy.errorFor("   ", listOf("Red", "Blue")),
        )
    }

    @Test
    fun duplicateOptionIsRefusedCaseInsensitively() {
        assertEquals(
            "That option is already on the poll",
            PollAddOptionPolicy.errorFor(" red ", listOf("Red", "Blue")),
        )
    }

    @Test
    fun freshOptionMayBeSentTrimmed() {
        assertNull(PollAddOptionPolicy.errorFor(" Green ", listOf("Red", "Blue")))
        assertEquals("Green", PollAddOptionPolicy.normalized(" Green "))
    }
}
