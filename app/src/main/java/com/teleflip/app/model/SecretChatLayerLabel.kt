package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a secret chat's protocol
 * layer (slice 431). TdApi.SecretChat.layer was
 * dropped everywhere: only the pending/closed
 * state and who started it were folded in
 * (slices 352 and 412), so a secret chat on an
 * old protocol layer looked exactly like one on
 * the current layer behind the same lock icon.
 * Positive-only: 0 or negative means unknown
 * (no UpdateSecretChat seen yet, or not a
 * secret chat at all) and renders nothing.
 * Display only; rendering it never marks
 * anything read and never opens the chat.
 */
object SecretChatLayerLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(secretChatLayer: Int): UiText? =
        if (secretChatLayer > 0) {
            UiText.resource(
                R.string.label_secret_chat_layer_secret_chat_layer,
                secretChatLayer,
            )
        } else {
            null
        }

    /** Spoken form for accessibility, or null when unknown. */
    fun contentDescription(secretChatLayer: Int): UiText? =
        if (secretChatLayer > 0) {
            UiText.resource(
                R.string.label_secret_chat_layer_secret_chat_layer_2,
                secretChatLayer,
            )
        } else {
            null
        }
}
