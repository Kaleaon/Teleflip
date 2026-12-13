package com.teleflip.app.export

import java.io.StringWriter
import java.io.Writer
import java.util.Locale

object ChatExportFormatter {
    private const val JSON_FLUSH_INTERVAL = 200

    fun formatToJson(
        chatId: Long,
        chatTitle: String,
        messages: List<ExportMessage>,
        exportedAt: String,
    ): String {
        val writer = StringWriter()
        writeJsonTo(writer, chatId, chatTitle, messages, exportedAt)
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
        writer.write("{\n")
        writer.write("  \"chat_id\": ")
        writer.write(chatId.toString())
        writer.write(",\n  \"chat_title\": \"")
        writeJsonEscaped(writer, chatTitle)
        writer.write("\",\n  \"exported_at\": \"")
        writeJsonEscaped(writer, exportedAt)
        writer.write("\",\n  \"message_count\": ")
        writer.write(messages.size.toString())
        writer.write(",\n  \"messages\": [\n")

        messages.forEachIndexed { index, msg ->
            writeJsonMessage(writer, msg)
            if (index < messages.size - 1) {
                writer.write(",")
            }
            writer.write("\n")

            val written = index + 1
            if (written % JSON_FLUSH_INTERVAL == 0 && written < messages.size) {
                writer.flush()
                onFlushProgress?.invoke(written)
            }
        }

        writer.write("  ]\n}\n")
        writer.flush()
        onFlushProgress?.invoke(messages.size)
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
        writeJsonEscaped(writer, msg.dateFormatted)
        writer.write("\",\n      \"sender_id\": ")
        writer.write(msg.senderId.toString())
        writer.write(",\n      \"sender_name\": \"")
        writeJsonEscaped(writer, msg.senderName)
        writer.write("\",\n      \"is_outbound\": ")
        writer.write(msg.isOutbound.toString())
        writer.write(",\n      \"text\": \"")
        writeJsonEscaped(writer, msg.text)
        writer.write("\",\n      \"attachment_type\": ")
        writeJsonNullableString(writer, msg.attachmentType)
        writer.write(",\n      \"attachment_details\": ")
        writeJsonNullableString(writer, msg.attachmentDetails)
        writer.write("\n    }")
    }

    private fun writeJsonNullableString(
        writer: Writer,
        value: String?,
    ) {
        if (value == null) {
            writer.write("null")
        } else {
            writer.write("\"")
            writeJsonEscaped(writer, value)
            writer.write("\"")
        }
    }

    private fun writeJsonEscaped(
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

    fun formatToHtml(
        chatId: Long,
        chatTitle: String,
        messages: List<ExportMessage>,
        exportedAt: String,
    ): String {
        val sb = StringBuilder()
        val safeTitle = escapeHtml(chatTitle)

        sb.append("<!DOCTYPE html>\n")
        sb.append("<html lang=\"en\">\n")
        sb.append("<head>\n")
        sb.append("  <meta charset=\"UTF-8\">\n")
        sb.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n")
        sb.append("  <title>Chat Export - ").append(safeTitle).append("</title>\n")
        sb.append("  <style>\n")
        sb.append("    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;\n")
        sb.append("           background-color: #12161D; color: #FFFFFF; margin: 0; padding: 20px; line-height: 1.5; }\n")
        sb.append("    .export-header { background-color: #1E2633; border: 1px solid #2B3648; border-radius: 10px;\n")
        sb.append("                     padding: 16px 20px; margin-bottom: 24px; }\n")
        sb.append("    .export-header h1 { margin: 0 0 8px 0; font-size: 1.4rem; color: #00D2FF; }\n")
        sb.append("    .export-header p { margin: 4px 0; font-size: 0.9rem; color: #8A9BAE; }\n")
        sb.append("    .messages-container { display: flex; flex-direction: column; gap: 12px; max-width: 800px; margin: 0 auto; }\n")
        sb.append("    .message-bubble { max-width: 75%; padding: 12px 16px; border-radius: 12px; font-size: 0.95rem;\n")
        sb.append("                     word-wrap: break-word; position: relative; box-shadow: 0 1px 3px rgba(0,0,0,0.3); }\n")
        sb.append("    .message-bubble.inbound { background-color: #1E2633; border: 1px solid #2B3648; align-self: flex-start; color: #FFFFFF; }\n")
        sb.append("    .message-bubble.outbound { background-color: #24A1DE; align-self: flex-end; color: #FFFFFF; }\n")
        sb.append("    .sender-name { font-weight: bold; font-size: 0.85rem; margin-bottom: 4px; color: #00D2FF; }\n")
        sb.append("    .outbound .sender-name { color: #E0F2FE; }\n")
        sb.append("    .message-text { margin-bottom: 6px; white-space: pre-wrap; }\n")
        sb.append("    .attachment-badge { background-color: rgba(0, 0, 0, 0.25); border-left: 3px solid #FFC837;\n")
        sb.append("                        padding: 6px 10px; margin: 6px 0; border-radius: 4px; font-size: 0.85rem; color: #FFC837; }\n")
        sb.append("    .timestamp { font-size: 0.75rem; color: #8A9BAE; text-align: right; margin-top: 4px; }\n")
        sb.append("    .outbound .timestamp { color: #D0E8FF; }\n")
        sb.append("  </style>\n")
        sb.append("</head>\n")
        sb.append("<body>\n")

        sb.append("  <div class=\"export-header\">\n")
        sb.append("    <h1>Chat Export: ").append(safeTitle).append("</h1>\n")
        sb.append("    <p><strong>Chat ID:</strong> ").append(chatId).append("</p>\n")
        sb.append("    <p><strong>Exported At:</strong> ").append(escapeHtml(exportedAt)).append("</p>\n")
        sb.append("    <p><strong>Total Messages:</strong> ").append(messages.size).append("</p>\n")
        sb.append("  </div>\n\n")

        sb.append("  <div class=\"messages-container\">\n")
        for (msg in messages) {
            val directionClass = if (msg.isOutbound) "outbound" else "inbound"
            val safeSender = escapeHtml(msg.senderName)
            val safeText = escapeHtml(msg.text).replace("\n", "<br>")
            val safeDate = escapeHtml(msg.dateFormatted)

            sb.append("    <div class=\"message-bubble ").append(directionClass).append("\">\n")
            sb.append("      <div class=\"sender-name\">").append(safeSender).append("</div>\n")

            if (safeText.isNotBlank()) {
                sb.append("      <div class=\"message-text\">").append(safeText).append("</div>\n")
            }

            if (!msg.attachmentType.isNullOrBlank()) {
                val detailsStr = if (!msg.attachmentDetails.isNullOrBlank()) ": ${escapeHtml(msg.attachmentDetails)}" else ""
                sb.append("      <div class=\"attachment-badge\">📎 [")
                    .append(escapeHtml(msg.attachmentType))
                    .append("]")
                    .append(detailsStr)
                    .append("</div>\n")
            }

            sb.append("      <div class=\"timestamp\">").append(safeDate).append("</div>\n")
            sb.append("    </div>\n")
        }
        sb.append("  </div>\n")

        sb.append("</body>\n")
        sb.append("</html>\n")

        return sb.toString()
    }

    fun escapeHtml(text: String): String {
        var sb: StringBuilder? = null
        for (i in text.indices) {
            val replacement =
                when (text[i]) {
                    '&' -> "&amp;"
                    '<' -> "&lt;"
                    '>' -> "&gt;"
                    '"' -> "&quot;"
                    '\'' -> "&#39;"
                    else -> null
                }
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
