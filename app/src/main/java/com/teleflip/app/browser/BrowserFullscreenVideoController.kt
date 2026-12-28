// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import com.teleflip.app.R
import com.teleflip.app.input.KeypadShortcutPolicy

/**
 * Fullscreen video (WebChromeClient custom views),
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers].
 *
 * No onShowCustomView handler was installed, so a
 * video's fullscreen button did nothing at all. The
 * custom view now fills the page area — the title,
 * address bar, and softkey bar stay, so Back is
 * always labelled and reachable on the keypad — and
 * the WebView hides behind it. Back leaves
 * fullscreen first (see [BrowserFullscreenVideo]);
 * the page's own exit reports through
 * onHideCustomView and lands in the same teardown.
 * State is cleared before the platform callback
 * runs, so the callback is answered exactly once
 * even when it re-enters the hide path. Mini-apps
 * get the same fullscreen: a video is a video.
 */
class BrowserFullscreenVideoController(
    private val activity: Activity,
    private val container: FrameLayout,
    private val webView: WebView,
    private val announce: (String) -> Unit,
    private val onFullscreenChanged: () -> Unit,
) {
    private var customView: View? = null
    private var callback: WebChromeClient.CustomViewCallback? = null
    private var playbackState = BrowserFullscreenVideo.PlaybackState()
    private var sessionId = 0

    /** Injectable audio seam for unit tests; production reads the system service lazily. */
    internal var audioManager: AudioManager? = null
    private val activeAudioManager: AudioManager?
        get() = audioManager ?: (activity.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)

    /** Whether a fullscreen view is showing right now. */
    val isShowing: Boolean get() = customView != null

    /** Live center softkey label ("Pause" or "Play") for the active fullscreen video. */
    fun centerSoftkeyLabel(): String = BrowserFullscreenVideo.centerSoftkeyLabel(playbackState.paused)

    /** Binds the fullscreen video softkeys (Restart / Pause-or-Play / Back). */
    fun bindSoftkeys(
        softkeyManager: com.teleflip.app.ui.SoftkeyManager,
        onBack: () -> Unit,
    ) {
        softkeyManager.update(
            left = BrowserFullscreenVideo.LEFT_SOFTKEY_LABEL,
            center = centerSoftkeyLabel(),
            right = "Back",
            onLeft = { performAction(BrowserFullscreenVideo.PlaybackAction.RESTART) },
            onCenter = { performAction(BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE) },
            onRight = onBack,
        )
    }

    /** Routes a keypad event while fullscreen video is showing. */
    fun handleKey(
        keyCode: Int,
        isActionDown: Boolean,
        repeatCount: Int,
    ): Boolean {
        if (!isShowing) return false
        val action =
            BrowserFullscreenVideo.keyAction(
                keyCode = keyCode,
                shortcutsEnabled = KeypadShortcutPolicy.isEnabled(activity),
            ) ?: return false
        if (BrowserFullscreenVideo.shouldTrigger(action, isActionDown, repeatCount)) {
            performAction(action)
        }
        return true
    }

    /** Executes a fullscreen playback or volume [action]. */
    fun performAction(action: BrowserFullscreenVideo.PlaybackAction) {
        if (!isShowing) return
        when (action) {
            BrowserFullscreenVideo.PlaybackAction.VOLUME_UP -> adjustVolume(1)
            BrowserFullscreenVideo.PlaybackAction.VOLUME_DOWN -> adjustVolume(-1)
            else -> performJsAction(action)
        }
    }

    /** A page asked for fullscreen: show its view over the page. */
    fun onShowCustomView(
        view: View,
        viewCallback: WebChromeClient.CustomViewCallback,
    ) {
        when (BrowserFullscreenVideo.showAction(isShowing)) {
            BrowserFullscreenVideo.ShowAction.REFUSE_ALREADY_SHOWING -> {
                viewCallback.onCustomViewHidden()
                return
            }
            BrowserFullscreenVideo.ShowAction.SHOW -> Unit
        }
        (view.parent as? ViewGroup)?.removeView(view)
        view.setBackgroundColor(Color.BLACK)
        container.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        customView = view
        callback = viewCallback
        sessionId++
        playbackState = BrowserFullscreenVideo.PlaybackState()
        webView.visibility = View.GONE
        view.isFocusable = true
        view.requestFocus()
        announce(activity.getString(R.string.browser_fullscreen_on))
        onFullscreenChanged()
        if (webView.settings.javaScriptEnabled) {
            val activeSession = sessionId
            BrowserFullscreenMediaBridge.queryState(webView) { result ->
                if (activeSession != sessionId || !isShowing) return@queryState
                if (result is BrowserFullscreenMediaBridge.BridgeResult.Ok) {
                    applyPlaybackState(result.state)
                }
            }
        }
    }

    /** The page left fullscreen itself: take its view down. */
    fun onHideCustomView() {
        hide(notifyCallback = true, announceExit = true)
    }

    /** Back while fullscreen leaves fullscreen; true when it did. */
    fun exitForBack(): Boolean =
        BrowserFullscreenVideo.backExitsFullscreen(isShowing) &&
            hide(notifyCallback = true, announceExit = true)

    /**
     * The WebView is being torn down or rebuilt (renderer
     * death): take the view down without answering a
     * callback into a WebView that is going away, so the
     * dead fullscreen view cannot cover the fresh page.
     */
    fun destroy() {
        hide(notifyCallback = false, announceExit = false)
    }

    private fun performJsAction(action: BrowserFullscreenVideo.PlaybackAction) {
        if (!webView.settings.javaScriptEnabled) {
            announce(activity.getString(R.string.browser_fullscreen_needs_javascript))
            return
        }
        val activeSession = sessionId
        BrowserFullscreenMediaBridge.execute(webView, action) { result ->
            if (activeSession != sessionId || !isShowing) return@execute
            when (result) {
                is BrowserFullscreenMediaBridge.BridgeResult.Ok -> {
                    applyPlaybackState(result.state)
                    val message = BrowserFullscreenVideo.actionAnnouncement(action, result.state)
                    if (message.isNotEmpty()) announce(message)
                }
                BrowserFullscreenMediaBridge.BridgeResult.NoVideo,
                BrowserFullscreenMediaBridge.BridgeResult.Error,
                -> announce(activity.getString(R.string.browser_fullscreen_no_video))
            }
        }
    }

    private fun applyPlaybackState(state: BrowserFullscreenVideo.PlaybackState) {
        val pausedChanged = playbackState.paused != state.paused
        playbackState = state
        if (pausedChanged) onFullscreenChanged()
    }

    private fun adjustVolume(delta: Int) {
        val am = activeAudioManager ?: return
        val direction = if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val percent = if (max > 0) current * 100 / max else 0
        announce("Volume $percent%")
    }

    /** Take the fullscreen view down once; true when one was up. */
    private fun hide(
        notifyCallback: Boolean,
        announceExit: Boolean,
    ): Boolean {
        if (!BrowserFullscreenVideo.shouldHide(isShowing)) return false
        val view = customView
        val viewCallback = callback
        customView = null
        callback = null
        sessionId++
        playbackState = BrowserFullscreenVideo.PlaybackState()
        if (view != null) container.removeView(view)
        webView.visibility = View.VISIBLE
        webView.requestFocus()
        if (notifyCallback) viewCallback?.onCustomViewHidden()
        if (announceExit) announce(activity.getString(R.string.browser_fullscreen_off))
        onFullscreenChanged()
        return true
    }
}
