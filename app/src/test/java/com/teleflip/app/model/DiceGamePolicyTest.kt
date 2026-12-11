package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiceGamePolicyTest {
    @Test
    fun `offers the six telegram dice games`() {
        assertEquals(
            listOf("🎲", "🎯", "🏀", "⚽", "🎳", "🎰"),
            DiceGamePolicy.games.map { it.emoji },
        )
        assertEquals(listOf(6, 6, 5, 5, 6, 64), DiceGamePolicy.games.map { it.maxValue })
    }

    @Test
    fun `only known game emoji are supported`() {
        assertTrue(DiceGamePolicy.isSupported("🎲"))
        assertTrue(DiceGamePolicy.isSupported(" 🎰 "))
        assertFalse(DiceGamePolicy.isSupported("🔥"))
        assertFalse(DiceGamePolicy.isSupported(""))
        assertNull(DiceGamePolicy.gameFor("hello"))
    }

    @Test
    fun `menu labels name the roll range`() {
        assertEquals("🎲 Dice (rolls 1–6)", DiceGamePolicy.menuLabel(DiceGamePolicy.games[0]))
        assertEquals("🎰 Slot machine (rolls 1–64)", DiceGamePolicy.menuLabel(DiceGamePolicy.games[5]))
    }

    @Test
    fun `landed rolls read plainly with top-roll callouts`() {
        assertEquals("🎲 Dice: rolled 4 of 6", DiceGamePolicy.resultLabel("🎲", 4))
        assertEquals("🎯 Darts: rolled 6 of 6 — top roll!", DiceGamePolicy.resultLabel("🎯", 6))
        assertEquals("🎰 Slot machine: rolled 64 of 64 — jackpot!", DiceGamePolicy.resultLabel("🎰", 64))
        assertEquals("🏀 Basketball: rolled 5 of 5 — top roll!", DiceGamePolicy.resultLabel("🏀", 5))
    }

    @Test
    fun `unlanded and unknown rolls stay honest`() {
        assertEquals("🎲 Dice: rolling…", DiceGamePolicy.resultLabel("🎲", 0))
        assertEquals("🎲 Dice: rolling…", DiceGamePolicy.resultLabel("", 0))
        assertEquals("🔥 (3)", DiceGamePolicy.resultLabel("🔥", 3))
        assertEquals("🔥", DiceGamePolicy.resultLabel("🔥", 0))
    }
}
