package com.teleflip.app.model

import com.teleflip.app.R

object PollCountryCodesLabel {
    fun encode(codes: Array<String>?): String =
        codes
            ?.map { it.trim().uppercase() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.joinToString(",")
            .orEmpty()

    fun badgeSuffix(encoded: String): UiText? {
        val codes =
            encoded.split(",").map { it.trim().uppercase() }
                .filter { it.isNotEmpty() }.distinct()
        if (codes.isEmpty()) return null
        val shown = codes.take(3).joinToString(", ")
        val extra = codes.size - 3
        return if (extra > 0) {
            UiText.resource(R.string.label_poll_voters_badge_extra, shown, extra)
        } else {
            UiText.resource(R.string.label_poll_voters_badge, shown)
        }
    }

    fun contentDescription(encoded: String): UiText? {
        val codes =
            encoded.split(",").map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }.distinct()
        if (codes.isEmpty()) return null
        val shown = codes.take(3).joinToString(", ")
        val extra = codes.size - 3
        return if (extra > 0) {
            UiText.resource(R.string.label_poll_voters_cd_extra, shown, extra)
        } else {
            UiText.resource(R.string.label_poll_voters_cd, shown)
        }
    }
}
