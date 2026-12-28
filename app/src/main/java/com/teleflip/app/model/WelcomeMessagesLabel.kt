package com.teleflip.app.model

import com.teleflip.app.R

object WelcomeMessagesLabel {
    fun metaSuffix(welcome: Boolean): UiText? = if (welcome) UiText.resource(R.string.label_welcome_messages_meta) else null

    fun contentDescription(welcome: Boolean): UiText? = if (welcome) UiText.resource(R.string.label_welcome_messages_cd) else null

    fun countMetaSuffix(count: Int): UiText? = if (count <= 0) null else UiText.plural(R.plurals.label_welcome_messages_count_meta, count, count)

    fun countContentDescription(count: Int): UiText? = if (count <= 0) null else UiText.plural(R.plurals.label_welcome_messages_count_cd, count, count)
}
