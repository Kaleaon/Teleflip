package com.teleflip.app.ui

import android.text.format.DateFormat
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DirectMessagesLabels
import com.teleflip.app.model.DirectMessagesPolicy
import com.teleflip.app.model.DirectMessagesTopicModel
import com.teleflip.app.telegram.TelegramManager
import java.util.Calendar
import java.util.Date

/** Host seam for [DirectMessagesTopicDialogs]. */
interface DirectMessagesTopicHost {
    fun openConversation(
        chat: ChatModel,
        forceConversation: Boolean = false,
    )

    fun showDirectMessagesSettings(channelChat: ChatModel)
}

/**
 * Keypad-first Admin Direct Messages Topics inbox using [OptionsMenuDialog].
 * Mirrors [ForumTopicDialogs] and matches the approved OLED flip-phone layout:
 * pricing banner, D-pad focusable subscriber topic rows with unread counts and
 * latest message snippets, a Direct Messages Settings row, and Settings/Open/Back
 * softkeys.
 */
class DirectMessagesTopicDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: DirectMessagesTopicHost,
) {
    fun showTopicsInbox(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadDirectMessagesTopics(chat.id) { rawTopics, error ->
            if (isActivityGone()) return@loadDirectMessagesTopics
            if (error != null && rawTopics.isEmpty()) {
                notify(error, true)
            }
            val topics = DirectMessagesPolicy.sortTopics(rawTopics)
            showTopicsDialog(chat, topics)
        }
    }

    private fun showTopicsDialog(
        chat: ChatModel,
        topics: List<DirectMessagesTopicModel>,
    ) {
        val options = mutableListOf<MenuOption>()
        topics.forEach { topic ->
            val formattedTime = formatTopicTime(topic.lastMessageDateSeconds)
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = DirectMessagesLabels.topicRowTitle(topic, chat.activeTopicId, formattedTime),
                    subtitle = DirectMessagesLabels.topicRowSubtitle(topic),
                    centerSoftkeyLabel = "Open",
                ) {
                    telegramManager.selectDirectMessagesTopic(chat.id, topic.topicId, topic.senderName)
                    val updatedChat =
                        chat
                            .copy(
                                activeTopicId = topic.topicId,
                                activeTopicName = topic.senderName,
                            )
                            .withSecondaryMetadata { m ->
                                m.copy(
                                    isDirectMessagesGroup = true,
                                    isAdministeredDirectMessagesGroup = true,
                                )
                            }
                    host.openConversation(updatedChat, forceConversation = true)
                },
            )
        }
        options.add(
            MenuOption(
                id = options.size + 1,
                title = DirectMessagesLabels.SETTINGS_ROW_TITLE,
                subtitle = DirectMessagesLabels.SETTINGS_ROW_SUBTITLE,
                centerSoftkeyLabel = "Select",
            ) {
                openParentChannelSettings(chat)
            },
        )
        var dialogRef: OptionsMenuDialog? = null
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = DirectMessagesLabels.inboxTitle(chat.title),
                options = options,
                centerSoftkeyLabel = "Open",
                leftLabel = "Settings",
                onLeft = {
                    dialogRef?.dismiss()
                    openParentChannelSettings(chat)
                },
            ).apply {
                subtitleBanner =
                    if (topics.isEmpty()) {
                        "${DirectMessagesLabels.pricingBanner(true, chat.paidMessageStarCount)} · No messages yet"
                    } else {
                        DirectMessagesLabels.pricingBanner(true, chat.paidMessageStarCount)
                    }
                val maxShortcut = options.size.coerceAtMost(9)
                secondaryHint = "D-pad Up/Down to choose thread · Press 1-$maxShortcut"
                hintActionLabel = "Open"
            }
        dialogRef = dialog
        dialog.show()
    }

    private fun openParentChannelSettings(chat: ChatModel) {
        telegramManager.resolveDirectMessagesParentChannel(chat.id) { channelChat, error ->
            if (isActivityGone()) return@resolveDirectMessagesParentChannel
            if (channelChat != null) {
                host.showDirectMessagesSettings(channelChat)
            } else {
                notify(error ?: "Could not open Direct Messages settings", true)
            }
        }
    }

    private fun formatTopicTime(dateSeconds: Int): String {
        if (dateSeconds <= 0) return ""
        val msgCal = Calendar.getInstance().apply { timeInMillis = dateSeconds.toLong() * 1000L }
        val nowCal = Calendar.getInstance()
        val sameDay =
            msgCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
                msgCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val isYesterday =
            msgCal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
                msgCal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> DateFormat.getTimeFormat(activity).format(Date(msgCal.timeInMillis))
            isYesterday -> "Yesterday"
            else -> DateFormat.getDateFormat(activity).format(Date(msgCal.timeInMillis))
        }
    }

    private fun isActivityGone(): Boolean = activity.isFinishing || activity.isDestroyed
}
