package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct chat whose
 * partner has a personal chat (380).
 * TdApi.UserFullInfo.personalChatId was
 * dropped everywhere: the FullInfo
 * update only extracted a few flags, so
 * a partner with a personal chat
 * looked exactly like one without, and
 * a flip-phone user had no cue that
 * personal chat exists. Positive-only
 * -- none or unknown renders nothing,
 * so no chat is falsely marked.
 * Display only; rendering it never
 * marks anything read or opens the
 * personal chat.
 */
object PersonalChatLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPersonalChat: Boolean): UiText? = if (hasPersonalChat) UiText.resource(R.string.label_personal_chat_has_personal_chat) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasPersonalChat: Boolean): UiText? = if (hasPersonalChat) UiText.resource(R.string.label_personal_chat_has_a_personal_chat) else null
}
