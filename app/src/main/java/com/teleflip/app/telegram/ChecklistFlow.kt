// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.util.Log
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Checklist send, task completion toggle, and task addition flow,
 * mirroring [PollDiceFlow] with injected TDLib seams.
 */
class ChecklistFlow(
    private val tdClient: () -> Client?,
    private val createSendOptions: (Boolean, TdApi.MessageSchedulingState?) -> TdApi.MessageSendOptions,
    private val dispatchMessage: (TdApi.SendMessage) -> Unit,
    private val reportOperationError: (String) -> Unit,
) {
    private val tag = "TelegramManager"

    @Suppress("LongParameterList")
    fun sendChecklist(
        chatId: Long,
        title: String,
        tasks: List<String>,
        othersCanAddTasks: Boolean = true,
        othersCanMarkTasksAsDone: Boolean = true,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        val trimmedTitle = title.trim()
        val cleanTasks = tasks.map { it.trim() }.filter { it.isNotEmpty() }
        if (trimmedTitle.isEmpty() || cleanTasks.isEmpty()) return

        try {
            val inputTasks =
                cleanTasks.mapIndexed { idx, taskText ->
                    TdApi.InputChecklistTask(
                        idx + 1,
                        TdApi.FormattedText(taskText, emptyArray()),
                    )
                }.toTypedArray()
            val checklist =
                TdApi.InputChecklist(
                    TdApi.FormattedText(trimmedTitle, emptyArray()),
                    inputTasks,
                    othersCanAddTasks,
                    othersCanMarkTasksAsDone,
                )
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = TdApi.InputMessageChecklist(checklist)
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            dispatchMessage(sendReq)
        } catch (e: Throwable) {
            Log.w(tag, "Failed to dispatch TDLib InputMessageChecklist: ${e.message}")
            reportOperationError(e.message ?: "Could not send checklist")
        }
    }

    fun markChecklistTasksAsDone(
        chatId: Long,
        messageId: Long,
        markedAsDoneTaskIds: IntArray = intArrayOf(),
        markedAsNotDoneTaskIds: IntArray = intArrayOf(),
    ) {
        if (markedAsDoneTaskIds.isEmpty() && markedAsNotDoneTaskIds.isEmpty()) return
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        try {
            val req =
                TdApi.MarkChecklistTasksAsDone(
                    chatId,
                    messageId,
                    markedAsDoneTaskIds,
                    markedAsNotDoneTaskIds,
                )
            client.send(req) { result ->
                if (result is TdApi.Error) reportOperationError(result.message)
            }
        } catch (e: Exception) {
            Log.w(tag, "markChecklistTasksAsDone TDLib call failed: ${e.message}")
            reportOperationError(e.message ?: "Could not update checklist task")
        }
    }

    fun addChecklistTasks(
        chatId: Long,
        messageId: Long,
        tasks: List<String>,
        nextTaskId: Int = 1,
    ) {
        val cleanTasks = tasks.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanTasks.isEmpty()) return
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        try {
            val startId = nextTaskId.coerceAtLeast(1)
            val inputTasks =
                cleanTasks.mapIndexed { idx, taskText ->
                    TdApi.InputChecklistTask(
                        startId + idx,
                        TdApi.FormattedText(taskText, emptyArray()),
                    )
                }.toTypedArray()
            val req = TdApi.AddChecklistTasks(chatId, messageId, inputTasks)
            client.send(req) { result ->
                if (result is TdApi.Error) reportOperationError(result.message)
            }
        } catch (e: Exception) {
            Log.w(tag, "addChecklistTasks TDLib call failed: ${e.message}")
            reportOperationError(e.message ?: "Could not add checklist task")
        }
    }
}
