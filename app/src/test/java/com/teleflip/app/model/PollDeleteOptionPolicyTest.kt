package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PollDeleteOptionPolicyTest {
    private fun options(): List<PollOption> =
        listOf(
            PollOption(text = "Red", id = "1"),
            PollOption(text = "Blue", id = "2", authorUserId = 7L),
            PollOption(text = "Green", id = "3", authorUserId = 9L),
        )

    @Test
    fun onlyOwnAddedOptionsAreDeletable() {
        val deletable = PollDeleteOptionPolicy.deletableOptions(options(), false, false, 7L)
        assertEquals(listOf("Blue"), deletable.map { it.text })
        assertTrue(PollDeleteOptionPolicy.canOffer(options(), false, false, 7L))
    }

    @Test
    fun quizClosedAndUnknownUserNeverOffer() {
        assertFalse(PollDeleteOptionPolicy.canOffer(options(), true, false, 7L))
        assertFalse(PollDeleteOptionPolicy.canOffer(options(), false, true, 7L))
        assertFalse(PollDeleteOptionPolicy.canOffer(options(), false, false, null))
        assertFalse(PollDeleteOptionPolicy.canOffer(options(), false, false, 0L))
    }

    @Test
    fun twoOptionPollAndBlankIdNeverOffer() {
        val two = options().take(2)
        assertFalse(PollDeleteOptionPolicy.canOffer(two, false, false, 7L))
        val blankId = options().map { if (it.authorUserId == 7L) it.copy(id = "") else it }
        assertFalse(PollDeleteOptionPolicy.canOffer(blankId, false, false, 7L))
    }
}
