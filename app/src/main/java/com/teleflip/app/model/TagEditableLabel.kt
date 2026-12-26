package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(isTagEditableGroup: Boolean): UiText? = if (isTagEditableGroup) UiText.resource(R.string.label_tag_editable_can_edit_tag) else null

    /** Spoken form for accessibility, or null when not editable. */
    fun contentDescription(isTagEditableGroup: Boolean): UiText? =
        if (isTagEditableGroup) {
            UiText.resource(R.string.label_tag_editable_you_can_edit_your_member)
        } else {
            null
        }
}
