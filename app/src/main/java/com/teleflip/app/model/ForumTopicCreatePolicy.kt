// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Creating a forum topic (slice 5): the old row silently used
 * whatever sat in the compose box, or invented "Discussion #N",
 * with a fixed blue icon. This policy holds the name rules and
 * the icon-colour choices for the D-pad create flow: type a
 * name, pick a colour, create. Pure: no Android classes,
 * plain-JUnit testable.
 */
object ForumTopicCreatePolicy {
    /** Telegram caps forum topic names at 128 characters. */
    const val MAX_NAME_LENGTH = 128

    /** One icon-colour choice: TDLib colour value + D-pad row. */
    data class IconColour(
        val colour: Int,
        val label: String,
    )

    /**
     * The six standard topic icon colours other clients offer.
     * Custom-emoji icons need a Premium custom emoji id, which
     * the keypad picker cannot browse yet, so colour is the
     * honest choice set.
     */
    val iconColours: List<IconColour> =
        listOf(
            IconColour(0x6FB9F0, "🔵 Blue"),
            IconColour(0xFFD67E, "🟡 Yellow"),
            IconColour(0xCB86DB, "🟣 Purple"),
            IconColour(0x8EEE98, "🟢 Green"),
            IconColour(0xFF93B2, "🩷 Pink"),
            IconColour(0xFB6F5F, "🔴 Red"),
        )

    /**
     * Slice 525: D-pad row marker for a topic's
     * TdApi.ForumTopicIcon, which paged load, live
     * info updates, and create all dropped, so
     * every topic showed the same speech balloon
     * whatever colour Joe picked. A custom-emoji
     * icon (customEmojiId != 0; the id itself is
     * never stored or fetched) reads as sparkles,
     * a known standard colour as its circle, and
     * anything else keeps the balloon. Display
     * only; never opens or marks anything read.
     */
    fun iconEmojiFor(
        colour: Int,
        customEmojiId: Long,
    ): String =
        when {
            customEmojiId != 0L -> "✨"
            else ->
                iconColours.firstOrNull { it.colour == colour }
                    ?.label?.substringBefore(' ') ?: "💬"
        }

    /** Name as it will be sent: trimmed, inner spacing kept. */
    fun normalizeName(raw: String): String = raw.trim()

    /** Plain-words problem with [raw], or null when usable. */
    fun nameError(raw: String): String? {
        val name = normalizeName(raw)
        return when {
            name.isEmpty() -> "Give the topic a name first."
            name.length > MAX_NAME_LENGTH ->
                "Topic names can be at most $MAX_NAME_LENGTH characters."
            else -> null
        }
    }

    /** Colour-menu title naming the topic being created. */
    fun colourMenuTitle(name: String): String = "🎨 Icon colour for “${normalizeName(name)}”"

    /** Toast while the create request is in flight. */
    fun creatingLabel(name: String): String = "Creating topic: ${normalizeName(name)}…"
}
