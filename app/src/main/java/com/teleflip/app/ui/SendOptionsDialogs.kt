package com.teleflip.app.ui

import android.os.Environment
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DiceGamePolicy
import com.teleflip.app.model.LinkPreviewSendPolicy
import com.teleflip.app.model.MessageEffectPickerPolicy
import com.teleflip.app.telegram.TelegramManager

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
) {
    fun showSendOptionsMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, "🔕 Send Silently") {
                host.dispatchOutbound(chat, disableNotification = true)
            },
        )
        options.add(
            MenuOption(2, "📅 Schedule Message") {
                showScheduleTimePickerMenu(chat)
            },
        )
        options.add(
            MenuOption(3, "✉️ Send Normally") {
                host.dispatchOutbound(chat, disableNotification = false)
            },
        )
        // B2 step 2: offer the bare-link send only when the draft
        // holds a link TDLib would preview (never while editing).
        val draft = host.draftText()
        if (LinkPreviewSendPolicy.shouldOfferNoPreview(draft, host.isEditing())) {
            options.add(
                MenuOption(options.size + 1, "🔗 Send Without Link Preview") {
                    host.dispatchOutbound(chat, disableLinkPreview = true)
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
                MenuOption(options.size + 1, "✨ Send With Message Effect...") {
                    showMessageEffectPicker(chat)
                },
            )
        }
        OptionsMenuDialog(activity, "Send Options", options).show()
    }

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

    private fun showScheduleTimePickerMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        val nowSec = (System.currentTimeMillis() / 1000).toInt()

        options.add(
            MenuOption(1, "In 10 minutes") {
                val sendAtDate = nowSec + 10 * 60
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                host.dispatchOutbound(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(2, "In 30 minutes") {
                val sendAtDate = nowSec + 30 * 60
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                host.dispatchOutbound(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(3, "In 1 hour") {
                val sendAtDate = nowSec + 60 * 60
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                host.dispatchOutbound(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(4, "Tomorrow morning (09:00 AM)") {
                val calendar = java.util.Calendar.getInstance()
                calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
                calendar.set(java.util.Calendar.HOUR_OF_DAY, 9)
                calendar.set(java.util.Calendar.MINUTE, 0)
                calendar.set(java.util.Calendar.SECOND, 0)
                val sendAtDate = (calendar.timeInMillis / 1000).toInt()
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                host.dispatchOutbound(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(5, "Custom delay (minutes)") {
                showCustomScheduleDelayDialog(chat)
            },
        )
        OptionsMenuDialog(activity, "Schedule Message", options).show()
    }

    private fun showCustomScheduleDelayDialog(chat: ChatModel) {
        KeypadTextDialog(activity, "Schedule delay in minutes", numeric = true) { value ->
            val minutes = value.trim().toLongOrNull()
            val now = System.currentTimeMillis() / 1000
            if (minutes == null || minutes !in 1..525600 || now + minutes * 60 > Int.MAX_VALUE) {
                notify("Choose 1–525600 minutes", false)
            } else {
                host.dispatchOutbound(chat, schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate((now + minutes * 60).toInt(), 0))
            }
        }.show()
    }

    /** Dice games (parity queue C8): pick a game, Telegram rolls it. */
    fun showDiceGameMenu(chat: ChatModel) {
        val options =
            DiceGamePolicy.games.mapIndexed { index, game ->
                MenuOption(index + 1, DiceGamePolicy.menuLabel(game)) {
                    telegramManager.sendDice(chat.id, game.emoji)
                    notify("${game.emoji} ${game.name} sent — rolling!", false)
                }
            }
        OptionsMenuDialog(activity, "Dice / Games", options).show()
    }

    fun showCreatePollDialog(chat: ChatModel) {
        commitInputEngines()
        PollDialog(
            context = activity,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onCreatePoll = { question, pollOptions, isAnonymous, isQuiz, correctIndex, explanation, allowsMultipleAnswers ->
                telegramManager.sendPoll(
                    chatId = chat.id,
                    question = question,
                    options = pollOptions,
                    isAnonymous = isAnonymous,
                    isQuiz = isQuiz,
                    correctOptionIndex = correctIndex,
                    explanation = explanation,
                    allowsMultipleAnswers = allowsMultipleAnswers,
                )
                notify(if (isQuiz) "Quiz published!" else "Poll published!", false)
            },
        ).show()
    }

    fun showSendVideoOrGifPicker(chat: ChatModel) {
        val searchDirs =
            listOf(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            )
        val allowedExts = setOf("mp4", "mkv", "webm", "3gp", "gif")
        val recentFiles =
            searchDirs
                .filterNotNull()
                .filter { it.exists() && it.isDirectory }
                .flatMap { dir ->
                    dir.walkTopDown().maxDepth(2).filter { f ->
                        f.isFile && f.extension.lowercase() in allowedExts
                    }.toList()
                }
                .sortedByDescending { it.lastModified() }
                .take(7)

        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, "📂 Browse System Videos / GIFs...") {
                try {
                    host.launchVideoPicker()
                } catch (e: Exception) {
                    notify("System video picker unavailable", true)
                }
            },
        )
        val caption = host.draftText().trim()
        recentFiles.forEach { file ->
            val isGif = file.extension.equals("gif", ignoreCase = true)
            val icon = if (isGif) "🎞️" else "📹"
            options.add(
                MenuOption(options.size + 1, "$icon ${file.name}") {
                    showVideoOrGifSendOptions(chat, file.absolutePath, file.name, isGif, caption)
                },
            )
        }
        OptionsMenuDialog(activity, "Send Video or GIF", options).show()
    }

    private fun showVideoOrGifSendOptions(
        chat: ChatModel,
        filePath: String,
        fileName: String,
        isGif: Boolean,
        caption: String,
    ) {
        val dispatch = { hasSpoiler: Boolean, isViewOnce: Boolean ->
            if (isGif) {
                telegramManager.sendAnimation(
                    chat.id,
                    filePath,
                    caption,
                    hasSpoiler = hasSpoiler,
                    replyToMessageId = host.activeReplyMessageId(),
                )
                notify(
                    if (hasSpoiler) "Sending spoiler GIF: $fileName" else "Sending GIF: $fileName",
                    false,
                )
            } else {
                telegramManager.sendVideo(
                    chat.id,
                    filePath,
                    0,
                    caption,
                    hasSpoiler = hasSpoiler,
                    replyToMessageId = host.activeReplyMessageId(),
                    isViewOnce = isViewOnce,
                )
                val statusMessage =
                    when {
                        isViewOnce -> "Sending view-once video: $fileName"
                        hasSpoiler -> "Sending spoiler video: $fileName"
                        else -> "Sending video: $fileName"
                    }
                notify(statusMessage, false)
            }
            if (host.activeReplyMessageId() != 0L) host.clearReplyOrEditMode()
            if (caption.isNotEmpty()) {
                host.clearDraft()
            }
        }
        val normalLabel = if (isGif) "🎞️ Send GIF" else "📹 Send Video"
        val title = if (isGif) "Send GIF" else "Send Video"
        val sendOptions =
            buildList {
                add(MenuOption(1, normalLabel) { dispatch(false, false) })
                add(MenuOption(2, "🙈 Send as Spoiler") { dispatch(true, false) })
                if (!isGif && chat.chatType == ChatType.DIRECT && !chat.isSecretChat) {
                    add(MenuOption(3, "1️⃣ Send View Once") { dispatch(false, true) })
                }
            }
        OptionsMenuDialog(activity, title, sendOptions).show()
    }
}
