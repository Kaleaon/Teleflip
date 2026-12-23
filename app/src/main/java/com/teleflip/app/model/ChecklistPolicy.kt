// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure checklist presentation, validation, and permission rules.
 * Keeps UI and TDLib callers consistent and plain-JUnit testable.
 */
object ChecklistPolicy {
    private const val MAX_BUBBLE_TASKS = 8

    fun canMarkTasksAsDone(msg: MessageModel): Boolean = msg.checklistCanMarkTasksAsDone || msg.isOutbound || msg.checklistOthersCanMarkTasksAsDone

    fun canAddTasks(msg: MessageModel): Boolean = msg.checklistCanAddTasks || msg.isOutbound || msg.checklistOthersCanAddTasks

    fun nextTaskId(tasks: List<ChecklistTask>): Int = ((tasks.maxOfOrNull { it.id } ?: 0) + 1).coerceAtLeast(1)

    fun menuTitle(msg: MessageModel): String {
        val title = msg.checklistTitle.trim().ifEmpty { "Checklist" }
        val done = msg.checklistTasks.count { it.isDone }
        return "$title • $done/${msg.checklistTasks.size} done"
    }

    fun taskRowLabel(
        task: ChecklistTask,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val box = if (task.isDone) "☑" else "☐"
        val label = task.text.trim().ifEmpty { "Task" }
        // Slice 582: a done task names when it
        // was completed (TDLib completionDate);
        // 0 / not done renders nothing extra.
        val done =
            if (task.isDone && task.completionDateSeconds > 0) {
                " · done " +
                    SimpleDateFormat("MMM d", Locale.US)
                        .apply { this.timeZone = timeZone }
                        .format(Date(task.completionDateSeconds * 1000L))
            } else {
                ""
            }
        return "$box $label$done"
    }

    fun formatBubbleBadge(msg: MessageModel): String {
        val done = msg.checklistTasks.count { it.isDone }
        val total = msg.checklistTasks.size
        return "☑️ [Checklist • $done/$total done • Tasks]"
    }

    fun formatBubbleBody(msg: MessageModel): String {
        val title = msg.checklistTitle.trim().ifEmpty { "Checklist" }
        val tasks = msg.checklistTasks
        if (tasks.isEmpty()) return title
        val shown = tasks.take(MAX_BUBBLE_TASKS).map { taskRowLabel(it) }
        val hidden = tasks.size - shown.size
        val tail = if (hidden > 0) listOf("…and $hidden more") else emptyList()
        return (listOf(title) + shown + tail).joinToString("\n")
    }

    fun validateCreation(
        title: String,
        tasks: List<String>,
    ): String? {
        val cleanTitle = title.trim()
        val cleanTasks = tasks.map { it.trim() }.filter { it.isNotEmpty() }
        return when {
            cleanTitle.isEmpty() -> "Title cannot be empty"
            cleanTasks.isEmpty() -> "At least 1 task required"
            else -> null
        }
    }
}
