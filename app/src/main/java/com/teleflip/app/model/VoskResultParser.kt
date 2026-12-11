package com.teleflip.app.model

/**
 * Extracts the transcript from a Vosk recognizer result (B10 slice 3).
 *
 * Vosk returns JSON like `{"text": "hello world"}` for a final result
 * and `{"partial": "hel"}` while listening. Only the final "text"
 * counts. Pure and dependency-free (no org.json — unusable in the
 * plain-JUnit suite): a missing key, a partial result, or malformed
 * JSON all read as "" so the caller can say "Nothing heard" instead
 * of crashing on a recognizer hiccup.
 */
object VoskResultParser {
    fun parseFinalResult(json: String): String {
        val start = textValueStart(json) ?: return ""
        val out = StringBuilder()
        var i = start
        while (i < json.length) {
            when (json[i]) {
                '"' -> return out.toString()
                '\\' -> {
                    val decoded = decodeEscape(json, i) ?: return ""
                    out.append(decoded.first)
                    i += decoded.second
                }
                else -> {
                    out.append(json[i])
                    i++
                }
            }
        }
        return ""
    }

    /** Index just past the opening quote of the "text" value, or null. */
    private fun textValueStart(json: String): Int? {
        val key = json.indexOf("\"text\"")
        if (key < 0) return null
        var i = json.indexOf(':', key + 6)
        if (i < 0) return null
        i++
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != '"') return null
        return i + 1
    }

    /** Decodes the escape at [i] (a backslash) to char + chars consumed. */
    private fun decodeEscape(
        json: String,
        i: Int,
    ): Pair<Char, Int>? {
        if (i + 1 >= json.length) return null
        return when (val esc = json[i + 1]) {
            '"', '\\', '/' -> esc to 2
            'n' -> '\n' to 2
            't' -> '\t' to 2
            'r' -> '\r' to 2
            'u' -> {
                if (i + 5 >= json.length) return null
                val code = json.substring(i + 2, i + 6).toIntOrNull(16) ?: return null
                code.toChar() to 6
            }
            else -> null
        }
    }

    /** Joins per-segment transcripts from one clip into one line. */
    fun joinSegments(segments: List<String>): String = segments.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
}
