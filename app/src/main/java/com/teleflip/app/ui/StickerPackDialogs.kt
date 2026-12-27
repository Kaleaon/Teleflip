// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerPackPolicy
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Coordinator for opening sticker and custom emoji packs from deep links
 * (`t.me/addstickers/<slug>`, `t.me/addemoji/<slug>`, `tg://addstickers?set=<slug>`,
 * `tg://addemoji?set=<slug>`) or received sticker messages (`setId`).
 */
class StickerPackDialogs(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val currentChat: () -> ChatModel? = { null },
    private val insertCustomEmojiProvider: () -> ((StickerItem) -> Unit)? = { null },
) {
    /**
     * Intercepts sticker/emoji pack deep links before external fallback.
     * Returns true when the URL is a sticker/emoji pack route (valid or invalid).
     */
    fun tryOpenLink(url: String): Boolean {
        val link = StickerPackPolicy.parsePackLink(url)
        if (link != null) {
            openBySlug(link.slug)
            return true
        }
        if (StickerPackPolicy.isPackRoute(url)) {
            notify(StickerPackPolicy.formatError("STICKERSET_INVALID"), true)
            return true
        }
        return false
    }

    fun openBySlug(slug: String) {
        manager.searchStickerSet(slug) { result ->
            onUi {
                result.fold(
                    onSuccess = { showPreview(it) },
                    onFailure = { error -> notify(StickerPackPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    fun openBySetId(setId: Long) {
        if (setId == 0L) {
            notify(StickerPackPolicy.formatError("STICKERSET_INVALID"), true)
            return
        }
        manager.getStickerSet(setId) { result ->
            onUi {
                result.fold(
                    onSuccess = { showPreview(it) },
                    onFailure = { error -> notify(StickerPackPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun showPreview(set: StickerSetModel) {
        StickerPackPreviewDialog(
            context = activity,
            initialSet = set,
            telegramManager = manager,
            activeChat = currentChat(),
            onNotify = notify,
            onInsertCustomEmoji = insertCustomEmojiProvider(),
        ).show()
    }

    private fun onUi(block: () -> Unit) {
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) {
                block()
            }
        }
    }
}
