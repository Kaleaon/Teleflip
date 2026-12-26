// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

class ForumTopicLastMessageLabelTest {
    @Test
    fun knownDateRendersLastMessageLabel() {
        // 2026-12-22T12:00:00Z
        assertEquals(
            "(last message Dec 22, 2026)",
            ForumTopicLastMessageLabel.label(1797940800, ZoneOffset.UTC).resolveForTest(),
        )
    }

    @Test
    fun unknownDateRendersNothing() {
        assertNull(ForumTopicLastMessageLabel.label(0, ZoneOffset.UTC).resolveForTest())
        assertNull(ForumTopicLastMessageLabel.label(-1, ZoneOffset.UTC).resolveForTest())
    }
}
