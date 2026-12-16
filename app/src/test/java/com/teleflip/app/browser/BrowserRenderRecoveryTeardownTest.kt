// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.Manifest
import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
class BrowserRenderRecoveryTeardownTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        BrowserProcessTerminator.isBrowserProcessProvider = { false }
    }

    @After
    fun tearDown() {
        BrowserProcessTerminator.resetForTest()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun testRepeatedRendererRecoveriesAndDestroyTearDownAllInteractiveControllers() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        Shadows.shadowOf(activity.application).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.CAMERA,
        )
        val tvTitle = activity.findViewById<TextView>(R.id.tv_browser_title)
        val detail =
            object : RenderProcessGoneDetail() {
                override fun didCrash(): Boolean = false

                override fun rendererPriorityAtExit(): Int = 0
            }

        // First active session: open JS prompt, HTTP auth, geolocation, media, file chooser, popup, and favicon.
        val firstWebView = activity.webView
        val firstClient = requireNotNull(Shadows.shadowOf(firstWebView).webViewClient)
        val firstChrome = requireNotNull(Shadows.shadowOf(firstWebView).webChromeClient)

        val promptResult = mock(JsPromptResult::class.java)
        val authHandler = mock(HttpAuthHandler::class.java)
        val geoCallback = mock(GeolocationPermissions.Callback::class.java)
        val mediaRequest =
            mock(PermissionRequest::class.java).apply {
                `when`(resources).thenReturn(arrayOf(BrowserMediaPermission.RESOURCE_VIDEO_CAPTURE))
                `when`(origin).thenReturn(Uri.parse("https://meet.example.com"))
            }
        val fileChooserResults = mutableListOf<Array<Uri>?>()
        val fileCallback = ValueCallback<Array<Uri>> { fileChooserResults.add(it) }
        val fileParams =
            mock(WebChromeClient.FileChooserParams::class.java).apply {
                `when`(acceptTypes).thenReturn(arrayOf("image/png"))
                `when`(mode).thenReturn(WebChromeClient.FileChooserParams.MODE_OPEN)
            }
        val transport1 = firstWebView.WebViewTransport()
        val popupMsg1 = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport1 }
        val icon1 = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        firstChrome.onJsPrompt(firstWebView, "https://example.com", "Enter?", "", promptResult)
        firstClient.onReceivedHttpAuthRequest(firstWebView, authHandler, "example.com", "Realm")
        firstChrome.onGeolocationPermissionsShowPrompt("https://example.com/", geoCallback)
        firstChrome.onPermissionRequest(mediaRequest)
        firstChrome.onShowFileChooser(firstWebView, fileCallback, fileParams)
        assertTrue(firstChrome.onCreateWindow(firstWebView, true, true, popupMsg1))
        val capture1 = requireNotNull(transport1.webView)
        firstChrome.onReceivedIcon(firstWebView, icon1)
        assertNotNull(tvTitle.compoundDrawablesRelative[0])

        // Trigger first renderer death recovery.
        assertTrue(firstClient.onRenderProcessGone(firstWebView, detail))

        assertTrue(Shadows.shadowOf(firstWebView).wasDestroyCalled())
        assertNotSame(firstClient, Shadows.shadowOf(firstWebView).webViewClient)
        assertNull(Shadows.shadowOf(firstWebView).webChromeClient)
        assertTrue(Shadows.shadowOf(capture1).wasDestroyCalled())
        assertNull(tvTitle.compoundDrawablesRelative[0])
        assertFalse(icon1.isRecycled)
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
        verify(promptResult, times(1)).cancel()
        verify(authHandler, times(1)).cancel()
        verify(geoCallback, times(1)).invoke("https://example.com/", false, false)
        verify(mediaRequest, times(1)).deny()
        assertEquals(1, fileChooserResults.size)
        assertNull(fileChooserResults.single())

        // Second active session after recovery: trigger a second renderer death.
        val secondWebView = activity.webView
        assertNotSame(firstWebView, secondWebView)
        val secondClient = requireNotNull(Shadows.shadowOf(secondWebView).webViewClient)
        val secondChrome = requireNotNull(Shadows.shadowOf(secondWebView).webChromeClient)

        val promptResult2 = mock(JsPromptResult::class.java)
        val transport2 = secondWebView.WebViewTransport()
        val popupMsg2 = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport2 }
        val icon2 = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        secondChrome.onJsPrompt(secondWebView, "https://example.com", "Again?", "", promptResult2)
        assertTrue(secondChrome.onCreateWindow(secondWebView, true, true, popupMsg2))
        val capture2 = requireNotNull(transport2.webView)
        secondChrome.onReceivedIcon(secondWebView, icon2)
        assertNotNull(tvTitle.compoundDrawablesRelative[0])

        assertTrue(secondClient.onRenderProcessGone(secondWebView, detail))

        assertTrue(Shadows.shadowOf(secondWebView).wasDestroyCalled())
        assertTrue(Shadows.shadowOf(capture2).wasDestroyCalled())
        assertNull(tvTitle.compoundDrawablesRelative[0])
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
        verify(promptResult2, times(1)).cancel()

        // Third active session: tear down via BrowserActivity.onDestroy().
        val thirdWebView = activity.webView
        val thirdChrome = requireNotNull(Shadows.shadowOf(thirdWebView).webChromeClient)
        val promptResult3 = mock(JsPromptResult::class.java)
        val transport3 = thirdWebView.WebViewTransport()
        val popupMsg3 = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport3 }
        val icon3 = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

        thirdChrome.onJsPrompt(thirdWebView, "https://example.com", "Bye?", "", promptResult3)
        assertTrue(thirdChrome.onCreateWindow(thirdWebView, true, true, popupMsg3))
        val capture3 = requireNotNull(transport3.webView)
        thirdChrome.onReceivedIcon(thirdWebView, icon3)
        assertNotNull(tvTitle.compoundDrawablesRelative[0])

        activityController.pause().stop().destroy()

        assertTrue(Shadows.shadowOf(thirdWebView).wasDestroyCalled())
        assertTrue(Shadows.shadowOf(capture3).wasDestroyCalled())
        assertNull(tvTitle.compoundDrawablesRelative[0])
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
        verify(promptResult3, times(1)).cancel()
    }
}
