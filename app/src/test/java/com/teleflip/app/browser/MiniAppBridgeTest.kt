package com.teleflip.app.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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

        val badLink = MiniAppBridge.parseEvent("web_app_open_link", """{"url":"javascript:alert(1)"}""") as MiniAppEvent.Invalid
        assertEquals("web_app_open_link", badLink.eventType)

        val dataSend = MiniAppBridge.parseEvent("web_app_data_send", """{"data":"payload"}""") as MiniAppEvent.DataSend
        assertEquals("payload", dataSend.data)

        val tgLink = MiniAppBridge.parseEvent("web_app_open_tg_link", """{"path_full":"/teleflip_news/42"}""") as MiniAppEvent.OpenTgLink
        assertEquals("https://t.me/teleflip_news/42", tgLink.url)

        val invoice = MiniAppBridge.parseEvent("web_app_open_invoice", """{"slug":"inv_abc-123"}""") as MiniAppEvent.OpenInvoice
        assertEquals("inv_abc-123", invoice.slug)

        val closing =
            MiniAppBridge.parseEvent("web_app_setup_closing_behavior", """{"need_confirmation":true}""") as MiniAppEvent.SetupClosingBehavior
        assertTrue(closing.needConfirmation)

        val haptic =
            MiniAppBridge.parseEvent(
                "web_app_trigger_haptic_feedback",
                """{"type":"impact","impact_style":"heavy"}""",
            ) as MiniAppEvent.TriggerHapticFeedback
        assertEquals("impact", haptic.type)
        assertEquals("heavy", haptic.style)
    }

    @Test
    fun testWebAppDataSendEnforces4096ByteUtf8Limit() {
        val exactAscii = "a".repeat(MiniAppBridge.MAX_WEB_APP_DATA_BYTES)
        val okEvent = MiniAppBridge.parseEvent("web_app_data_send", """{"data":"$exactAscii"}""") as MiniAppEvent.DataSend
        assertEquals(exactAscii, okEvent.data)

        val tooLongAscii = "a".repeat(MiniAppBridge.MAX_WEB_APP_DATA_BYTES + 1)
        val rejectedAscii = MiniAppBridge.parseEvent("web_app_data_send", """{"data":"$tooLongAscii"}""")
        assertTrue(rejectedAscii is MiniAppEvent.Invalid)

        // 4-byte UTF-8 emoji: 1024 * 4 = 4096 bytes (valid); 1025 * 4 = 4100 bytes (invalid)
        val emoji = "\uD83D\uDE80"
        assertTrue(MiniAppBridge.isValidWebAppData(emoji.repeat(1024)))
        assertFalse(MiniAppBridge.isValidWebAppData(emoji.repeat(1025)))
        assertFalse(MiniAppBridge.isValidWebAppData(""))
        assertFalse(MiniAppBridge.isValidWebAppData(null))
    }

    @Test
    fun testTelegramLinkAndInvoiceSlugValidationRejectMalformedValues() {
        assertEquals("https://t.me/bot?start=1", parseMiniAppTelegramLinkUrl("/bot?start=1"))
        assertNull(parseMiniAppTelegramLinkUrl(""))
        assertNull(parseMiniAppTelegramLinkUrl("bot"))
        assertNull(parseMiniAppTelegramLinkUrl("//evil.example/path"))
        assertNull(parseMiniAppTelegramLinkUrl("/bot with space"))

        assertEquals("slug_1-A", parseMiniAppInvoiceSlug("slug_1-A"))
        assertNull(parseMiniAppInvoiceSlug(""))
        assertNull(parseMiniAppInvoiceSlug("bad/slug"))
        assertNull(parseMiniAppInvoiceSlug("bad slug"))

        val invoicePayload = MiniAppBridge.buildInvoiceClosedPayload("slug_1", MiniAppBridge.INVOICE_STATUS_PAID)
        assertTrue(invoicePayload.contains("\"slug\":\"slug_1\""))
        assertTrue(invoicePayload.contains("\"status\":\"paid\""))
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

    @Test
    fun testParseSecondaryButtonAndSettingsButtonEvents() {
        val secondary =
            MiniAppBridge.parseEvent(
                "web_app_setup_secondary_button",
                """{"is_visible":true,"is_active":true,"text":"Back to shop","is_progress_visible":false,"color":"#222222","text_color":"#ffffff"}""",
            ) as MiniAppEvent.SetupSecondaryButton
        assertTrue(secondary.state.isVisible)
        assertTrue(secondary.state.isActive)
        assertEquals("Back to shop", secondary.state.text)
        assertFalse(secondary.state.isProgressVisible)
        assertEquals("#222222", secondary.state.color)
        assertEquals("#ffffff", secondary.state.textColor)

        val settingsShow =
            MiniAppBridge.parseEvent("web_app_setup_settings_button", """{"is_visible":true}""") as MiniAppEvent.SetupSettingsButton
        assertTrue(settingsShow.isVisible)
        val settingsHide =
            MiniAppBridge.parseEvent("web_app_setup_settings_button", """{"is_visible":false}""") as MiniAppEvent.SetupSettingsButton
        assertFalse(settingsHide.isVisible)
        val settingsDefault =
            MiniAppBridge.parseEvent("web_app_setup_settings_button", null) as MiniAppEvent.SetupSettingsButton
        assertFalse(settingsDefault.isVisible)
    }

    @Test
    fun testUnsupportedRawDataPassiveHintsAndCancelCallbacks() {
        val unsupported =
            MiniAppBridge.parseEvent("web_app_read_text_from_clipboard", """{"req_id":"r42"}""") as MiniAppEvent.Unsupported
        assertEquals("web_app_read_text_from_clipboard", unsupported.eventType)
        assertEquals("""{"req_id":"r42"}""", unsupported.rawData)

        assertTrue(isPassiveMiniAppHint("web_app_set_header_color"))
        assertTrue(isPassiveMiniAppHint("web_app_set_background_color"))
        assertTrue(isPassiveMiniAppHint("web_app_set_bottom_bar_color"))
        assertTrue(isPassiveMiniAppHint("web_app_setup_swipe_behavior"))
        assertFalse(isPassiveMiniAppHint("web_app_open_scan_qr_popup"))
        assertFalse(isPassiveMiniAppHint("web_app_request_phone"))

        val qrCancel = unsupportedCancelCallbackFor("web_app_open_scan_qr_popup")!!
        assertEquals("scan_qr_popup_closed", qrCancel.eventType)
        assertEquals("{}", qrCancel.payloadJson)

        val writeCancel = unsupportedCancelCallbackFor("web_app_request_write_access")!!
        assertEquals("write_access_requested", writeCancel.eventType)
        assertTrue(writeCancel.payloadJson.contains("\"status\":\"cancelled\""))

        val phoneCancel = unsupportedCancelCallbackFor("web_app_request_phone")!!
        assertEquals("phone_requested", phoneCancel.eventType)
        assertTrue(phoneCancel.payloadJson.contains("\"status\":\"cancelled\""))

        val clipCancel = unsupportedCancelCallbackFor("web_app_read_text_from_clipboard", """{"req_id":"r42"}""")!!
        assertEquals("clipboard_text_received", clipCancel.eventType)
        assertTrue(clipCancel.payloadJson.contains("\"req_id\":\"r42\""))
        assertTrue(clipCancel.payloadJson.contains("\"data\":null"))

        val customCancel = unsupportedCancelCallbackFor("web_app_invoke_custom_method", """{"req_id":"c7"}""")!!
        assertEquals("custom_method_invoked", customCancel.eventType)
        assertTrue(customCancel.payloadJson.contains("\"req_id\":\"c7\""))
        assertTrue(customCancel.payloadJson.contains("\"error\":\"UNSUPPORTED\""))

        assertNull(unsupportedCancelCallbackFor("web_app_unknown_future_call"))
    }

    @Test
    fun testContrastGuardPreservesPassingPairsLiftsSubAaAndHandlesMalformedHex() {
        // Known WCAG 2.2 contrast ratios
        assertEquals(21.0, contrastRatio("#FFFFFF", "#000000")!!, 0.01)
        val magentaRatio = contrastRatio("#E0115F", "#000000")
        assertNotNull(magentaRatio)
        assertTrue("Expected #E0115F on #000000 to be below AA (4.41:1)", magentaRatio!! < MiniAppBridge.WCAG_AA_NORMAL_TEXT_CONTRAST)
        assertNull(contrastRatio("#FFF", "#000000"))
        assertNull(contrastRatio("#12345678", "#000000"))
        assertNull(contrastRatio("not-a-color", "#000000"))
        assertNull(contrastRatio("#FFFFFF", ""))

        // Passing pairs are returned verbatim
        assertEquals("#98A8BA", ensureMinimumContrast("#98A8BA", "#12161D"))
        assertEquals("#ffffff", ensureMinimumContrast("#ffffff", "#E0115F"))

        // Sub-AA MetroMagenta link color (#E0115F on #000000, 4.41:1) is lifted to >= 4.5:1 while keeping magenta hue
        val liftedMagenta = ensureMinimumContrast("#E0115F", "#000000")
        assertNotEquals("#E0115F", liftedMagenta)
        assertTrue(
            "Expected lifted magenta $liftedMagenta to meet WCAG AA",
            contrastRatio(liftedMagenta, "#000000")!! >= MiniAppBridge.WCAG_AA_NORMAL_TEXT_CONTRAST,
        )
        val red = liftedMagenta.substring(1, 3).toInt(16)
        val green = liftedMagenta.substring(3, 5).toInt(16)
        val blue = liftedMagenta.substring(5, 7).toInt(16)
        assertTrue("Expected lifted color $liftedMagenta to retain magenta hue (R > B > G)", red > blue && blue > green)

        // Sub-AA foreground on light background blends toward black to reach >= 4.5:1
        val darkenedHint = ensureMinimumContrast("#C5D0DB", "#F5F7FA")
        assertTrue(
            "Expected darkened hint $darkenedHint to meet WCAG AA on #F5F7FA",
            contrastRatio(darkenedHint, "#F5F7FA")!! >= MiniAppBridge.WCAG_AA_NORMAL_TEXT_CONTRAST,
        )

        // Malformed hex inputs are returned unchanged without throwing
        assertEquals("not-a-color", ensureMinimumContrast("not-a-color", "#000000"))
        assertEquals("#FFF", ensureMinimumContrast("#FFF", "#000000"))
        assertEquals("#E0115F", ensureMinimumContrast("#E0115F", "bad-bg"))
        assertEquals("", ensureMinimumContrast("", "#000000"))

        // buildThemePayload guards text/hint/link against bg_color and button_text against button_color
        val payload =
            MiniAppBridge.buildThemePayload(
                bgColor = "#000000",
                textColor = "#333333",
                hintColor = "#404040",
                linkColor = "#E0115F",
                buttonColor = "#E0115F",
                buttonTextColor = "#000000",
            )
        val themeParams = JSONObject(payload).getJSONObject("theme_params")
        assertEquals("#000000", themeParams.getString("bg_color"))
        assertEquals("#000000", themeParams.getString("secondary_bg_color"))
        assertEquals("#E0115F", themeParams.getString("button_color"))
        assertTrue(contrastRatio(themeParams.getString("text_color"), "#000000")!! >= 4.5)
        assertTrue(contrastRatio(themeParams.getString("hint_color"), "#000000")!! >= 4.5)
        assertTrue(contrastRatio(themeParams.getString("link_color"), "#000000")!! >= 4.5)
        assertTrue(contrastRatio(themeParams.getString("button_text_color"), "#E0115F")!! >= 4.5)

        // buildThemePayload does not throw on malformed hex inputs
        val malformedPayload =
            MiniAppBridge.buildThemePayload(
                bgColor = "invalid",
                textColor = "#FFF",
                hintColor = "",
                linkColor = "#12345678",
                buttonColor = "none",
                buttonTextColor = "oops",
            )
        val malformedParams = JSONObject(malformedPayload).getJSONObject("theme_params")
        assertEquals("#FFF", malformedParams.getString("text_color"))
        assertEquals("", malformedParams.getString("hint_color"))
        assertEquals("#12345678", malformedParams.getString("link_color"))
        assertEquals("oops", malformedParams.getString("button_text_color"))
    }
}
