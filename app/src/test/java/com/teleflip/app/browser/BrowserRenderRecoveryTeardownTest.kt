// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.ClientCertRequest
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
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
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
class BrowserRenderRecoveryTeardownTest {
    @Implements(WebView::class)
    class OrderingShadowWebView : ShadowWebView() {
        val events = mutableListOf<String>()

        @Implementation
        override fun removeJavascriptInterface(name: String) {
            events.add("removeJavascriptInterface:$name")
            super.removeJavascriptInterface(name)
        }

        @Implementation
        override fun setLayerType(
            layerType: Int,
            paint: Paint?,
        ) {
            events.add("setLayerType:$layerType")
            super.setLayerType(layerType, paint)
        }

        @Implementation
        override fun destroy() {
            events.add("destroy")
            super.destroy()
        }
    }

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

    @Test
    fun testSafeBrowsingFormResubmissionAndClientCertDialogsTearDownOnRecoveryAndDestroy() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val detail =
            object : RenderProcessGoneDetail() {
                override fun didCrash(): Boolean = false

                override fun rendererPriorityAtExit(): Int = 0
            }

        // First active session: open Safe Browsing, form resubmission, and client cert dialogs.
        val firstWebView = activity.webView
        val firstClient = requireNotNull(Shadows.shadowOf(firstWebView).webViewClient)
        val safeRequest1 =
            mock(WebResourceRequest::class.java).apply {
                `when`(url).thenReturn(Uri.parse("https://malware.example.com"))
            }
        val safeResponse1 = mock(SafeBrowsingResponse::class.java)
        val dontResend1 = mock(Message::class.java)
        val resend1 = mock(Message::class.java)
        val certRequest1 =
            mock(ClientCertRequest::class.java).apply {
                `when`(host).thenReturn("cert.example.com")
            }

        firstClient.onSafeBrowsingHit(firstWebView, safeRequest1, 1, safeResponse1)
        firstClient.onFormResubmission(firstWebView, dontResend1, resend1)
        firstClient.onReceivedClientCertRequest(firstWebView, certRequest1)
        assertEquals(3, ShadowDialog.getShownDialogs().count { it.isShowing })

        assertTrue(firstClient.onRenderProcessGone(firstWebView, detail))

        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
        verify(safeResponse1, times(1)).backToSafety(false)
        verify(dontResend1, times(1)).sendToTarget()
        verify(resend1, times(0)).sendToTarget()
        verify(certRequest1, times(1)).cancel()

        // Second active session: verify onDestroy() dismisses all three dialogs and answers each once.
        val secondWebView = activity.webView
        assertNotSame(firstWebView, secondWebView)
        val secondClient = requireNotNull(Shadows.shadowOf(secondWebView).webViewClient)
        val safeRequest2 =
            mock(WebResourceRequest::class.java).apply {
                `when`(url).thenReturn(Uri.parse("https://phishing.example.com"))
            }
        val safeResponse2 = mock(SafeBrowsingResponse::class.java)
        val dontResend2 = mock(Message::class.java)
        val resend2 = mock(Message::class.java)
        val certRequest2 =
            mock(ClientCertRequest::class.java).apply {
                `when`(host).thenReturn("cert2.example.com")
            }

        secondClient.onSafeBrowsingHit(secondWebView, safeRequest2, 2, safeResponse2)
        secondClient.onFormResubmission(secondWebView, dontResend2, resend2)
        secondClient.onReceivedClientCertRequest(secondWebView, certRequest2)
        assertEquals(3, ShadowDialog.getShownDialogs().count { it.isShowing })

        activityController.pause().stop().destroy()

        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
        verify(safeResponse2, times(1)).backToSafety(false)
        verify(dontResend2, times(1)).sendToTarget()
        verify(resend2, times(0)).sendToTarget()
        verify(certRequest2, times(1)).cancel()
    }

    @Test
    @Config(shadows = [OrderingShadowWebView::class])
    fun testRendererRecoveryDetachesBridgesAndControllersBeforeDestroyingDeadWebView() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
                putExtra(BrowserActivity.EXTRA_URL, "https://miniapp.example.com")
            }
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = activityController.get()
        val deadView = activity.webView
        val deadShadow = Shadow.extract<OrderingShadowWebView>(deadView)
        val deadClient = requireNotNull(Shadows.shadowOf(deadView).webViewClient)
        val deadChrome = requireNotNull(Shadows.shadowOf(deadView).webChromeClient)

        // Open a JS prompt and enter fullscreen so modeControllers.destroy() runs both dialog and fullscreen teardown.
        val promptResult = mock(JsPromptResult::class.java)
        doAnswer {
            deadShadow.events.add("modeControllers.destroy")
            null
        }.`when`(promptResult).cancel()
        deadChrome.onJsPrompt(deadView, "https://miniapp.example.com", "Prompt?", "", promptResult)
        val customView = View(activity)
        val customCallback = mock(WebChromeClient.CustomViewCallback::class.java)
        deadChrome.onShowCustomView(customView, customCallback)
        deadShadow.events.clear()

        val detail =
            object : RenderProcessGoneDetail() {
                override fun didCrash(): Boolean = true

                override fun rendererPriorityAtExit(): Int = 0
            }
        assertTrue(deadClient.onRenderProcessGone(deadView, detail))

        val events = deadShadow.events
        val destroyIndex = events.indexOf("destroy")
        val miniAppDetachIndex = events.indexOf("removeJavascriptInterface:${MiniAppBridge.JS_INTERFACE_NAME}")
        val domDetachIndex = events.indexOf("removeJavascriptInterface:${BrowserFocusIndexer.DOM_BRIDGE_NAME}")
        val modeDestroyIndex = events.indexOf("modeControllers.destroy")
        val layerResetIndex = events.indexOf("setLayerType:${View.LAYER_TYPE_NONE}")

        assertTrue("destroy must be called on deadView", destroyIndex >= 0)
        assertTrue("miniAppBridge.detach() must run before deadView.destroy()", miniAppDetachIndex in 0 until destroyIndex)
        assertTrue("domObserverBridge.detach() must run before deadView.destroy()", domDetachIndex in 0 until destroyIndex)
        assertTrue("modeControllers.destroy() must run before deadView.destroy()", modeDestroyIndex in 0 until destroyIndex)
        assertTrue("setLayerType(LAYER_TYPE_NONE) must run before deadView.destroy()", layerResetIndex in 0 until destroyIndex)
        assertEquals(View.VISIBLE, deadView.visibility)
        assertEquals(
            "No bridge detach or layer mutation may occur after deadView.destroy()",
            destroyIndex,
            events.lastIndex,
        )

        activityController.pause().stop().destroy()
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
    }
}
