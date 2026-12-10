// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

/**
 * Minimal editor for a SharedPreferences XML file's text, used by
 * the session-restore key import (parity A1 step 4b). The import
 * must NOT go through SharedPreferences: after a restore swaps the
 * prefs files on disk, the in-memory cache still holds the
 * pre-restore values, and an editor apply() would write that stale
 * map back over the restored file (asynchronously, so a process
 * restart could also kill it before it lands). Editing the restored
 * file directly, synchronously, then restarting the process is the
 * only order that keeps both the restored settings and the imported
 * key. Pure text logic, unit-tested off-device.
 */
object PrefsXmlEditor {
    /** Set a string entry, replacing any existing entry of [name]. */
    fun setString(
        xml: String,
        name: String,
        value: String,
    ): String {
        val entry = "<string name=\"${escape(name)}\">${escape(value)}</string>"
        val without = remove(xml, name)
        return when {
            without.contains("</map>") -> without.replace("</map>", "$entry</map>")
            without.contains("<map/>") -> without.replace("<map/>", "<map>$entry</map>")
            without.contains("<map />") -> without.replace("<map />", "<map>$entry</map>")
            else -> "<map>$entry</map>"
        }
    }

    /** Remove the entry of [name] whatever its stored type. */
    fun remove(
        xml: String,
        name: String,
    ): String {
        val quoted = Regex.escape(name)
        // Stored values are XML-escaped, so a paired entry's text
        // never contains a raw '<' — [^<]* keeps the match from
        // eating across a following entry.
        val paired = Regex("<[a-z]+\\s+name=\"$quoted\"[^>]*>[^<]*</[a-z]+>")
        val selfClosing = Regex("<[a-z]+\\s+name=\"$quoted\"[^>]*/>")
        return xml.replace(paired, "").replace(selfClosing, "")
    }

    private fun escape(text: String): String =
        text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
