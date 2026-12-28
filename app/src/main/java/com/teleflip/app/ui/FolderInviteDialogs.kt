// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.ChatFolderInvitePolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.ChatHydration
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Interactive D-pad coordinator for incoming shareable chat folder invite links
 * (`t.me/addlist/<slug>`, `telegram.me/addlist/<slug>`, and `tg://addlist?slug=<slug>`).
 *
 * Previews, chat titles, and selection state are fetched on demand and released
 * when the dialog closes to stay within TeleFlip's 48 MiB heap budget.
 */
class FolderInviteDialogs(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val maxConcurrentChatFetches: Int = ChatHydration.DEFAULT_MAX_CONCURRENCY,
) {
    /**
     * Dispatch a Telegram URL if it targets a shareable chat folder route.
     * Returns true when handled (valid folder link or malformed `addlist` route).
     */
    fun tryOpenLink(url: String): Boolean {
        val parsed = ChatFolderInvitePolicy.parseInviteLink(url)
        if (parsed != null) {
            openByLink(parsed)
            return true
        }
        if (ChatFolderInvitePolicy.isFolderInviteRoute(url)) {
            showError(ChatFolderInvitePolicy.formatError("INVITE_SLUG_INVALID"))
            return true
        }
        return false
    }

    /** Check a folder invite link via TDLib and display its D-pad preview dialog. */
    fun openByLink(url: String) {
        val parsed = ChatFolderInvitePolicy.parseInviteLink(url)
        if (parsed == null) {
            showError(ChatFolderInvitePolicy.formatError("INVITE_SLUG_INVALID"))
            return
        }
        manager.checkChatFolderInviteLink(parsed) { result ->
            onUi {
                result.fold(
                    onSuccess = { info -> resolveTitlesAndShowPreview(parsed, info) },
                    onFailure = { error -> showError(ChatFolderInvitePolicy.formatError(error.message)) },
                )
            }
        }
    }

    /** Display a plain-text folder invite error dialog with a Close action. */
    fun showError(message: String) {
        onUi {
            menu("Shared Chat Folder\n$message", listOf(MenuOption(1, UiText.resource(R.string.menu_folder_invite_dialogs_close)) {}))
        }
    }

    private fun resolveTitlesAndShowPreview(
        inviteLink: String,
        info: TdApi.ChatFolderInviteLinkInfo,
    ) {
        val addedIds = info.addedChatIds?.toList().orEmpty()
        val missingIds = info.missingChatIds?.toList().orEmpty()
        val isUpdate = (info.chatFolderInfo?.id ?: 0) > 0
        val idsToResolve = if (isUpdate) missingIds else (missingIds + addedIds).distinct()
        val titles = ConcurrentHashMap<Long, String>()
        val uncachedIds = mutableListOf<Long>()
        val cachedTitle = ChatHydration.cachedChatTitleLookup(manager)

        idsToResolve.forEach { chatId ->
            val title = cachedTitle(chatId)
            if (title != null) {
                titles[chatId] = title
            } else {
                uncachedIds.add(chatId)
            }
        }

        if (uncachedIds.isEmpty()) {
            showPreviewDialog(inviteLink, info, titles, missingIds.toCollection(linkedSetOf()))
            return
        }

        activity.lifecycleScope.launch {
            val hydrated =
                ChatHydration.hydrateChatTitles(
                    chatIds = uncachedIds,
                    cachedTitle = cachedTitle,
                    maxConcurrency = maxConcurrentChatFetches,
                ) { chatId ->
                    ChatHydration.fetchChat(api(), chatId)
                }
            titles.putAll(hydrated)
            onUi {
                showPreviewDialog(inviteLink, info, titles, missingIds.toCollection(linkedSetOf()))
            }
        }
    }

    private fun showPreviewDialog(
        inviteLink: String,
        info: TdApi.ChatFolderInviteLinkInfo,
        chatTitles: Map<Long, String>,
        selectedNewIds: LinkedHashSet<Long>,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val folderTitle = info.chatFolderInfo?.name?.text?.text?.trim().orEmpty().ifBlank { "Shared Folder" }
        val isUpdate = (info.chatFolderInfo?.id ?: 0) > 0
        val addedIds = info.addedChatIds?.toList().orEmpty()
        val missingIds = info.missingChatIds?.toList().orEmpty()

        val headerTitle = buildPreviewHeader(folderTitle, isUpdate, addedIds.size, missingIds.size)
        lateinit var dialog: OptionsMenuDialog

        fun buildOptions(): List<MenuOption> =
            buildPreviewOptions(
                isUpdate = isUpdate,
                addedIds = addedIds,
                missingIds = missingIds,
                chatTitles = chatTitles,
                selectedNewIds = selectedNewIds,
                onConfirm = {
                    dialog.dismiss()
                    submitAddOrUpdate(inviteLink, folderTitle, isUpdate, selectedNewIds.toLongArray())
                },
                onToggleChat = { chatId ->
                    if (!selectedNewIds.add(chatId)) selectedNewIds.remove(chatId)
                    dialog.updateOptions(buildOptions(), preserveFocus = true)
                },
                onClose = { dialog.dismiss() },
            )

        dialog =
            OptionsMenuDialog(
                context = activity,
                title = headerTitle,
                options = buildOptions(),
                initialPage = 0,
                dismissOnSelect = false,
            )
        dialog.show()
    }

    private fun submitAddOrUpdate(
        inviteLink: String,
        folderTitle: String,
        isUpdate: Boolean,
        chatIds: LongArray,
    ) {
        manager.addChatFolderByInviteLink(inviteLink, chatIds) { result ->
            onUi {
                result.fold(
                    onSuccess = {
                        val message =
                            if (isUpdate) {
                                "Updated folder '$folderTitle'"
                            } else {
                                "Added folder '$folderTitle'"
                            }
                        notify(message, false)
                    },
                    onFailure = { error -> showError(ChatFolderInvitePolicy.formatError(error.message)) },
                )
            }
        }
    }

    private fun onUi(block: () -> Unit) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            block()
        }
    }
}

private fun buildPreviewHeader(
    folderTitle: String,
    isUpdate: Boolean,
    joinedCount: Int,
    newCount: Int,
): String {
    val actionTitle = if (isUpdate) "Update Folder: $folderTitle" else "Add Folder: $folderTitle"
    return "📁 $actionTitle\n$joinedCount joined · $newCount new"
}

@Suppress("LongParameterList")
private fun buildPreviewOptions(
    isUpdate: Boolean,
    addedIds: List<Long>,
    missingIds: List<Long>,
    chatTitles: Map<Long, String>,
    selectedNewIds: Set<Long>,
    onConfirm: () -> Unit,
    onToggleChat: (Long) -> Unit,
    onClose: () -> Unit,
): List<MenuOption> {
    val options = mutableListOf<MenuOption>()
    if (!isUpdate || missingIds.isNotEmpty()) {
        val confirmLabel =
            if (isUpdate) {
                "✓ Update Folder (+${selectedNewIds.size} new)"
            } else if (missingIds.isEmpty()) {
                "✓ Add Folder"
            } else {
                "✓ Add Folder (+${selectedNewIds.size} new)"
            }
        options.add(MenuOption(options.size + 1, confirmLabel, onConfirm))
    } else {
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_folder_invite_dialogs_all_chats_already_joined, addedIds.size), onClose))
    }

    missingIds.forEach { chatId ->
        val name = chatTitles[chatId]?.ifBlank { null } ?: "Chat #$chatId"
        val marker = if (chatId in selectedNewIds) "☑" else "☐"
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_folder_invite_dialogs_option, marker, name)) {
                onToggleChat(chatId)
            },
        )
    }

    if (!isUpdate) {
        addedIds.forEach { chatId ->
            val name = chatTitles[chatId]?.ifBlank { null } ?: "Chat #$chatId"
            options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_folder_invite_dialogs_joined, name)) {})
        }
    }

    options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_folder_invite_dialogs_close), onClose))
    return options
}
