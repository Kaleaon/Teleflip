package com.teleflip.app.model

/**
 * Display label for a group where the signed-in
 * user may send text but no media of any kind.
 * The per-kind media permissions in
 * `Chat.permissions` were only read by the admin
 * permission editor, so nothing in the chat list
 * warned a keypad user before they opened a group
 * and tried to attach a photo or record a voice
 * note they cannot send. The model stores the
 * raw flag (groups only, and only when basic
 * messages are allowed, so it never overlaps the
 * read-only marker); false renders nothing.
 * Display only; rendering it never marks
 * anything read.
 */
object TextOnlyGroupLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isTextOnlyGroup: Boolean): String? = if (isTextOnlyGroup) " · text-only" else null

    /** Spoken form for accessibility, or null when media is allowed. */
    fun contentDescription(isTextOnlyGroup: Boolean): String? =
        if (isTextOnlyGroup) {
            "text-only group, cannot send media"
        } else {
            null
        }
}
