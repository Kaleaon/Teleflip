// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Plain JUnit XML audit test (no Robolectric) that guards D-pad focus
 * visibility across drawable selectors and layout resources:
 *
 * 1. Selector state order: no `<selector>` drawable may place a standalone
 *    `android:state_selected="true"` item before `android:state_focused="true"`
 *    without a combined `state_selected="true"` + `state_focused="true"` item
 *    preceding it.
 * 2. Contrasting combined tab indicator: `bg_tab_indicator.xml` must paint
 *    selected+focused with `?attr/tfAccent` fill and a `?attr/tfFocusGold`
 *    stroke whose resolved color differs from `tfAccent` in all six themes.
 * 3. Focusable view backgrounds: every `android:focusable="true"` view in
 *    `res/layout/` must reference a focus-capable `<selector>` drawable,
 *    delegate focus state to a direct child with `duplicateParentState="true"`
 *    and a focus-capable selector (e.g. `layout_message_root` -> `layout_bubble`),
 *    or be in the explicit allowlist of non-background focusable views.
 */
class FocusSelectorDriftTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    /**
     * Focusable views that intentionally do not carry a selector background
     * (containers that delegate focus to children, custom compound views,
     * live recording bar, or keypad PIN dots display).
     */
    private val focusableBackgroundAllowlist =
        setOf(
            "dialog_gif_sticker_picker.xml:@+id/rv_picker_grid",
            "dialog_sticker_pack_preview.xml:@+id/rv_pack_preview_grid",
            "view_chat_conversation.xml:@+id/layout_voice_recording",
            "view_passcode_lock.xml:@+id/tv_passcode_dots",
        )

    private fun repoFile(relative: String): File {
        val tried =
            listOf(
                File(relative),
                File("../$relative"),
                File("scratch/robo4151/$relative"),
                File("scratch/chatphoto/teleflip/$relative"),
                File("worktree/teleflip/$relative"),
            )
        for (file in tried) {
            if (file.exists()) return file
        }
        throw AssertionError(
            "Could not find $relative (tried ${tried.joinToString { it.path }})",
        )
    }

    private fun newDocumentBuilder() =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()

    private fun parseXml(file: File): Document = newDocumentBuilder().parse(file)

    private fun parseXmlString(xml: String): Document = newDocumentBuilder().parse(InputSource(StringReader(xml)))

    private fun directChildElements(
        parent: Element,
        tagName: String? = null,
    ): List<Element> {
        val result = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE) {
                val element = child as Element
                if (tagName == null || element.tagName == tagName) {
                    result.add(element)
                }
            }
        }
        return result
    }

    private fun findNodeById(
        node: Node,
        targetId: String,
    ): Element? {
        if (node.nodeType == Node.ELEMENT_NODE) {
            val element = node as Element
            val idAttr = element.getAttributeNS(androidNs, "id")
            if (idAttr == targetId || idAttr == targetId.replace("@+id/", "@id/")) {
                return element
            }
        }
        val children = node.childNodes
        for (i in 0 until children.length) {
            val found = findNodeById(children.item(i), targetId)
            if (found != null) return found
        }
        return null
    }

    private fun selectorStateOrderViolation(
        doc: Document,
        sourceName: String,
    ): String? {
        val root = doc.documentElement
        if (root.tagName != "selector") return null

        val items = directChildElements(root, "item")
        val combinedIndex =
            items.indexOfFirst { item ->
                item.getAttributeNS(androidNs, "state_selected") == "true" &&
                    item.getAttributeNS(androidNs, "state_focused") == "true"
            }
        val selectedOnlyIndex =
            items.indexOfFirst { item ->
                item.getAttributeNS(androidNs, "state_selected") == "true" &&
                    item.getAttributeNS(androidNs, "state_focused") != "true"
            }
        val focusedOnlyIndex =
            items.indexOfFirst { item ->
                item.getAttributeNS(androidNs, "state_focused") == "true" &&
                    item.getAttributeNS(androidNs, "state_selected") != "true"
            }

        val shadowsFocused =
            selectedOnlyIndex >= 0 &&
                focusedOnlyIndex >= 0 &&
                selectedOnlyIndex < focusedOnlyIndex &&
                (combinedIndex < 0 || combinedIndex > selectedOnlyIndex)
        return if (shadowsFocused) {
            "$sourceName puts state_selected (item #$selectedOnlyIndex) before " +
                "state_focused (item #$focusedOnlyIndex) without an earlier combined " +
                "state_selected+state_focused item"
        } else {
            null
        }
    }

    private fun selectorHasFocusedState(drawableFile: File): Boolean {
        if (!drawableFile.exists()) return false
        val doc = parseXml(drawableFile)
        val root = doc.documentElement
        if (root.tagName != "selector") return false
        return directChildElements(root, "item").any { item ->
            item.getAttributeNS(androidNs, "state_focused") == "true"
        }
    }

    private fun backgroundHasFocusSelector(
        bg: String,
        drawableDir: File,
    ): Boolean {
        if (!bg.startsWith("@drawable/")) return false
        val drawableName = bg.removePrefix("@drawable/")
        return selectorHasFocusedState(File(drawableDir, "$drawableName.xml"))
    }

    private fun hasDuplicateParentStateFocusChild(
        element: Element,
        drawableDir: File,
    ): Boolean =
        directChildElements(element).any { child ->
            child.getAttributeNS(androidNs, "duplicateParentState") == "true" &&
                backgroundHasFocusSelector(child.getAttributeNS(androidNs, "background"), drawableDir)
        }

    @Test
    fun selectorDrawablesDoNotShadowFocusedWithSelected() {
        val drawableDir = repoFile("app/src/main/res/drawable")
        val xmlFiles =
            drawableDir
                .listFiles { file -> file.name.endsWith(".xml") }
                ?.sortedBy { it.name }
                ?: throw AssertionError("Could not list $drawableDir")
        assertTrue("Expected drawable XML files in $drawableDir", xmlFiles.isNotEmpty())

        val violations = mutableListOf<String>()
        for (file in xmlFiles) {
            val violation = selectorStateOrderViolation(parseXml(file), file.name)
            if (violation != null) violations.add(violation)
        }
        assertTrue(
            "Selector state order violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun selectorOrderCheckCatchesSelectedBeforeFocusedWithoutCombinedState() {
        val brokenSelector =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <selector xmlns:android="http://schemas.android.com/apk/res/android">
                <item android:state_selected="true">
                    <shape android:shape="rectangle">
                        <solid android:color="?attr/tfAccent" />
                    </shape>
                </item>
                <item android:state_focused="true">
                    <shape android:shape="rectangle">
                        <stroke android:width="2dp" android:color="?attr/tfFocus" />
                    </shape>
                </item>
            </selector>
            """.trimIndent()

        val violation = selectorStateOrderViolation(parseXmlString(brokenSelector), "broken.xml")
        assertNotNull("Expected audit to flag state_selected before state_focused", violation)
    }

    @Test
    fun tabIndicatorCombinedStateContrastsAcrossAllSixThemes() {
        val tabIndicator = parseXml(repoFile("app/src/main/res/drawable/bg_tab_indicator.xml"))
        val items = directChildElements(tabIndicator.documentElement, "item")
        assertTrue("bg_tab_indicator.xml must contain items", items.isNotEmpty())

        val firstItem = items.first()
        assertEquals(
            "First item in bg_tab_indicator.xml must match state_selected=true",
            "true",
            firstItem.getAttributeNS(androidNs, "state_selected"),
        )
        assertEquals(
            "First item in bg_tab_indicator.xml must match state_focused=true",
            "true",
            firstItem.getAttributeNS(androidNs, "state_focused"),
        )

        val shape = directChildElements(firstItem, "shape").firstOrNull()
        assertNotNull("Combined state in bg_tab_indicator.xml must contain a <shape>", shape)
        val solid = directChildElements(shape!!, "solid").firstOrNull()
        val stroke = directChildElements(shape, "stroke").firstOrNull()
        assertNotNull("Combined state must declare <solid>", solid)
        assertNotNull("Combined state must declare <stroke>", stroke)

        val solidColor = solid!!.getAttributeNS(androidNs, "color")
        val strokeColor = stroke!!.getAttributeNS(androidNs, "color")
        assertEquals("Combined state fill must use ?attr/tfAccent", "?attr/tfAccent", solidColor)
        assertEquals("Combined state stroke must use ?attr/tfFocusGold", "?attr/tfFocusGold", strokeColor)

        val themesDoc = parseXml(repoFile("app/src/main/res/values/themes.xml"))
        val styles = directChildElements(themesDoc.documentElement, "style")
        val paletteStyles =
            styles.filter { it.getAttribute("name").startsWith("Theme.TeleFlip.") }
        assertEquals("Expected all six TeleFlip palette themes", 6, paletteStyles.size)

        val solidAttr = solidColor.removePrefix("?attr/")
        val strokeAttr = strokeColor.removePrefix("?attr/")
        for (style in paletteStyles) {
            val themeName = style.getAttribute("name")
            val themeItems =
                directChildElements(style, "item").associate { item ->
                    item.getAttribute("name") to item.textContent.trim()
                }
            val fillHex = themeItems[solidAttr]
            val strokeHex = themeItems[strokeAttr]
            assertNotNull("$themeName must define $solidAttr", fillHex)
            assertNotNull("$themeName must define $strokeAttr", strokeHex)
            assertNotEquals(
                "$themeName must have distinct $solidAttr ($fillHex) and $strokeAttr ($strokeHex)",
                fillHex,
                strokeHex,
            )
        }
    }

    private fun assertDistinctThemeAttrs(
        firstAttr: String,
        secondAttr: String,
    ) {
        val themesDoc = parseXml(repoFile("app/src/main/res/values/themes.xml"))
        val styles = directChildElements(themesDoc.documentElement, "style")
        val paletteStyles =
            styles.filter { it.getAttribute("name").startsWith("Theme.TeleFlip.") }
        assertEquals("Expected all six TeleFlip palette themes", 6, paletteStyles.size)

        for (style in paletteStyles) {
            val themeName = style.getAttribute("name")
            val themeItems =
                directChildElements(style, "item").associate { item ->
                    item.getAttribute("name") to item.textContent.trim()
                }
            val firstHex = themeItems[firstAttr]
            val secondHex = themeItems[secondAttr]
            assertNotNull("$themeName must define $firstAttr", firstHex)
            assertNotNull("$themeName must define $secondAttr", secondHex)
            assertNotEquals(
                "$themeName must have distinct $firstAttr ($firstHex) and $secondAttr ($secondHex)",
                firstHex,
                secondHex,
            )
        }
    }

    @Test
    fun tabIndicatorUnfocusedSelectedHasNonColorIndicatorBarAcrossAllSixThemes() {
        val tabIndicator = parseXml(repoFile("app/src/main/res/drawable/bg_tab_indicator.xml"))
        val items = directChildElements(tabIndicator.documentElement, "item")

        val selectedUnfocused =
            items.firstOrNull { item ->
                item.getAttributeNS(androidNs, "state_selected") == "true" &&
                    item.getAttributeNS(androidNs, "state_focused") != "true"
            }
        assertNotNull("bg_tab_indicator.xml must declare an unfocused state_selected item", selectedUnfocused)

        val layerList = directChildElements(selectedUnfocused!!, "layer-list").firstOrNull()
        assertNotNull("Unfocused selected tab item must use a <layer-list> for its indicator bar", layerList)

        val layers = directChildElements(layerList!!, "item")
        assertTrue("Unfocused selected tab <layer-list> must have base fill and bottom bar layers", layers.size >= 2)

        val baseShape = directChildElements(layers[0], "shape").firstOrNull()
        assertNotNull("Base layer in bg_tab_indicator.xml must contain a <shape>", baseShape)
        val baseSolid = directChildElements(baseShape!!, "solid").firstOrNull()
        assertEquals("Base layer fill must use ?attr/tfAccent", "?attr/tfAccent", baseSolid?.getAttributeNS(androidNs, "color"))

        val barLayer = layers.drop(1).firstOrNull { it.getAttributeNS(androidNs, "gravity") == "bottom" }
        assertNotNull("Unfocused selected tab must include a bottom-aligned indicator bar layer", barLayer)
        assertEquals("Indicator bar height must be 2dp", "2dp", barLayer!!.getAttributeNS(androidNs, "height"))
        val barShape = directChildElements(barLayer, "shape").firstOrNull()
        val barSolid = barShape?.let { directChildElements(it, "solid").firstOrNull() }
        assertEquals(
            "Indicator bar fill must use ?attr/tfTextPrimary",
            "?attr/tfTextPrimary",
            barSolid?.getAttributeNS(androidNs, "color"),
        )

        val defaultItem =
            items.firstOrNull { item ->
                item.getAttributeNS(androidNs, "state_selected").isEmpty() &&
                    item.getAttributeNS(androidNs, "state_focused").isEmpty()
            }
        assertNotNull("bg_tab_indicator.xml must declare a default unselected item", defaultItem)
        assertNull("Default unselected tab must not use a <layer-list>", directChildElements(defaultItem!!, "layer-list").firstOrNull())
        val defaultShape = directChildElements(defaultItem, "shape").firstOrNull()
        assertNotNull("Default unselected tab must contain a <shape>", defaultShape)
        assertNull("Default unselected tab must remain borderless", directChildElements(defaultShape!!, "stroke").firstOrNull())

        assertDistinctThemeAttrs("tfAccent", "tfTextPrimary")
    }

    @Test
    fun optionSelectorUnfocusedSelectedHasNonColorStrokeAcrossAllSixThemes() {
        val optionSelector = parseXml(repoFile("app/src/main/res/drawable/bg_option_selector.xml"))
        val items = directChildElements(optionSelector.documentElement, "item")
        assertTrue("bg_option_selector.xml must contain items", items.isNotEmpty())

        val focusedSelected =
            items.firstOrNull { item ->
                item.getAttributeNS(androidNs, "state_selected") == "true" &&
                    item.getAttributeNS(androidNs, "state_focused") == "true"
            }
        assertNotNull("bg_option_selector.xml must declare combined state_selected+state_focused", focusedSelected)
        val focusedSelectedStroke =
            directChildElements(focusedSelected!!, "shape").firstOrNull()?.let {
                directChildElements(it, "stroke").firstOrNull()
            }
        assertEquals("Combined focused+selected stroke must be 3dp", "3dp", focusedSelectedStroke?.getAttributeNS(androidNs, "width"))
        assertEquals(
            "Combined focused+selected stroke must use ?attr/tfFocusGold",
            "?attr/tfFocusGold",
            focusedSelectedStroke?.getAttributeNS(androidNs, "color"),
        )

        val unfocusedSelected =
            items.firstOrNull { item ->
                item.getAttributeNS(androidNs, "state_selected") == "true" &&
                    item.getAttributeNS(androidNs, "state_focused") != "true" &&
                    item.getAttributeNS(androidNs, "state_pressed") != "true"
            }
        assertNotNull("bg_option_selector.xml must declare an unfocused state_selected item", unfocusedSelected)
        val selectedShape = directChildElements(unfocusedSelected!!, "shape").firstOrNull()
        assertNotNull("Unfocused selected option must contain a <shape>", selectedShape)
        val selectedSolid = directChildElements(selectedShape!!, "solid").firstOrNull()
        val selectedStroke = directChildElements(selectedShape, "stroke").firstOrNull()
        assertEquals("Unfocused selected option fill must use ?attr/tfAccent", "?attr/tfAccent", selectedSolid?.getAttributeNS(androidNs, "color"))
        assertNotNull("Unfocused selected option must declare a non-color <stroke>", selectedStroke)
        assertEquals("Unfocused selected option stroke must be 2dp", "2dp", selectedStroke!!.getAttributeNS(androidNs, "width"))
        assertEquals(
            "Unfocused selected option stroke must use ?attr/tfTextPrimary",
            "?attr/tfTextPrimary",
            selectedStroke.getAttributeNS(androidNs, "color"),
        )

        val focusedUnselected =
            items.firstOrNull { item ->
                item.getAttributeNS(androidNs, "state_focused") == "true" &&
                    item.getAttributeNS(androidNs, "state_selected") != "true"
            }
        assertNotNull("bg_option_selector.xml must declare a focused unselected item", focusedUnselected)
        val focusedStroke =
            directChildElements(focusedUnselected!!, "shape").firstOrNull()?.let {
                directChildElements(it, "stroke").firstOrNull()
            }
        assertEquals("Focused unselected option stroke must use ?attr/tfFocus", "?attr/tfFocus", focusedStroke?.getAttributeNS(androidNs, "color"))

        val defaultItem =
            items.firstOrNull { item ->
                item.getAttributeNS(androidNs, "state_selected").isEmpty() &&
                    item.getAttributeNS(androidNs, "state_focused").isEmpty() &&
                    item.getAttributeNS(androidNs, "state_pressed").isEmpty()
            }
        assertNotNull("bg_option_selector.xml must declare a default unselected item", defaultItem)
        val defaultShape = directChildElements(defaultItem!!, "shape").firstOrNull()
        assertNotNull("Default unselected option must contain a <shape>", defaultShape)
        assertNull("Default unselected option must remain borderless", directChildElements(defaultShape!!, "stroke").firstOrNull())

        assertDistinctThemeAttrs("tfAccent", "tfTextPrimary")
    }

    @Test
    fun focusableViewsHaveFocusSelectorOrDuplicateParentState() {
        val layoutDir = repoFile("app/src/main/res/layout")
        val drawableDir = repoFile("app/src/main/res/drawable")
        val layoutFiles =
            layoutDir
                .listFiles { file -> file.name.endsWith(".xml") }
                ?.sortedBy { it.name }
                ?: throw AssertionError("Could not list $layoutDir")
        assertTrue("Expected layout XML files in $layoutDir", layoutFiles.isNotEmpty())

        val violations = mutableListOf<String>()
        val seenAllowlistKeys = mutableSetOf<String>()

        for (file in layoutFiles) {
            val doc = parseXml(file)
            val all = doc.getElementsByTagName("*")
            for (i in 0 until all.length) {
                val element = all.item(i) as Element
                if (element.getAttributeNS(androidNs, "focusable") != "true") continue

                val id = element.getAttributeNS(androidNs, "id").ifEmpty { element.tagName }
                val key = "${file.name}:$id"
                if (key in focusableBackgroundAllowlist) {
                    seenAllowlistKeys.add(key)
                    continue
                }

                val bg = element.getAttributeNS(androidNs, "background")
                val hasDirectSelector = backgroundHasFocusSelector(bg, drawableDir)
                val hasChildPropagation = hasDuplicateParentStateFocusChild(element, drawableDir)
                if (!hasDirectSelector && !hasChildPropagation) {
                    violations.add(
                        "$key (<${element.tagName}>) is focusable without a focus-selector " +
                            "background (bg='${bg.ifEmpty { "<none>" }}')",
                    )
                }
            }
        }

        assertTrue(
            "Focusable views missing focus selector backgrounds:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
        assertEquals(
            "Allowlist contains stale entries no longer present in layouts",
            focusableBackgroundAllowlist,
            seenAllowlistKeys,
        )
    }

    @Test
    fun targetedFocusFixesStayPinned() {
        val messageItem = parseXml(repoFile("app/src/main/res/layout/view_message_item.xml"))
        val bubble = findNodeById(messageItem, "@+id/layout_bubble")
        assertNotNull("view_message_item.xml must contain layout_bubble", bubble)
        assertEquals(
            "layout_bubble must propagate parent focus state",
            "true",
            bubble!!.getAttributeNS(androidNs, "duplicateParentState"),
        )
        for (childId in listOf("@+id/tv_reply_quote", "@+id/btn_transcribe", "@+id/tv_reactions")) {
            val child = findNodeById(messageItem, childId)
            assertNotNull("view_message_item.xml must contain $childId", child)
            assertEquals("$childId must remain focusable", "true", child!!.getAttributeNS(androidNs, "focusable"))
            assertEquals("$childId must remain clickable", "true", child.getAttributeNS(androidNs, "clickable"))
            assertFalse(
                "$childId must not duplicate parent focus state",
                child.getAttributeNS(androidNs, "duplicateParentState") == "true",
            )
        }

        val conversation = parseXml(repoFile("app/src/main/res/layout/view_chat_conversation.xml"))
        val replyBar = findNodeById(conversation, "@+id/layout_reply_edit_bar")
        assertNotNull("view_chat_conversation.xml must contain layout_reply_edit_bar", replyBar)
        assertEquals(
            "layout_reply_edit_bar must use @drawable/bg_item_selector",
            "@drawable/bg_item_selector",
            replyBar!!.getAttributeNS(androidNs, "background"),
        )

        val expectedScrollSelectors =
            listOf(
                "app/src/main/res/layout/dialog_diagnostics.xml" to "@+id/scroll_diag_logs",
                "app/src/main/res/layout/dialog_keypad_reference.xml" to "@+id/scroll_keypad_ref",
                "app/src/main/res/layout/dialog_telegram_faq.xml" to "@+id/scroll_faq",
            )
        for ((layoutPath, scrollId) in expectedScrollSelectors) {
            val doc = parseXml(repoFile(layoutPath))
            val scrollView = findNodeById(doc, scrollId)
            assertNotNull("$layoutPath must contain $scrollId", scrollView)
            assertEquals(
                "$layoutPath $scrollId must use @drawable/bg_scroll_focus_selector",
                "@drawable/bg_scroll_focus_selector",
                scrollView!!.getAttributeNS(androidNs, "background"),
            )
        }
    }
}
