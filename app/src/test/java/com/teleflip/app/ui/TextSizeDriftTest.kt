// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Small text sizes (standards gap list A11Y-03, Dec 2 2026):
 * primary text must be >= 14sp, secondary metadata >= 12sp,
 * nothing below 12sp anywhere. The 480x800 flip-phone screen is
 * read at arm's length, so sub-12sp text is a legibility bug.
 *
 * The drift test pins what has been fixed so far: step 1 covers
 * the message + chat-list surfaces below, step 2 the media viewer
 * (its scroll-row buttons pinned at 14sp; the weighted control bar
 * is the recorded 13sp exception — see [primaryMinimums]).
 * Steps 3-4 extend [coveredFiles] with the dialog layouts as they
 * land; step 5 (close-out) covers every layout file. A file not
 * yet in the set is not asserted — it is not silently passing, it
 * is simply not yet fixed. Plain JUnit — no Robolectric — so it
 * runs in the off-Gradle pure suite.
 */
class TextSizeDriftTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val minMetadataSp = 12
    private val minPrimarySp = 14

    /** Layouts whose sub-14sp lines steps 1-2 fixed (spec §2a, §2b). */
    private val coveredFiles =
        listOf(
            "app/src/main/res/layout/view_message_item.xml",
            "app/src/main/res/layout/view_chat_item.xml",
            "app/src/main/res/layout/view_chat_list.xml",
            "app/src/main/res/layout/view_chat_conversation.xml",
            "app/src/main/res/layout/view_search_message_item.xml",
            "app/src/main/res/layout/dialog_media_viewer.xml",
        )

    /**
     * Primary-role ids pinned at >= 14sp. Step 1 fixed exactly one:
     * btn_send (the Send button label). tv_message_text was already
     * 14sp and is pinned so it cannot regress. Step 2 pins the six
     * viewer scroll-row buttons (HorizontalScrollView, no clip risk).
     *
     * Deliberately NOT pinned here: the eight weighted control-bar
     * buttons (btn_viewer_*) sit at the spec's recorded 13sp fallback
     * for that bar only — at the repo-modeled 320dp SC3218 width the
     * 8-way split gives 34dp cells and "ZOOM +" needs ~51dp at 13sp
     * (~55dp at 14sp, AppCompat all-caps), so 14sp would clip. The
     * below-12sp test still covers them; the 13sp exception stands
     * until the bar gets a layout change (two rows of four) or the
     * handset check proves the density is mdpi after all.
     */
    private val primaryMinimums =
        mapOf(
            "app/src/main/res/layout/view_chat_conversation.xml" to
                listOf("@+id/btn_send" to minPrimarySp),
            "app/src/main/res/layout/view_message_item.xml" to
                listOf("@+id/tv_message_text" to minPrimarySp),
            "app/src/main/res/layout/dialog_media_viewer.xml" to
                listOf(
                    "@+id/btn_zoom_in" to minPrimarySp,
                    "@+id/btn_zoom_out" to minPrimarySp,
                    "@+id/btn_pan_left" to minPrimarySp,
                    "@+id/btn_pan_right" to minPrimarySp,
                    "@+id/btn_reset" to minPrimarySp,
                    "@+id/btn_save" to minPrimarySp,
                ),
        )

    /** Resolve a repo-relative file from the usual runner directories. */
    private fun repoFile(relative: String): File {
        // Same candidates as KeypadReferenceTest: run from the repo
        // root (targeted run), from the Gradle module dir (CI), or
        // from the teleflip-webview-mcp root (pure suite, where the
        // robo4151 tree is the fresh main).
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

    private fun textSizeSp(
        node: org.w3c.dom.Node,
        where: String,
    ): Int {
        val raw =
            node.attributes?.getNamedItemNS(androidNs, "textSize")?.nodeValue
                ?: throw AssertionError("$where must declare android:textSize")
        assertTrue("$where textSize must use sp (not dp): $raw", raw.endsWith("sp"))
        return raw.removeSuffix("sp").toInt()
    }

    @Test
    fun noTextSizeBelow12spInCoveredFiles() {
        for (relative in coveredFiles) {
            val file = repoFile(relative)
            val doc = parseXml(file)
            val all = doc.getElementsByTagName("*")
            for (i in 0 until all.length) {
                val element = all.item(i) as org.w3c.dom.Element
                val raw = element.getAttributeNS(androidNs, "textSize")
                if (raw.isEmpty()) continue
                val id = element.getAttributeNS(androidNs, "id").ifEmpty { element.nodeName }
                assertTrue(
                    "$relative $id textSize must use sp: $raw",
                    raw.endsWith("sp"),
                )
                val size = raw.removeSuffix("sp").toInt()
                assertTrue(
                    "$relative $id is ${size}sp, below the ${minMetadataSp}sp floor",
                    size >= minMetadataSp,
                )
            }
        }
    }

    @Test
    fun primaryTextAtLeast14sp() {
        for ((relative, ids) in primaryMinimums) {
            val file = repoFile(relative)
            val doc = parseXml(file)
            for ((id, minimum) in ids) {
                val node =
                    findNodeById(doc, id)
                        ?: throw AssertionError("$relative must contain $id")
                val size = textSizeSp(node, "$relative $id")
                assertTrue(
                    "$relative $id is ${size}sp, below the ${minimum}sp primary floor",
                    size >= minimum,
                )
            }
        }
    }
}
