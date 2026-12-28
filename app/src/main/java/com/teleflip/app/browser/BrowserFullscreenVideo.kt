// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.view.KeyEvent
import com.teleflip.app.ui.SoftkeyUtils
import java.util.Locale
import kotlin.math.abs

/**
 * Fullscreen-video rules, kept pure so the decision is
 * unit-testable without a WebView.
 *
 * A page asking for fullscreen (an HTML5 video's
 * fullscreen button) hands the browser a custom view
 * to show. There is one page area and one Back key,
 * so one fullscreen view at a time: a second request
 * while one is showing is refused at once instead of
 * stacking a view Joe cannot get out of, and Back
 * leaves fullscreen before it does anything else —
 * the page behind it is never navigated away from
 * by the keypress that only meant to shrink the
 * video. Hiding when nothing is showing is a no-op,
 * because the platform may report the hide twice
 * (once from Back, once from the page itself).
 */
object BrowserFullscreenVideo {
    const val LEFT_SOFTKEY_LABEL = "Restart"
    const val SEEK_STEP_SECONDS = 5
    val PLAYBACK_SPEED_STEPS = listOf(1.0, 1.25, 1.5, 2.0)

    /** What the browser does with a fullscreen request. */
    enum class ShowAction {
        /** Show the custom view over the page area. */
        SHOW,

        /** One is already showing; refuse this one at once. */
        REFUSE_ALREADY_SHOWING,
    }

    /** Keypad playback actions supported while fullscreen video is showing. */
    enum class PlaybackAction {
        TOGGLE_PLAY_PAUSE,
        SEEK_BACKWARD,
        SEEK_FORWARD,
        VOLUME_UP,
        VOLUME_DOWN,
        TOGGLE_MUTE,
        CYCLE_SPEED,
        RESTART,
    }

    /** Transient playback snapshot returned by the HTML5 media bridge. */
    data class PlaybackState(
        val paused: Boolean = false,
        val muted: Boolean = false,
        val playbackRate: Double = 1.0,
        val currentTime: Double = 0.0,
        val duration: Double = 0.0,
    )

    /** The decision for one fullscreen request. */
    fun showAction(isShowing: Boolean): ShowAction = if (isShowing) ShowAction.REFUSE_ALREADY_SHOWING else ShowAction.SHOW

    /** Whether a hide report has a view to take down. */
    fun shouldHide(isShowing: Boolean): Boolean = isShowing

    /** Whether Back leaves fullscreen instead of the page. */
    fun backExitsFullscreen(isShowing: Boolean): Boolean = isShowing

    /** Maps a physical keypad keycode to a fullscreen playback action, mirroring native video playback. */
    fun keyAction(
        keyCode: Int,
        shortcutsEnabled: Boolean = true,
    ): PlaybackAction? = fullscreenNonCharacterKeyAction(keyCode) ?: if (shortcutsEnabled) fullscreenShortcutKeyAction(keyCode) else null

    /** Continuous actions (seek and volume) repeat while held; toggles and restart are one-shot. */
    fun allowsRepeat(action: PlaybackAction): Boolean =
        when (action) {
            PlaybackAction.SEEK_BACKWARD,
            PlaybackAction.SEEK_FORWARD,
            PlaybackAction.VOLUME_UP,
            PlaybackAction.VOLUME_DOWN,
            -> true
            PlaybackAction.TOGGLE_PLAY_PAUSE,
            PlaybackAction.TOGGLE_MUTE,
            PlaybackAction.CYCLE_SPEED,
            PlaybackAction.RESTART,
            -> false
        }

    /** Whether a key event should fire [action] given its down/up phase and repeat count. */
    fun shouldTrigger(
        action: PlaybackAction,
        isActionDown: Boolean,
        repeatCount: Int,
    ): Boolean = isActionDown && (repeatCount == 0 || allowsRepeat(action))

    /** Live center softkey label for fullscreen video, matching MediaViewerDialog. */
    fun centerSoftkeyLabel(isPaused: Boolean): String = if (isPaused) "Play" else "Pause"

    /** Formats playback rate like MediaViewerDialog ("1.0x", "1.25x", "1.5x", "2.0x"). */
    fun formatSpeedLabel(rate: Double): String =
        if (abs(rate - 1.25) < 0.005) {
            String.format(Locale.US, "%.2fx", rate)
        } else {
            String.format(Locale.US, "%.1fx", rate)
        }

    /** Accessibility announcement for a completed HTML5 playback action. */
    fun actionAnnouncement(
        action: PlaybackAction,
        state: PlaybackState,
    ): String =
        when (action) {
            PlaybackAction.TOGGLE_PLAY_PAUSE -> if (state.paused) "Paused" else "Playing"
            PlaybackAction.SEEK_BACKWARD -> "Rewound $SEEK_STEP_SECONDS seconds"
            PlaybackAction.SEEK_FORWARD -> "Forward $SEEK_STEP_SECONDS seconds"
            PlaybackAction.TOGGLE_MUTE -> if (state.muted) "Muted" else "Sound on"
            PlaybackAction.CYCLE_SPEED -> "Speed ${formatSpeedLabel(state.playbackRate)}"
            PlaybackAction.RESTART -> "Restarted"
            PlaybackAction.VOLUME_UP, PlaybackAction.VOLUME_DOWN -> ""
        }
}

private fun fullscreenNonCharacterKeyAction(keyCode: Int): BrowserFullscreenVideo.PlaybackAction? =
    when {
        SoftkeyUtils.isCenterKey(keyCode) -> BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE
        keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD
        keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD
        keyCode == KeyEvent.KEYCODE_DPAD_UP -> BrowserFullscreenVideo.PlaybackAction.VOLUME_UP
        keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> BrowserFullscreenVideo.PlaybackAction.VOLUME_DOWN
        SoftkeyUtils.isSoftLeftKey(keyCode) -> BrowserFullscreenVideo.PlaybackAction.RESTART
        else -> null
    }

private fun fullscreenShortcutKeyAction(keyCode: Int): BrowserFullscreenVideo.PlaybackAction? =
    when (keyCode) {
        KeyEvent.KEYCODE_4 -> BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD
        KeyEvent.KEYCODE_6 -> BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD
        KeyEvent.KEYCODE_5 -> BrowserFullscreenVideo.PlaybackAction.TOGGLE_MUTE
        KeyEvent.KEYCODE_3 -> BrowserFullscreenVideo.PlaybackAction.CYCLE_SPEED
        KeyEvent.KEYCODE_0 -> BrowserFullscreenVideo.PlaybackAction.RESTART
        else -> null
    }
