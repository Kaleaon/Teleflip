package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

object BotCommandCountLabel {
    fun groupCount(botCommands: Array<TdApi.BotCommands>?): Int = botCommands.orEmpty().sumOf { it.commands.orEmpty().size }

    fun metaSuffix(botCommandCount: Int): UiText? = contentDescription(botCommandCount)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    fun contentDescription(botCommandCount: Int): UiText? =
        if (botCommandCount <= 0) {
            null
        } else {
            UiText.plural(
                R.plurals.label_bot_commands,
                botCommandCount,
                botCommandCount,
            )
        }
}
