// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

class ForumTopicCreationLabelTest {
    @Test
    fun knownDateRendersCreatedLabel() {
        // 2026-12-22T12:00:00Z
        assertEquals(
            "(created Dec 22, 2026)",
            ForumTopicCreationLabel.label(1797940800, ZoneOffset.UTC).resolveForTest(),
        )
    }

    @Test
    fun unknownDateRendersNothing() {
        assertNull(ForumTopicCreationLabel.label(0, ZoneOffset.UTC).resolveForTest())
        assertNull(ForumTopicCreationLabel.label(-1, ZoneOffset.UTC).resolveForTest())
    }
}
