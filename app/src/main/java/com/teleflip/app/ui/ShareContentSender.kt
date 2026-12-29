// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.share.ShareIntentParser
import com.teleflip.app.storage.StagedUploadCachePruner
import com.teleflip.app.telegram.TelegramManager
import java.io.File

/**
 * Sequential multi-recipient delivery for Android shares, running per-recipient
 * paid-message confirmation and deferring temporary cache file deletion until
 * all recipients finish.
 */
internal class ShareContentSender(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val openConversation: (ChatModel) -> Unit,
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)?,
) {
    private data class DeliveryState(
        val parsed: ShareIntentParser.ParsedShare,
        val files: List<File>,
        val targets: List<ChatModel>,
        val deleteFilesOnComplete: Boolean,
        val succeededChats: MutableList<ChatModel> = mutableListOf(),
        var failedCount: Int = 0,
        var lastErrorMessage: String? = null,
    )

    fun send(
        parsed: ShareIntentParser.ParsedShare,
        files: List<File>,
        targetChats: List<ChatModel>,
    ) {
        if (targetChats.isEmpty() || parsed is ShareIntentParser.ParsedShare.NothingToShare) {
            files.forEach {
                StagedUploadCachePruner.unmarkActive(it)
                it.delete()
            }
            return
        }
        files.forEach(StagedUploadCachePruner::markActive)
        val deleteAfterAll =
            parsed is ShareIntentParser.ParsedShare.MultiFileShare &&
                parsed.kind == ShareIntentParser.ShareFileKind.Image &&
                files.size > 1
        val state = DeliveryState(parsed, files, targetChats, deleteAfterAll)
        processNext(state, 0)
    }

    private fun processNext(
        state: DeliveryState,
        index: Int,
    ) {
        if (activity.isDestroyed || activity.isFinishing) {
            state.files.forEach {
                StagedUploadCachePruner.unmarkActive(it)
                it.delete()
            }
            return
        }
        if (index >= state.targets.size) {
            finishDelivery(state)
            return
        }
        val targetChat = state.targets[index]
        deliverToSingleChat(state, targetChat) {
            processNext(state, index + 1)
        }
    }

    private fun deliverToSingleChat(
        state: DeliveryState,
        targetChat: ChatModel,
        onDone: () -> Unit,
    ) {
        when (val parsed = state.parsed) {
            is ShareIntentParser.ParsedShare.TextShare ->
                deliverText(state, parsed, targetChat, onDone)
            is ShareIntentParser.ParsedShare.SingleFileShare ->
                deliverSingleFile(state, parsed, targetChat, onDone)
            is ShareIntentParser.ParsedShare.MultiFileShare ->
                deliverMultiFile(state, parsed, targetChat, onDone)
            is ShareIntentParser.ParsedShare.NothingToShare -> onDone()
        }
    }

    private fun deliverText(
        state: DeliveryState,
        parsed: ShareIntentParser.ParsedShare.TextShare,
        targetChat: ChatModel,
        onDone: () -> Unit,
    ) {
        confirmPaidSend(targetChat, 1, onCancel = onDone) { paidStarCount ->
            telegramManager.sendMessage(targetChat.id, parsed.text, paidMessageStarCount = paidStarCount)
            state.succeededChats.add(targetChat)
            onDone()
        }
    }

    private fun deliverSingleFile(
        state: DeliveryState,
        parsed: ShareIntentParser.ParsedShare.SingleFileShare,
        targetChat: ChatModel,
        onDone: () -> Unit,
    ) {
        val path = state.files.singleOrNull()?.absolutePath
        if (path == null) {
            state.failedCount += 1
            onDone()
            return
        }
        confirmPaidSend(targetChat, 1, onCancel = onDone) { paidStarCount ->
            when (parsed.kind) {
                ShareIntentParser.ShareFileKind.Image ->
                    telegramManager.sendPhoto(targetChat.id, path, parsed.caption, paidMessageStarCount = paidStarCount)
                else ->
                    telegramManager.sendDocument(targetChat.id, path, parsed.caption, paidMessageStarCount = paidStarCount)
            }
            state.succeededChats.add(targetChat)
            onDone()
        }
    }

    private fun deliverMultiFile(
        state: DeliveryState,
        parsed: ShareIntentParser.ParsedShare.MultiFileShare,
        targetChat: ChatModel,
        onDone: () -> Unit,
    ) {
        val paths = state.files.map { it.absolutePath }
        when {
            parsed.kind == ShareIntentParser.ShareFileKind.Image && paths.size == 1 ->
                confirmPaidSend(targetChat, 1, onCancel = onDone) { paidStarCount ->
                    telegramManager.sendPhoto(targetChat.id, paths.single(), parsed.caption, paidMessageStarCount = paidStarCount)
                    state.succeededChats.add(targetChat)
                    onDone()
                }
            parsed.kind == ShareIntentParser.ShareFileKind.Image ->
                confirmPaidSend(targetChat, paths.size, onCancel = onDone) { paidStarCount ->
                    sendAlbumToChat(state, targetChat, paths, parsed.caption, paidStarCount, onDone)
                }
            else ->
                confirmPaidSend(targetChat, paths.size, onCancel = onDone) { paidStarCount ->
                    paths.forEachIndexed { idx, path ->
                        telegramManager.sendDocument(
                            targetChat.id,
                            path,
                            if (idx == 0) parsed.caption else "",
                            paidMessageStarCount = paidStarCount,
                        )
                    }
                    state.succeededChats.add(targetChat)
                    onDone()
                }
        }
    }

    private fun sendAlbumToChat(
        state: DeliveryState,
        targetChat: ChatModel,
        paths: List<String>,
        caption: String,
        paidStarCount: Long,
        onDone: () -> Unit,
    ) {
        telegramManager.features.sendAlbum(
            chatId = targetChat.id,
            paths = paths,
            caption = caption,
            replyId = 0L,
            paidMessageStarCount = paidStarCount,
        ) { result ->
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) {
                    state.files.forEach {
                        StagedUploadCachePruner.unmarkActive(it)
                        it.delete()
                    }
                    return@runOnUiThread
                }
                if (result.isSuccess) {
                    state.succeededChats.add(targetChat)
                    onDone()
                } else {
                    val errMsg = result.exceptionOrNull()?.message
                    val handled =
                        paidMessageSendCoordinator?.invoke()?.handleAlbumSendFailure(
                            chat = targetChat,
                            messageCount = paths.size,
                            errorMessage = errMsg,
                        ) { retryStarCount ->
                            sendAlbumToChat(state, targetChat, paths, caption, retryStarCount, onDone)
                        } == true
                    if (!handled) {
                        state.failedCount += 1
                        state.lastErrorMessage = errMsg
                        onDone()
                    }
                }
            }
        }
    }

    private fun finishDelivery(state: DeliveryState) {
        state.files.forEach(StagedUploadCachePruner::unmarkActive)
        if (state.deleteFilesOnComplete || state.succeededChats.isEmpty()) {
            state.files.forEach { it.delete() }
        }
        val firstSucceeded = state.succeededChats.firstOrNull()
        when {
            state.succeededChats.isEmpty() && state.failedCount == 0 -> Unit
            state.targets.size == 1 && firstSucceeded != null && state.failedCount == 0 -> {
                notify(activity.getString(R.string.share_sent_to, firstSucceeded.title), false)
                openConversation(firstSucceeded)
            }
            state.targets.size == 1 && state.succeededChats.isEmpty() -> {
                notify(state.lastErrorMessage ?: "Album could not be sent", true)
            }
            else -> {
                val (message, isError) = ChatPickerPolicy.formatShareSummary(state.succeededChats, state.failedCount)
                notify(message, isError)
                if (firstSucceeded != null) {
                    openConversation(firstSucceeded)
                }
            }
        }
    }

    private fun confirmPaidSend(
        chat: ChatModel,
        messageCount: Int,
        onCancel: () -> Unit,
        onConfirm: (Long) -> Unit,
    ) {
        val coordinator = paidMessageSendCoordinator?.invoke()
        if (coordinator != null) {
            coordinator.confirmAndSend(chat = chat, messageCount = messageCount, onCancel = onCancel, onConfirm = onConfirm)
        } else {
            onConfirm(0L)
        }
    }
}
