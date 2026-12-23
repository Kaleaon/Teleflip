// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.util.Locale

/*
 * Content-message labels (parity §3.4 continuation, Dec 16 2026):
 * view counts (C7), dice send (C8) and venue send (C9) already
 * display, but a set of user-visible TDLib contents still had no
 * branch in MessageExtractFlow.extractMessageText, so each
 * rendered as the bare "[Message]" placeholder — checklists and
 * their task updates, bot games, forwarded stories, group calls,
 * proximity alerts, stake dice, and the shared-user/chat replies
 * a bot button produces were indistinguishable in the
 * conversation, the chat list, and notifications. This pure core
 * owns the wording; MessageExtractFlow supplies the TDLib
 * fields. Text only, so every label reads the same under D-pad
 * focus. Pure: no Android or TDLib classes, plain-JUnit testable.
 */
object MessageContentLabel {
    /** One checklist task: its text and whether it is done. */
    data class Task(
        val text: String,
        val isDone: Boolean,
    )

    /**
     * Checklist with its tasks, done ones ticked. At most
     * [MAX_TASKS_SHOWN] tasks are listed so a long list cannot
     * swallow the conversation; the rest are counted, not hidden.
     */
    fun checklistLabel(
        title: String,
        tasks: List<Task>,
    ): String {
        val name = title.trim().ifEmpty { "Checklist" }
        val done = tasks.count { it.isDone }
        val header = "☑️ [$name • $done/${tasks.size} done]"
        if (tasks.isEmpty()) return header
        val lines =
            tasks.take(MAX_TASKS_SHOWN).map { task ->
                val box = if (task.isDone) "☑" else "☐"
                "$box ${task.text.trim().ifEmpty { "Task" }}"
            }
        val hidden = tasks.size - lines.size
        val tail = if (hidden > 0) listOf("…and $hidden more") else emptyList()
        return (listOf(header) + lines + tail).joinToString("\n")
    }

    /** Tasks added to a checklist after it was sent. */
    fun checklistTasksAddedLabel(taskTexts: List<String>): String {
        val count = taskTexts.size
        if (count == 0) return "☑️ [Checklist tasks added]"
        val shown =
            taskTexts.take(MAX_TASKS_SHOWN).map { text ->
                "☐ ${text.trim().ifEmpty { "Task" }}"
            }
        val hidden = count - shown.size
        val tail = if (hidden > 0) listOf("…and $hidden more") else emptyList()
        val header = "☑️ [$count task${if (count == 1) "" else "s"} added to checklist]"
        return (listOf(header) + shown + tail).joinToString("\n")
    }

    /** Tasks marked done / not done on a checklist. */
    fun checklistTasksDoneLabel(
        doneCount: Int,
        notDoneCount: Int,
    ): String {
        val parts = mutableListOf<String>()
        if (doneCount > 0) parts += "$doneCount task${if (doneCount == 1) "" else "s"} done"
        if (notDoneCount > 0) parts += "$notDoneCount task${if (notDoneCount == 1) "" else "s"} not done"
        if (parts.isEmpty()) return "☑️ [Checklist updated]"
        return "☑️ [Checklist: ${parts.joinToString(", ")}]"
    }

    /**
     * Bot game message (C8 display half; play stays in the bot).
     * [text] is the game's accompanying message text; it reads
     * after the description and is dropped only when blank or a
     * repeat of the name or description. Slice 597: the game's
     * [shortName] and photo/animation presence were dropped at
     * extraction, so the row never named the game identifier
     * or said artwork came with it; defaults keep old rows
     * identical, and a short name repeating the title is not
     * shown twice. Display only; nothing is opened or fetched.
     */
    fun gameLabel(
        title: String,
        description: String,
        text: String = "",
        shortName: String = "",
        hasPhoto: Boolean = false,
        hasAnimation: Boolean = false,
    ): String {
        val name = title.trim().ifEmpty { "Game" }
        val about = description.trim()
        val body = text.trim().takeUnless { it == name || it == about }.orEmpty()
        val extras = mutableListOf<String>()
        val short = shortName.trim()
        if (short.isNotEmpty() && !short.equals(name, ignoreCase = true)) extras += short
        when {
            hasPhoto && hasAnimation -> extras += "with photo and animation"
            hasPhoto -> extras += "with photo"
            hasAnimation -> extras += "with animation"
        }
        val header =
            if (extras.isEmpty()) "🎮 [$name]" else "🎮 [$name • ${extras.joinToString(" • ")}]"
        val lines = listOf(header, about, body).filter { it.isNotEmpty() }
        return lines.joinToString("\n")
    }

    /** Forwarded story; viaMention means it mentions the user. */
    fun storyLabel(viaMention: Boolean): String = if (viaMention) "📖 [Story mentioning you]" else "📖 [Story]"

    /**
     * Group call message. Active beats missed beats ended; a
     * non-positive duration claims no length, and other
     * participants are counted only when TDLib reports them.
     */
    fun groupCallLabel(
        isActive: Boolean,
        wasMissed: Boolean,
        isVideo: Boolean,
        durationSeconds: Int,
        otherParticipantCount: Int,
    ): String {
        val kind = if (isVideo) "Video chat" else "Voice chat"
        val state =
            when {
                isActive -> "in progress"
                wasMissed -> "missed"
                else -> "ended"
            }
        val parts = mutableListOf("$kind $state")
        if (!isActive && durationSeconds > 0) {
            val hours = durationSeconds / HOUR_SECONDS
            val minutes = (durationSeconds % HOUR_SECONDS) / MINUTE_SECONDS
            val seconds = durationSeconds % MINUTE_SECONDS
            parts +=
                when {
                    hours > 0 -> "${hours}h ${minutes}m"
                    minutes > 0 -> "${minutes}m ${seconds}s"
                    else -> "${seconds}s"
                }
        }
        if (otherParticipantCount > 0) {
            parts += "$otherParticipantCount other participant${if (otherParticipantCount == 1) "" else "s"}"
        }
        return "📞 [${parts.joinToString(" • ")}]"
    }

    /** Live-location proximity alert; distance is in meters. */
    fun proximityAlertLabel(distanceMeters: Int): String {
        if (distanceMeters <= 0) return "📍 [Proximity alert]"
        val distance =
            if (distanceMeters >= 1000) {
                String.format(Locale.US, "%.1f km", distanceMeters / 1000.0)
            } else {
                "$distanceMeters m"
            }
        return "📍 [Proximity alert • $distance away]"
    }

    /**
     * Stake dice roll. A value of 0 means the roll has not landed
     * yet; stake/prize amounts are not shown because their unit
     * scale is not verified on this client.
     */
    fun stakeDiceLabel(value: Int): String = if (value > 0) "🎲 [Stake dice: rolled $value]" else "🎲 [Stake dice: rolling…]"

    /** Chat shared with a bot via a request-chat button. */
    fun sharedChatLabel(
        title: String,
        username: String,
    ): String {
        val name = title.trim()
        val handle = username.trim().removePrefix("@")
        return when {
            name.isNotEmpty() && handle.isNotEmpty() -> "💬 [Shared chat: $name (@$handle)]"
            name.isNotEmpty() -> "💬 [Shared chat: $name]"
            handle.isNotEmpty() -> "💬 [Shared chat: @$handle]"
            else -> "💬 [Shared a chat]"
        }
    }

    /** Users shared with a bot via a request-users button. */
    fun sharedUsersLabel(names: List<String>): String {
        if (names.isEmpty()) return "👤 [Shared users]"
        val shown = names.map { it.trim() }.filter { it.isNotEmpty() }
        val header = "👤 [Shared ${names.size} user${if (names.size == 1) "" else "s"}]"
        return if (shown.isEmpty()) header else "$header\n${shown.joinToString(", ")}"
    }

    private const val MAX_TASKS_SHOWN: Int = 10
    private const val MINUTE_SECONDS: Int = 60
    private const val HOUR_SECONDS: Int = 60 * MINUTE_SECONDS
}
