package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that allows users to
 * create topics (slice 419). TdApi.UserTypeBot
 * .allowsUsersToCreateTopics was dropped
 * everywhere: only isBot (slice 344) and the
 * group/location/business/manage/topics markers
 * (slices 413-418) were folded in, so a bot
 * whose topics users may create looked exactly
 * like one where only the bot creates them. On
 * a keypad phone there is no bot profile page to
 * glance at before opening it, so the chat
 * list/profile carries the marker. Positive-only
 * -- unknown, not a bot, or topic creation not
 * allowed renders nothing, so no bot is falsely
 * marked. Display only; rendering it never marks
 * anything read, never creates a topic, and
 * never changes a setting.
 */
object BotTopicCreationLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botAllowsTopicCreation: Boolean): UiText? =
        if (botAllowsTopicCreation) {
            UiText.resource(R.string.label_bot_topic_creation_bot_allows_topic_creation)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botAllowsTopicCreation: Boolean): UiText? =
        if (botAllowsTopicCreation) {
            UiText.resource(R.string.label_bot_topic_creation_bot_allows_topic_creation_2)
        } else {
            null
        }
}
