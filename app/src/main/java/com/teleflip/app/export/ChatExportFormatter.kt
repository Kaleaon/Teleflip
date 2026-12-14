package com.teleflip.app.export

import java.io.StringWriter
import java.io.Writer

object ChatExportFormatter {
    private const val FLUSH_INTERVAL = 200

    fun formatToJson(
        chatId: Long,
        chatTitle: String,
        messages: List<ExportMessage>,
        exportedAt: String,
    ): String {
        val writer = StringWriter()
        writeJson(writer, chatId, chatTitle, messages.size, messages.asSequence(), exportedAt)
        return writer.toString()
    }

    fun writeJsonTo(
        writer: Writer,
        chatId: Long,
        chatTitle: String,
        messages: List<ExportMessage>,
        exportedAt: String,
        onFlushProgress: ((Int) -> Unit)? = null,
    ) {
        writeJson(writer, chatId, chatTitle, messages.size, messages.asSequence(), exportedAt, onFlushProgress)
    }

    fun writeJson(
        writer: Writer,
        chatId: Long,
        chatTitle: String,
        totalCount: Int,
        messages: Sequence<ExportMessage>,
        exportedAt: String,
        onFlushProgress: ((Int) -> Unit)? = null,
    ) {
        writer.write("{\n")
        writer.write("  \"chat_id\": ")
        writer.write(chatId.toString())
        writer.write(",\n  \"chat_title\": \"")
        writeJsonEscapedString(writer, chatTitle)
        writer.write("\",\n  \"exported_at\": \"")
        writeJsonEscapedString(writer, exportedAt)
        writer.write("\",\n  \"message_count\": ")
        writer.write(totalCount.toString())
        writer.write(",\n  \"messages\": [\n")

        var written = 0
        for (msg in messages) {
            if (written > 0) {
                writer.write(",\n")
            }
            writeJsonMessage(writer, msg)
            written++

            if (written % FLUSH_INTERVAL == 0 && written < totalCount) {
                writer.flush()
                onFlushProgress?.invoke(written)
            }
        }
        if (written > 0) {
            writer.write("\n")
        }

        writer.write("  ]\n}\n")
        writer.flush()
        onFlushProgress?.invoke(written)
    }

    fun formatToHtml(
        chatId: Long,
        chatTitle: String,
        messages: List<ExportMessage>,
        exportedAt: String,
    ): String {
        val writer = StringWriter()
        writeHtml(writer, chatId, chatTitle, messages.size, messages.asSequence(), exportedAt)
        return writer.toString()
    }

    fun writeHtml(
        writer: Writer,
        chatId: Long,
        chatTitle: String,
        totalCount: Int,
        messages: Sequence<ExportMessage>,
        exportedAt: String,
        onFlushProgress: ((Int) -> Unit)? = null,
    ) {
        writeHtmlHeader(writer, chatId, chatTitle, totalCount, exportedAt)

        var written = 0
        for (msg in messages) {
            writeHtmlMessage(writer, msg)
            written++
            if (written % FLUSH_INTERVAL == 0 && written < totalCount) {
                writer.flush()
                onFlushProgress?.invoke(written)
            }
        }

        writer.write("  </div>\n")
        writer.write("</body>\n")
        writer.write("</html>\n")
        writer.flush()
        onFlushProgress?.invoke(written)
    }

    fun escapeHtml(text: String): String {
        var sb: StringBuilder? = null
        for (i in text.indices) {
            val replacement = htmlEscapeReplacement(text[i])
            if (replacement != null) {
                if (sb == null) {
                    sb = StringBuilder(text.length + 16)
                    sb.append(text, 0, i)
                }
                sb.append(replacement)
            } else {
                sb?.append(text[i])
            }
        }
        return sb?.toString() ?: text
    }
}

private fun writeJsonMessage(
    writer: Writer,
    msg: ExportMessage,
) {
    writer.write("    {\n      \"id\": ")
    writer.write(msg.messageId.toString())
    writer.write(",\n      \"timestamp\": ")
    writer.write(msg.timestamp.toString())
    writer.write(",\n      \"date\": \"")
    writeJsonEscapedString(writer, msg.dateFormatted)
    writer.write("\",\n      \"sender_id\": ")
    writer.write(msg.senderId.toString())
    writer.write(",\n      \"sender_name\": \"")
    writeJsonEscapedString(writer, msg.senderName)
    writer.write("\",\n      \"is_outbound\": ")
    writer.write(msg.isOutbound.toString())
    writer.write(",\n      \"text\": \"")
    writeJsonEscapedString(writer, msg.text)
    writer.write("\",\n      \"attachment_type\": ")
    writeJsonQuotedOrNull(writer, msg.attachmentType)
    writer.write(",\n      \"attachment_details\": ")
    writeJsonQuotedOrNull(writer, msg.attachmentDetails)
    writer.write("\n    }")
}

private fun writeHtmlHeader(
    writer: Writer,
    chatId: Long,
    chatTitle: String,
    totalCount: Int,
    exportedAt: String,
) {
    writer.write("<!DOCTYPE html>\n")
    writer.write("<html lang=\"en\">\n")
    writer.write("<head>\n")
    writer.write("  <meta charset=\"UTF-8\">\n")
    writer.write("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n")
    writer.write("  <title>Chat Export - ")
    writeHtmlEscaped(writer, chatTitle)
    writer.write("</title>\n")
    writer.write("  <style>\n")
    writer.write("    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;\n")
    writer.write("           background-color: #12161D; color: #FFFFFF; margin: 0; padding: 20px; line-height: 1.5; }\n")
    writer.write("    .export-header { background-color: #1E2633; border: 1px solid #2B3648; border-radius: 10px;\n")
    writer.write("                     padding: 16px 20px; margin-bottom: 24px; }\n")
    writer.write("    .export-header h1 { margin: 0 0 8px 0; font-size: 1.4rem; color: #00D2FF; }\n")
    writer.write("    .export-header p { margin: 4px 0; font-size: 0.9rem; color: #8A9BAE; }\n")
    writer.write("    .messages-container { display: flex; flex-direction: column; gap: 12px; max-width: 800px; margin: 0 auto; }\n")
    writer.write("    .message-bubble { max-width: 75%; padding: 12px 16px; border-radius: 12px; font-size: 0.95rem;\n")
    writer.write("                     word-wrap: break-word; position: relative; box-shadow: 0 1px 3px rgba(0,0,0,0.3); }\n")
    writer.write("    .message-bubble.inbound { background-color: #1E2633; border: 1px solid #2B3648; align-self: flex-start; color: #FFFFFF; }\n")
    writer.write("    .message-bubble.outbound { background-color: #24A1DE; align-self: flex-end; color: #FFFFFF; }\n")
    writer.write("    .sender-name { font-weight: bold; font-size: 0.85rem; margin-bottom: 4px; color: #00D2FF; }\n")
    writer.write("    .outbound .sender-name { color: #E0F2FE; }\n")
    writer.write("    .message-text { margin-bottom: 6px; white-space: pre-wrap; }\n")
    writer.write("    .attachment-badge { background-color: rgba(0, 0, 0, 0.25); border-left: 3px solid #FFC837;\n")
    writer.write("                        padding: 6px 10px; margin: 6px 0; border-radius: 4px; font-size: 0.85rem; color: #FFC837; }\n")
    writer.write("    .timestamp { font-size: 0.75rem; color: #8A9BAE; text-align: right; margin-top: 4px; }\n")
    writer.write("    .outbound .timestamp { color: #D0E8FF; }\n")
    writer.write("  </style>\n")
    writer.write("</head>\n")
    writer.write("<body>\n")
    writer.write("  <div class=\"export-header\">\n")
    writer.write("    <h1>Chat Export: ")
    writeHtmlEscaped(writer, chatTitle)
    writer.write("</h1>\n")
    writer.write("    <p><strong>Chat ID:</strong> ")
    writer.write(chatId.toString())
    writer.write("</p>\n")
    writer.write("    <p><strong>Exported At:</strong> ")
    writeHtmlEscaped(writer, exportedAt)
    writer.write("</p>\n")
    writer.write("    <p><strong>Total Messages:</strong> ")
    writer.write(totalCount.toString())
    writer.write("</p>\n")
    writer.write("  </div>\n\n")
    writer.write("  <div class=\"messages-container\">\n")
}

private fun writeHtmlMessage(
    writer: Writer,
    msg: ExportMessage,
) {
    val directionClass = if (msg.isOutbound) "outbound" else "inbound"
    writer.write("    <div class=\"message-bubble ")
    writer.write(directionClass)
    writer.write("\">\n")
    writer.write("      <div class=\"sender-name\">")
    writeHtmlEscaped(writer, msg.senderName)
    writer.write("</div>\n")

    if (msg.text.isNotBlank()) {
        writer.write("      <div class=\"message-text\">")
        writeHtmlEscaped(writer, msg.text, convertNewlinesToBr = true)
        writer.write("</div>\n")
    }

    val attachmentType = msg.attachmentType
    if (!attachmentType.isNullOrBlank()) {
        writer.write("      <div class=\"attachment-badge\">📎 [")
        writeHtmlEscaped(writer, attachmentType)
        writer.write("]")
        val details = msg.attachmentDetails
        if (!details.isNullOrBlank()) {
            writer.write(": ")
            writeHtmlEscaped(writer, details)
        }
        writer.write("</div>\n")
    }

    writer.write("      <div class=\"timestamp\">")
    writeHtmlEscaped(writer, msg.dateFormatted)
    writer.write("</div>\n")
    writer.write("    </div>\n")
}

private fun writeHtmlEscaped(
    writer: Writer,
    text: String,
    convertNewlinesToBr: Boolean = false,
) {
    for (i in text.indices) {
        val ch = text[i]
        if (convertNewlinesToBr && ch == '\n') {
            writer.write("<br>")
        } else {
            val replacement = htmlEscapeReplacement(ch)
            if (replacement != null) {
                writer.write(replacement)
            } else {
                writer.write(ch.code)
            }
        }
    }
}

private fun htmlEscapeReplacement(ch: Char): String? =
    when (ch) {
        '&' -> "&amp;"
        '<' -> "&lt;"
        '>' -> "&gt;"
        '"' -> "&quot;"
        '\'' -> "&#39;"
        else -> null
    }
