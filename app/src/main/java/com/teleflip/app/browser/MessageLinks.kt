package com.teleflip.app.browser

import com.teleflip.app.model.MessageModel

/**
 * Extracts the distinct URLs of a chat message from its formatting entities,
 * in message order. Reads [MessageModel.formatting] directly — not the
 * formatted text — so links inside media captions still appear in the menu
 * even though the caption text is never underlined (MessageTextFormatter
 * returns early unformatted for media messages). Blank URL entities are
 * skipped: they would only render as empty menu rows.
 */
object MessageLinks {
    fun extract(message: MessageModel): List<String> =
        message.formatting
            .filter { it.kind == "url" && it.url.isNotBlank() }
            .map { it.url }
            .distinct()
}
