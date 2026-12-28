package com.teleflip.app.model

import com.teleflip.app.R

object BotActiveUsersLabel {
    fun normalize(activeUserCount: Int?): Int = (activeUserCount ?: 0).coerceAtLeast(0)

    fun metaSuffix(botActiveUserCount: Int): UiText? = contentDescription(botActiveUserCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(botActiveUserCount: Int): UiText? =
        if (botActiveUserCount <= 0) {
            null
        } else {
            UiText.plural(R.plurals.label_bot_active_users, botActiveUserCount, botActiveUserCount)
        }
}
