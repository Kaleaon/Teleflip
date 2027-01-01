// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Theme picker wiring (1.1.0 scope, Joe-reported 1.0.7 bug (f),
 * Dec 3 2026): the Settings cycle button must be keypad-operable
 * (D-pad + soft-key only — a focusable Button with the item
 * selector, like the other Settings controls), every palette must
 * resolve to a style that themes.xml actually defines, every
 * theme style must assign every tf* attribute, and both activities
 * must apply the stored theme before super.onCreate(). Plain
 * JUnit — no Robolectric — so it runs in the off-Gradle pure suite.
 */
class ThemeSettingsLayoutTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    /** Resolve a repo-relative file from the usual runner directories. */
    private fun repoFile(relative: String): File {
        // Candidates, in order: run from the teleflip-webview-mcp
        // root, from worktree/teleflip, from app/src/main's parent.
        val tried =
            listOf(
                File("worktree/teleflip/$relative"),
                File("app/${relative.substringAfter("app/")}"),
                File(relative),
                File("src/main/${relative.substringAfter("src/main/")}"),
            )
        for (file in tried) {
            if (file.exists()) return file
        }
        throw AssertionError(
            "Could not find $relative (tried ${tried.joinToString { it.path }}; run the pure suite from the teleflip-webview-mcp root)",
        )
    }

    private fun parseXml(file: File): org.w3c.dom.Document {
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)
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

    private fun styleNamesInThemesXml(): Set<String> {
        val file = repoFile("app/src/main/res/values/themes.xml")
        val doc = parseXml(file)
        val styles = doc.getElementsByTagName("style")
        return (0 until styles.length).map { styles.item(it).attributes.getNamedItem("name").nodeValue }.toSet()
    }

    @Test
    fun themeButtonIsKeypadOperable() {
        val file = repoFile("app/src/main/res/layout/view_settings_cat_appearance.xml")
        val doc = parseXml(file)
        val node = findNodeById(doc, "@+id/btn_theme")
        assertNotNull("btn_theme should exist in view_settings_cat_appearance.xml", node)
        assertEquals("btn_theme must be a Button", "Button", node?.nodeName)
        assertEquals(
            "btn_theme must be focusable for D-pad navigation",
            "true",
            node?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue,
        )
        assertEquals(
            "btn_theme must use the item selector like the other Settings controls",
            "@drawable/bg_item_selector",
            node?.attributes?.getNamedItemNS(androidNs, "background")?.nodeValue,
        )
        assertEquals(
            "btn_theme text must follow the theme attribute",
            "?attr/tfTextPrimary",
            node?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
        val text = node?.attributes?.getNamedItemNS(androidNs, "text")?.nodeValue ?: ""
        assertEquals("btn_theme label must name the theme", "@string/layout_view_settings_theme_teleflip_dark", text)
    }

    @Test
    fun nightModeButtonIsKeypadOperableAndChained() {
        val file = repoFile("app/src/main/res/layout/view_settings_cat_appearance.xml")
        val doc = parseXml(file)
        val node = findNodeById(doc, "@+id/btn_night_mode")
        assertNotNull("btn_night_mode should exist in view_settings_cat_appearance.xml", node)
        assertEquals("btn_night_mode must be a Button", "Button", node?.nodeName)
        assertEquals(
            "btn_night_mode must be focusable for D-pad navigation",
            "true",
            node?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue,
        )
        assertEquals(
            "btn_night_mode must use the item selector like the other Settings controls",
            "@drawable/bg_item_selector",
            node?.attributes?.getNamedItemNS(androidNs, "background")?.nodeValue,
        )
        assertEquals(
            "btn_night_mode text must follow the theme attribute",
            "?attr/tfTextPrimary",
            node?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
        val text = node?.attributes?.getNamedItemNS(androidNs, "text")?.nodeValue ?: ""
        assertEquals("btn_night_mode label must name the mode", "@string/layout_view_settings_night_mode_off", text)
        assertEquals(
            "btn_night_mode focus up must be the theme button",
            "@id/btn_theme",
            node?.attributes?.getNamedItemNS(androidNs, "nextFocusUp")?.nodeValue,
        )
        assertEquals(
            "btn_night_mode focus down must be the font-size button",
            "@id/btn_font_size",
            node?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue,
        )
    }

    @Test
    fun everyPaletteResolvesToADefinedStyle() {
        val styles = styleNamesInThemesXml()
        val expected =
            mapOf(
                "teleflip-dark" to "Theme.TeleFlip.Dark",
                "teleflip-light" to "Theme.TeleFlip.Light",
                "lcars-tng" to "Theme.TeleFlip.LcarsTng",
                "lcars-blue" to "Theme.TeleFlip.LcarsBlue",
                "metro-zune" to "Theme.TeleFlip.MetroZune",
                "metro-magenta" to "Theme.TeleFlip.MetroMagenta",
            )
        for (palette in ThemePalettes.ALL) {
            assertEquals(
                "styleNameFor(${palette.id})",
                expected[palette.id],
                ThemePalettes.styleNameFor(palette.id),
            )
            assertTrue(
                "themes.xml must define ${ThemePalettes.styleNameFor(palette.id)} for ${palette.id}",
                styles.contains(ThemePalettes.styleNameFor(palette.id)),
            )
        }
        assertEquals("Theme.TeleFlip.Dark", ThemePalettes.styleNameFor("no-such-theme"))
        assertEquals("Theme.TeleFlip.Dark", ThemePalettes.styleNameFor(""))
    }

    @Test
    fun everyThemeStyleAssignsEveryThemeAttribute() {
        val attrsFile = repoFile("app/src/main/res/values/attrs.xml")
        val attrsDoc = parseXml(attrsFile)
        val attrNodes = attrsDoc.getElementsByTagName("attr")
        val tfAttrs =
            (0 until attrNodes.length)
                .map { attrNodes.item(it).attributes.getNamedItem("name").nodeValue }
                .filter { it.startsWith("tf") }
        assertTrue("attrs.xml should declare tf* attributes", tfAttrs.isNotEmpty())

        val themesFile = repoFile("app/src/main/res/values/themes.xml")
        val themesDoc = parseXml(themesFile)
        val styles = themesDoc.getElementsByTagName("style")
        for (i in 0 until styles.length) {
            val style = styles.item(i)
            val name = style.attributes.getNamedItem("name").nodeValue
            if (name == "Theme.TeleFlip") continue
            val assigned =
                (0 until style.childNodes.length)
                    .mapNotNull { style.childNodes.item(it) }
                    .filter { it.nodeName == "item" }
                    .map { it.attributes.getNamedItem("name").nodeValue }
                    .toSet()
            for (attr in tfAttrs) {
                assertTrue("Style $name must assign $attr", assigned.contains(attr))
            }
        }
    }

    @Test
    fun activitiesApplyStoredThemeBeforeSuperOnCreate() {
        for (relative in listOf(
            "app/src/main/java/com/teleflip/app/MainActivity.kt",
            "app/src/main/java/com/teleflip/app/browser/BrowserActivity.kt",
        )) {
            val source = repoFile(relative).readText()
            val onCreateAt = source.indexOf("override fun onCreate")
            assertTrue("$relative must define onCreate", onCreateAt >= 0)
            val body = source.substring(onCreateAt)
            val applyAt = body.indexOf("ThemeApplier.applyTheme(this)")
            val superAt = body.indexOf("super.onCreate(savedInstanceState)")
            assertTrue("$relative must call ThemeApplier.applyTheme", applyAt >= 0)
            assertTrue("$relative must call super.onCreate", superAt >= 0)
            assertTrue(
                "$relative must apply the theme BEFORE super.onCreate()",
                applyAt < superAt,
            )
        }
    }

    @Test
    fun duplicateButtonsRemovedAndPrivacyRowsStandardized() {
        val hubDoc = parseXml(repoFile("app/src/main/res/layout/view_settings.xml"))
        val privacyDoc = parseXml(repoFile("app/src/main/res/layout/view_settings_cat_privacy.xml"))

        assertEquals(
            "btn_edit_profile must be removed from view_settings.xml",
            null,
            findNodeById(hubDoc, "@+id/btn_edit_profile"),
        )
        assertEquals(
            "btn_back_to_chats must be removed from view_settings.xml",
            null,
            findNodeById(hubDoc, "@+id/btn_back_to_chats"),
        )

        val privacyButtons =
            listOf(
                "@+id/btn_telegram_privacy",
                "@+id/btn_archive_mute_non_contacts",
                "@+id/btn_keep_unmuted_archived",
                "@+id/btn_keep_folder_chats_archived",
                "@+id/btn_default_auto_delete",
                "@+id/btn_account_ttl",
                "@+id/btn_two_step",
            )
        for (id in privacyButtons) {
            val node = findNodeById(privacyDoc, id)
            assertNotNull("$id should exist in view_settings_cat_privacy.xml", node)
            assertEquals(
                "$id must use 13sp textSize",
                "13sp",
                node?.attributes?.getNamedItemNS(androidNs, "textSize")?.nodeValue,
            )
            assertEquals(
                "$id must use wrap_content height",
                "wrap_content",
                node?.attributes?.getNamedItemNS(androidNs, "layout_height")?.nodeValue,
            )
            assertEquals(
                "$id must use Widget.TeleFlip.Button.Action42 style",
                "@style/Widget.TeleFlip.Button.Action42",
                node?.attributes?.getNamedItem("style")?.nodeValue,
            )
            val label = node?.attributes?.getNamedItemNS(androidNs, "text")?.nodeValue.orEmpty()
            assertTrue("$id must have a leading icon prefix (actual: $label)", label.isNotEmpty() && !label[0].isLetterOrDigit())
        }
    }

    @Test
    fun everyThemeStyleDefinesDialogThemeAndBannerAttributes() {
        val themesFile = repoFile("app/src/main/res/values/themes.xml")
        val themesDoc = parseXml(themesFile)
        val styles = themesDoc.getElementsByTagName("style")
        val checkedStyles = mutableSetOf<String>()
        for (i in 0 until styles.length) {
            val style = styles.item(i)
            val name = style.attributes.getNamedItem("name").nodeValue
            if (!name.startsWith("Theme.TeleFlip")) continue
            checkedStyles.add(name)
            val items =
                (0 until style.childNodes.length)
                    .mapNotNull { style.childNodes.item(it) }
                    .filter { it.nodeName == "item" }
                    .associate {
                        it.attributes.getNamedItem("name").nodeValue to it.textContent.trim()
                    }
            assertEquals(
                "Style $name must point android:dialogTheme at itself",
                "@style/$name",
                items["android:dialogTheme"],
            )
            assertTrue(
                "Style $name must define tfRecordBannerBg",
                !items["tfRecordBannerBg"].isNullOrBlank(),
            )
            assertTrue(
                "Style $name must define tfSlowModeBannerBg",
                !items["tfSlowModeBannerBg"].isNullOrBlank(),
            )
        }
        assertTrue("Theme.TeleFlip must be checked", checkedStyles.contains("Theme.TeleFlip"))
        for (palette in ThemePalettes.ALL) {
            assertTrue(
                "Style for ${palette.id} must be checked",
                checkedStyles.contains(ThemePalettes.styleNameFor(palette.id)),
            )
        }
    }

    @Test
    fun baseDialogInheritsHostThemeInsteadOfForcingDarkTheme() {
        val source = repoFile("app/src/main/java/com/teleflip/app/ui/BaseDialog.kt").readText()
        assertFalse(
            "BaseDialog must not hardcode R.style.Theme_TeleFlip",
            source.contains("R.style.Theme_TeleFlip"),
        )
        assertTrue(
            "BaseDialog must default themeResId to 0 so dialogs inherit host Activity theme",
            source.contains("themeResId: Int = 0"),
        )
    }

    @Test
    fun uiKotlinFilesAvoidStaticRColorLookups() {
        val uiDir = repoFile("app/src/main/java/com/teleflip/app/ui/BaseDialog.kt").parentFile
        assertNotNull("ui directory should exist", uiDir)
        val offenders =
            uiDir!!
                .listFiles { file -> file.isFile && file.extension == "kt" }
                .orEmpty()
                .sortedBy { it.name }
                .filter { file -> file.readText().contains("R.color.") }
                .map { it.name }
        assertEquals(
            "ui/ Kotlin files must resolve semantic ?attr/tf* colors via ThemeApplier.resolveColor instead of static R.color",
            emptyList<String>(),
            offenders,
        )
    }

    @Test
    fun conversationBannersAndExportDialogUseSemanticThemeAttributes() {
        val conversationDoc = parseXml(repoFile("app/src/main/res/layout/view_chat_conversation.xml"))
        val recordBanner = findNodeById(conversationDoc, "@+id/layout_voice_recording")
        val recordTimer = findNodeById(conversationDoc, "@+id/tv_record_timer")
        val slowModeBanner = findNodeById(conversationDoc, "@+id/layout_slow_mode_banner")
        assertNotNull(recordBanner)
        assertNotNull(recordTimer)
        assertNotNull(slowModeBanner)
        assertEquals(
            "?attr/tfRecordBannerBg",
            recordBanner?.attributes?.getNamedItemNS(androidNs, "background")?.nodeValue,
        )
        assertEquals(
            "?attr/tfTextError",
            recordTimer?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
        assertEquals(
            "?attr/tfSlowModeBannerBg",
            slowModeBanner?.attributes?.getNamedItemNS(androidNs, "background")?.nodeValue,
        )

        val exportXml = repoFile("app/src/main/res/layout/dialog_export_progress.xml").readText()
        assertFalse(
            "dialog_export_progress.xml must not hardcode hex colors",
            Regex("android:(background|textColor)=\"#[0-9A-Fa-f]{6,8}\"").containsMatchIn(exportXml),
        )
        val exportDoc = parseXml(repoFile("app/src/main/res/layout/dialog_export_progress.xml"))
        assertEquals(
            "?attr/tfSurface",
            exportDoc.documentElement.getAttributeNS(androidNs, "background"),
        )
        assertEquals(
            "?attr/tfTextAccent",
            findNodeById(exportDoc, "@+id/tv_export_title")?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
        assertEquals(
            "?attr/tfTextPrimary",
            findNodeById(exportDoc, "@+id/tv_export_chat_name")?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
        assertEquals(
            "?attr/tfTextHint",
            findNodeById(exportDoc, "@+id/tv_export_status")?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
        assertEquals(
            "?attr/tfTextPrimary",
            findNodeById(exportDoc, "@+id/btn_cancel_export")?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
    }
}
