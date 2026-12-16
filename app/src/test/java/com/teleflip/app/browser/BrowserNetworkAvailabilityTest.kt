// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserNetworkAvailabilityTest {
    @Test
    fun `an internet-capable network is online`() {
        assertTrue(BrowserNetworkAvailability.isAvailable(networkPresent = true, internetCapable = true))
    }

    @Test
    fun `no active network is offline`() {
        assertFalse(BrowserNetworkAvailability.isAvailable(networkPresent = false, internetCapable = null))
        assertFalse(BrowserNetworkAvailability.isAvailable(networkPresent = false, internetCapable = true))
    }

    @Test
    fun `a network that cannot reach the internet is offline`() {
        assertFalse(BrowserNetworkAvailability.isAvailable(networkPresent = true, internetCapable = false))
    }

    @Test
    fun `unreadable capabilities fail open to the shipped online answer`() {
        assertTrue(BrowserNetworkAvailability.isAvailable(networkPresent = true, internetCapable = null))
    }

    @Test
    fun `the first answer is always handed over`() {
        assertTrue(BrowserNetworkAvailability.shouldApply(lastApplied = null, next = true))
        assertTrue(BrowserNetworkAvailability.shouldApply(lastApplied = null, next = false))
    }

    @Test
    fun `only a change is handed over after that`() {
        assertFalse(BrowserNetworkAvailability.shouldApply(lastApplied = true, next = true))
        assertFalse(BrowserNetworkAvailability.shouldApply(lastApplied = false, next = false))
        assertTrue(BrowserNetworkAvailability.shouldApply(lastApplied = true, next = false))
        assertTrue(BrowserNetworkAvailability.shouldApply(lastApplied = false, next = true))
    }
}
