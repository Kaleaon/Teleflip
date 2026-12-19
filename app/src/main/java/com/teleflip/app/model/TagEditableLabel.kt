package com.teleflip.app.model

/**
 * Display label for a group where Joe can edit
 * his own member tag. `TdApi.ChatPermissions`
 * .canEditTag (slice 351) was the last dropped
 * chat-permission field: every other permission
 * already renders as a chat-list marker, so a
 * group allowing tag edits looked like any
 * other. Positive-only -- canEditTag false is
 * the ordinary case, so marking it would tag
 * nearly every group. Display only; rendering
 * it never marks anything read.
 */
object TagEditableLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isTagEditableGroup: Boolean): String? = if (isTagEditableGroup) " · can edit tag" else null

    /** Spoken form for accessibility, or null when not editable. */
    fun contentDescription(isTagEditableGroup: Boolean): String? =
        if (isTagEditableGroup) {
            "you can edit your member tag"
        } else {
            null
        }
}
