// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class SdBrowserStagingTest {
    @Test
    fun temporaryAndPublicCopiesFitWithReserve() {
        val mib = 1024L * 1024L
        assertEquals(0L, SdBrowserStaging.availableBudget(0L))
        assertEquals(0L, SdBrowserStaging.availableBudget(4 * mib))
        assertEquals(8 * mib, SdBrowserStaging.availableBudget(20 * mib))
        assertEquals(SdBrowserStaging.MAX_BYTES, SdBrowserStaging.availableBudget(1024 * mib))
    }
}
