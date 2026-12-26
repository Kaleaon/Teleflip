// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi

/**
 * Shared-media browser (parity queue B9, Dec 10 2026): a chat's
 * photos, videos, GIFs, files, links, voice notes and audio in
 * D-pad lists, like other clients' "Shared Media", instead of
 * scrolling the conversation hunting for them. Picking a category
 * fetches the newest page from TDLib; "Load more" pages older
 * results in; selecting a photo, video, or GIF launches
 * [MediaViewerDialog] directly with the loaded gallery as its
 * playlist (with an Actions option to jump to the message in chat),
 * while files, links, voice notes, and audio jump to chat.
 */
class SharedMediaDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val onJumpToMessage: (Long, Long) -> Unit,
    private val openMediaViewer: (
        MessageModel,
        List<MessageModel>,
        Int,
        (() -> Unit)?,
    ) -> MediaViewerDialog? = { _, _, _, _ -> null },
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

    internal fun showItems(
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
                    handleItemSelection(chatId, category, items, item)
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

    internal fun handleItemSelection(
        chatId: Long,
        category: SharedMediaPolicy.Category,
        items: List<SharedMediaPolicy.Item>,
        selected: SharedMediaPolicy.Item,
    ) {
        if (!SharedMediaPolicy.opensInViewer(category)) {
            onJumpToMessage(chatId, selected.messageId)
            return
        }
        val built = SharedMediaPolicy.buildViewerPlaylist(items, selected.messageId)
        if (built == null) {
            onJumpToMessage(chatId, selected.messageId)
            return
        }
        val target = built.items[built.initialIndex]
        val viewerPlaylist = if (built.items.size > 1) built.items else emptyList()
        val viewerIndex = if (viewerPlaylist.isEmpty()) 0 else built.initialIndex
        var viewer: MediaViewerDialog? = null
        viewer =
            openMediaViewer(
                target,
                viewerPlaylist,
                viewerIndex,
            ) {
                val active = viewer?.currentMessage ?: target
                OptionsMenuDialog(
                    activity,
                    "Actions",
                    listOf(
                        MenuOption(1, UiText.resource(R.string.menu_shared_media_dialogs_jump_to_message_in_chat)) {
                            viewer?.dismiss()
                            onJumpToMessage(chatId, active.id)
                        },
                    ),
                ).show()
            }
        if (viewer != null) {
            attachDownloadListener(chatId, built.items, viewer)
        } else {
            onJumpToMessage(chatId, selected.messageId)
        }
    }

    private fun attachDownloadListener(
        chatId: Long,
        items: List<MessageModel>,
        viewer: MediaViewerDialog,
    ) {
        val watchedFileIds = items.mapNotNull { it.mediaFileId.takeIf { id -> id > 0 } }.toSet()
        if (watchedFileIds.isEmpty()) return
        val fileListener: (TdApi.File) -> Unit = { file ->
            val path = file.local?.path
            val isReady =
                file.id in watchedFileIds &&
                    file.local?.isDownloadingCompleted == true &&
                    !path.isNullOrBlank()
            if (isReady) {
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        viewer.updateMessage(
                            MessageModel(
                                id = 0L,
                                chatId = chatId,
                                senderName = "",
                                text = "",
                                time = "",
                                isOutbound = false,
                                mediaType = MediaType.PHOTO,
                                mediaFilePath = path,
                                mediaFileId = file.id,
                            ),
                        )
                    }
                }
            }
        }
        telegramManager.addFileUpdateListener(fileListener)
        viewer.setOnDismissListener {
            telegramManager.removeFileUpdateListener(fileListener)
        }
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
            if (page == null) {
                notify("Could not load more ${category.label} — try again when connected", true)
                showItems(
                    chatId,
                    chatTitle,
                    category,
                    items,
                    lastPage,
                    initialPage = items.size / 9,
                )
            } else if (page.items.isEmpty()) {
                notify("No more ${category.label} could be loaded", false)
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
