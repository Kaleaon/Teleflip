package com.teleflip.app.ui

import android.os.Build
import android.os.Environment
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.media.MediaStoreMediaScanner
import com.teleflip.app.media.PickedMediaItem
import com.teleflip.app.media.RecentAttachmentScanner
import com.teleflip.app.media.stagePickedMediaPath
import com.teleflip.app.model.AvailableMessageSender
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DiceGamePolicy
import com.teleflip.app.model.LinkPreviewSendPolicy
import com.teleflip.app.model.MessageEffectPickerPolicy
import com.teleflip.app.model.ScheduleSendPolicy
import com.teleflip.app.model.SendAsPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.storage.LegacyPublicStorage
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

/** Delivery choices returned by [SendOptionsDialogs.showMediaDeliveryMenu]. */
data class MediaDeliverySelection(
    val disableNotification: Boolean = false,
    val schedulingState: TdApi.MessageSchedulingState? = null,
    val hasSpoiler: Boolean = false,
    val isViewOnce: Boolean = false,
    val showCaptionAboveMedia: Boolean = false,
    val sendWithoutCompression: Boolean = false,
)

/**
 * Host seams for [SendOptionsDialogs]: the outbound dispatch itself
 * (compose-box text, reply/edit state, slow-mode gate) and the
 * compose-box / system-picker access stay in `MainActivity`.
 */
interface SendOptionsHost {
    fun dispatchOutbound(
        chat: ChatModel,
        disableNotification: Boolean = false,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState? = null,
        disableLinkPreview: Boolean = false,
        effectId: Long = 0L,
    )

    fun draftText(): String

    fun isEditing(): Boolean

    fun clearDraft()

    fun launchVideoPicker()

    /** Active reply target id, 0 when not replying; media sends carry it. */
    fun activeReplyMessageId(): Long = 0L

    /** Clear reply mode after a media send consumed the reply target. */
    fun clearReplyOrEditMode() {}
}

/**
 * Send-options menus: silent / scheduled / no-link-preview /
 * message-effect sends, dice games, poll creation, and the
 * send-video-or-GIF picker.
 *
 * CODE-01 slice 4 (standards gap list §5): extracted verbatim from
 * `MainActivity`. The dispatch, draft/edit state, and the system
 * video picker arrive through [SendOptionsHost]; toasts go through
 * [notify]. Behaviour unchanged: the same menus, the same
 * `TelegramManager` calls, the same toasts.
 */
class SendOptionsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: SendOptionsHost,
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)? = null,
) {
    private val defaultLegacyVideoScanner: suspend (List<File?>, Set<String>) -> List<File> = { dirs, allowedExts ->
        RecentAttachmentScanner.scanRecentFiles(roots = dirs, allowedExtensions = allowedExts)
    }

    internal var scanRecentVideos: suspend (List<File?>, Set<String>) -> List<File> =
        defaultLegacyVideoScanner

    internal var scanRecentMediaStoreVideos: suspend (Set<String>) -> List<PickedMediaItem> = { allowedExts ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStoreMediaScanner.scanRecentVideosOrGifs(activity, allowedExts)
        } else {
            emptyList()
        }
    }

    fun showSendOptionsMenu(chat: ChatModel) {
        val currentChat = latestChat(chat)
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, UiText.resource(R.string.menu_send_options_dialogs_send_silently)) {
                host.dispatchOutbound(currentChat, disableNotification = true)
            },
        )
        options.add(
            MenuOption(2, UiText.resource(R.string.menu_send_options_dialogs_schedule_message)) {
                showScheduleTimePickerMenu(currentChat) { schedulingState ->
                    host.dispatchOutbound(currentChat, schedulingState = schedulingState)
                }
            },
        )
        options.add(
            MenuOption(3, UiText.resource(R.string.menu_send_options_dialogs_send_normally)) {
                host.dispatchOutbound(currentChat, disableNotification = false)
            },
        )
        if (currentChat.hasMessageSenderChoice) {
            options.add(
                MenuOption(options.size + 1, SendAsPolicy.menuLabel(currentChat)) {
                    showSendAsPicker(currentChat)
                },
            )
        }
        // B2 step 2: offer the bare-link send only when the draft
        // holds a link TDLib would preview (never while editing).
        val draft = host.draftText()
        if (LinkPreviewSendPolicy.shouldOfferNoPreview(draft, host.isEditing())) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_send_without_link_preview)) {
                    host.dispatchOutbound(currentChat, disableLinkPreview = true)
                },
            )
        }
        // B13 slice 2: attach a message effect to this text send.
        // Offered only when TDLib has reported available effects
        // and the draft is a fresh (non-edit) message.
        if (MessageEffectPickerPolicy.shouldOffer(
                telegramManager.availableMessageEffectIds.value,
                draft,
                host.isEditing(),
            )
        ) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_send_with_message_effect)) {
                    showMessageEffectPicker(currentChat)
                },
            )
        }
        OptionsMenuDialog(activity, "Send Options", options).show()
    }

    fun showSendAsPicker(chat: ChatModel) {
        val currentChat = latestChat(chat)
        telegramManager.getChatAvailableMessageSenders(currentChat.id) { senders, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (error != null) {
                    notify(error, true)
                    return@runOnUiThread
                }
                if (senders.isNullOrEmpty()) {
                    notify("No selectable message senders available", true)
                    return@runOnUiThread
                }
                val refreshedChat = latestChat(currentChat)
                val userIsPremium = telegramManager.currentUserIsPremium
                val activeIndex = SendAsPolicy.activeIndex(refreshedChat, senders)
                val options =
                    senders.mapIndexed { index, sender ->
                        val isActive = index == activeIndex
                        MenuOption(
                            id = index + 1,
                            title = SendAsPolicy.rowTitle(sender, isActive),
                            subtitle = SendAsPolicy.rowSubtitle(sender, isActive),
                        ) {
                            handleSendAsSelection(refreshedChat, sender, isActive, userIsPremium)
                        }
                    }
                val dialog = OptionsMenuDialog(activity, "Send As", options)
                dialog.subtitleBanner = SendAsPolicy.bannerText(refreshedChat, senders)
                dialog.initialFocusIndex = activeIndex.coerceAtLeast(0)
                dialog.show()
            }
        }
    }

    private fun handleSendAsSelection(
        chat: ChatModel,
        sender: AvailableMessageSender,
        isActive: Boolean,
        userIsPremium: Boolean,
    ) {
        if (sender.needsPremium && !userIsPremium) {
            notify("Posting as ${sender.displayName} requires Telegram Premium", true)
            return
        }
        if (isActive) {
            notify("Already sending as ${sender.displayName}", false)
            return
        }
        telegramManager.setChatMessageSender(chat.id, sender) { ok, error ->
            activity.runOnUiThread {
                if (ok) {
                    notify("Sending as ${sender.displayName}", false)
                } else {
                    notify(error ?: "Unable to change sender", true)
                }
            }
        }
    }

    private fun latestChat(chat: ChatModel): ChatModel = telegramManager.chats?.value?.firstOrNull { it.id == chat.id } ?: chat

    /**
     * B13 slice 2: D-pad list of the effects TDLib says Joe can
     * attach to a text message. Premium effects are labelled and
     * refuse with a toast on a non-Premium account instead of
     * failing the whole send server-side.
     */
    private fun showMessageEffectPicker(chat: ChatModel) {
        telegramManager.messageEffectChoices { entries ->
            activity.runOnUiThread {
                if (entries.isEmpty()) {
                    notify("No message effects available", false)
                    return@runOnUiThread
                }
                val userIsPremium = telegramManager.currentUserIsPremium
                val options =
                    entries.mapIndexed { index, entry ->
                        MenuOption(
                            index + 1,
                            MessageEffectPickerPolicy.rowLabel(entry, userIsPremium),
                        ) {
                            if (MessageEffectPickerPolicy.canSend(entry, userIsPremium)) {
                                host.dispatchOutbound(
                                    chat,
                                    effectId = entry.id,
                                )
                            } else {
                                notify(
                                    "That effect needs Telegram Premium",
                                    true,
                                )
                            }
                        }
                    }
                OptionsMenuDialog(activity, "Message Effect", options).show()
            }
        }
    }

    @Suppress("LongParameterList")
    fun showMediaDeliveryMenu(
        chat: ChatModel,
        title: String,
        normalLabel: String,
        allowSpoiler: Boolean = false,
        allowViewOnce: Boolean = false,
        allowCaptionAbove: Boolean = false,
        allowUncompressed: Boolean = false,
        uncompressedLabel: String = activity.getString(R.string.menu_send_options_send_without_compression),
        captionPreview: String = "",
        onCancel: (() -> Unit)? = null,
        onSelected: (MediaDeliverySelection) -> Unit,
    ) {
        val state = MediaDeliveryMenuState()
        val canViewOnce = allowViewOnce && chat.chatType == ChatType.DIRECT && !chat.isSecretChat
        var dialogRef: OptionsMenuDialog? = null

        fun refreshDialog() {
            dialogRef?.secondaryHint =
                if (state.sendWithoutCompression) {
                    activity.getString(R.string.menu_send_options_uncompressed_hint)
                } else {
                    null
                }
            dialogRef?.updateOptions(
                buildMediaDeliveryOptions(
                    chat = chat,
                    normalLabel = normalLabel,
                    uncompressedLabel = uncompressedLabel,
                    allowUncompressed = allowUncompressed,
                    allowSpoiler = allowSpoiler,
                    allowCaptionAbove = allowCaptionAbove,
                    canViewOnce = canViewOnce,
                    state = state,
                    onRefresh = ::refreshDialog,
                    onDismiss = { dialogRef?.dismiss() },
                    onCancel = onCancel,
                    onSelected = onSelected,
                ),
                preserveFocus = true,
            )
        }

        val initialOptions =
            buildMediaDeliveryOptions(
                chat = chat,
                normalLabel = normalLabel,
                uncompressedLabel = uncompressedLabel,
                allowUncompressed = allowUncompressed,
                allowSpoiler = allowSpoiler,
                allowCaptionAbove = allowCaptionAbove,
                canViewOnce = canViewOnce,
                state = state,
                onRefresh = ::refreshDialog,
                onDismiss = { dialogRef?.dismiss() },
                onCancel = onCancel,
                onSelected = onSelected,
            )
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = title,
                options = initialOptions,
                onCancel = onCancel,
                dismissOnSelect = false,
                centerSoftkeyLabel = "Toggle",
                leftLabel = "Send",
                onLeft = {
                    dialogRef?.dismiss()
                    onSelected(state.toSelection())
                },
            )
        val trimmedCaption = captionPreview.trim()
        if (trimmedCaption.isNotEmpty()) {
            dialog.subtitleBanner = "Caption: \"$trimmedCaption\""
        }
        dialogRef = dialog
        dialog.show()
    }

    @Suppress("LongParameterList")
    private fun buildMediaDeliveryOptions(
        chat: ChatModel,
        normalLabel: String,
        uncompressedLabel: String,
        allowUncompressed: Boolean,
        allowSpoiler: Boolean,
        allowCaptionAbove: Boolean,
        canViewOnce: Boolean,
        state: MediaDeliveryMenuState,
        onRefresh: () -> Unit,
        onDismiss: () -> Unit,
        onCancel: (() -> Unit)?,
        onSelected: (MediaDeliverySelection) -> Unit,
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        val compatible = !state.sendWithoutCompression
        val primaryLabel = if (state.sendWithoutCompression) uncompressedLabel else normalLabel
        options.add(
            MenuOption(id = options.size + 1, title = primaryLabel, centerSoftkeyLabel = "Send") {
                onDismiss()
                onSelected(state.toSelection())
            },
        )
        if (allowUncompressed) {
            options.add(
                mediaToggleOption(
                    id = options.size + 1,
                    titleRes = R.string.menu_send_options_send_without_compression,
                    checked = state.sendWithoutCompression,
                    isInteractive = true,
                ) {
                    state.toggleUncompressed()
                    onRefresh()
                },
            )
        }
        if (allowSpoiler) {
            options.add(
                mediaToggleOption(
                    id = options.size + 1,
                    titleRes = R.string.menu_send_options_hide_with_spoiler,
                    checked = compatible && state.hasSpoiler,
                    isInteractive = compatible,
                ) {
                    state.hasSpoiler = !state.hasSpoiler
                    onRefresh()
                },
            )
        }
        if (allowCaptionAbove) {
            options.add(
                mediaToggleOption(
                    id = options.size + 1,
                    titleRes = R.string.menu_send_options_caption_above_media,
                    checked = compatible && state.showCaptionAboveMedia,
                    isInteractive = compatible,
                ) {
                    state.showCaptionAboveMedia = !state.showCaptionAboveMedia
                    onRefresh()
                },
            )
        }
        options.add(
            mediaToggleOption(
                id = options.size + 1,
                titleRes = R.string.menu_send_options_send_silently_plain,
                checked = state.disableNotification,
                isInteractive = true,
            ) {
                state.disableNotification = !state.disableNotification
                onRefresh()
            },
        )
        if (canViewOnce) {
            options.add(
                mediaToggleOption(
                    id = options.size + 1,
                    titleRes = R.string.menu_send_options_view_once_plain,
                    checked = compatible && state.isViewOnce,
                    isInteractive = compatible,
                ) {
                    state.isViewOnce = !state.isViewOnce
                    onRefresh()
                },
            )
        }
        options.add(
            MenuOption(
                id = options.size + 1,
                title = UiText.resource(R.string.menu_send_options_schedule_send_plain),
                centerSoftkeyLabel = "Select",
                trailingLabel = "›",
            ) {
                onDismiss()
                showScheduleTimePickerMenu(chat, onCancel = onCancel) { schedulingState ->
                    onSelected(state.toSelection(schedulingState))
                }
            },
        )
        return options
    }

    private fun mediaToggleOption(
        id: Int,
        titleRes: Int,
        checked: Boolean,
        isInteractive: Boolean,
        onToggle: () -> Unit,
    ): MenuOption =
        MenuOption(
            id = id,
            title = UiText.resource(titleRes),
            centerSoftkeyLabel = "Toggle",
            isInteractive = isInteractive,
            trailingLabel = if (checked) "ON" else "OFF",
            trailingActive = checked,
            action = onToggle,
        )

    private class MediaDeliveryMenuState {
        var hasSpoiler: Boolean = false
        var showCaptionAboveMedia: Boolean = false
        var disableNotification: Boolean = false
        var isViewOnce: Boolean = false
        var sendWithoutCompression: Boolean = false

        fun toggleUncompressed() {
            sendWithoutCompression = !sendWithoutCompression
            if (sendWithoutCompression) {
                hasSpoiler = false
                showCaptionAboveMedia = false
                isViewOnce = false
            }
        }

        fun toSelection(schedulingState: TdApi.MessageSchedulingState? = null): MediaDeliverySelection =
            MediaDeliverySelection(
                disableNotification = disableNotification,
                schedulingState = schedulingState,
                hasSpoiler = !sendWithoutCompression && hasSpoiler,
                isViewOnce = !sendWithoutCompression && isViewOnce,
                showCaptionAboveMedia = !sendWithoutCompression && showCaptionAboveMedia,
                sendWithoutCompression = sendWithoutCompression,
            )
    }

    fun showScheduleTimePickerMenu(
        chat: ChatModel,
        onCancel: (() -> Unit)? = null,
        onScheduleSelected: (TdApi.MessageSchedulingState) -> Unit,
    ) {
        showSharedScheduleTimePickerMenu(
            activity = activity,
            chat = chat,
            notify = notify,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onCancel = onCancel,
            onScheduleSelected = onScheduleSelected,
        )
    }

    /** Dice games (parity queue C8): pick a game, Telegram rolls it. */
    fun showDiceGameMenu(chat: ChatModel) {
        val options =
            DiceGamePolicy.games.mapIndexed { index, game ->
                MenuOption(index + 1, DiceGamePolicy.menuLabel(game)) {
                    confirmPaidSend(chat) { paidStarCount ->
                        telegramManager.sendDice(chat.id, game.emoji, paidMessageStarCount = paidStarCount)
                        notify("${game.emoji} ${game.name} sent — rolling!", false)
                    }
                }
            }
        OptionsMenuDialog(activity, "Dice / Games", options).show()
    }

    fun showCreatePollDialog(chat: ChatModel) {
        commitInputEngines()
        PollDialog(
            context = activity,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onCreatePoll = { question, pollOptions, isAnonymous, isQuiz, correctIndex, explanation, allowsMultipleAnswers, allowAddingOptions ->
                val kind = if (isQuiz) "Quiz" else "Poll"
                showMediaDeliveryMenu(
                    chat = chat,
                    title = "Send $kind",
                    normalLabel = "📊 Send $kind",
                    allowSpoiler = false,
                ) { selection ->
                    confirmPaidSend(chat) { paidStarCount ->
                        telegramManager.sendPoll(
                            chatId = chat.id,
                            question = question,
                            options = pollOptions,
                            isAnonymous = isAnonymous,
                            isQuiz = isQuiz,
                            correctOptionIndex = correctIndex,
                            explanation = explanation,
                            allowsMultipleAnswers = allowsMultipleAnswers,
                            allowAddingOptions = allowAddingOptions,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            paidMessageStarCount = paidStarCount,
                        )
                        val toast =
                            when {
                                selection.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline -> "$kind scheduled for when online!"
                                selection.schedulingState != null -> "$kind scheduled!"
                                selection.disableNotification -> "$kind sent silently!"
                                else -> "$kind published!"
                            }
                        notify(toast, false)
                    }
                }
            },
        ).show()
    }

    fun showCreateChecklistDialog(chat: ChatModel) {
        commitInputEngines()
        if (!telegramManager.currentUserIsPremium) {
            notify("Creating checklists requires Telegram Premium", true)
            return
        }
        ChecklistDialog(
            context = activity,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onCreateChecklist = { title, tasks, othersCanAddTasks, othersCanMarkTasksAsDone ->
                showMediaDeliveryMenu(
                    chat = chat,
                    title = "Send Checklist",
                    normalLabel = "☑️ Send Checklist",
                    allowSpoiler = false,
                ) { selection ->
                    telegramManager.sendChecklist(
                        chatId = chat.id,
                        title = title,
                        tasks = tasks,
                        othersCanAddTasks = othersCanAddTasks,
                        othersCanMarkTasksAsDone = othersCanMarkTasksAsDone,
                        disableNotification = selection.disableNotification,
                        schedulingState = selection.schedulingState,
                    )
                    val toast =
                        when {
                            selection.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline ->
                                "Checklist scheduled for when online!"
                            selection.schedulingState != null -> "Checklist scheduled!"
                            selection.disableNotification -> "Checklist sent silently!"
                            else -> "Checklist published!"
                        }
                    notify(toast, false)
                }
            },
        ).show()
    }

    fun showSendVideoOrGifPicker(chat: ChatModel) {
        val allowedExts = VIDEO_OR_GIF_EXTENSIONS
        val browseOption =
            MenuOption(1, UiText.resource(R.string.menu_send_options_dialogs_browse_system_videos_gifs)) {
                try {
                    host.launchVideoPicker()
                } catch (e: Exception) {
                    notify("System video picker unavailable", true)
                }
            }
        val caption = host.draftText().trim()
        val loadingOption = MenuOption(2, UiText.resource(R.string.menu_send_options_dialogs_loading_recent_videos)) {}
        val dialog = OptionsMenuDialog(activity, "Send Video", listOf(browseOption, loadingOption))
        var scanJob: Job? = null
        dialog.setOnDismissListener { scanJob?.cancel() }
        dialog.show()
        scanJob =
            activity.lifecycleScope.launch(CoroutineFailureHandler.handler("SendOptionsDialogs")) {
                val recentItems =
                    withContext(Dispatchers.IO) {
                        loadRecentVideos(allowedExts)
                    }
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@launch
                val options = mutableListOf(browseOption)
                recentItems.forEach { item ->
                    val isGif = item.extension.equals("gif", ignoreCase = true)
                    val icon = if (isGif) "🎞️" else "📹"
                    options.add(
                        MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_option, icon, item.name)) {
                            showVideoOrGifSendOptions(chat, item, isGif, caption)
                        },
                    )
                }
                dialog.updateOptions(options, preserveFocus = true)
            }
    }

    private suspend fun loadRecentVideos(allowedExts: Set<String>): List<PickedMediaItem> {
        if (scanRecentVideos === defaultLegacyVideoScanner && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return scanRecentMediaStoreVideos(allowedExts)
        }
        val searchDirs =
            LegacyPublicStorage.publicDirectories(
                Environment.DIRECTORY_MOVIES,
                Environment.DIRECTORY_DCIM,
                Environment.DIRECTORY_DOWNLOADS,
            )
        return scanRecentVideos(searchDirs, allowedExts).map(PickedMediaItem::fromFile)
    }

    private fun showVideoOrGifSendOptions(
        chat: ChatModel,
        item: PickedMediaItem,
        isGif: Boolean,
        caption: String,
    ) {
        val kind = if (isGif) "GIF" else "video"
        val normalLabel = if (isGif) "🎞️ Send GIF" else "📹 Send Video"
        val title = if (isGif) "Send GIF" else "Send Video"
        showMediaDeliveryMenu(
            chat = chat,
            title = title,
            normalLabel = normalLabel,
            allowSpoiler = true,
            allowViewOnce = !isGif,
            allowCaptionAbove = caption.isNotEmpty(),
            allowUncompressed = !isGif,
            captionPreview = caption,
        ) { selection ->
            confirmPaidSend(chat) { paidStarCount ->
                stagePickedMediaPath(activity, "SendOptionsDialogs", item, notify) { filePath ->
                    if (isGif) {
                        telegramManager.sendAnimation(
                            chat.id,
                            filePath,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            hasSpoiler = selection.hasSpoiler,
                            replyToMessageId = host.activeReplyMessageId(),
                            paidMessageStarCount = paidStarCount,
                            showCaptionAboveMedia = selection.showCaptionAboveMedia,
                        )
                    } else if (selection.sendWithoutCompression) {
                        telegramManager.sendDocument(
                            chat.id,
                            filePath,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            replyToMessageId = host.activeReplyMessageId(),
                            paidMessageStarCount = paidStarCount,
                            disableContentTypeDetection = true,
                        )
                    } else {
                        telegramManager.sendVideo(
                            chat.id,
                            filePath,
                            0,
                            caption,
                            disableNotification = selection.disableNotification,
                            schedulingState = selection.schedulingState,
                            hasSpoiler = selection.hasSpoiler,
                            replyToMessageId = host.activeReplyMessageId(),
                            isViewOnce = selection.isViewOnce,
                            paidMessageStarCount = paidStarCount,
                            showCaptionAboveMedia = selection.showCaptionAboveMedia,
                        )
                    }
                    notify(formatMediaDeliveryToast(kind, item.name, selection), false)
                    if (host.activeReplyMessageId() != 0L) host.clearReplyOrEditMode()
                    if (caption.isNotEmpty()) {
                        host.clearDraft()
                    }
                }
            }
        }
    }

    private fun confirmPaidSend(
        chat: ChatModel,
        onConfirm: (Long) -> Unit,
    ) {
        val coordinator = paidMessageSendCoordinator?.invoke()
        if (coordinator != null) {
            coordinator.confirmAndSend(chat = chat, messageCount = 1, onConfirm = onConfirm)
        } else {
            onConfirm(0L)
        }
    }

    companion object {
        private val VIDEO_OR_GIF_EXTENSIONS = setOf("mp4", "mkv", "webm", "3gp", "gif")
    }
}

internal fun showSharedScheduleTimePickerMenu(
    activity: AppCompatActivity,
    chat: ChatModel,
    notify: (String, Boolean) -> Unit,
    timeoutMs: Long,
    onCancel: (() -> Unit)? = null,
    onScheduleSelected: (TdApi.MessageSchedulingState) -> Unit,
) {
    val options = mutableListOf<MenuOption>()
    val nowSec = (System.currentTimeMillis() / 1000).toInt()

    options.add(
        MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_in_10_minutes)) {
            onScheduleSelected(TdApi.MessageSchedulingStateSendAtDate(nowSec + 10 * 60, 0))
        },
    )
    options.add(
        MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_in_30_minutes)) {
            onScheduleSelected(TdApi.MessageSchedulingStateSendAtDate(nowSec + 30 * 60, 0))
        },
    )
    options.add(
        MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_in_1_hour)) {
            onScheduleSelected(TdApi.MessageSchedulingStateSendAtDate(nowSec + 60 * 60, 0))
        },
    )
    options.add(
        MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_tomorrow_morning_09_00_am)) {
            val calendar = java.util.Calendar.getInstance()
            calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            calendar.set(java.util.Calendar.HOUR_OF_DAY, 9)
            calendar.set(java.util.Calendar.MINUTE, 0)
            calendar.set(java.util.Calendar.SECOND, 0)
            val sendAtDate = (calendar.timeInMillis / 1000).toInt()
            onScheduleSelected(TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0))
        },
    )
    if (ScheduleSendPolicy.supportsSendWhenOnline(chat)) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_send_when_online)) {
                onScheduleSelected(TdApi.MessageSchedulingStateSendWhenOnline())
            },
        )
    }
    options.add(
        MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_enter_date_time)) {
            ScheduleDateTimeDialog(
                context = activity,
                timeoutMs = timeoutMs,
                onError = { message -> notify(message, true) },
                onCancel = onCancel,
                onScheduleSelected = onScheduleSelected,
            ).show()
        },
    )
    options.add(
        MenuOption(options.size + 1, UiText.resource(R.string.menu_send_options_dialogs_custom_delay_minutes)) {
            showCustomScheduleDelayDialog(activity, notify, onCancel, onScheduleSelected)
        },
    )
    OptionsMenuDialog(activity, "Schedule Message", options, onCancel = onCancel).show()
}

private fun showCustomScheduleDelayDialog(
    activity: AppCompatActivity,
    notify: (String, Boolean) -> Unit,
    onCancel: (() -> Unit)?,
    onScheduleSelected: (TdApi.MessageSchedulingState) -> Unit,
) {
    KeypadTextDialog(activity, "Schedule delay in minutes", numeric = true, onCancel = onCancel) { value ->
        val minutes = value.trim().toLongOrNull()
        val now = System.currentTimeMillis() / 1000
        if (minutes == null || minutes !in 1..525600 || now + minutes * 60 > Int.MAX_VALUE) {
            notify("Choose 1–525600 minutes", false)
            onCancel?.invoke()
        } else {
            onScheduleSelected(TdApi.MessageSchedulingStateSendAtDate((now + minutes * 60).toInt(), 0))
        }
    }.show()
}

internal fun formatMediaDeliveryToast(
    kind: String,
    fileName: String?,
    selection: MediaDeliverySelection,
): String {
    val suffix = if (fileName.isNullOrEmpty()) "…" else ": $fileName"
    if (selection.sendWithoutCompression) {
        return when {
            selection.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline ->
                "Scheduling $kind without compression for when online$suffix"
            selection.schedulingState != null -> "Scheduling $kind without compression$suffix"
            selection.disableNotification -> "Sending $kind silently without compression$suffix"
            else -> "Sending $kind without compression$suffix"
        }
    }
    return when {
        selection.isViewOnce -> "Sending view-once $kind$suffix"
        selection.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline -> "Scheduling $kind for when online$suffix"
        selection.schedulingState != null -> "Scheduling $kind$suffix"
        selection.disableNotification -> "Sending silent $kind$suffix"
        selection.hasSpoiler -> "Sending spoiler $kind$suffix"
        else -> "Sending $kind$suffix"
    }
}
