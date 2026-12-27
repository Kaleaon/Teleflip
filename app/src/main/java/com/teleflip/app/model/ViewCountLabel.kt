package com.teleflip.app.model

import com.teleflip.app.R

object ViewCountLabel {
    fun metaSuffix(
        viewCount: Int,
        forwardCount: Int,
        replyCount: Int = 0,
    ): UiText? {
        if (viewCount <= 0 && forwardCount <= 0 && replyCount <= 0) return null
        val parts = mutableListOf<UiText>()
        if (viewCount > 0) parts += UiText.resource(R.string.label_view_count_views, compact(viewCount))
        if (forwardCount > 0) parts += UiText.resource(R.string.label_view_count_forwards, compact(forwardCount))
        if (replyCount > 0) parts += UiText.resource(R.string.label_view_count_replies, compact(replyCount))
        return UiText.joined(parts)
    }

    fun contentDescription(
        viewCount: Int,
        forwardCount: Int,
        replyCount: Int = 0,
    ): UiText? {
        if (viewCount <= 0 && forwardCount <= 0 && replyCount <= 0) return null
        val parts = mutableListOf<UiText>()
        if (viewCount > 0) parts += UiText.plural(R.plurals.label_view_count_views_cd, viewCount, viewCount)
        if (forwardCount > 0) parts += UiText.plural(R.plurals.label_view_count_forwards_cd, forwardCount, forwardCount)
        if (replyCount > 0) parts += UiText.plural(R.plurals.label_view_count_replies_cd, replyCount, replyCount)
        return UiText.joined(parts, UiText.resource(R.string.label_list_separator))
    }

    fun compact(count: Int): String {
        if (count < 1000) return count.toString()
        val (value, suffix) =
            when {
                count >= 1_000_000 -> count / 1_000_000.0 to "M"
                else -> count / 1_000.0 to "K"
            }
        val rounded = Math.round(value * 10) / 10.0
        return if (rounded == rounded.toLong().toDouble()) {
            "${rounded.toLong()}$suffix"
        } else {
            "$rounded$suffix"
        }
    }
}
