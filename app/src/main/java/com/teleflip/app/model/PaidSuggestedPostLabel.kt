package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for paid suggested channel posts.
 * TDLib carries this in `Message.isPaidStarSuggestedPost`
 * (paid for in Telegram Stars) and
 * `Message.isPaidGramSuggestedPost` (paid for in TON
 * Grams); both were dropped everywhere, so a paid
 * suggested post looked like an ordinary channel post.
 * Display only.
 */
object PaidSuggestedPostLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · paid suggested post (Stars)" — or null when the
     * message is not a paid suggested post.
     */
    fun metaSuffix(
        isPaidStarSuggestedPost: Boolean,
        isPaidGramSuggestedPost: Boolean,
    ): UiText? =
        currency(isPaidStarSuggestedPost, isPaidGramSuggestedPost)?.let {
            UiText.resource(R.string.label_paid_suggested_post_paid_suggested_post, it)
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        isPaidStarSuggestedPost: Boolean,
        isPaidGramSuggestedPost: Boolean,
    ): UiText? =
        currency(isPaidStarSuggestedPost, isPaidGramSuggestedPost)?.let {
            UiText.resource(R.string.label_paid_suggested_post_paid_suggested_post_paid_in, it)
        }

    private fun currency(
        isPaidStarSuggestedPost: Boolean,
        isPaidGramSuggestedPost: Boolean,
    ): String? =
        when {
            isPaidStarSuggestedPost && isPaidGramSuggestedPost -> "Stars + Grams"
            isPaidStarSuggestedPost -> "Stars"
            isPaidGramSuggestedPost -> "Grams"
            else -> null
        }
}
