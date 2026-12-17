// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.content.pm.PackageInfo
import android.media.AudioManager
import android.view.KeyEvent
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
class BrowserFullscreenVideoControllerTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun down(
        keyCode: Int,
        repeatCount: Int = 0,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount)

    private fun up(keyCode: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0)

    private class FakeWebView(
        context: Context,
        private val jsEnabled: Boolean = true,
    ) : WebView(context) {
        val evaluatedScripts = mutableListOf<String>()
        var nextResult: String? = null
        private val fakeSettings: WebSettings =
            mock(WebSettings::class.java).also {
                `when`(it.javaScriptEnabled).thenReturn(jsEnabled)
            }

        override fun getSettings(): WebSettings = fakeSettings

        override fun evaluateJavascript(
            script: String,
            resultCallback: ValueCallback<String>?,
        ) {
            evaluatedScripts.add(script)
            resultCallback?.onReceiveValue(nextResult)
        }
    }

    @Test
    fun `play pause updates center softkey label and resets state on hide and destroy`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = FrameLayout(activity)
        val webView = FakeWebView(activity, jsEnabled = true)
        val announcements = mutableListOf<String>()
        var fullscreenChanges = 0
        val controller =
            BrowserFullscreenVideoController(
                activity = activity,
                container = container,
                webView = webView,
                announce = { announcements.add(it) },
                onFullscreenChanged = { fullscreenChanges++ },
            )
        val callback = mock(WebChromeClient.CustomViewCallback::class.java)

        webView.nextResult = """{"ok":true,"paused":false,"muted":false,"playbackRate":1,"currentTime":2,"duration":60}"""
        controller.onShowCustomView(View(activity), callback)
        assertTrue(controller.isShowing)
        assertEquals("Pause", controller.centerSoftkeyLabel())

        // Pause updates softkey to Play
        webView.nextResult = """{"ok":true,"paused":true,"muted":false,"playbackRate":1,"currentTime":3,"duration":60}"""
        val changesBeforePause = fullscreenChanges
        controller.performAction(BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE)
        assertEquals("Play", controller.centerSoftkeyLabel())
        assertEquals(changesBeforePause + 1, fullscreenChanges)
        assertTrue(announcements.contains("Paused"))

        // Hiding resets transient playback state back to default (Pause)
        controller.onHideCustomView()
        assertFalse(controller.isShowing)
        assertEquals("Pause", controller.centerSoftkeyLabel())

        // Re-enter, pause, then destroy resets state without calling callback
        val callback2 = mock(WebChromeClient.CustomViewCallback::class.java)
        webView.nextResult = """{"ok":true,"paused":true,"muted":false,"playbackRate":1,"currentTime":5,"duration":60}"""
        controller.onShowCustomView(View(activity), callback2)
        assertEquals("Play", controller.centerSoftkeyLabel())
        controller.destroy()
        assertFalse(controller.isShowing)
        assertEquals("Pause", controller.centerSoftkeyLabel())
    }

    @Test
    fun `light mode js off keeps native volume working and announces js requirement for playback keys`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = FrameLayout(activity)
        val webView = FakeWebView(activity, jsEnabled = false)
        val announcements = mutableListOf<String>()
        val mockAudio = mock(AudioManager::class.java)
        `when`(mockAudio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).thenReturn(10)
        `when`(mockAudio.getStreamVolume(AudioManager.STREAM_MUSIC)).thenReturn(6)

        val controller =
            BrowserFullscreenVideoController(
                activity = activity,
                container = container,
                webView = webView,
                announce = { announcements.add(it) },
                onFullscreenChanged = {},
            )
        controller.audioManager = mockAudio
        controller.onShowCustomView(View(activity), mock(WebChromeClient.CustomViewCallback::class.java))

        // Up/Down adjust STREAM_MUSIC natively even when JavaScript is off, including repeats
        assertTrue(controller.handleKey(KeyEvent.KEYCODE_DPAD_UP, isActionDown = true, repeatCount = 0))
        assertTrue(controller.handleKey(KeyEvent.KEYCODE_DPAD_UP, isActionDown = true, repeatCount = 1))
        assertTrue(controller.handleKey(KeyEvent.KEYCODE_DPAD_DOWN, isActionDown = true, repeatCount = 0))
        verify(mockAudio, org.mockito.Mockito.times(2)).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_RAISE,
            AudioManager.FLAG_SHOW_UI,
        )
        verify(mockAudio).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI,
        )
        assertTrue(announcements.contains("Volume 60%"))

        // JS-dependent action announces JavaScript requirement without evaluating JS
        controller.handleKey(KeyEvent.KEYCODE_5, isActionDown = true, repeatCount = 0)
        assertTrue(webView.evaluatedScripts.isEmpty())
        assertTrue(announcements.contains(activity.getString(R.string.browser_fullscreen_needs_javascript)))
    }

    @Test
    fun `no controllable video announces gracefully without crashing`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = FrameLayout(activity)
        val webView = FakeWebView(activity, jsEnabled = true)
        val announcements = mutableListOf<String>()
        val controller =
            BrowserFullscreenVideoController(
                activity = activity,
                container = container,
                webView = webView,
                announce = { announcements.add(it) },
                onFullscreenChanged = {},
            )

        webView.nextResult = """{"ok":false,"reason":"no_video"}"""
        controller.onShowCustomView(View(activity), mock(WebChromeClient.CustomViewCallback::class.java))
        controller.handleKey(KeyEvent.KEYCODE_3, isActionDown = true, repeatCount = 0)
        assertTrue(announcements.contains(activity.getString(R.string.browser_fullscreen_no_video)))
    }

    @Test
    fun `browser activity binds fullscreen softkeys routes dpad in native focus and exits cleanly on back`() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        // Put BrowserActivity into NATIVE_FOCUS mode before entering fullscreen
        activity.controller.toggleNativeFocusMode()
        assertEquals(BrowserMode.NATIVE_FOCUS, activity.controller.mode)

        // Enter fullscreen via WebChromeClient
        val customView = View(activity)
        val callback = mock(WebChromeClient.CustomViewCallback::class.java)
        activity.webView.webChromeClient?.onShowCustomView(customView, callback)

        assertEquals("Restart", tvLeft.text.toString())
        assertEquals("Pause", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        // D-pad keys are consumed even in NATIVE_FOCUS mode during fullscreen (initial down, repeat, up)
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        assertTrue(activity.dispatchKeyEvent(up(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_UP, 0)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_5, 0)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_0, 0)))
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER, 0)))

        // Right Softkey exits fullscreen and restores normal browser softkeys and WebView visibility
        assertTrue(activity.dispatchKeyEvent(down(KeyEvent.KEYCODE_SOFT_RIGHT, 0)))
        assertTrue(activity.dispatchKeyEvent(up(KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertEquals(View.VISIBLE, activity.webView.visibility)
        assertEquals("Menu", tvLeft.text.toString())
        assertEquals("Back", tvRight.text.toString())
        assertFalse(activity.isFinishing)

        activityController.pause().stop().destroy()
    }
}
