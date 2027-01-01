// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Customizable Quick-menu actions (Joe, Dec 31, 2026): the Quick menu
 * (Center on an empty compose box) can pin attach actions such as
 * sending a sticker alongside the customizable quick-reply phrases.
 * Which actions show is user-configurable in Manage Quick Replies;
 * this policy owns the canonical action set, defaults, and the
 * persisted encoding.
 */
object QuickActionPolicy {
    const val ACTION_STICKER: String = "sticker"
    const val ACTION_PHOTO: String = "photo"
    const val ACTION_VIDEO: String = "video"
    const val ACTION_FILE: String = "file"
    const val ACTION_VOICE: String = "voice"

    /** Canonical display order for every configurable quick action. */
    val ALL_ACTIONS: List<String> =
        listOf(ACTION_STICKER, ACTION_PHOTO, ACTION_VIDEO, ACTION_FILE, ACTION_VOICE)

    /** Actions pinned in the Quick menu until the user changes them. */
    val DEFAULT_ENABLED: List<String> = listOf(ACTION_STICKER, ACTION_PHOTO)

    fun sanitize(actions: List<String>): List<String> = ALL_ACTIONS.filter { it in actions }

    fun toggle(
        current: List<String>,
        action: String,
    ): List<String> =
        if (action in current) {
            sanitize(current - action)
        } else {
            sanitize(current + action)
        }

    fun encode(actions: List<String>): String = sanitize(actions).joinToString(",")

    /** Null when unseeded so the repository can apply defaults; empty string means none enabled. */
    fun decode(raw: String?): List<String>? {
        if (raw == null) return null
        if (raw.isBlank()) return emptyList()
        return sanitize(raw.split(",").map { it.trim() })
    }
}
