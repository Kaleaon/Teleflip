// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Regression tests for Android 11+ (API 30+) package visibility declarations in
 * `app/src/main/AndroidManifest.xml`.
 *
 * Robolectric's `ShadowPackageManager.addResolveInfoForIntent` does not enforce
 * manifest `<queries>` filtering, so this XML test guards the required outbound
 * intent declarations directly and verifies `QUERY_ALL_PACKAGES` is not added.
 */
class ManifestQueriesTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    private data class QueryIntent(
        val action: String?,
        val categories: Set<String>,
        val scheme: String?,
        val mimeType: String?,
    )

    private fun parseManifest(): Document {
        val manifestFile =
            listOf(
                File("src/main/AndroidManifest.xml"),
                File("app/src/main/AndroidManifest.xml"),
                File("../app/src/main/AndroidManifest.xml"),
            ).first { it.exists() }
        return DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(manifestFile)
    }

    private fun directChildElements(
        parent: Element,
        tagName: String,
    ): List<Element> {
        val result = mutableListOf<Element>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && node.tagName == tagName) {
                result.add(node)
            }
        }
        return result
    }

    private fun parseQueryIntents(doc: Document): List<QueryIntent> {
        val queriesNodes = directChildElements(doc.documentElement, "queries")
        assertTrue("Manifest must declare a <queries> element under <manifest>", queriesNodes.isNotEmpty())
        return queriesNodes.flatMap { queries ->
            directChildElements(queries, "intent").map { intentElement ->
                val action =
                    directChildElements(intentElement, "action")
                        .firstOrNull()
                        ?.getAttributeNS(androidNs, "name")
                        ?.ifEmpty { null }
                val categories =
                    directChildElements(intentElement, "category")
                        .mapNotNull { it.getAttributeNS(androidNs, "name").ifEmpty { null } }
                        .toSet()
                val dataElement = directChildElements(intentElement, "data").firstOrNull()
                val scheme = dataElement?.getAttributeNS(androidNs, "scheme")?.ifEmpty { null }
                val mimeType = dataElement?.getAttributeNS(androidNs, "mimeType")?.ifEmpty { null }
                QueryIntent(
                    action = action,
                    categories = categories,
                    scheme = scheme,
                    mimeType = mimeType,
                )
            }
        }
    }

    @Test
    fun testManifestDeclaresRequiredScopedQueries() {
        val intents = parseQueryIntents(parseManifest())
        val requiredIntents =
            listOf(
                QueryIntent(
                    action = "android.intent.action.VIEW",
                    categories = setOf("android.intent.category.BROWSABLE"),
                    scheme = "https",
                    mimeType = null,
                ),
                QueryIntent(
                    action = "android.intent.action.VIEW",
                    categories = setOf("android.intent.category.BROWSABLE"),
                    scheme = "http",
                    mimeType = null,
                ),
                QueryIntent(
                    action = "android.intent.action.SENDTO",
                    categories = emptySet(),
                    scheme = "mailto",
                    mimeType = null,
                ),
                QueryIntent(
                    action = "android.intent.action.SEND",
                    categories = emptySet(),
                    scheme = null,
                    mimeType = "message/rfc822",
                ),
                QueryIntent(
                    action = "android.intent.action.VIEW",
                    categories = emptySet(),
                    scheme = "geo",
                    mimeType = null,
                ),
                QueryIntent(
                    action = "android.intent.action.VIEW",
                    categories = emptySet(),
                    scheme = "market",
                    mimeType = null,
                ),
                QueryIntent(
                    action = "android.intent.action.VIEW",
                    categories = emptySet(),
                    scheme = "tel",
                    mimeType = null,
                ),
                QueryIntent(
                    action = "android.intent.action.VIEW",
                    categories = emptySet(),
                    scheme = "sms",
                    mimeType = null,
                ),
            )

        for (expected in requiredIntents) {
            assertTrue(
                "Manifest <queries> must declare $expected",
                intents.contains(expected),
            )
        }
    }

    @Test
    fun testManifestDoesNotRequestQueryAllPackages() {
        val doc = parseManifest()
        val permissions =
            directChildElements(doc.documentElement, "uses-permission")
                .map { it.getAttributeNS(androidNs, "name") }
        assertFalse(
            "Manifest must not declare android.permission.QUERY_ALL_PACKAGES",
            permissions.contains("android.permission.QUERY_ALL_PACKAGES"),
        )
    }
}
