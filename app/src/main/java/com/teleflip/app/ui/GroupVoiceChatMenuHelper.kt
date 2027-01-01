package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupCallSummary
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/**
 * Group/channel Voice Chat entry menu (Join, Start, Schedule, Start Scheduled)
 * with async `canManageVideoChats` privilege lookup.
 */
object GroupVoiceChatMenuHelper {
    private const val SCHEDULE_15M_SEC = 15 * 60
    private const val SCHEDULE_30M_SEC = 30 * 60
    private const val SCHEDULE_1H_SEC = 60 * 60
    private const val SCHEDULE_24H_SEC = 24 * 60 * 60

    fun showMenu(
        activity: AppCompatActivity,
        telegramManager: TelegramManager,
        chat: ChatModel,
        groupVoiceChatScreen: (() -> GroupVoiceChatScreen)?,
        notify: (String, Boolean) -> Unit,
    ) {
        val latestChat = telegramManager.chats.value.firstOrNull { it.id == chat.id } ?: chat
        val groupCallId = latestChat.videoChatGroupCallId
        val summary = if (groupCallId != 0) telegramManager.groupCallSummaries.value[groupCallId] else null
        val initialOptions =
            buildOptions(
                groupCallId = groupCallId,
                summary = summary,
                canManageVideoChats = false,
                onJoin = { groupVoiceChatScreen?.invoke()?.joinGroupVoiceChat(latestChat, groupCallId) },
                onStartScheduled = {
                    startScheduledAndJoin(telegramManager, latestChat, groupCallId, groupVoiceChatScreen, notify)
                },
                onStartNow = { groupVoiceChatScreen?.invoke()?.startGroupVoiceChat(latestChat) },
                onSchedule = { showScheduleMenu(activity, telegramManager, latestChat, notify) },
            )
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = activity.getString(R.string.menu_voice_chat_title),
                options =
                    if (initialOptions.isNotEmpty()) {
                        initialOptions
                    } else {
                        listOf(MenuOption(1, UiText.resource(R.string.menu_voice_chat_no_active)) {})
                    },
            )
        dialog.show()
        telegramManager.groupCalls.checkCanManageVideoChats(latestChat.id) { canManage ->
            if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@checkCanManageVideoChats
            val updated =
                buildOptions(
                    groupCallId = groupCallId,
                    summary = summary,
                    canManageVideoChats = canManage,
                    onJoin = { groupVoiceChatScreen?.invoke()?.joinGroupVoiceChat(latestChat, groupCallId) },
                    onStartScheduled = {
                        startScheduledAndJoin(telegramManager, latestChat, groupCallId, groupVoiceChatScreen, notify)
                    },
                    onStartNow = { groupVoiceChatScreen?.invoke()?.startGroupVoiceChat(latestChat) },
                    onSchedule = { showScheduleMenu(activity, telegramManager, latestChat, notify) },
                )
            if (updated.isNotEmpty()) {
                dialog.updateOptions(updated, preserveFocus = true)
            }
        }
    }

    fun buildOptions(
        groupCallId: Int,
        summary: GroupCallSummary?,
        canManageVideoChats: Boolean,
        onJoin: () -> Unit = {},
        onStartScheduled: () -> Unit = {},
        onStartNow: () -> Unit = {},
        onSchedule: () -> Unit = {},
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        val scheduledStartDate = summary?.scheduledStartDate ?: 0
        if (groupCallId != 0) {
            options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_voice_chat_join), onJoin))
            if (canManageVideoChats && scheduledStartDate > 0) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_voice_chat_start_scheduled), onStartScheduled),
                )
            }
        } else if (canManageVideoChats) {
            options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_voice_chat_start), onStartNow))
            options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_voice_chat_schedule), onSchedule))
        }
        return options
    }

    private fun startScheduledAndJoin(
        telegramManager: TelegramManager,
        chat: ChatModel,
        groupCallId: Int,
        groupVoiceChatScreen: (() -> GroupVoiceChatScreen)?,
        notify: (String, Boolean) -> Unit,
    ) {
        telegramManager.groupCalls.startScheduledVideoChat(groupCallId) { ok, err ->
            if (ok) {
                groupVoiceChatScreen?.invoke()?.joinGroupVoiceChat(chat, groupCallId)
            } else if (!err.isNullOrBlank()) {
                notify(err, true)
            }
        }
    }

    private fun showScheduleMenu(
        activity: AppCompatActivity,
        telegramManager: TelegramManager,
        chat: ChatModel,
        notify: (String, Boolean) -> Unit,
    ) {
        val presets =
            listOf(
                SCHEDULE_15M_SEC to R.string.menu_voice_chat_schedule_15m,
                SCHEDULE_30M_SEC to R.string.menu_voice_chat_schedule_30m,
                SCHEDULE_1H_SEC to R.string.menu_voice_chat_schedule_1h,
                SCHEDULE_24H_SEC to R.string.menu_voice_chat_schedule_24h,
            )
        val options =
            presets.mapIndexed { idx, (offsetSec, labelRes) ->
                MenuOption(idx + 1, UiText.resource(labelRes)) {
                    val startDate = ((System.currentTimeMillis() / 1000L) + offsetSec).toInt()
                    telegramManager.groupCalls.createVideoChat(chat.id, "", startDate) { ok, _, err ->
                        if (ok) {
                            notify(activity.getString(R.string.voice_chat_scheduled_toast), false)
                        } else if (!err.isNullOrBlank()) {
                            notify(err, true)
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, activity.getString(R.string.menu_voice_chat_schedule_title), options).show()
    }
}
