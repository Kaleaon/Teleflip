package com.teleflip.app.model

import com.teleflip.app.R

object AcceptedGiftTypesLabel {
    fun maskOf(
        unlimited: Boolean,
        limited: Boolean,
        upgraded: Boolean,
        fromChannels: Boolean,
        premiumSubscription: Boolean,
    ): Int =
        (if (unlimited) 1 else 0) or (if (limited) 2 else 0) or (if (upgraded) 4 else 0) or
            (if (fromChannels) 8 else 0) or (if (premiumSubscription) 16 else 0)

    private fun names(mask: Int): List<UiText> =
        listOfNotNull(
            if (mask and 1 != 0) UiText.resource(R.string.label_accepted_gift_unlimited) else null,
            if (mask and 2 != 0) UiText.resource(R.string.label_accepted_gift_limited) else null,
            if (mask and 4 != 0) UiText.resource(R.string.label_accepted_gift_upgraded) else null,
            if (mask and 8 != 0) UiText.resource(R.string.label_accepted_gift_channel) else null,
            if (mask and 16 != 0) UiText.resource(R.string.label_accepted_gift_premium) else null,
        )

    fun metaSuffix(mask: Int): UiText? =
        names(mask).takeIf { it.isNotEmpty() }?.let {
            UiText.resource(R.string.label_accepted_gifts_meta, UiText.joined(it, UiText.resource(R.string.label_list_separator)))
        }

    fun contentDescription(mask: Int): UiText? =
        names(mask).takeIf { it.isNotEmpty() }?.let {
            UiText.resource(R.string.label_accepted_gifts_cd, UiText.joined(it, UiText.resource(R.string.label_list_separator)))
        }
}
