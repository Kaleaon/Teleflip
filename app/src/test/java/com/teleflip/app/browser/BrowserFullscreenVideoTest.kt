// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.view.KeyEvent
import com.teleflip.app.ui.SoftkeyUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFullscreenVideoTest {
    @Test
    fun `first fullscreen request shows`() {
        assertEquals(
            BrowserFullscreenVideo.ShowAction.SHOW,
            BrowserFullscreenVideo.showAction(isShowing = false),
        )
    }

    @Test
    fun `second fullscreen request is refused while one shows`() {
        assertEquals(
            BrowserFullscreenVideo.ShowAction.REFUSE_ALREADY_SHOWING,
            BrowserFullscreenVideo.showAction(isShowing = true),
        )
    }

    @Test
    fun `hide only acts when a view is showing`() {
        assertTrue(BrowserFullscreenVideo.shouldHide(isShowing = true))
        assertFalse(BrowserFullscreenVideo.shouldHide(isShowing = false))
    }

    @Test
    fun `back exits fullscreen only while it shows`() {
        assertTrue(BrowserFullscreenVideo.backExitsFullscreen(isShowing = true))
        assertFalse(BrowserFullscreenVideo.backExitsFullscreen(isShowing = false))
    }

    @Test
    fun `key mapping mirrors native MediaViewer video controls`() {
        assertEquals(BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_ENTER))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_4))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_6))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.VOLUME_UP, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.VOLUME_DOWN, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.TOGGLE_MUTE, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_5))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.CYCLE_SPEED, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_3))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.RESTART, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_0))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.RESTART, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals(BrowserFullscreenVideo.PlaybackAction.RESTART, BrowserFullscreenVideo.keyAction(KeyEvent.KEYCODE_MENU))
        for (vendorSoftLeft in SoftkeyUtils.VENDOR_SOFT_LEFT_KEYCODES) {
            assertEquals(BrowserFullscreenVideo.PlaybackAction.RESTART, BrowserFullscreenVideo.keyAction(vendorSoftLeft))
        }
    }

    @Test
    fun `unmapped keys return null action`() {
        for (code in listOf(
            KeyEvent.KEYCODE_1,
            KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_7,
            KeyEvent.KEYCODE_8,
            KeyEvent.KEYCODE_9,
            KeyEvent.KEYCODE_STAR,
            KeyEvent.KEYCODE_POUND,
            KeyEvent.KEYCODE_BACK,
        )) {
            assertNull("Expected null action for keyCode=$code", BrowserFullscreenVideo.keyAction(code))
        }
    }

    @Test
    fun `repeat rules allow continuous seek and volume but keep toggles one-shot`() {
        val repeatable =
            listOf(
                BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD,
                BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD,
                BrowserFullscreenVideo.PlaybackAction.VOLUME_UP,
                BrowserFullscreenVideo.PlaybackAction.VOLUME_DOWN,
            )
        val oneShot =
            listOf(
                BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE,
                BrowserFullscreenVideo.PlaybackAction.TOGGLE_MUTE,
                BrowserFullscreenVideo.PlaybackAction.CYCLE_SPEED,
                BrowserFullscreenVideo.PlaybackAction.RESTART,
            )

        for (action in repeatable) {
            assertTrue(BrowserFullscreenVideo.allowsRepeat(action))
            assertTrue(BrowserFullscreenVideo.shouldTrigger(action, isActionDown = true, repeatCount = 0))
            assertTrue(BrowserFullscreenVideo.shouldTrigger(action, isActionDown = true, repeatCount = 1))
            assertFalse(BrowserFullscreenVideo.shouldTrigger(action, isActionDown = false, repeatCount = 0))
        }
        for (action in oneShot) {
            assertFalse(BrowserFullscreenVideo.allowsRepeat(action))
            assertTrue(BrowserFullscreenVideo.shouldTrigger(action, isActionDown = true, repeatCount = 0))
            assertFalse(BrowserFullscreenVideo.shouldTrigger(action, isActionDown = true, repeatCount = 1))
            assertFalse(BrowserFullscreenVideo.shouldTrigger(action, isActionDown = false, repeatCount = 0))
        }
    }

    @Test
    fun `softkey labels and speed formatting match MediaViewerDialog`() {
        assertEquals("Restart", BrowserFullscreenVideo.LEFT_SOFTKEY_LABEL)
        assertEquals("Pause", BrowserFullscreenVideo.centerSoftkeyLabel(isPaused = false))
        assertEquals("Play", BrowserFullscreenVideo.centerSoftkeyLabel(isPaused = true))
        assertEquals("1.0x", BrowserFullscreenVideo.formatSpeedLabel(1.0))
        assertEquals("1.25x", BrowserFullscreenVideo.formatSpeedLabel(1.25))
        assertEquals("1.5x", BrowserFullscreenVideo.formatSpeedLabel(1.5))
        assertEquals("2.0x", BrowserFullscreenVideo.formatSpeedLabel(2.0))
    }

    @Test
    fun `action announcements reflect playback state`() {
        val pausedState = BrowserFullscreenVideo.PlaybackState(paused = true, muted = true, playbackRate = 1.25)
        val playingState = BrowserFullscreenVideo.PlaybackState(paused = false, muted = false, playbackRate = 2.0)

        assertEquals("Paused", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE, pausedState))
        assertEquals("Playing", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE, playingState))
        assertEquals("Rewound 5 seconds", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD, playingState))
        assertEquals("Forward 5 seconds", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD, playingState))
        assertEquals("Muted", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.TOGGLE_MUTE, pausedState))
        assertEquals("Sound on", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.TOGGLE_MUTE, playingState))
        assertEquals("Speed 1.25x", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.CYCLE_SPEED, pausedState))
        assertEquals("Speed 2.0x", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.CYCLE_SPEED, playingState))
        assertEquals("Restarted", BrowserFullscreenVideo.actionAnnouncement(BrowserFullscreenVideo.PlaybackAction.RESTART, playingState))
    }

    @Test
    fun `media bridge parses double-encoded and raw JSON results`() {
        val doubleEncoded =
            "\"{\\\"ok\\\":true,\\\"paused\\\":true,\\\"muted\\\":false,\\\"playbackRate\\\":1.5,\\\"currentTime\\\":12.5,\\\"duration\\\":120}\""
        val parsed = BrowserFullscreenMediaBridge.parseResult(doubleEncoded)
        assertEquals(
            BrowserFullscreenMediaBridge.BridgeResult.Ok(
                BrowserFullscreenVideo.PlaybackState(
                    paused = true,
                    muted = false,
                    playbackRate = 1.5,
                    currentTime = 12.5,
                    duration = 120.0,
                ),
            ),
            parsed,
        )

        val rawNoVideo = """{"ok":false,"reason":"no_video"}"""
        assertEquals(BrowserFullscreenMediaBridge.BridgeResult.NoVideo, BrowserFullscreenMediaBridge.parseResult(rawNoVideo))
        assertEquals(BrowserFullscreenMediaBridge.BridgeResult.Error, BrowserFullscreenMediaBridge.parseResult("null"))
        assertEquals(BrowserFullscreenMediaBridge.BridgeResult.Error, BrowserFullscreenMediaBridge.parseResult(null))
        assertEquals(BrowserFullscreenMediaBridge.BridgeResult.Error, BrowserFullscreenMediaBridge.parseResult("not json"))
    }

    @Test
    fun `media bridge scripts resolve fullscreenElement and apply actions`() {
        val playPauseScript = BrowserFullscreenMediaBridge.buildActionScript(BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE)
        assertTrue(playPauseScript.contains("document.fullscreenElement"))
        assertTrue(playPauseScript.contains("querySelector('video')"))
        assertTrue(playPauseScript.contains("v.play()"))
        assertTrue(playPauseScript.contains("v.pause()"))

        val seekBackScript = BrowserFullscreenMediaBridge.buildActionScript(BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD)
        assertTrue(seekBackScript.contains("(-5)"))

        val seekForwardScript = BrowserFullscreenMediaBridge.buildActionScript(BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD)
        assertTrue(seekForwardScript.contains("(5)"))

        val muteScript = BrowserFullscreenMediaBridge.buildActionScript(BrowserFullscreenVideo.PlaybackAction.TOGGLE_MUTE)
        assertTrue(muteScript.contains("v.muted=!v.muted"))

        val speedScript = BrowserFullscreenMediaBridge.buildActionScript(BrowserFullscreenVideo.PlaybackAction.CYCLE_SPEED)
        assertTrue(speedScript.contains("[1,1.25,1.5,2]"))

        val restartScript = BrowserFullscreenMediaBridge.buildActionScript(BrowserFullscreenVideo.PlaybackAction.RESTART)
        assertTrue(restartScript.contains("v.currentTime=0"))
    }
}
