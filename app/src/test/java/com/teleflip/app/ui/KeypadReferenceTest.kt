// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * In-app keypad reference (standards gap list A11Y-02, Dec 4 2026):
 * the keypad map must be reachable from the phone, not only from
 * README.md. These tests pin the pure reference data to the README
 * table cell by cell (so the dialog can never drift from the
 * documented map), check the plain-text rendering, and check the
 * Settings button + dialog layout are keypad-operable. Plain
 * JUnit — no Robolectric — so it runs in the off-Gradle pure suite.
 */
class KeypadReferenceTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    /** Resolve a repo-relative file from the usual runner directories. */
    private fun repoFile(relative: String): File {
        // Candidates, in order: run from the repo root (targeted run),
        // run from the Gradle module dir (CI: unit tests run with the
        // working directory set to app/, so the repo root is one up),
        // run from the teleflip-webview-mcp root (pure suite), then the
        // shared worktree fallback. The robo4151 candidate sits ahead of
        // chatphoto: the pure suite compiles this test from the robo4151
        // tree (Dec 5 re-point), and resolving README/layouts from the
        // stale chatphoto tree (e4fea12) let the Dec 5 zoom README edit
        // pass locally while CI failed on 94670e1f.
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

    private fun parseXml(file: File): org.w3c.dom.Document =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file)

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

    /** README table cell, stripped of markdown (`*` bold, `\` escape, backticks). */
    private fun normalizeCell(raw: String): String =
        raw
            .replace("`", "")
            .replace("*", "")
            .replace("\\", "")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    /** The README keypad table: key -> the six context cells, in table order. */
    private fun readmeTable(): Map<String, List<String>> {
        val lines = repoFile("README.md").readLines()
        val header = lines.firstOrNull { it.trimStart().startsWith("| Key |") }
        assertNotNull("README.md must carry the keypad table header", header)
        val headerCells =
            header!!
                .split("|")
                .drop(1)
                .dropLast(1)
                .map { normalizeCell(it) }
        assertEquals(
            "README keypad header must name the six contexts",
            listOf("Key", "In Chat List", "In Conversation", "In Media Viewer", "In Text Field", "In Browser", "In Pictures"),
            headerCells,
        )
        val rows = LinkedHashMap<String, List<String>>()
        for (line in lines) {
            if (!line.trimStart().startsWith("| **")) continue
            val cells =
                line
                    .split("|")
                    .drop(1)
                    .dropLast(1)
                    .map { normalizeCell(it) }
            assertEquals("README keypad row must have 7 cells: $line", 7, cells.size)
            rows[cells[0]] = cells.drop(1)
        }
        assertEquals("README keypad table must list ten keys", 10, rows.size)
        return rows
    }

    @Test
    fun sixContextsInReadmeOrder() {
        assertEquals(
            listOf(
                "In Chat List",
                "In Conversation",
                "In Media Viewer",
                "In Text Field",
                "In Browser",
                "In Pictures",
            ),
            KeypadReference.SECTIONS.map { it.context },
        )
    }

    @Test
    fun everySectionListsAllTenKeysInOrder() {
        for (section in KeypadReference.SECTIONS) {
            assertEquals(
                "Section ${section.context} must list all ten keys",
                KeypadReference.KEYS,
                section.rows.map { it.key },
            )
        }
    }

    @Test
    fun noEmptyActions() {
        for (section in KeypadReference.SECTIONS) {
            for (row in section.rows) {
                val action = row.action
                assertTrue(
                    "Action for ${row.key} in ${section.context} must not be blank",
                    action == null || action.isNotBlank(),
                )
            }
        }
    }

    @Test
    fun formatAsTextRendersEverySectionAndRow() {
        val text = KeypadReference.formatAsText()
        assertTrue("Rendered text must not contain null", !text.contains("null"))
        for (section in KeypadReference.SECTIONS) {
            assertTrue(
                "Rendered text must carry the ${section.context} header",
                text.contains(section.context.uppercase()),
            )
            for (row in section.rows) {
                val action = row.action
                if (action == null) continue
                assertTrue(
                    "Rendered text must carry ${row.key} in ${section.context}",
                    text.contains(row.key),
                )
                assertTrue(
                    "Rendered text must carry the action for ${row.key} in ${section.context}",
                    text.contains(action),
                )
            }
        }
        for (line in text.lines()) {
            assertTrue("No rendered line may end on a dangling separator: $line", !line.endsWith("— "))
        }
    }

    @Test
    fun referenceMatchesReadmeTableCellByCell() {
        val table = readmeTable()
        for ((sectionIndex, section) in KeypadReference.SECTIONS.withIndex()) {
            for (row in section.rows) {
                val cells = table[normalizeCell(row.key)]
                assertNotNull("README table must list key ${row.key}", cells)
                val expected = cells!![sectionIndex]
                val action = row.action
                if (action == null) {
                    assertEquals(
                        "README cell for ${row.key} in ${section.context} must be the empty marker",
                        "—",
                        expected,
                    )
                } else {
                    assertEquals(
                        "Action for ${row.key} in ${section.context} must match the README table",
                        normalizeCell(action),
                        expected,
                    )
                }
            }
        }
    }

    @Test
    fun settingsButtonIsKeypadOperable() {
        val file = repoFile("app/src/main/res/layout/view_settings.xml")
        val doc = parseXml(file)
        val node = findNodeById(doc, "@+id/btn_keypad")
        assertNotNull("btn_keypad should exist in view_settings.xml", node)
        assertEquals("btn_keypad must be a Button", "Button", node?.nodeName)
        assertEquals(
            "btn_keypad must be focusable for D-pad navigation",
            "true",
            node?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue,
        )
        assertEquals(
            "btn_keypad must use the item selector like the other Settings controls",
            "@drawable/bg_item_selector",
            node?.attributes?.getNamedItemNS(androidNs, "background")?.nodeValue,
        )
        assertEquals(
            "btn_keypad text must follow the theme attribute",
            "?attr/tfTextPrimary",
            node?.attributes?.getNamedItemNS(androidNs, "textColor")?.nodeValue,
        )
        val text = node?.attributes?.getNamedItemNS(androidNs, "text")?.nodeValue ?: ""
        assertTrue("btn_keypad label must name the keypad (\"⌨️ Keypad\")", text.startsWith("⌨️ Keypad"))
    }

    @Test
    fun dialogLayoutIsScrollableAndClosable() {
        val file = repoFile("app/src/main/res/layout/dialog_keypad_reference.xml")
        val doc = parseXml(file)
        val scroll = findNodeById(doc, "@+id/scroll_keypad_ref")
        assertNotNull("dialog_keypad_reference.xml must have the ScrollView", scroll)
        assertEquals("scroll_keypad_ref must be a ScrollView", "ScrollView", scroll?.nodeName)
        assertEquals(
            "scroll_keypad_ref must be focusable so D-pad scrolls the reference",
            "true",
            scroll?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue,
        )
        val text = findNodeById(doc, "@+id/tv_keypad_ref")
        assertNotNull("dialog_keypad_reference.xml must have the reference TextView", text)
        assertEquals("tv_keypad_ref must be a TextView", "TextView", text?.nodeName)
        val close = findNodeById(doc, "@+id/btn_close_keypad")
        assertNotNull("dialog_keypad_reference.xml must have the Close button", close)
        assertEquals("btn_close_keypad must be a Button", "Button", close?.nodeName)
        assertEquals(
            "btn_close_keypad must be focusable for D-pad navigation",
            "true",
            close?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue,
        )
    }

    @Test
    fun dialogLayoutUsesAdaptiveWeightedScrollViewForSmallScreens() {
        val file = repoFile("app/src/main/res/layout/dialog_keypad_reference.xml")
        val doc = parseXml(file)
        val root = doc.documentElement
        assertEquals(
            "dialog_keypad_reference.xml root must use match_parent height",
            "match_parent",
            root.getAttributeNS(androidNs, "layout_height"),
        )
        val scroll = findNodeById(doc, "@+id/scroll_keypad_ref")
        assertNotNull("dialog_keypad_reference.xml must have the ScrollView", scroll)
        assertEquals(
            "scroll_keypad_ref must use 0dp height with weight for adaptive sizing",
            "0dp",
            scroll?.attributes?.getNamedItemNS(androidNs, "layout_height")?.nodeValue,
        )
        assertEquals(
            "scroll_keypad_ref must have layout_weight=1",
            "1",
            scroll?.attributes?.getNamedItemNS(androidNs, "layout_weight")?.nodeValue,
        )
        assertEquals(
            "scroll_keypad_ref must set fillViewport=true",
            "true",
            scroll?.attributes?.getNamedItemNS(androidNs, "fillViewport")?.nodeValue,
        )
        assertEquals(
            "scroll_keypad_ref must set descendantFocusability=blocksDescendants",
            "blocksDescendants",
            scroll?.attributes?.getNamedItemNS(androidNs, "descendantFocusability")?.nodeValue,
        )
    }

    @Test
    fun settingsRenderOpensReferenceFromSettings() {
        // CODE-01 slice 68 moved the settings render (and this wiring)
        // out of MainActivity into ui/SettingsRenderFlow.
        val source = repoFile("app/src/main/java/com/teleflip/app/ui/SettingsRenderFlow.kt").readText()
        assertTrue(
            "SettingsRenderFlow must wire the Settings keypad button",
            source.contains("R.id.btn_keypad"),
        )
        assertTrue(
            "SettingsRenderFlow must open the keypad reference dialog",
            source.contains("KeypadReferenceDialog(activity).show()"),
        )
    }
}
