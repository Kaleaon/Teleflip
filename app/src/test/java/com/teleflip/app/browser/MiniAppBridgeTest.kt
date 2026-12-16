package com.teleflip.app.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MiniAppBridgeTest {
    @Test
    fun testTrustedOriginAcceptsOnlyValidHttpsUrls() {
        assertTrue(MiniAppBridge.isTrustedOrigin("https://miniapp.example/checkout"))
        assertTrue(MiniAppBridge.isTrustedOrigin("HTTPS://app.example.org/#tgWebAppData=abc"))
        assertFalse(MiniAppBridge.isTrustedOrigin("http://miniapp.example/checkout"))
        assertFalse(MiniAppBridge.isTrustedOrigin("file:///android_asset/index.html"))
        assertFalse(MiniAppBridge.isTrustedOrigin("javascript:alert(1)"))
        assertFalse(MiniAppBridge.isTrustedOrigin("about:blank"))
        assertFalse(MiniAppBridge.isTrustedOrigin(""))
        assertFalse(MiniAppBridge.isTrustedOrigin(null))
    }

    @Test
    fun testParseCoreTelegramWebAppEvents() {
        assertEquals(MiniAppEvent.Ready, MiniAppBridge.parseEvent("web_app_ready", "{}"))
        assertEquals(MiniAppEvent.Close, MiniAppBridge.parseEvent("web_app_close", null))
        assertEquals(MiniAppEvent.Expand, MiniAppBridge.parseEvent("web_app_expand", ""))
        assertEquals(MiniAppEvent.RequestTheme, MiniAppBridge.parseEvent("web_app_request_theme", "{}"))
        assertEquals(MiniAppEvent.RequestViewport, MiniAppBridge.parseEvent("web_app_request_viewport", "{}"))

        val mainBtn =
            MiniAppBridge.parseEvent(
                "web_app_setup_main_button",
                """{"is_visible":true,"is_active":true,"text":"Pay $5","is_progress_visible":false,"color":"#0088cc","text_color":"#ffffff"}""",
            ) as MiniAppEvent.SetupMainButton
        assertTrue(mainBtn.state.isVisible)
        assertTrue(mainBtn.state.isActive)
        assertEquals("Pay $5", mainBtn.state.text)
        assertFalse(mainBtn.state.isProgressVisible)
        assertEquals("#0088cc", mainBtn.state.color)
        assertEquals("#ffffff", mainBtn.state.textColor)

        val backShow = MiniAppBridge.parseEvent("web_app_setup_back_button", """{"is_visible":true}""") as MiniAppEvent.SetupBackButton
        assertTrue(backShow.isVisible)
        val backHide = MiniAppBridge.parseEvent("web_app_setup_back_button", """{"is_visible":false}""") as MiniAppEvent.SetupBackButton
        assertFalse(backHide.isVisible)

        val openLink = MiniAppBridge.parseEvent("web_app_open_link", """{"url":"https://telegram.org"}""") as MiniAppEvent.OpenLink
        assertEquals("https://telegram.org", openLink.url)

        val dataSend = MiniAppBridge.parseEvent("web_app_data_send", """{"data":"payload"}""") as MiniAppEvent.Unsupported
        assertEquals("web_app_data_send", dataSend.eventType)
    }

    @Test
    fun testParsePopupDefaultsAndButtonCap() {
        val popup =
            MiniAppBridge.parseEvent(
                "web_app_open_popup",
                """{"title":"Confirm","message":"Delete item?","buttons":[{"id":"del","type":"destructive","text":"Delete"},{"id":"no","type":"cancel"}]}""",
            ) as MiniAppEvent.OpenPopup
        assertEquals("Confirm", popup.params.title)
        assertEquals("Delete item?", popup.params.message)
        assertEquals(2, popup.params.buttons.size)
        assertEquals("del", popup.params.buttons[0].id)
        assertEquals("Delete", popup.params.buttons[0].text)
        assertEquals("Cancel", popup.params.buttons[1].text)

        // Malformed JSON still produces a safe dismissible popup with an OK button
        val malformed = MiniAppBridge.parseEvent("web_app_open_popup", "{not-json") as MiniAppEvent.OpenPopup
        assertEquals(1, malformed.params.buttons.size)
        assertEquals("OK", malformed.params.buttons[0].text)
    }

    @Test
    fun testMainButtonSoftkeyLabelAndTriggerRules() {
        assertNull(MiniAppBridge.mainButtonSoftkeyLabel(MiniAppMainButtonState(isVisible = false, text = "Submit")))
        assertNull(MiniAppBridge.mainButtonSoftkeyLabel(MiniAppMainButtonState(isVisible = true, text = "   ")))
        assertEquals("Submit", MiniAppBridge.mainButtonSoftkeyLabel(MiniAppMainButtonState(isVisible = true, text = "Submit")))
        assertEquals(
            "Submit…",
            MiniAppBridge.mainButtonSoftkeyLabel(MiniAppMainButtonState(isVisible = true, text = "Submit", isProgressVisible = true)),
        )

        assertTrue(MiniAppBridge.canTriggerMainButton(MiniAppMainButtonState(isVisible = true, isActive = true, text = "Pay")))
        assertFalse(MiniAppBridge.canTriggerMainButton(MiniAppMainButtonState(isVisible = true, isActive = false, text = "Pay")))
        assertFalse(MiniAppBridge.canTriggerMainButton(MiniAppMainButtonState(isVisible = true, isProgressVisible = true, text = "Pay")))
        assertFalse(MiniAppBridge.canTriggerMainButton(MiniAppMainButtonState(isVisible = false, isActive = true, text = "Pay")))
    }

    @Test
    fun testBuildReceiveEventScriptQuotesEventTypeAndIncludesPayload() {
        val mainScript = MiniAppBridge.buildReceiveEventScript(MiniAppBridge.NATIVE_MAIN_BUTTON_PRESSED)
        assertTrue(mainScript.contains("window.Telegram.WebView.receiveEvent(\"main_button_pressed\",{})"))

        val popupScript =
            MiniAppBridge.buildReceiveEventScript(
                MiniAppBridge.NATIVE_POPUP_CLOSED,
                MiniAppBridge.buildPopupClosedPayload("ok_btn"),
            )
        assertTrue(popupScript.contains("\"popup_closed\""))
        assertTrue(popupScript.contains("\"button_id\":\"ok_btn\""))

        val viewportJson = MiniAppBridge.buildViewportPayload(heightPx = 320, isExpanded = true)
        assertTrue(viewportJson.contains("\"height\":320"))
        assertTrue(viewportJson.contains("\"is_expanded\":true"))
        assertTrue(viewportJson.contains("\"is_state_stable\":true"))
    }
}
