// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

object ServiceMessageLabel {
    fun autoDeleteLabel(periodSeconds: Int): UiText {
        if (periodSeconds <= 0) return UiText.resource(R.string.label_sm_auto_delete_off)
        val period =
            when {
                periodSeconds % MONTH_SECONDS == 0 ->
                    plural(periodSeconds / MONTH_SECONDS, R.plurals.label_duration_months)
                periodSeconds % WEEK_SECONDS == 0 ->
                    plural(periodSeconds / WEEK_SECONDS, R.plurals.label_duration_weeks)
                periodSeconds % DAY_SECONDS == 0 ->
                    plural(periodSeconds / DAY_SECONDS, R.plurals.label_duration_days)
                periodSeconds % HOUR_SECONDS == 0 ->
                    plural(periodSeconds / HOUR_SECONDS, R.plurals.label_duration_hours)
                periodSeconds % MINUTE_SECONDS == 0 ->
                    plural(periodSeconds / MINUTE_SECONDS, R.plurals.label_duration_minutes)
                else -> plural(periodSeconds, R.plurals.label_duration_seconds)
            }
        return UiText.resource(R.string.label_sm_auto_delete_set, period)
    }

    fun forumTopicHiddenLabel(isHidden: Boolean): UiText = UiText.resource(if (isHidden) R.string.label_sm_topic_hidden else R.string.label_sm_topic_shown)

    fun protectedContentLabel(isProtected: Boolean): UiText {
        val resId = if (isProtected) R.string.label_sm_protected_on else R.string.label_sm_protected_off
        return UiText.resource(resId)
    }

    fun gameScoreLabel(score: Int): UiText =
        if (score >= 0) {
            UiText.resource(R.string.label_sm_game_score, score)
        } else {
            UiText.resource(R.string.label_sm_game_score_none)
        }

    fun videoChatEndedLabel(durationSeconds: Int): UiText {
        if (durationSeconds <= 0) return UiText.resource(R.string.label_sm_video_chat_ended)
        val hours = durationSeconds / HOUR_SECONDS
        val minutes = (durationSeconds % HOUR_SECONDS) / MINUTE_SECONDS
        val seconds = durationSeconds % MINUTE_SECONDS
        val length =
            when {
                hours > 0 -> UiText.resource(R.string.label_mc_dur_hm, hours, minutes)
                minutes > 0 -> UiText.resource(R.string.label_mc_dur_ms, minutes, seconds)
                else -> UiText.resource(R.string.label_mc_dur_s, seconds)
            }
        return UiText.resource(R.string.label_sm_video_chat_ended_dur, length)
    }

    private fun plural(
        count: Int,
        pluralRes: Int,
    ): UiText = UiText.plural(pluralRes, count, count)

    private const val MINUTE_SECONDS: Int = 60
    private const val HOUR_SECONDS: Int = 60 * MINUTE_SECONDS
    private const val DAY_SECONDS: Int = 24 * HOUR_SECONDS
    private const val WEEK_SECONDS: Int = 7 * DAY_SECONDS
    private const val MONTH_SECONDS: Int = 30 * DAY_SECONDS
}
