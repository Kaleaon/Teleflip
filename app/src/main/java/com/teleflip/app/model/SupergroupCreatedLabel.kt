package com.teleflip.app.model

import com.teleflip.app.R
import java.util.Calendar
import java.util.TimeZone

/**
 * Display label for a supergroup/channel age.
 * `TdApi.Supergroup.date` was not read anywhere,
 * so a keypad user had no hint how long a group
 * has existed in the chat list. Display only;
 * rendering it never marks anything read.
 */
object SupergroupCreatedLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(createdDate: Int): UiText? = yearOf(createdDate)?.let { UiText.resource(R.string.label_supergroup_created_since, it) }

    /** Spoken form for accessibility, or null when unknown. */
    fun contentDescription(createdDate: Int): UiText? = yearOf(createdDate)?.let { UiText.resource(R.string.label_supergroup_created_created_in, it) }

    private fun yearOf(createdDate: Int): Int? {
        if (createdDate <= 0) return null
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.timeInMillis = createdDate.toLong() * 1000L
        return calendar.get(Calendar.YEAR)
    }
}
