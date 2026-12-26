package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat with a shared
 * profile theme (slice 381). TdApi
 * .UserFullInfo.shareTheme and TdApi
 * .SupergroupFullInfo.shareTheme were
 * dropped everywhere: the FullInfo
 * updates only extracted a few flags, so
 * a direct chat or group/channel with a
 * shared theme looked exactly like one
 * without, and a flip-phone user had no
 * cue that a shared theme exists.
 * Positive-only -- none or unknown
 * renders nothing, so no chat is falsely
 * marked. Display only; rendering it
 * never marks anything read or applies
 * the theme.
 */
object SharedThemeLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasSharedTheme: Boolean): UiText? = if (hasSharedTheme) UiText.resource(R.string.label_shared_theme_has_shared_theme) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasSharedTheme: Boolean): UiText? = if (hasSharedTheme) UiText.resource(R.string.label_shared_theme_has_a_shared_theme) else null
}
