package com.teleflip.app.export

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.Writer
import java.nio.charset.StandardCharsets
import java.util.Locale

internal const val EXPORT_STAGING_MIN_BYTES: Long = 1L * 1024L * 1024L

internal object ExportStagingConfig {
    @Volatile
    var availableSpaceProvider: (File) -> Long = { dir -> dir.usableSpace }
}

internal fun ensureStagingSpace(
    cacheRoot: File,
    minBytes: Long = EXPORT_STAGING_MIN_BYTES,
) {
    if (!cacheRoot.exists()) {
        cacheRoot.mkdirs()
    }
    val available = ExportStagingConfig.availableSpaceProvider(cacheRoot)
    if (available < minBytes) {
        val availableMb = available / (1024L * 1024L)
        val requiredMb = (minBytes + (1024L * 1024L) - 1L) / (1024L * 1024L)
        throw IOException(
            "Insufficient cache storage space for export staging " +
                "(${availableMb}MB available, at least ${requiredMb}MB required).",
        )
    }
}

internal fun createExportStagingDir(
    context: Context,
    prefix: String,
    chatId: Long,
): File {
    val cacheRoot = context.cacheDir ?: context.filesDir
    ensureStagingSpace(cacheRoot)
    val stagingDir = File(cacheRoot, "${prefix}_${chatId}_${System.nanoTime()}")
    if (!stagingDir.mkdirs() && !stagingDir.exists()) {
        throw IOException("Could not create export staging directory: ${stagingDir.absolutePath}")
    }
    return stagingDir
}

internal fun stagingChunkFile(
    stagingDir: File,
    chunkIndex: Int,
): File = File(stagingDir, String.format(Locale.US, "chunk_%06d.ndjson", chunkIndex))

internal fun writeJsonEscapedString(
    writer: Writer,
    text: String,
) {
    for (i in 0 until text.length) {
        when (val ch = text[i]) {
            '\\' -> writer.write("\\\\")
            '"' -> writer.write("\\\"")
            '\b' -> writer.write("\\b")
            '\u000C' -> writer.write("\\f")
            '\n' -> writer.write("\\n")
            '\r' -> writer.write("\\r")
            '\t' -> writer.write("\\t")
            else -> {
                if (ch.code < 0x20) {
                    writer.write(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    writer.write(ch.code)
                }
            }
        }
    }
}

internal fun writeJsonQuotedOrNull(
    writer: Writer,
    value: String?,
) {
    if (value == null) {
        writer.write("null")
    } else {
        writer.write("\"")
        writeJsonEscapedString(writer, value)
        writer.write("\"")
    }
}

internal fun writeExportMessageChunk(
    chunkFile: File,
    messages: List<ExportMessage>,
) {
    chunkFile.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
        for (msg in messages) {
            writer.write("{\"id\":")
            writer.write(msg.messageId.toString())
            writer.write(",\"ts\":")
            writer.write(msg.timestamp.toString())
            writer.write(",\"date\":")
            writeJsonQuotedOrNull(writer, msg.dateFormatted)
            writer.write(",\"sid\":")
            writer.write(msg.senderId.toString())
            writer.write(",\"sname\":")
            writeJsonQuotedOrNull(writer, msg.senderName)
            writer.write(",\"text\":")
            writeJsonQuotedOrNull(writer, msg.text)
            writer.write(",\"atype\":")
            writeJsonQuotedOrNull(writer, msg.attachmentType)
            writer.write(",\"adetails\":")
            writeJsonQuotedOrNull(writer, msg.attachmentDetails)
            writer.write(",\"out\":")
            writer.write(msg.isOutbound.toString())
            writer.write("}\n")
        }
        writer.flush()
    }
}

internal fun readExportMessageChunk(chunkFile: File): List<ExportMessage> {
    val result = mutableListOf<ExportMessage>()
    chunkFile.bufferedReader(StandardCharsets.UTF_8).use { reader ->
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isBlank()) continue
            val fields = FlatJsonObjectParser(line).parse()
            result.add(
                ExportMessage(
                    messageId = (fields["id"] as? Long) ?: 0L,
                    timestamp = (fields["ts"] as? Long) ?: 0L,
                    dateFormatted = (fields["date"] as? String).orEmpty(),
                    senderId = (fields["sid"] as? Long) ?: 0L,
                    senderName = (fields["sname"] as? String).orEmpty(),
                    text = (fields["text"] as? String).orEmpty(),
                    attachmentType = fields["atype"] as? String,
                    attachmentDetails = fields["adetails"] as? String,
                    isOutbound = (fields["out"] as? Boolean) ?: false,
                ),
            )
        }
    }
    return result
}

/**
 * Minimal pure-Kotlin flat JSON object parser for staged NDJSON lines.
 * Supports String, Long, Boolean, and null values without relying on Android's
 * org.json stub in JVM unit tests.
 */
internal class FlatJsonObjectParser(
    private val input: String,
) {
    private var pos = 0

    fun parse(): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        skipWhitespace()
        expect('{')
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return map
        }
        while (pos < input.length) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            map[key] = readValue()
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw IOException("Malformed NDJSON at index $pos")
            }
        }
        throw IOException("Unterminated NDJSON object")
    }

    private fun readValue(): Any? =
        when (peek()) {
            '"' -> readString()
            't' -> readLiteral("true", true)
            'f' -> readLiteral("false", false)
            'n' -> readLiteral("null", null)
            else -> readLong()
        }

    private fun readString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            if (ch == '"') return sb.toString()
            if (ch == '\\') {
                sb.append(readEscapeChar())
            } else {
                sb.append(ch)
            }
        }
        throw IOException("Unterminated JSON string")
    }

    private fun readEscapeChar(): Char {
        if (pos >= input.length) throw IOException("Unterminated escape sequence")
        return when (val esc = input[pos++]) {
            '"' -> '"'
            '\\' -> '\\'
            '/' -> '/'
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> readUnicodeEscape()
            else -> throw IOException("Invalid JSON escape: \\$esc")
        }
    }

    private fun readUnicodeEscape(): Char {
        if (pos + 4 > input.length) throw IOException("Truncated unicode escape")
        val hex = input.substring(pos, pos + 4)
        pos += 4
        return hex.toInt(16).toChar()
    }

    private fun readLiteral(
        literal: String,
        value: Any?,
    ): Any? {
        if (!input.startsWith(literal, pos)) {
            throw IOException("Expected '$literal' at index $pos")
        }
        pos += literal.length
        return value
    }

    private fun readLong(): Long {
        val start = pos
        if (pos < input.length && input[pos] == '-') pos++
        while (pos < input.length && input[pos].isDigit()) pos++
        if (pos == start) throw IOException("Expected number at index $pos")
        return input.substring(start, pos).toLong()
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }

    private fun peek(): Char = if (pos < input.length) input[pos] else '\u0000'

    private fun expect(expected: Char) {
        if (pos >= input.length || input[pos] != expected) {
            throw IOException("Expected '$expected' at index $pos")
        }
        pos++
    }
}
