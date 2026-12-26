// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatType

/*
 * Forward-target categories (Joe, Dec 15 2026): forwarding starts
 * with a category choice — personal chats, groups, channels or
 * bots — instead of one mixed list where a bot and a person look
 * alike. Every picker row also names its type in plain words, so
 * the target is identified before anything is sent. Filtering by
 * category first also matters because the chat picker shows the
 * first 20 rows: a bot far down the full list is reachable from
 * the Bots list even when it never appears under All chats.
 * Pure: no Android classes, plain-JUnit testable.
 */
enum class ForwardTargetCategory(
    val menuName: String,
    private val chatType: ChatType?,
) {
    ALL("All chats", null),
    PERSONAL("Personal", ChatType.DIRECT),
    GROUPS("Groups", ChatType.GROUP),
    CHANNELS("Channels", ChatType.CHANNEL),
    BOTS("Bots", ChatType.BOT),
    ;

    /** Compact label for inline category filter tabs. */
    val tabLabel: String
        get() = if (this == ALL) "All" else menuName

    /** True when a chat of [type] belongs in this category. */
    fun matches(type: ChatType): Boolean = chatType == null || chatType == type

    /** Category menu row, e.g. "Bots (3)". */
    fun menuLabel(count: Int): String = "$menuName ($count)"

    companion object {
        /** Menu order: All first, then Joe's four categories. */
        val MENU_ORDER: List<ForwardTargetCategory> = listOf(ALL, PERSONAL, GROUPS, CHANNELS, BOTS)

        /*
         * Categories worth offering for [types]: All always (when
         * there is at least one target), plus each named category
         * that actually has a chat in it — an empty Bots row would
         * only be a dead end on the keypad.
         */
        fun available(types: List<ChatType>): List<ForwardTargetCategory> {
            if (types.isEmpty()) return emptyList()
            return MENU_ORDER.filter { category ->
                category == ALL || types.any { category.matches(it) }
            }
        }

        /** How many of [types] fall in this category. */
        fun countIn(
            category: ForwardTargetCategory,
            types: List<ChatType>,
        ): Int = types.count { category.matches(it) }

        /** Plain-words type name for a picker row. */
        fun typeLabel(
            type: ChatType,
            isSecretChat: Boolean = false,
        ): String =
            when (type) {
                ChatType.DIRECT -> if (isSecretChat) "Person (secret chat)" else "Person"
                ChatType.GROUP -> "Group"
                ChatType.CHANNEL -> "Channel"
                ChatType.BOT -> "Bot"
            }

        /** Forward picker row, e.g. "↪ Linkpoint — Channel". */
        fun rowLabel(
            title: String,
            type: ChatType,
            isSecretChat: Boolean = false,
        ): String = "↪ $title — ${typeLabel(type, isSecretChat)}"
    }
}
