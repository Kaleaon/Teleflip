// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoNoteSpecTest {
    @Test
    fun durationClampsToOneMinuteCap() {
        assertEquals(1, VideoNoteSpec.clampDurationSeconds(0))
        assertEquals(1, VideoNoteSpec.clampDurationSeconds(999))
        assertEquals(7, VideoNoteSpec.clampDurationSeconds(7_400))
        assertEquals(60, VideoNoteSpec.clampDurationSeconds(60_000))
        assertEquals(60, VideoNoteSpec.clampDurationSeconds(95_000))
    }

    @Test
    fun autoStopFiresAtTheCap() {
        assertFalse(VideoNoteSpec.shouldAutoStop(59_999))
        assertTrue(VideoNoteSpec.shouldAutoStop(60_000))
        assertTrue(VideoNoteSpec.shouldAutoStop(61_000))
    }

    @Test
    fun remainingCountsDownToZero() {
        assertEquals(60, VideoNoteSpec.remainingSeconds(0))
        assertEquals(53, VideoNoteSpec.remainingSeconds(7_400))
        assertEquals(0, VideoNoteSpec.remainingSeconds(60_000))
        assertEquals(0, VideoNoteSpec.remainingSeconds(90_000))
    }

    @Test
    fun sendableNeedsDurationInsideCapAndBytes() {
        assertTrue(VideoNoteSpec.isSendable(1, 10_000))
        assertTrue(VideoNoteSpec.isSendable(60, 10_000))
        assertFalse(VideoNoteSpec.isSendable(0, 10_000))
        assertFalse(VideoNoteSpec.isSendable(61, 10_000))
        assertFalse(VideoNoteSpec.isSendable(10, 0))
    }

    @Test
    fun squareLengthPicksClosestToTarget() {
        val sizes =
            listOf(
                1920 to 1080,
                640 to 640,
                384 to 384,
                320 to 240,
                240 to 240,
            )
        assertEquals(384, VideoNoteSpec.chooseSquareLength(sizes))
    }

    @Test
    fun squareLengthTieTakesSmallerSide() {
        // 320 and 448 are both 64 away from the 384 target.
        assertEquals(320, VideoNoteSpec.chooseSquareLength(listOf(448 to 448, 320 to 320)))
    }

    @Test
    fun squareLengthRejectsOutOfRangeAndNonSquare() {
        assertNull(VideoNoteSpec.chooseSquareLength(emptyList()))
        assertNull(VideoNoteSpec.chooseSquareLength(listOf(1280 to 720, 176 to 176)))
        assertNull(VideoNoteSpec.chooseSquareLength(listOf(720 to 720)))
        assertEquals(640, VideoNoteSpec.chooseSquareLength(listOf(640 to 640, 720 to 720)))
        assertEquals(240, VideoNoteSpec.chooseSquareLength(listOf(240 to 240, 176 to 176)))
    }

    @Test
    fun elapsedLabelCapsAtOneMinute() {
        assertEquals("0:00", VideoNoteSpec.elapsedLabel(0))
        assertEquals("0:07", VideoNoteSpec.elapsedLabel(7_400))
        assertEquals("0:59", VideoNoteSpec.elapsedLabel(59_900))
        assertEquals("1:00", VideoNoteSpec.elapsedLabel(60_000))
        assertEquals("1:00", VideoNoteSpec.elapsedLabel(125_000))
    }
}
