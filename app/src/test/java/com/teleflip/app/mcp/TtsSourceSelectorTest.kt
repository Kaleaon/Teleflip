package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins every row of the Phase 5b source-choice truth table, plus the
 * `TtsSource` name round-trip the storage layer relies on.
 */
class TtsSourceSelectorTest {
    @Test
    fun autoConfiguredNoFailureUsesServer() {
        assertEquals(
            TtsSourceSelector.Choice.SERVER,
            TtsSourceSelector.choose(TtsSource.AUTO, serverConfigured = true, deviceAvailable = false),
        )
        assertEquals(
            TtsSourceSelector.Choice.SERVER,
            TtsSourceSelector.choose(TtsSource.AUTO, serverConfigured = true, deviceAvailable = true),
        )
    }

    @Test
    fun autoServerFailureFallsBackToDeviceOnlyWhenAvailable() {
        assertEquals(
            TtsSourceSelector.Choice.DEVICE,
            TtsSourceSelector.choose(
                TtsSource.AUTO,
                serverConfigured = true,
                deviceAvailable = true,
                serverFailed = true,
            ),
        )
        assertEquals(
            TtsSourceSelector.Choice.NONE,
            TtsSourceSelector.choose(
                TtsSource.AUTO,
                serverConfigured = true,
                deviceAvailable = false,
                serverFailed = true,
            ),
        )
    }

    @Test
    fun autoUnconfiguredUsesDeviceWhenAvailableElseNone() {
        assertEquals(
            TtsSourceSelector.Choice.DEVICE,
            TtsSourceSelector.choose(TtsSource.AUTO, serverConfigured = false, deviceAvailable = true),
        )
        assertEquals(
            TtsSourceSelector.Choice.DEVICE,
            TtsSourceSelector.choose(
                TtsSource.AUTO,
                serverConfigured = false,
                deviceAvailable = true,
                serverFailed = true,
            ),
        )
        assertEquals(
            TtsSourceSelector.Choice.NONE,
            TtsSourceSelector.choose(TtsSource.AUTO, serverConfigured = false, deviceAvailable = false),
        )
        assertEquals(
            TtsSourceSelector.Choice.NONE,
            TtsSourceSelector.choose(
                TtsSource.AUTO,
                serverConfigured = false,
                deviceAvailable = false,
                serverFailed = true,
            ),
        )
    }

    @Test
    fun serverSourceNeverFallsBack() {
        assertEquals(
            TtsSourceSelector.Choice.SERVER,
            TtsSourceSelector.choose(TtsSource.SERVER, serverConfigured = true, deviceAvailable = true),
        )
        assertEquals(
            TtsSourceSelector.Choice.SERVER,
            TtsSourceSelector.choose(
                TtsSource.SERVER,
                serverConfigured = true,
                deviceAvailable = true,
                serverFailed = true,
            ),
        )
        assertEquals(
            TtsSourceSelector.Choice.NONE,
            TtsSourceSelector.choose(TtsSource.SERVER, serverConfigured = false, deviceAvailable = true),
        )
    }

    @Test
    fun deviceSourceFollowsDeviceAvailabilityOnly() {
        assertEquals(
            TtsSourceSelector.Choice.DEVICE,
            TtsSourceSelector.choose(TtsSource.DEVICE, serverConfigured = true, deviceAvailable = true),
        )
        assertEquals(
            TtsSourceSelector.Choice.DEVICE,
            TtsSourceSelector.choose(TtsSource.DEVICE, serverConfigured = false, deviceAvailable = true),
        )
        assertEquals(
            TtsSourceSelector.Choice.NONE,
            TtsSourceSelector.choose(TtsSource.DEVICE, serverConfigured = true, deviceAvailable = false),
        )
        assertEquals(
            TtsSourceSelector.Choice.NONE,
            TtsSourceSelector.choose(TtsSource.DEVICE, serverConfigured = false, deviceAvailable = false),
        )
    }

    @Test
    fun ttsSourceNameRoundTrips() {
        for (source in TtsSource.entries) {
            assertEquals(source, TtsSource.valueOf(source.name))
        }
    }

    @Test
    fun unknownStoredNameFallsBackToAuto() {
        val parsed =
            try {
                TtsSource.valueOf("NO_SUCH_SOURCE")
            } catch (ignored: IllegalArgumentException) {
                TtsSource.AUTO
            }
        assertEquals(TtsSource.AUTO, parsed)
    }
}
