package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat
 * partner who has a TON wallet
 * card (slice 395).
 * TdApi.UserFullInfo
 * .tonWalletCard was dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a partner with a wallet card
 * looked exactly like one
 * without. Stored positive-only
 * as hasTonWalletCard, so unknown
 * or no card renders nothing and
 * nobody is falsely marked; the
 * card address and amount are
 * never stored or shown.
 * Display only; rendering it
 * never marks anything read.
 */
object TonWalletCardLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasTonWalletCard: Boolean): UiText? = if (hasTonWalletCard) UiText.resource(R.string.label_ton_wallet_card_ton_wallet_card) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasTonWalletCard: Boolean): UiText? =
        if (hasTonWalletCard) {
            UiText.resource(R.string.label_ton_wallet_card_ton_wallet_card_2)
        } else {
            null
        }
}
