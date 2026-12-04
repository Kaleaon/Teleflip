// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

/*
 * Self-update check core (1.0.7, Phase 1.0.7 spec §2/§4).
 *
 * Pure Kotlin: no Android imports, so this file is plain-JUnit testable
 * off-Gradle. It owns the update.json model, its parse, and the
 * versionCode comparison the updater uses to decide whether an update
 * exists. Download, SHA-256 file verification and install live elsewhere
 * (UpdateVerifier for the hash; UpdateManager/UpdateDownloader for the
 * Android parts, in later steps).
 *
 * update.json lives on main and looks like:
 *   {"versionCode": 8, "versionName": "1.0.7",
 *    "apkUrl": "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
 *    "sha256": "<64 hex chars>", "sizeBytes": 41950168}
 * `sizeBytes` is optional. Unknown fields are ignored so the file can
 * grow a note or a changelog later without breaking old clients.
 *
 * Trust rule (spec §2): an apkUrl is only ever honoured when it is HTTPS
 * on one of three hosts — github.com (the releases/download URL in
 * update.json), release-assets.githubusercontent.com (where that URL
 * 302-redirects for the real asset), or objects.githubusercontent.com
 * (the API asset route). Anything else is a malformed update, never a
 * download source.
 */

/** One parsed update.json document. `sizeBytes` is null when unstated. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long?,
)

/** Thrown when update.json is missing, malformed, or untrustworthy. Never shown raw. */
class UpdateCheckException(
    message: String,
) : Exception(message)

object UpdateCheck {
    /** Where the app fetches update.json from. HTTPS only, main branch. */
    const val UPDATE_JSON_URL =
        "https://raw.githubusercontent.com/Kaleaon/Teleflip/main/update.json"

    /** The only hosts an update APK may ever be downloaded from. */
    private val ALLOWED_APK_HOSTS =
        setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

    /** True when the published version is newer than the installed one. */
    fun isUpdateAvailable(
        update: UpdateInfo,
        currentVersionCode: Int,
    ): Boolean = update.versionCode > currentVersionCode

    /**
     * Parses and validates an update.json document.
     *
     * Throws [UpdateCheckException] on malformed JSON, a non-object top
     * level, a missing or wrongly typed field, a non-positive versionCode,
     * a blank versionName, a non-HTTPS or off-host apkUrl, or a sha256
     * that is not 64 hex characters.
     */
    fun parseUpdateJson(json: String): UpdateInfo {
        val value = UpdateJsonParser(json).parse()
        val entries =
            (value as? JsonValue.JsonObject)
                ?: throw UpdateCheckException("update.json must be a JSON object")
        val versionCode =
            entries.intField("versionCode")
                ?: throw UpdateCheckException("update.json is missing versionCode")
        if (versionCode <= 0) {
            throw UpdateCheckException("update.json versionCode must be positive")
        }
        val versionName =
            entries.stringField("versionName")
                ?: throw UpdateCheckException("update.json is missing versionName")
        if (versionName.isBlank()) {
            throw UpdateCheckException("update.json versionName must not be blank")
        }
        val apkUrl =
            entries.stringField("apkUrl")
                ?: throw UpdateCheckException("update.json is missing apkUrl")
        if (!isAllowedApkUrl(apkUrl)) {
            throw UpdateCheckException("update.json apkUrl is not a trusted download host")
        }
        val sha256 =
            entries.stringField("sha256")
                ?: throw UpdateCheckException("update.json is missing sha256")
        if (!UpdateVerifier.isValidSha256Hex(sha256)) {
            throw UpdateCheckException("update.json sha256 must be 64 hex characters")
        }
        val sizeBytes = entries.longField("sizeBytes")
        if (sizeBytes != null && sizeBytes < 0) {
            throw UpdateCheckException("update.json sizeBytes must not be negative")
        }
        return UpdateInfo(
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = apkUrl,
            sha256 = sha256,
            sizeBytes = sizeBytes,
        )
    }

    /** HTTPS on github.com, release-assets.githubusercontent.com or objects.githubusercontent.com. */
    fun isAllowedApkUrl(url: String): Boolean {
        val rest = url.removePrefix("https://")
        if (rest == url) return false
        val host = rest.substringBefore('/').substringBefore(':').lowercase()
        return host in ALLOWED_APK_HOSTS
    }

    private fun JsonValue.JsonObject.stringField(name: String): String? {
        val value = entries[name] ?: return null
        return (value as? JsonValue.JsonString)?.value
            ?: throw UpdateCheckException("update.json field '$name' must be a string")
    }

    private fun JsonValue.JsonObject.intField(name: String): Int? {
        val value = entries[name] ?: return null
        val raw =
            (value as? JsonValue.JsonNumber)?.raw
                ?: throw UpdateCheckException("update.json field '$name' must be a number")
        return raw.toIntOrNull()
            ?: throw UpdateCheckException("update.json field '$name' must be an integer")
    }

    private fun JsonValue.JsonObject.longField(name: String): Long? {
        val value = entries[name] ?: return null
        val raw =
            (value as? JsonValue.JsonNumber)?.raw
                ?: throw UpdateCheckException("update.json field '$name' must be a number")
        return raw.toLongOrNull()
            ?: throw UpdateCheckException("update.json field '$name' must be an integer")
    }
}

/** The smallest JSON value model the update check needs. */
sealed interface JsonValue {
    data class JsonObject(
        val entries: Map<String, JsonValue>,
    ) : JsonValue

    data class JsonArray(
        val items: List<JsonValue>,
    ) : JsonValue

    data class JsonString(
        val value: String,
    ) : JsonValue

    data class JsonNumber(
        val raw: String,
    ) : JsonValue

    data class JsonBoolean(
        val value: Boolean,
    ) : JsonValue

    data object JsonNull : JsonValue
}

/**
 * Recursive-descent JSON parser for the small document this check reads.
 * Same shape as the MCP layer's parser (McpJsonRpc.kt): hand-rolled on
 * purpose — the app has no JSON library on the plain-JUnit classpath —
 * depth-capped so a hostile document cannot blow the stack.
 */
private const val MAX_JSON_DEPTH = 64

private class UpdateJsonParser(
    private val text: String,
) {
    private var pos = 0

    fun parse(): JsonValue {
        skipWhitespace()
        val value = parseValue(depth = 0)
        skipWhitespace()
        if (pos != text.length) throw UpdateCheckException("Unexpected data after JSON value")
        return value
    }

    private fun parseValue(depth: Int): JsonValue {
        if (depth > MAX_JSON_DEPTH) {
            throw UpdateCheckException("JSON is nested too deep")
        }
        if (pos >= text.length) throw UpdateCheckException("Unexpected end of JSON")
        return when (val ch = text[pos]) {
            '{' -> parseObject(depth)
            '[' -> parseArray(depth)
            '"' -> JsonValue.JsonString(parseString())
            't' -> parseLiteral("true", JsonValue.JsonBoolean(true))
            'f' -> parseLiteral("false", JsonValue.JsonBoolean(false))
            'n' -> parseLiteral("null", JsonValue.JsonNull)
            '-', in '0'..'9' -> parseNumber()
            else -> throw UpdateCheckException("Unexpected character '$ch' in JSON")
        }
    }

    private fun parseObject(depth: Int): JsonValue.JsonObject {
        pos++
        val entries = linkedMapOf<String, JsonValue>()
        skipWhitespace()
        if (pos < text.length && text[pos] == '}') {
            pos++
            return JsonValue.JsonObject(entries)
        }
        while (true) {
            skipWhitespace()
            if (pos >= text.length || text[pos] != '"') {
                throw UpdateCheckException("Expected a string key in JSON object")
            }
            val key = parseString()
            skipWhitespace()
            if (pos >= text.length || text[pos] != ':') {
                throw UpdateCheckException("Expected ':' in JSON object")
            }
            pos++
            skipWhitespace()
            entries[key] = parseValue(depth + 1)
            skipWhitespace()
            if (pos >= text.length) throw UpdateCheckException("Unexpected end of JSON object")
            when (text[pos]) {
                ',' -> {
                    pos++
                    continue
                }
                '}' -> {
                    pos++
                    return JsonValue.JsonObject(entries)
                }
                else -> throw UpdateCheckException("Expected ',' or '}' in JSON object")
            }
        }
    }

    private fun parseArray(depth: Int): JsonValue.JsonArray {
        pos++
        val items = mutableListOf<JsonValue>()
        skipWhitespace()
        if (pos < text.length && text[pos] == ']') {
            pos++
            return JsonValue.JsonArray(items)
        }
        while (true) {
            skipWhitespace()
            items.add(parseValue(depth + 1))
            skipWhitespace()
            if (pos >= text.length) throw UpdateCheckException("Unexpected end of JSON array")
            when (text[pos]) {
                ',' -> {
                    pos++
                    continue
                }
                ']' -> {
                    pos++
                    return JsonValue.JsonArray(items)
                }
                else -> throw UpdateCheckException("Expected ',' or ']' in JSON array")
            }
        }
    }

    private fun parseString(): String {
        pos++
        val out = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> out.append(parseEscape())
                else -> out.append(ch)
            }
        }
        throw UpdateCheckException("Unterminated string in JSON")
    }

    private fun parseEscape(): Char {
        if (pos >= text.length) throw UpdateCheckException("Unterminated escape in JSON")
        return when (val ch = text[pos++]) {
            '"' -> '"'
            '\\' -> '\\'
            '/' -> '/'
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                if (pos + 4 > text.length) {
                    throw UpdateCheckException("Bad unicode escape in JSON")
                }
                val hex = text.substring(pos, pos + 4)
                val code =
                    hex.toIntOrNull(radix = 16)
                        ?: throw UpdateCheckException("Bad unicode escape in JSON")
                pos += 4
                code.toChar()
            }
            else -> throw UpdateCheckException("Bad escape '\\$ch' in JSON")
        }
    }

    private fun parseNumber(): JsonValue.JsonNumber {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        consumeDigits()
        if (pos < text.length && text[pos] == '.') {
            pos++
            consumeDigits()
        }
        if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
            pos++
            if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
            consumeDigits()
        }
        return JsonValue.JsonNumber(text.substring(start, pos))
    }

    private fun consumeDigits() {
        while (pos < text.length && text[pos] in '0'..'9') pos++
    }

    private fun parseLiteral(
        literal: String,
        value: JsonValue,
    ): JsonValue {
        if (!text.startsWith(literal, pos)) {
            throw UpdateCheckException("Bad literal in JSON")
        }
        pos += literal.length
        return value
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }
}
