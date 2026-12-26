package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType

enum class DeletionActionType {
    DELETE_CHAT,
    CLEAR_HISTORY,
}

data class DeletionScopeOption(
    val label: String,
    val description: String,
    val revoke: Boolean,
    val deleteForAllMembers: Boolean = false,
)

data class DeletionPromptSpec(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val cancelLabel: String = "Cancel",
    val scopes: List<DeletionScopeOption>,
    val defaultScopeIndex: Int = 0,
)

object ChatDeletionPolicy {
    fun deleteMenuLabel(chat: ChatModel): String =
        when {
            chat.isSecretChat -> "🗑️ Delete Secret Chat..."
            chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL -> "🗑️ Delete / Leave ${chat.title}..."
            else -> "🗑️ Delete ${chat.title}..."
        }

    fun buildPromptSpec(
        chat: ChatModel,
        actionType: DeletionActionType,
    ): DeletionPromptSpec =
        when (actionType) {
            DeletionActionType.CLEAR_HISTORY -> buildClearHistorySpec(chat)
            DeletionActionType.DELETE_CHAT -> buildDeleteChatSpec(chat)
        }

    fun buildDeleteFolderSpec(folderTitle: String): DeletionPromptSpec {
        val cleanTitle = folderTitle.trim().ifBlank { "this folder" }
        return DeletionPromptSpec(
            title = "Delete Folder?",
            message =
                "Delete folder \"$cleanTitle\"? All chats in this folder will stay in your chat list. " +
                    "You will have 5 seconds to undo.",
            confirmLabel = "Delete Folder",
            cancelLabel = "Cancel",
            scopes =
                listOf(
                    DeletionScopeOption(
                        label = "Delete folder only",
                        description = "Removes \"$cleanTitle\" from your folders. Member chats remain untouched.",
                        revoke = false,
                    ),
                ),
            defaultScopeIndex = 0,
        )
    }

    fun buildLogoutSpec(): DeletionPromptSpec =
        DeletionPromptSpec(
            title = "Log Out?",
            message =
                "Log out of Telegram on this device? Your cloud chats stay synced on Telegram, " +
                    "but any local Secret Chats on this device will be permanently deleted.",
            confirmLabel = "Log Out",
            cancelLabel = "Cancel",
            scopes =
                listOf(
                    DeletionScopeOption(
                        label = "Log out of this device",
                        description = "Signs out this device and permanently deletes local Secret Chats.",
                        revoke = false,
                    ),
                ),
            defaultScopeIndex = 0,
        )

    fun buildDeleteStorySpec(): DeletionPromptSpec =
        DeletionPromptSpec(
            title = "Delete Story?",
            message = "Delete this story? It will be permanently removed for everyone.",
            confirmLabel = "Delete Story",
            cancelLabel = "Cancel",
            scopes =
                listOf(
                    DeletionScopeOption(
                        label = "Delete story",
                        description = "Permanently deletes this story for everyone.",
                        revoke = true,
                    ),
                ),
            defaultScopeIndex = 0,
        )

    fun buildDeleteCallSpec(peerName: String): DeletionPromptSpec {
        val cleanPeer = peerName.trim().ifBlank { "this contact" }
        return DeletionPromptSpec(
            title = "Delete Call?",
            message = "Remove this call with \"$cleanPeer\" from your call history?",
            confirmLabel = "Delete Call",
            cancelLabel = "Cancel",
            scopes =
                listOf(
                    DeletionScopeOption(
                        label = "Delete only for me",
                        description = "Removes this call record only from your call history.",
                        revoke = false,
                    ),
                    DeletionScopeOption(
                        label = "Delete for everyone",
                        description = "Removes this call record for both you and \"$cleanPeer\".",
                        revoke = true,
                    ),
                ),
            defaultScopeIndex = 0,
        )
    }

    fun buildClearCallHistorySpec(): DeletionPromptSpec =
        DeletionPromptSpec(
            title = "Clear Call History?",
            message = "Delete all call records from your Telegram call history?",
            confirmLabel = "Clear History",
            cancelLabel = "Cancel",
            scopes =
                listOf(
                    DeletionScopeOption(
                        label = "Delete only for me",
                        description = "Clears call history only on your account.",
                        revoke = false,
                    ),
                    DeletionScopeOption(
                        label = "Delete for everyone",
                        description = "Clears call history for both you and the other participants.",
                        revoke = true,
                    ),
                ),
            defaultScopeIndex = 0,
        )
}

private fun buildClearHistorySpec(chat: ChatModel): DeletionPromptSpec {
    val scopes = mutableListOf<DeletionScopeOption>()
    val allowSelf = chat.canBeDeletedOnlyForSelf || !chat.canBeDeletedForAllUsers
    val allowAll = chat.canBeDeletedForAllUsers && !chat.isSecretChat

    if (allowSelf) {
        scopes.add(
            DeletionScopeOption(
                label = "Clear only for me",
                description = "Removes messages only on your account.",
                revoke = false,
            ),
        )
    }
    if (allowAll) {
        scopes.add(
            DeletionScopeOption(
                label = "Clear for everyone",
                description = "Deletes messages for all participants in \"${chat.title}\".",
                revoke = true,
            ),
        )
    }

    val message =
        if (scopes.size > 1) {
            "Choose who to clear history for in \"${chat.title}\". You will have 5 seconds to undo."
        } else if (scopes.firstOrNull()?.revoke == true) {
            "Clear all messages in \"${chat.title}\" for everyone? You will have 5 seconds to undo."
        } else {
            "Clear all messages in \"${chat.title}\" only for you? You will have 5 seconds to undo."
        }

    return DeletionPromptSpec(
        title = "Clear Chat History?",
        message = message,
        confirmLabel = "Clear History",
        scopes = scopes,
        defaultScopeIndex = 0,
    )
}

private fun buildDeleteChatSpec(chat: ChatModel): DeletionPromptSpec =
    when {
        chat.isSecretChat -> buildSecretChatDeleteSpec(chat)
        chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL -> buildGroupOrChannelDeleteSpec(chat)
        else -> buildDirectOrBotDeleteSpec(chat)
    }

private fun buildSecretChatDeleteSpec(chat: ChatModel): DeletionPromptSpec =
    DeletionPromptSpec(
        title = "Delete Secret Chat?",
        message = "Close and delete secret chat with \"${chat.title}\"? You will have 5 seconds to undo.",
        confirmLabel = "Delete Chat",
        scopes =
            listOf(
                DeletionScopeOption(
                    label = "Close and delete secret chat",
                    description = "Closes the secret chat and removes it from your chat list.",
                    revoke = false,
                ),
            ),
    )

private fun buildGroupOrChannelDeleteSpec(chat: ChatModel): DeletionPromptSpec {
    val noun = if (chat.chatType == ChatType.CHANNEL) "channel" else "group"
    val scopes = mutableListOf<DeletionScopeOption>()
    scopes.add(
        DeletionScopeOption(
            label = "Leave $noun (only for me)",
            description = "Leaves \"${chat.title}\" and removes it from your chat list.",
            revoke = false,
            deleteForAllMembers = false,
        ),
    )
    if (chat.canBeDeletedForAllUsers) {
        scopes.add(
            DeletionScopeOption(
                label = "Delete $noun for all members",
                description = "Permanently deletes \"${chat.title}\" for everyone.",
                revoke = true,
                deleteForAllMembers = true,
            ),
        )
    }
    val message =
        if (scopes.size > 1) {
            "Choose whether to leave \"${chat.title}\" or delete it for all members. You will have 5 seconds to undo."
        } else {
            "Leave and remove \"$noun ${chat.title}\"? You will have 5 seconds to undo."
        }
    return DeletionPromptSpec(
        title = if (chat.chatType == ChatType.CHANNEL) "Leave / Delete Channel?" else "Leave / Delete Group?",
        message = message,
        confirmLabel = if (scopes.size > 1) "Confirm" else "Leave & Delete",
        scopes = scopes,
        defaultScopeIndex = 0,
    )
}

private fun buildDirectOrBotDeleteSpec(chat: ChatModel): DeletionPromptSpec {
    val scopes = mutableListOf<DeletionScopeOption>()
    val allowSelf = chat.canBeDeletedOnlyForSelf || !chat.canBeDeletedForAllUsers
    val allowAll = chat.canBeDeletedForAllUsers && chat.chatType != ChatType.BOT

    if (allowSelf) {
        scopes.add(
            DeletionScopeOption(
                label = "Delete only for me",
                description = "Removes \"${chat.title}\" only from your chat list.",
                revoke = false,
            ),
        )
    }
    if (allowAll) {
        scopes.add(
            DeletionScopeOption(
                label = "Delete for everyone",
                description = "Deletes \"${chat.title}\" and its history for both participants.",
                revoke = true,
            ),
        )
    }
    val message =
        if (scopes.size > 1) {
            "Choose deletion scope for \"${chat.title}\". You will have 5 seconds to undo."
        } else if (scopes.firstOrNull()?.revoke == true) {
            "Delete \"${chat.title}\" for everyone? You will have 5 seconds to undo."
        } else {
            "Delete \"${chat.title}\" from your chat list? You will have 5 seconds to undo."
        }
    return DeletionPromptSpec(
        title = "Delete Chat?",
        message = message,
        confirmLabel = "Delete Chat",
        scopes = scopes,
        defaultScopeIndex = 0,
    )
}
