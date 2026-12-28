package com.teleflip.app.accessibility

import android.content.Context
import androidx.core.view.ViewCompat
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.ui.SectionHeaderView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
class LayoutAccessibilityXmlTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun getLayoutFile(filename: String): File {
        val path = "src/main/res/layout/$filename"
        val file = File(path)
        if (file.exists()) return file
        return File("app/$path")
    }

    @Test
    fun testSectionHeaderViewHeadingSemantics() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val headerView = SectionHeaderView(context)
        assertTrue(
            "SectionHeaderView must be marked as an accessibility heading",
            ViewCompat.isAccessibilityHeading(headerView),
        )
    }

    @Test
    fun testSectionHeaderViewsInLayoutXmlFiles() {
        val layoutFiles =
            listOf(
                "view_settings.xml",
                "view_settings_cat_backup.xml",
                "view_profile.xml",
                "dialog_diagnostics.xml",
                "dialog_create_poll.xml",
                "view_login.xml",
                "view_passcode_lock.xml",
                "dialog_new_chat.xml",
                "dialog_search.xml",
                "dialog_country_select.xml",
                "dialog_options_menu.xml",
                "dialog_keypad_text.xml",
            )

        for (filename in layoutFiles) {
            val file = getLayoutFile(filename)
            val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
            val sectionHeaders = findNodesByTagName(doc, "com.teleflip.app.ui.SectionHeaderView")
            assertTrue(
                "Layout $filename should contain at least one <com.teleflip.app.ui.SectionHeaderView>",
                sectionHeaders.isNotEmpty(),
            )
        }
    }

    @Test
    fun testChatListLiveRegion() {
        val file = getLayoutFile("view_chat_list.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
        val node = findNodeById(doc, "@+id/tv_connection_status")
        assertNotNull("tv_connection_status should exist in view_chat_list.xml", node)
        val liveRegion = node?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertEquals("polite", liveRegion)
    }

    @Test
    fun testChatConversationLiveRegions() {
        val file = getLayoutFile("view_chat_conversation.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val recordStatusNode = findNodeById(doc, "@+id/tv_record_status")
        assertNotNull("tv_record_status should exist", recordStatusNode)
        assertEquals("polite", recordStatusNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue)

        val inputModeNode = findNodeById(doc, "@+id/tv_input_mode")
        assertNotNull("tv_input_mode should exist", inputModeNode)
        assertEquals("polite", inputModeNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue)

        val recordTimerNode = findNodeById(doc, "@+id/tv_record_timer")
        assertNotNull("tv_record_timer should exist", recordTimerNode)
        val timerLiveRegion = recordTimerNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertNull("tv_record_timer must NOT have accessibilityLiveRegion to avoid 1-second speech ticks", timerLiveRegion)
    }

    @Test
    fun testLoginLiveRegion() {
        val file = getLayoutFile("view_login.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
        val node = findNodeById(doc, "@+id/tv_login_status")
        assertNotNull("tv_login_status should exist in view_login.xml", node)
        val liveRegion = node?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertEquals("polite", liveRegion)

        val resendNode = findNodeById(doc, "@+id/btn_resend_code")
        assertNotNull("btn_resend_code should exist in view_login.xml", resendNode)
        assertEquals("true", resendNode?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue)
        val resendLiveRegion = resendNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertNull("btn_resend_code must NOT have accessibilityLiveRegion to avoid 1-second TalkBack ticks", resendLiveRegion)

        val editPhoneNode = findNodeById(doc, "@+id/btn_edit_phone")
        assertNotNull("btn_edit_phone should exist in view_login.xml", editPhoneNode)
        assertEquals("true", editPhoneNode?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue)
    }

    @Test
    fun testPasscodeLockLiveRegions() {
        val file = getLayoutFile("view_passcode_lock.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val dotsNode = findNodeById(doc, "@+id/tv_passcode_dots")
        assertNotNull("tv_passcode_dots should exist in view_passcode_lock.xml", dotsNode)
        val dotsLiveRegion = dotsNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertEquals("polite", dotsLiveRegion)

        val errorNode = findNodeById(doc, "@+id/tv_passcode_error")
        assertNotNull("tv_passcode_error should exist in view_passcode_lock.xml", errorNode)
        val errorLiveRegion = errorNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertEquals("assertive", errorLiveRegion)
    }

    @Test
    fun testMediaViewerLiveRegions() {
        val file = getLayoutFile("dialog_media_viewer.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val zoomBadgeNode = findNodeById(doc, "@+id/tv_viewer_zoom_badge")
        assertNotNull("tv_viewer_zoom_badge should exist in dialog_media_viewer.xml", zoomBadgeNode)
        val zoomLiveRegion = zoomBadgeNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertEquals("polite", zoomLiveRegion)

        val statusNode = findNodeById(doc, "@+id/tv_viewer_status")
        assertNotNull("tv_viewer_status should exist in dialog_media_viewer.xml", statusNode)
        val statusLiveRegion = statusNode?.attributes?.getNamedItemNS(androidNs, "accessibilityLiveRegion")?.nodeValue
        assertEquals("polite", statusLiveRegion)
    }

    @Test
    fun testFormLayoutsUseLabeledInputView() {
        val formLayoutsWithExpectedIds =
            mapOf(
                "view_login.xml" to listOf("@+id/liv_login_input"),
                "dialog_country_select.xml" to listOf("@+id/liv_country_search"),
                "dialog_search.xml" to listOf("@+id/liv_search_input"),
                "dialog_create_poll.xml" to
                    listOf(
                        "@+id/liv_poll_question",
                        "@+id/liv_poll_opt1",
                        "@+id/liv_poll_opt2",
                        "@+id/liv_poll_opt3",
                        "@+id/liv_poll_opt4",
                        "@+id/liv_poll_explanation",
                    ),
                "dialog_new_chat.xml" to listOf("@+id/liv_new_chat_input"),
                "dialog_proxy_settings.xml" to
                    listOf(
                        "@+id/liv_proxy_server",
                        "@+id/liv_proxy_port",
                        "@+id/liv_proxy_username",
                        "@+id/liv_proxy_password",
                        "@+id/liv_proxy_secret",
                    ),
                "view_settings_cat_developer.xml" to
                    listOf(
                        "@+id/liv_api_id",
                        "@+id/liv_api_hash",
                    ),
                "dialog_keypad_text.xml" to listOf("@+id/liv_keypad_text_input"),
            )

        for ((layoutName, expectedIds) in formLayoutsWithExpectedIds) {
            val file = getLayoutFile(layoutName)
            val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
            for (id in expectedIds) {
                val node = findNodeById(doc, id)
                assertNotNull("Expected node $id in $layoutName", node)
                assertEquals(
                    "Node $id in $layoutName must be LabeledInputView",
                    "com.teleflip.app.ui.LabeledInputView",
                    node?.nodeName,
                )
            }

            val directEditTexts = findNodesByTagName(doc, "EditText")
            assertEquals("Form layout $layoutName should not contain direct EditText elements", 0, directEditTexts.size)
        }
    }

    @Test
    fun testPinnedBannerFocusableAndSelector() {
        val file = getLayoutFile("view_chat_conversation.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
        val bannerNode = findNodeById(doc, "@+id/layout_pinned_banner")
        assertNotNull("layout_pinned_banner should exist in view_chat_conversation.xml", bannerNode)
        assertEquals("true", bannerNode?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue)
        assertEquals("true", bannerNode?.attributes?.getNamedItemNS(androidNs, "clickable")?.nodeValue)
        assertEquals("@drawable/bg_item_selector", bannerNode?.attributes?.getNamedItemNS(androidNs, "background")?.nodeValue)
        assertEquals("@+id/rv_messages", bannerNode?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue)
    }

    @Test
    fun testMessageSubElementsFocusable() {
        val file = getLayoutFile("view_message_item.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val quoteNode = findNodeById(doc, "@+id/tv_reply_quote")
        assertNotNull("tv_reply_quote should exist in view_message_item.xml", quoteNode)
        assertEquals("true", quoteNode?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue)
        assertEquals("true", quoteNode?.attributes?.getNamedItemNS(androidNs, "clickable")?.nodeValue)

        val rxnNode = findNodeById(doc, "@+id/tv_reactions")
        assertNotNull("tv_reactions should exist in view_message_item.xml", rxnNode)
        assertEquals("true", rxnNode?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue)
        assertEquals("true", rxnNode?.attributes?.getNamedItemNS(androidNs, "clickable")?.nodeValue)
    }

    @Test
    fun testLoginCountryButtonFocusable() {
        val file = getLayoutFile("view_login.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
        val node = findNodeById(doc, "@+id/btn_login_country")
        assertNotNull("btn_login_country should exist in view_login.xml", node)
        assertEquals("true", node?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue)
    }

    @Test
    fun testMediaViewerButtonsFocusable() {
        val file = getLayoutFile("dialog_media_viewer.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val buttonIds =
            listOf(
                "@+id/btn_viewer_play_pause",
                "@+id/btn_viewer_rewind",
                "@+id/btn_viewer_fast_forward",
                "@+id/btn_viewer_speed",
                "@+id/btn_viewer_save",
                "@+id/btn_zoom_in",
                "@+id/btn_zoom_out",
                "@+id/btn_pan_left",
                "@+id/btn_pan_right",
                "@+id/btn_pan_up",
                "@+id/btn_pan_down",
                "@+id/btn_reset",
                "@+id/btn_save",
            )

        for (btnId in buttonIds) {
            val node = findNodeById(doc, btnId)
            assertNotNull("$btnId should exist in dialog_media_viewer.xml", node)
            assertEquals("$btnId should be focusable=true", "true", node?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue)
        }
    }

    @Test
    fun testSettingsHubDecorativeChevronsAndShortcutBadgesHiddenFromAccessibility() {
        val file = getLayoutFile("view_settings.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
        val hubNode = findNodeById(doc, "@+id/layout_settings_hub")
        assertNotNull("layout_settings_hub should exist in view_settings.xml", hubNode)

        val textViews = findNodesByTagName(hubNode!!, "TextView")
        val shortcutNumbers = (1..7).map { "@string/layout_view_settings_$it" }.toSet()

        val chevronNodes =
            textViews.filter { node ->
                node.attributes?.getNamedItemNS(androidNs, "text")?.nodeValue == "@string/layout_view_settings_symbol"
            }
        val badgeNodes =
            textViews.filter { node ->
                node.attributes?.getNamedItemNS(androidNs, "text")?.nodeValue in shortcutNumbers
            }

        assertEquals("Expected 7 decorative chevrons inside layout_settings_hub", 7, chevronNodes.size)
        chevronNodes.forEach { chevron ->
            assertEquals(
                "Decorative chevron must set android:importantForAccessibility=\"no\"",
                "no",
                chevron.attributes?.getNamedItemNS(androidNs, "importantForAccessibility")?.nodeValue,
            )
        }

        assertEquals("Expected 7 numeric shortcut badges inside layout_settings_hub", 7, badgeNodes.size)
        badgeNodes.forEach { badge ->
            val digit = badge.attributes?.getNamedItemNS(androidNs, "text")?.nodeValue
            assertEquals(
                "Shortcut badge '$digit' must set android:importantForAccessibility=\"no\"",
                "no",
                badge.attributes?.getNamedItemNS(androidNs, "importantForAccessibility")?.nodeValue,
            )
        }
    }

    @Test
    fun testChatListEmojiTabsHaveCleanContentDescriptions() {
        val file = getLayoutFile("view_chat_list.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val tabFolders = findNodeById(doc, "@+id/tab_folders")
        assertNotNull("tab_folders should exist in view_chat_list.xml", tabFolders)
        assertEquals("@string/cd_view_chat_list_folders", tabFolders?.attributes?.getNamedItemNS(androidNs, "contentDescription")?.nodeValue)

        val tabArchived = findNodeById(doc, "@+id/tab_archived")
        assertNotNull("tab_archived should exist in view_chat_list.xml", tabArchived)
        assertEquals("@string/cd_view_chat_list_archive", tabArchived?.attributes?.getNamedItemNS(androidNs, "contentDescription")?.nodeValue)
    }

    private fun findNodesByTagName(
        node: org.w3c.dom.Node,
        tagName: String,
        result: MutableList<org.w3c.dom.Node> = mutableListOf(),
    ): List<org.w3c.dom.Node> {
        if (node.nodeType == org.w3c.dom.Node.ELEMENT_NODE && node.nodeName == tagName) {
            result.add(node)
        }
        val children = node.childNodes
        for (i in 0 until children.length) {
            findNodesByTagName(children.item(i), tagName, result)
        }
        return result
    }

    private fun findNodeById(
        node: org.w3c.dom.Node,
        targetId: String,
    ): org.w3c.dom.Node? {
        var result: org.w3c.dom.Node? = null
        if (node.nodeType == org.w3c.dom.Node.ELEMENT_NODE) {
            val element = node as org.w3c.dom.Element
            val idAttr = element.getAttributeNS(androidNs, "id")
            if (idAttr == targetId || idAttr == targetId.replace("@+id/", "@id/")) {
                result = element
            }
        }
        if (result == null) {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val found = findNodeById(children.item(i), targetId)
                if (found != null) {
                    result = found
                    break
                }
            }
        }
        return result
    }
}
