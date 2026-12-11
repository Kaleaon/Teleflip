// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.telegram.TelegramManager

/**
 * Shared-media browser (parity queue B9, Dec 10 2026): a chat's
 * photos, videos, GIFs, files, links, voice notes and audio in
 * D-pad lists, like other clients' "Shared Media", instead of
 * scrolling the conversation hunting for them. Picking a category
 * fetches the newest page from TDLib; "Load more" pages older
 * results in; selecting a row jumps the conversation to that
 * message, where the existing open/play/download keys work on it.
 */
class SharedMediaDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val onJumpToMessage: (Long, Long) -> Unit,
) {
    fun showCategories(
        chatId: Long,
        chatTitle: String,
    ) {
        val options = mutableListOf<MenuOption>()
        for (category in SharedMediaPolicy.Category.values()) {
            options.add(
                MenuOption(options.size + 1, category.label) {
                    loadCategory(chatId, chatTitle, category)
                },
            )
        }
        OptionsMenuDialog(activity, "🗂️ Shared Media — $chatTitle", options).show()
    }

    private fun loadCategory(
        chatId: Long,
        chatTitle: String,
        category: SharedMediaPolicy.Category,
    ) {
        notify("Loading ${category.label}...", false)
        telegramManager.loadSharedMedia(chatId, category, fromMessageId = 0L) { page ->
            if (page == null) {
                notify("Could not load ${category.label} — try again when connected", true)
                showCategories(chatId, chatTitle)
            } else if (page.items.isEmpty()) {
                notify(category.emptyLabel, false)
                showCategories(chatId, chatTitle)
            } else {
                showItems(chatId, chatTitle, category, page.items, page, initialPage = 0)
            }
        }
    }

    private fun showItems(
        chatId: Long,
        chatTitle: String,
        category: SharedMediaPolicy.Category,
        items: List<SharedMediaPolicy.Item>,
        lastPage: SharedMediaPolicy.Page,
        initialPage: Int,
    ) {
        val options = mutableListOf<MenuOption>()
        for (item in items) {
            options.add(
                MenuOption(options.size + 1, SharedMediaPolicy.rowLabel(item)) {
                    onJumpToMessage(chatId, item.messageId)
                },
            )
        }
        if (SharedMediaPolicy.hasMore(lastPage.totalCount, items.size, lastPage.nextFromMessageId)) {
            options.add(
                MenuOption(
                    options.size + 1,
                    SharedMediaPolicy.loadMoreLabel(items.size, lastPage.totalCount),
                ) {
                    loadMore(chatId, chatTitle, category, items, lastPage)
                },
            )
        }
        OptionsMenuDialog(
            activity,
            SharedMediaPolicy.title(category, lastPage.totalCount),
            options,
            initialPage = initialPage,
            onCancel = { showCategories(chatId, chatTitle) },
        ).show()
    }

    private fun loadMore(
        chatId: Long,
        chatTitle: String,
        category: SharedMediaPolicy.Category,
        items: List<SharedMediaPolicy.Item>,
        lastPage: SharedMediaPolicy.Page,
    ) {
        // TDLib hands back the exact cursor for the older page.
        val fromMessageId = lastPage.nextFromMessageId
        telegramManager.loadSharedMedia(chatId, category, fromMessageId) { page ->
            if (page == null || page.items.isEmpty()) {
                notify("No more ${category.label} could be loaded", page == null)
                showItems(
                    chatId,
                    chatTitle,
                    category,
                    items,
                    SharedMediaPolicy.Page(items.size, items, 0L),
                    initialPage = items.size / 9,
                )
            } else {
                val merged = SharedMediaPolicy.mergePage(items, page)
                showItems(
                    chatId,
                    chatTitle,
                    category,
                    merged,
                    page,
                    initialPage = items.size / 9,
                )
            }
        }
    }
}
