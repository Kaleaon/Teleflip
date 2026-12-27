package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for suggested channel posts. TDLib carries
 * this in `Message.suggestedPostInfo` (state pending /
 * approved / declined, plus an optional Stars or Gram price);
 * it was dropped everywhere, so a suggested post awaiting a
 * decision looked like an ordinary message. Display only —
 * approving or declining is not wired here.
 */
object SuggestedPostLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · suggested post (pending, 100 Stars)" — or null
     * when the message is not a suggested post.
     */
    fun metaSuffix(
        state: String,
        starCount: Long,
        gramCentCount: Long,
    ): UiText? {
        if (state.isBlank()) return null
        val price = priceText(starCount, gramCentCount)
        return if (price == null) {
            UiText.resource(R.string.label_suggested_post_suggested_post, state)
        } else {
            UiText.resource(R.string.label_suggested_post_suggested_post_2, state, price)
        }
    }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        state: String,
        starCount: Long,
        gramCentCount: Long,
    ): UiText? {
        if (state.isBlank()) return null
        val price = priceText(starCount, gramCentCount)
        return if (price == null) {
            UiText.resource(R.string.label_suggested_post_suggested_post_3, state)
        } else {
            UiText.resource(R.string.label_suggested_post_suggested_post_price, state, price)
        }
    }

    private fun priceText(
        starCount: Long,
        gramCentCount: Long,
    ): String? =
        when {
            starCount > 0L -> "$starCount Stars"
            gramCentCount > 0L -> gramText(gramCentCount)
            else -> null
        }

    // Gram prices arrive in hundredths (gramCentCount).
    private fun gramText(gramCentCount: Long): String {
        val whole = gramCentCount / 100L
        val cents = gramCentCount % 100L
        return if (cents == 0L) {
            "$whole Grams"
        } else {
            "$whole.${cents.toString().padStart(2, '0')} Grams"
        }
    }
}
