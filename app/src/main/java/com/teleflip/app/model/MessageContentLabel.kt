// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R
import java.util.Locale

object MessageContentLabel {
    data class Task(
        val text: String,
        val isDone: Boolean,
    )

    fun checklistLabel(
        title: String,
        tasks: List<Task>,
    ): UiText {
        val name =
            title.trim().takeIf { it.isNotEmpty() }?.let { UiText.of(it) }
                ?: UiText.resource(R.string.label_mc_checklist_default)
        val done = tasks.count { it.isDone }
        val header = UiText.resource(R.string.label_mc_checklist_header, name, done, tasks.size)
        if (tasks.isEmpty()) return header
        val lines =
            tasks.take(MAX_TASKS_SHOWN).map { task ->
                val box = if (task.isDone) "☑" else "☐"
                val taskText =
                    task.text.trim().takeIf { it.isNotEmpty() }?.let { UiText.of(it) }
                        ?: UiText.resource(R.string.label_mc_task_default)
                UiText.resource(R.string.label_mc_task_item, box, taskText)
            }
        val hidden = tasks.size - lines.size
        val tail = if (hidden > 0) listOf(UiText.resource(R.string.label_mc_and_more, hidden)) else emptyList()
        return UiText.joined(listOf(header) + lines + tail, UiText.resource(R.string.label_newline_separator))
    }

    fun checklistTasksAddedLabel(taskTexts: List<String>): UiText {
        val count = taskTexts.size
        if (count == 0) return UiText.resource(R.string.label_mc_tasks_added_empty)
        val shown =
            taskTexts.take(MAX_TASKS_SHOWN).map { text ->
                val taskText =
                    text.trim().takeIf { it.isNotEmpty() }?.let { UiText.of(it) }
                        ?: UiText.resource(R.string.label_mc_task_default)
                UiText.resource(R.string.label_mc_task_item, "☐", taskText)
            }
        val hidden = count - shown.size
        val tail = if (hidden > 0) listOf(UiText.resource(R.string.label_mc_and_more, hidden)) else emptyList()
        val header = UiText.plural(R.plurals.label_mc_tasks_added_header, count, count)
        return UiText.joined(listOf(header) + shown + tail, UiText.resource(R.string.label_newline_separator))
    }

    fun checklistTasksDoneLabel(
        doneCount: Int,
        notDoneCount: Int,
    ): UiText {
        val parts = mutableListOf<UiText>()
        if (doneCount > 0) parts += UiText.plural(R.plurals.label_mc_tasks_done, doneCount, doneCount)
        if (notDoneCount > 0) parts += UiText.plural(R.plurals.label_mc_tasks_not_done, notDoneCount, notDoneCount)
        if (parts.isEmpty()) return UiText.resource(R.string.label_mc_checklist_updated)
        return UiText.resource(
            R.string.label_mc_checklist_status,
            UiText.joined(parts, UiText.resource(R.string.label_list_separator)),
        )
    }

    fun gameLabel(
        title: String,
        description: String,
        text: String = "",
        shortName: String = "",
        hasPhoto: Boolean = false,
        hasAnimation: Boolean = false,
    ): UiText {
        val trimmedTitle = title.trim()
        val name: UiText =
            if (trimmedTitle.isEmpty()) UiText.resource(R.string.label_mc_game_default) else UiText.of(trimmedTitle)
        val effectiveTitle = trimmedTitle.ifEmpty { "Game" }
        val about = description.trim()
        val body = text.trim().takeUnless { it == effectiveTitle || it == about }.orEmpty()
        val extras = mutableListOf<UiText>()
        val short = shortName.trim()
        if (short.isNotEmpty() && !short.equals(effectiveTitle, ignoreCase = true)) extras += UiText.of(short)
        when {
            hasPhoto && hasAnimation -> extras += UiText.resource(R.string.label_mc_game_with_photo_and_anim)
            hasPhoto -> extras += UiText.resource(R.string.label_inline_with_photo)
            hasAnimation -> extras += UiText.resource(R.string.label_inline_with_animation)
        }
        val header =
            if (extras.isEmpty()) {
                UiText.resource(R.string.label_mc_game_header, name)
            } else {
                UiText.resource(
                    R.string.label_mc_game_header_extras,
                    name,
                    UiText.joined(extras, UiText.resource(R.string.label_bullet_separator)),
                )
            }
        val lines = mutableListOf<UiText>(header)
        if (about.isNotEmpty()) lines += UiText.of(about)
        if (body.isNotEmpty()) lines += UiText.of(body)
        return UiText.joined(lines, UiText.resource(R.string.label_newline_separator))
    }

    fun storyLabel(viaMention: Boolean): UiText = UiText.resource(if (viaMention) R.string.label_mc_story_mention else R.string.label_mc_story)

    fun groupCallLabel(
        isActive: Boolean,
        wasMissed: Boolean,
        isVideo: Boolean,
        durationSeconds: Int,
        otherParticipantCount: Int,
    ): UiText {
        val kind = UiText.resource(if (isVideo) R.string.label_mc_video_chat else R.string.label_mc_voice_chat)
        val state =
            UiText.resource(
                when {
                    isActive -> R.string.label_mc_call_in_progress
                    wasMissed -> R.string.label_mc_call_missed
                    else -> R.string.label_mc_call_ended
                },
            )
        val parts = mutableListOf<UiText>(UiText.resource(R.string.label_mc_call_kind_state, kind, state))
        if (!isActive && durationSeconds > 0) {
            val hours = durationSeconds / HOUR_SECONDS
            val minutes = (durationSeconds % HOUR_SECONDS) / MINUTE_SECONDS
            val seconds = durationSeconds % MINUTE_SECONDS
            parts +=
                when {
                    hours > 0 -> UiText.resource(R.string.label_mc_dur_hm, hours, minutes)
                    minutes > 0 -> UiText.resource(R.string.label_mc_dur_ms, minutes, seconds)
                    else -> UiText.resource(R.string.label_mc_dur_s, seconds)
                }
        }
        if (otherParticipantCount > 0) {
            parts += UiText.plural(R.plurals.label_mc_other_participants, otherParticipantCount, otherParticipantCount)
        }
        return UiText.resource(
            R.string.label_mc_group_call,
            UiText.joined(parts, UiText.resource(R.string.label_bullet_separator)),
        )
    }

    fun proximityAlertLabel(distanceMeters: Int): UiText {
        if (distanceMeters <= 0) return UiText.resource(R.string.label_mc_proximity_alert)
        val distance =
            if (distanceMeters >= 1000) {
                UiText.resource(R.string.label_mc_proximity_km, String.format(Locale.US, "%.1f", distanceMeters / 1000.0))
            } else {
                UiText.resource(R.string.label_mc_proximity_m, distanceMeters)
            }
        return UiText.resource(R.string.label_mc_proximity_alert_dist, distance)
    }

    fun stakeDiceLabel(value: Int): UiText =
        if (value > 0) {
            UiText.resource(R.string.label_mc_stake_dice_rolled, value)
        } else {
            UiText.resource(R.string.label_mc_stake_dice_rolling)
        }

    fun sharedChatLabel(
        title: String,
        username: String,
    ): UiText {
        val name = title.trim()
        val handle = username.trim().removePrefix("@")
        return when {
            name.isNotEmpty() && handle.isNotEmpty() -> UiText.resource(R.string.label_mc_shared_chat_both, name, handle)
            name.isNotEmpty() -> UiText.resource(R.string.label_mc_shared_chat_name, name)
            handle.isNotEmpty() -> UiText.resource(R.string.label_mc_shared_chat_handle, handle)
            else -> UiText.resource(R.string.label_mc_shared_chat_default)
        }
    }

    fun sharedUsersLabel(names: List<String>): UiText {
        if (names.isEmpty()) return UiText.resource(R.string.label_mc_shared_users_empty)
        val shown = names.map { it.trim() }.filter { it.isNotEmpty() }
        val header = UiText.plural(R.plurals.label_mc_shared_users_count, names.size, names.size)
        return if (shown.isEmpty()) {
            header
        } else {
            UiText.resource(R.string.label_mc_shared_users_with_names, header, shown.joinToString(", "))
        }
    }

    private const val MAX_TASKS_SHOWN: Int = 10
    private const val MINUTE_SECONDS: Int = 60
    private const val HOUR_SECONDS: Int = 60 * MINUTE_SECONDS
}
