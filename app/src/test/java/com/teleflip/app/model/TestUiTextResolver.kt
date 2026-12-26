package com.teleflip.app.model

import com.teleflip.app.R
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-JVM resolver for [UiText] used by fast JUnit unit tests without Robolectric.
 * Loads actual `<string>` and `<plurals>` entries from `src/main/res/values/strings*.xml`
 * and maps `R.string.*` / `R.plurals.*` integer IDs via reflection.
 */
object TestUiTextResolver {
    private val stringIdToName: Map<Int, String> by lazy { loadIdMap(R.string::class.java) }
    private val pluralIdToName: Map<Int, String> by lazy { loadIdMap(R.plurals::class.java) }

    private val stringValues: Map<String, String> by lazy { loadResources().first }
    private val pluralValues: Map<String, Map<String, String>> by lazy { loadResources().second }

    fun resolve(text: UiText): String =
        when (text) {
            is UiText.Dynamic -> text.value
            is UiText.StringResource -> {
                val name =
                    stringIdToName[text.resId]
                        ?: error("Unknown R.string id: ${text.resId}")
                val raw =
                    stringValues[name]
                        ?: error("Missing <string name=\"$name\"> in res/values/strings*.xml")
                formatIfNeeded(raw, text.args)
            }
            is UiText.PluralResource -> {
                val name =
                    pluralIdToName[text.resId]
                        ?: error("Unknown R.plurals id: ${text.resId}")
                val items =
                    pluralValues[name]
                        ?: error("Missing <plurals name=\"$name\"> in res/values/strings*.xml")
                val quantityKey = if (text.quantity == 1) "one" else "other"
                val raw =
                    items[quantityKey]
                        ?: items["other"]
                        ?: error("Missing quantity '$quantityKey' for <plurals name=\"$name\">")
                formatIfNeeded(raw, text.args)
            }
            is UiText.Joined -> {
                val sep = resolve(text.separator)
                text.parts.joinToString(sep) { resolve(it) }
            }
            is UiText.StripPrefix -> resolve(text.inner).removePrefix(text.prefix)
        }

    private fun formatIfNeeded(
        template: String,
        args: List<Any>,
    ): String {
        if (args.isEmpty()) return template
        val resolved =
            Array<Any>(args.size) { index ->
                val item = args[index]
                if (item is UiText) resolve(item) else item
            }
        return String.format(Locale.US, template, *resolved)
    }

    private fun loadIdMap(clazz: Class<*>): Map<Int, String> =
        buildMap {
            for (field in clazz.fields) {
                if (field.type == Int::class.javaPrimitiveType) {
                    put(field.getInt(null), field.name)
                }
            }
        }

    private fun findValuesDir(): File {
        val candidates =
            listOf(
                File("src/main/res/values"),
                File("app/src/main/res/values"),
            )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate res/values directory from ${File(".").absolutePath}")
    }

    private fun loadResources(): Pair<Map<String, String>, Map<String, Map<String, String>>> {
        val strings = mutableMapOf<String, String>()
        val plurals = mutableMapOf<String, MutableMap<String, String>>()
        val valuesDir = findValuesDir()
        val files =
            valuesDir.listFiles { file ->
                file.isFile && file.name.startsWith("strings") && file.name.endsWith(".xml")
            }?.sortedBy { it.name }.orEmpty()
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        for (file in files) {
            parseResourceFile(builder.parse(file).documentElement, strings, plurals)
        }
        return strings to plurals
    }

    private fun parseResourceFile(
        root: Element,
        strings: MutableMap<String, String>,
        plurals: MutableMap<String, MutableMap<String, String>>,
    ) {
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            val name = node.getAttribute("name")
            if (name.isEmpty()) continue
            when (node.tagName) {
                "string" -> strings[name] = decodeAndroidXmlString(node.textContent)
                "plurals" -> parsePluralsElement(node, plurals.getOrPut(name) { mutableMapOf() })
            }
        }
    }

    private fun parsePluralsElement(
        node: Element,
        target: MutableMap<String, String>,
    ) {
        val items = node.getElementsByTagName("item")
        for (j in 0 until items.length) {
            val item = items.item(j) as? Element ?: continue
            val qty = item.getAttribute("quantity")
            if (qty.isNotEmpty()) {
                target[qty] = decodeAndroidXmlString(item.textContent)
            }
        }
    }

    private fun decodeAndroidXmlString(raw: String): String {
        val trimmed = raw.trim()
        val unquoted =
            if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                trimmed.substring(1, trimmed.length - 1)
            } else {
                trimmed
            }
        val sb = StringBuilder(unquoted.length)
        var i = 0
        while (i < unquoted.length) {
            val ch = unquoted[i]
            if (ch == '\\' && i + 1 < unquoted.length) {
                i += decodeEscape(unquoted, i + 1, sb)
            } else {
                sb.append(ch)
                i += 1
            }
        }
        return sb.toString()
    }

    private fun decodeEscape(
        text: String,
        nextIndex: Int,
        sb: StringBuilder,
    ): Int {
        val next = text[nextIndex]
        if (next == 'u' && nextIndex + 4 < text.length) {
            sb.append(text.substring(nextIndex + 1, nextIndex + 5).toInt(16).toChar())
            return 6
        }
        sb.append(SIMPLE_ESCAPES[next] ?: next)
        return 2
    }

    private val SIMPLE_ESCAPES =
        mapOf(
            'n' to '\n',
            't' to '\t',
            '\'' to '\'',
            '"' to '"',
            '\\' to '\\',
            '@' to '@',
            '?' to '?',
        )
}

fun UiText.resolveForTest(): String = TestUiTextResolver.resolve(this)

@JvmName("resolveNullableForTest")
fun UiText?.resolveForTest(): String? = this?.let { TestUiTextResolver.resolve(it) }
