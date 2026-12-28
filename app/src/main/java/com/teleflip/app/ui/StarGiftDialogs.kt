// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.StarGiftPolicy
import com.teleflip.app.model.StarsPaymentErrorMatcher
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.availableGifts
import com.teleflip.app.telegram.convertGiftToStars
import com.teleflip.app.telegram.currentUser
import com.teleflip.app.telegram.receivedGift
import com.teleflip.app.telegram.receivedGifts
import com.teleflip.app.telegram.sendStarGift
import com.teleflip.app.telegram.setPinnedGifts
import com.teleflip.app.telegram.toggleGiftSaved
import com.teleflip.app.telegram.upgradeGift
import org.drinkless.tdlib.TdApi

/**
 * Modular D-pad dialogs for Telegram Star Gifts:
 * - On-demand inspection and management of Star Gift messages in chats
 * - Cursor-paginated received gifts browser (1 page of 9 gifts retained at a time)
 * - Send Star Gift flow with recipient picker, catalog browser, optional note,
 *   explicit [PromptDialog] confirmation, and `@PremiumBot` low-Stars recovery.
 */
class StarGiftDialogs(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val starsTopUpRecovery: StarsTopUpRecoveryCoordinator? = null,
) {
    private data class ReceivedGiftsPage(
        val ownerId: TdApi.MessageSender,
        val totalCount: Int,
        val gifts: List<StarGiftPolicy.ReceivedGiftSummary>,
        val offsetHistory: List<String>,
        val nextOffset: String,
    )

    private data class SendGiftDraft(
        val recipientOwnerId: TdApi.MessageSender,
        val recipientName: String,
        val gift: StarGiftPolicy.AvailableGiftSummary,
        val note: String = "",
        val isPrivate: Boolean = false,
    )

    /** Fetch a Star Gift chat message on demand and open its management menu. */
    fun openFromMessage(message: MessageModel) {
        api().message(message.chatId, message.id) { result ->
            onUi {
                result.fold(
                    onSuccess = { tdMessage -> handleFetchedGiftMessage(message, tdMessage) },
                    onFailure = { error -> notify(StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    /** Open the cursor-paginated received gifts browser for the logged-in user. */
    fun openReceivedGifts() {
        api().currentUser { result ->
            onUi {
                result.fold(
                    onSuccess = { me ->
                        loadReceivedGiftsPage(
                            ownerId = TdApi.MessageSenderUser(me.id),
                            offsetHistory = listOf(""),
                        )
                    },
                    onFailure = { error -> notify(StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    /** Open the Send Star Gift flow, optionally preselecting a recipient chat. */
    fun openSendGiftFlow(recipient: ChatModel? = null) {
        if (recipient != null) {
            val ownerId = chatToMessageSender(recipient, manager)
            loadAvailableGifts(ownerId, recipient.title)
            return
        }
        val candidates =
            manager.chats.value.filter {
                it.chatType == ChatType.DIRECT || it.chatType == ChatType.CHANNEL
            }
        if (candidates.isEmpty()) {
            notify("No chats available to receive a Star Gift", false)
            return
        }
        val options =
            candidates.mapIndexed { idx, chat ->
                MenuOption(idx + 1, chat.title.ifBlank { "Chat ${chat.id}" }) {
                    loadAvailableGifts(chatToMessageSender(chat, manager), chat.title)
                }
            }
        menu("✨ Send Star Gift — Choose Recipient", options)
    }

    private fun handleFetchedGiftMessage(
        message: MessageModel,
        tdMessage: TdApi.Message,
    ) {
        val baseSummary = mapMessageToSummary(tdMessage, manager.chats.value)
        if (baseSummary == null) {
            notify("Star Gift details are unavailable for this message.", true)
            return
        }
        val receiverOwnerId = extractMessageReceiverOwner(tdMessage.content)
        val receivedGiftId = baseSummary.receivedGiftId
        if (receivedGiftId.isBlank()) {
            showGiftActions(
                summary = baseSummary,
                ownerId = receiverOwnerId,
                page = null,
                isOwner = false,
                targetMessageId = message.id,
            )
            return
        }
        api().receivedGift(receivedGiftId) { detailResult ->
            onUi {
                val resolved =
                    detailResult.getOrNull()?.let { mapReceivedGiftToSummary(it, manager.chats.value) }
                        ?: baseSummary
                showGiftActions(
                    summary = resolved,
                    ownerId = receiverOwnerId,
                    page = null,
                    isOwner = !tdMessage.isOutgoing,
                    targetMessageId = message.id,
                )
            }
        }
    }

    private fun loadReceivedGiftsPage(
        ownerId: TdApi.MessageSender,
        offsetHistory: List<String>,
    ) {
        val currentOffset = offsetHistory.lastOrNull().orEmpty()
        api().receivedGifts(
            ownerId = ownerId,
            offset = currentOffset,
            limit = StarGiftPolicy.PAGE_SIZE,
        ) { result ->
            onUi {
                result.fold(
                    onSuccess = { response ->
                        val items =
                            response.gifts
                                .orEmpty()
                                .take(StarGiftPolicy.PAGE_SIZE)
                                .map { mapReceivedGiftToSummary(it, manager.chats.value) }
                        val page =
                            ReceivedGiftsPage(
                                ownerId = ownerId,
                                totalCount = response.totalCount,
                                gifts = items,
                                offsetHistory = offsetHistory,
                                nextOffset = response.nextOffset.orEmpty(),
                            )
                        showReceivedGiftsPage(page)
                    },
                    onFailure = { error -> notify(StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun showReceivedGiftsPage(page: ReceivedGiftsPage) {
        val options = mutableListOf<MenuOption>()
        page.gifts.forEach { gift ->
            options.add(
                MenuOption(options.size + 1, StarGiftPolicy.receivedGiftRowLabel(gift)) {
                    showGiftActions(
                        summary = gift,
                        ownerId = page.ownerId,
                        page = page,
                        isOwner = true,
                        targetMessageId = null,
                    )
                },
            )
        }
        if (page.nextOffset.isNotBlank()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_gift_dialogs_next_page)) {
                    loadReceivedGiftsPage(page.ownerId, page.offsetHistory + page.nextOffset)
                },
            )
        }
        if (page.offsetHistory.size > 1) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_gift_dialogs_previous_page)) {
                    loadReceivedGiftsPage(page.ownerId, page.offsetHistory.dropLast(1))
                },
            )
        }
        if (options.isEmpty()) {
            options.add(MenuOption(1, UiText.resource(R.string.menu_star_gift_dialogs_no_received_star_gifts_yet)) {})
            options.add(MenuOption(2, UiText.resource(R.string.menu_star_gift_dialogs_send_a_star_gift)) { openSendGiftFlow() })
        }
        val title = "🎁 Received Gifts • Page ${page.offsetHistory.size} (${page.totalCount} total)"
        menu(title, options)
    }

    private fun showGiftActions(
        summary: StarGiftPolicy.ReceivedGiftSummary,
        ownerId: TdApi.MessageSender?,
        page: ReceivedGiftsPage?,
        isOwner: Boolean,
        targetMessageId: Long?,
    ) {
        val rules = StarGiftPolicy.eligibility(summary, isOwner = isOwner)
        val refresh: () -> Unit = {
            if (page != null) {
                loadReceivedGiftsPage(page.ownerId, page.offsetHistory)
            }
        }
        val options = mutableListOf<MenuOption>()
        if (rules.canToggleSave) {
            val saveLabel = if (summary.isSaved) "Hide from Profile" else "Save to Profile"
            options.add(
                MenuOption(options.size + 1, saveLabel) {
                    toggleSaveGift(summary, !summary.isSaved, refresh)
                },
            )
        }
        if (rules.canTogglePin) {
            val pinLabel = if (summary.isPinned) "Unpin Gift" else "Pin Gift"
            options.add(
                MenuOption(options.size + 1, pinLabel) {
                    togglePinGift(ownerId, summary, page, refresh)
                },
            )
        }
        if (rules.canUpgrade) {
            val upgradeLabel =
                if (rules.upgradeStarCount > 0L) {
                    "Upgrade Gift (${rules.upgradeStarCount} ${starUnit(rules.upgradeStarCount)})"
                } else {
                    "Upgrade Gift (Free)"
                }
            options.add(
                MenuOption(options.size + 1, upgradeLabel) {
                    confirmUpgradeGift(summary, rules.upgradeStarCount, targetMessageId, refresh)
                },
            )
        }
        if (rules.canConvert) {
            options.add(
                MenuOption(
                    options.size + 1,
                    UiText.resource(
                        R.string.menu_star_gift_dialogs_convert_to,
                        rules.convertStarCount,
                        starUnit(rules.convertStarCount),
                    ),
                ) {
                    confirmConvertGift(summary, refresh)
                },
            )
        }
        if (rules.canSendBack) {
            val senderName = summary.senderLabel.trim().ifEmpty { "Sender" }
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_gift_dialogs_send_star_gift_to, senderName)) {
                    val targetOwner = summarySender(summary)
                    if (targetOwner != null) {
                        loadAvailableGifts(targetOwner, senderName)
                    }
                },
            )
        }
        if (page != null) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_gift_dialogs_back_to_received_gifts, page.totalCount)) {
                    loadReceivedGiftsPage(page.ownerId, page.offsetHistory)
                },
            )
        } else {
            options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_star_gift_dialogs_browse_received_gifts)) { openReceivedGifts() })
        }
        val header = "Received Gift\n${StarGiftPolicy.giftSummaryHeader(summary)}"
        menu(header, options)
    }

    private fun toggleSaveGift(
        summary: StarGiftPolicy.ReceivedGiftSummary,
        save: Boolean,
        onRefresh: () -> Unit,
    ) {
        api().toggleGiftSaved(summary.receivedGiftId, save) { result ->
            onUi {
                result.fold(
                    onSuccess = {
                        notify(if (save) "Gift saved to profile" else "Gift hidden from profile", false)
                        onRefresh()
                    },
                    onFailure = { error -> notify(StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun togglePinGift(
        ownerId: TdApi.MessageSender?,
        summary: StarGiftPolicy.ReceivedGiftSummary,
        page: ReceivedGiftsPage?,
        onRefresh: () -> Unit,
    ) {
        if (ownerId != null) {
            resolvePinnedAndToggle(ownerId, summary, page, onRefresh)
            return
        }
        api().currentUser { userResult ->
            onUi {
                userResult.fold(
                    onSuccess = { me ->
                        resolvePinnedAndToggle(TdApi.MessageSenderUser(me.id), summary, page, onRefresh)
                    },
                    onFailure = { error -> notify(StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun resolvePinnedAndToggle(
        ownerId: TdApi.MessageSender,
        summary: StarGiftPolicy.ReceivedGiftSummary,
        page: ReceivedGiftsPage?,
        onRefresh: () -> Unit,
    ) {
        if (page != null && page.offsetHistory.size == 1) {
            val currentPinned = page.gifts.filter { it.isPinned }.map { it.receivedGiftId }
            applyPinMutation(ownerId, summary, currentPinned, onRefresh)
            return
        }
        api().receivedGifts(ownerId = ownerId, offset = "", limit = StarGiftPolicy.PAGE_SIZE) { firstPage ->
            onUi {
                val currentPinned =
                    firstPage.getOrNull()
                        ?.gifts
                        .orEmpty()
                        .filter { it.isPinned }
                        .mapNotNull { it.receivedGiftId?.takeIf { id -> id.isNotBlank() } }
                applyPinMutation(ownerId, summary, currentPinned, onRefresh)
            }
        }
    }

    private fun applyPinMutation(
        ownerId: TdApi.MessageSender,
        summary: StarGiftPolicy.ReceivedGiftSummary,
        currentPinnedIds: List<String>,
        onRefresh: () -> Unit,
    ) {
        val updatedIds =
            if (summary.isPinned) {
                currentPinnedIds.filterNot { it == summary.receivedGiftId }
            } else {
                (listOf(summary.receivedGiftId) + currentPinnedIds).distinct()
            }
        api().setPinnedGifts(ownerId, updatedIds.toTypedArray()) { result ->
            onUi {
                result.fold(
                    onSuccess = {
                        notify(if (summary.isPinned) "Gift unpinned" else "Gift pinned", false)
                        onRefresh()
                    },
                    onFailure = { error -> notify(StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun confirmConvertGift(
        summary: StarGiftPolicy.ReceivedGiftSummary,
        onRefresh: () -> Unit,
    ) {
        val label = "Convert (${summary.sellStarCount} ${starUnit(summary.sellStarCount)})"
        PromptDialog(
            activity,
            PromptSpec(
                title = "Convert Gift to Stars?",
                message = StarGiftPolicy.confirmConvertMessage(summary),
                positive =
                    PromptAction(label) {
                        executeConvertGift(summary, onRefresh)
                    },
                negative = PromptAction("Cancel") {},
                destructive = true,
            ),
        ).show()
    }

    private fun executeConvertGift(
        summary: StarGiftPolicy.ReceivedGiftSummary,
        onRefresh: () -> Unit,
    ) {
        api().convertGiftToStars(summary.receivedGiftId) { result ->
            onUi {
                result.fold(
                    onSuccess = {
                        notify(
                            "Gift converted to ${summary.sellStarCount} ${starUnit(summary.sellStarCount)}",
                            false,
                        )
                        onRefresh()
                    },
                    onFailure = { error -> notify(StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun confirmUpgradeGift(
        summary: StarGiftPolicy.ReceivedGiftSummary,
        upgradeStarCount: Long,
        targetMessageId: Long?,
        onRefresh: () -> Unit,
    ) {
        val positiveLabel =
            if (upgradeStarCount > 0L) {
                "Upgrade ($upgradeStarCount ${starUnit(upgradeStarCount)})"
            } else {
                "Upgrade Gift"
            }
        PromptDialog(
            activity,
            PromptSpec(
                title = "Upgrade Star Gift?",
                message = StarGiftPolicy.confirmUpgradeMessage(summary),
                positive =
                    PromptAction(positiveLabel) {
                        executeUpgradeGift(summary, upgradeStarCount, targetMessageId, onRefresh)
                    },
                negative = PromptAction("Cancel") {},
            ),
        ).show()
    }

    private fun executeUpgradeGift(
        summary: StarGiftPolicy.ReceivedGiftSummary,
        upgradeStarCount: Long,
        targetMessageId: Long?,
        onRefresh: () -> Unit,
    ) {
        api().upgradeGift(
            receivedGiftId = summary.receivedGiftId,
            keepOriginalDetails = true,
            starCount = upgradeStarCount,
        ) { result ->
            onUi {
                result.fold(
                    onSuccess = { upgraded ->
                        starsTopUpRecovery?.clearPendingRecovery()
                        val numberSuffix =
                            upgraded.gift?.number?.takeIf { it > 0 }?.let { " #$it" }.orEmpty()
                        notify("Star Gift upgraded$numberSuffix!", false)
                        onRefresh()
                    },
                    onFailure = { error ->
                        handleStarSpendFailure(
                            rawError = error.message,
                            requiredStars = upgradeStarCount,
                            actionDescription = "upgrade this Star Gift",
                            retryTitle = "Retry Gift Upgrade",
                            retryMessage = StarGiftPolicy.confirmUpgradeMessage(summary),
                            retryButtonLabel = "Upgrade ($upgradeStarCount ${starUnit(upgradeStarCount)})",
                            targetMessageId = targetMessageId,
                            onRetry = {
                                executeUpgradeGift(summary, upgradeStarCount, targetMessageId, onRefresh)
                            },
                        )
                    },
                )
            }
        }
    }

    private fun loadAvailableGifts(
        recipientOwnerId: TdApi.MessageSender,
        recipientName: String,
    ) {
        api().availableGifts { result ->
            onUi {
                result.fold(
                    onSuccess = { available ->
                        val items =
                            available.gifts
                                .orEmpty()
                                .mapNotNull { mapAvailableGift(it) }
                        if (items.isEmpty()) {
                            notify("No Star Gifts are currently available", false)
                            return@fold
                        }
                        val options =
                            items.mapIndexed { idx, gift ->
                                MenuOption(idx + 1, StarGiftPolicy.availableGiftRowLabel(gift)) {
                                    promptOptionalNote(
                                        SendGiftDraft(
                                            recipientOwnerId = recipientOwnerId,
                                            recipientName = recipientName,
                                            gift = gift,
                                        ),
                                    )
                                }
                            }
                        menu("✨ Send Star Gift to $recipientName", options)
                    },
                    onFailure = { error -> notify(error.message?.takeIf { it.isNotBlank() } ?: StarGiftPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun promptOptionalNote(draft: SendGiftDraft) {
        KeypadTextDialog(
            activity,
            title = "Optional Gift Note (leave blank to skip)",
            initial = draft.note,
            secret = false,
            timeoutMs = manager.keypadTimeoutMs,
            submitLabel = "Continue",
            onSubmit = { enteredNote ->
                confirmSendGift(draft.copy(note = enteredNote.trim().take(StarGiftPolicy.MAX_NOTE_LENGTH)))
            },
        ).show()
    }

    private fun confirmSendGift(draft: SendGiftDraft) {
        val cost = draft.gift.starCount
        PromptDialog(
            activity,
            PromptSpec(
                title = "Send Star Gift?",
                message =
                    StarGiftPolicy.confirmSendMessage(
                        recipientName = draft.recipientName,
                        gift = draft.gift,
                        note = draft.note,
                        isPrivate = draft.isPrivate,
                    ),
                positive =
                    PromptAction("Send ($cost ${starUnit(cost)})") {
                        executeSendGift(draft)
                    },
                negative = PromptAction("Cancel") {},
            ),
        ).show()
    }

    private fun executeSendGift(draft: SendGiftDraft) {
        api().sendStarGift(
            giftId = draft.gift.giftId,
            ownerId = draft.recipientOwnerId,
            text = draft.note,
            isPrivate = draft.isPrivate,
            payForUpgrade = false,
        ) { result ->
            onUi {
                result.fold(
                    onSuccess = {
                        starsTopUpRecovery?.clearPendingRecovery()
                        notify("Star Gift sent to ${draft.recipientName}!", false)
                    },
                    onFailure = { error ->
                        val cost = draft.gift.starCount
                        handleStarSpendFailure(
                            rawError = error.message,
                            requiredStars = cost,
                            actionDescription = "send this Star Gift to ${draft.recipientName}",
                            retryTitle = "Retry Sending Star Gift",
                            retryMessage =
                                StarGiftPolicy.confirmSendMessage(
                                    recipientName = draft.recipientName,
                                    gift = draft.gift,
                                    note = draft.note,
                                    isPrivate = draft.isPrivate,
                                ),
                            retryButtonLabel = "Send ($cost ${starUnit(cost)})",
                            targetMessageId = null,
                            onRetry = { executeSendGift(draft) },
                        )
                    },
                )
            }
        }
    }

    @Suppress("LongParameterList")
    private fun handleStarSpendFailure(
        rawError: String?,
        requiredStars: Long,
        actionDescription: String,
        retryTitle: String,
        retryMessage: String,
        retryButtonLabel: String,
        targetMessageId: Long?,
        onRetry: () -> Unit,
    ) {
        if (StarsPaymentErrorMatcher.isInsufficientStarsError(rawError) &&
            starsTopUpRecovery != null &&
            requiredStars > 0L
        ) {
            starsTopUpRecovery.promptInsufficientStars(
                StarsTopUpRecoveryCoordinator.RecoveryTarget.StarGift(
                    requiredStars = requiredStars,
                    actionDescription = actionDescription,
                    retryTitle = retryTitle,
                    retryMessage = retryMessage,
                    retryButtonLabel = retryButtonLabel,
                    targetMessageId = targetMessageId,
                    onRetry = onRetry,
                ),
            )
            return
        }
        starsTopUpRecovery?.clearPendingRecovery()
        val message = rawError?.trim().orEmpty().ifEmpty { StarGiftPolicy.formatError(rawError) }
        notify(message, true)
    }

    private fun onUi(block: () -> Unit) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            block()
        }
    }
}

private fun starUnit(stars: Long): String = if (stars == 1L) "Star" else "Stars"

private fun chatToMessageSender(
    chat: ChatModel,
    manager: TelegramManager,
): TdApi.MessageSender =
    if (chat.chatType == ChatType.DIRECT) {
        TdApi.MessageSenderUser(manager.getDirectChatUserId(chat.id) ?: chat.id)
    } else {
        TdApi.MessageSenderChat(chat.id)
    }

private fun extractMessageReceiverOwner(content: TdApi.MessageContent?): TdApi.MessageSender? =
    when (content) {
        is TdApi.MessageGift -> content.receiverId
        is TdApi.MessageUpgradedGift -> content.receiverId
        else -> null
    }

private fun summarySender(summary: StarGiftPolicy.ReceivedGiftSummary): TdApi.MessageSender? =
    when {
        summary.senderUserId > 0L -> TdApi.MessageSenderUser(summary.senderUserId)
        summary.senderChatId != 0L -> TdApi.MessageSenderChat(summary.senderChatId)
        else -> null
    }

private fun resolveSenderInfo(
    senderId: TdApi.MessageSender?,
    chats: List<ChatModel>,
): Triple<String, Long, Long> =
    when (senderId) {
        is TdApi.MessageSenderUser -> {
            val label =
                chats.firstOrNull { it.id == senderId.userId }?.title?.trim().orEmpty()
                    .ifEmpty { "User ${senderId.userId}" }
            Triple(label, senderId.userId, 0L)
        }
        is TdApi.MessageSenderChat -> {
            val label =
                chats.firstOrNull { it.id == senderId.chatId }?.title?.trim().orEmpty()
                    .ifEmpty { "Chat ${senderId.chatId}" }
            Triple(label, 0L, senderId.chatId)
        }
        else -> Triple("", 0L, 0L)
    }

private fun mapMessageToSummary(
    message: TdApi.Message,
    chats: List<ChatModel>,
): StarGiftPolicy.ReceivedGiftSummary? =
    when (val content = message.content) {
        is TdApi.MessageGift -> {
            val (senderLabel, senderUserId, senderChatId) = resolveSenderInfo(content.senderId, chats)
            StarGiftPolicy.ReceivedGiftSummary(
                receivedGiftId = content.receivedGiftId.orEmpty(),
                senderLabel = senderLabel,
                senderUserId = senderUserId,
                senderChatId = senderChatId,
                emoji = content.gift?.sticker?.emoji.orEmpty(),
                starCount = content.gift?.starCount ?: 0L,
                sellStarCount = content.sellStarCount,
                upgradeStarCount = content.gift?.upgradeStarCount ?: 0L,
                prepaidUpgradeStarCount = content.prepaidUpgradeStarCount,
                isUpgraded = content.wasUpgraded,
                uniqueNumber = content.uniqueGiftNumber,
                isSaved = content.isSaved,
                isPrivate = content.isPrivate,
                canBeUpgraded = content.canBeUpgraded,
                wasConverted = content.wasConverted,
                wasRefunded = content.wasRefunded,
                date = message.date,
                noteText = content.text?.text.orEmpty(),
            )
        }
        is TdApi.MessageUpgradedGift -> {
            val (senderLabel, senderUserId, senderChatId) = resolveSenderInfo(content.senderId, chats)
            val upgraded = content.gift
            StarGiftPolicy.ReceivedGiftSummary(
                receivedGiftId = content.receivedGiftId.orEmpty(),
                senderLabel = senderLabel,
                senderUserId = senderUserId,
                senderChatId = senderChatId,
                emoji = upgraded?.model?.sticker?.emoji.orEmpty(),
                title = upgraded?.title.orEmpty(),
                isUpgraded = true,
                uniqueNumber = upgraded?.number ?: 0,
                isSaved = content.isSaved,
                isPrivate = content.isPrivate,
                date = message.date,
                noteText = content.text?.text.orEmpty(),
                modelName = upgraded?.model?.name.orEmpty(),
                symbolName = upgraded?.symbol?.name.orEmpty(),
                backdropName = upgraded?.backdrop?.name.orEmpty(),
            )
        }
        else -> null
    }

private fun mapReceivedGiftToSummary(
    received: TdApi.ReceivedGift,
    chats: List<ChatModel>,
): StarGiftPolicy.ReceivedGiftSummary {
    val (senderLabel, senderUserId, senderChatId) = resolveSenderInfo(received.senderId, chats)
    val regular = (received.gift as? TdApi.SentGiftRegular)?.gift
    val upgraded = (received.gift as? TdApi.SentGiftUpgraded)?.gift
    return StarGiftPolicy.ReceivedGiftSummary(
        receivedGiftId = received.receivedGiftId.orEmpty(),
        senderLabel = senderLabel,
        senderUserId = senderUserId,
        senderChatId = senderChatId,
        emoji = upgraded?.model?.sticker?.emoji ?: regular?.sticker?.emoji.orEmpty(),
        title = upgraded?.title.orEmpty(),
        starCount = regular?.starCount ?: 0L,
        sellStarCount = received.sellStarCount,
        upgradeStarCount = regular?.upgradeStarCount ?: 0L,
        prepaidUpgradeStarCount = received.prepaidUpgradeStarCount,
        isUpgraded = upgraded != null,
        uniqueNumber = upgraded?.number ?: received.uniqueGiftNumber,
        isSaved = received.isSaved,
        isPinned = received.isPinned,
        isPrivate = received.isPrivate,
        canBeUpgraded = received.canBeUpgraded,
        wasRefunded = received.wasRefunded,
        date = received.date,
        noteText = received.text?.text.orEmpty(),
        modelName = upgraded?.model?.name.orEmpty(),
        symbolName = upgraded?.symbol?.name.orEmpty(),
        backdropName = upgraded?.backdrop?.name.orEmpty(),
    )
}

private fun mapAvailableGift(available: TdApi.AvailableGift): StarGiftPolicy.AvailableGiftSummary? {
    val gift = available.gift ?: return null
    val limits = gift.overallLimits
    return StarGiftPolicy.AvailableGiftSummary(
        giftId = gift.id,
        emoji = gift.sticker?.emoji.orEmpty(),
        title = available.title.orEmpty(),
        starCount = gift.starCount,
        remainingCount = limits?.remainingCount ?: 0,
        totalCount = limits?.totalCount ?: 0,
        isPremium = gift.isPremium,
        isForBirthday = gift.isForBirthday,
        upgradeStarCount = gift.upgradeStarCount,
    )
}
