package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PollAddOptionPolicyTest {
    @Test
    fun openRegularPollOffersAddOption() {
        assertTrue(
            PollAddOptionPolicy.canOffer(
                isQuiz = false,
                isClosed = false,
                canAddOption = true,
            ),
        )
    }

    @Test
    fun pollThatForbidsAddingNeverOffersAddOption() {
        assertFalse(
            PollAddOptionPolicy.canOffer(
                isQuiz = false,
                isClosed = false,
                canAddOption = false,
            ),
        )
    }

    @Test
    fun quizAndClosedPollsNeverOfferAddOption() {
        assertFalse(PollAddOptionPolicy.canOffer(true, false, true))
        assertFalse(PollAddOptionPolicy.canOffer(false, true, true))
        assertFalse(PollAddOptionPolicy.canOffer(true, true, true))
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
