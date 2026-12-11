package com.teleflip.app.model

/**
 * Send-side message-effect picker (parity queue B13, slice 2).
 *
 * TDLib reports the effects Joe may attach through
 * `UpdateAvailableMessageEffects`: `reactionEffectIds` are the ones
 * usable on an ordinary text message (the sticker list belongs to
 * sticker sends, which TeleFlip does not offer effects on yet).
 * Each id resolves through `GetMessageEffect` to an emoji and a
 * Premium flag; Premium effects only send from a Premium account,
 * so the picker labels them and refuses instead of letting TDLib
 * reject the whole message.
 */
object MessageEffectPickerPolicy {
    /** One resolved effect offered in the picker. */
    data class Entry(
        val id: Long,
        val emoji: String,
        val isPremium: Boolean,
    )

    /** Picker rows stay D-pad friendly: never an endless list. */
    const val MAX_ENTRIES = 30

    /**
     * Usable text-message effect ids from an update: order kept,
     * duplicates and the no-effect id 0 dropped, capped.
     */
    fun usableIds(reactionEffectIds: LongArray?): List<Long> =
        (reactionEffectIds ?: LongArray(0))
            .filter { it != 0L }
            .distinct()
            .take(MAX_ENTRIES)

    /** Offer the picker only for a fresh, non-empty text draft. */
    fun shouldOffer(
        availableIds: List<Long>,
        draft: String,
        isEditing: Boolean,
    ): Boolean = availableIds.isNotEmpty() && draft.isNotBlank() && !isEditing

    /** Premium effects send only from a Premium account. */
    fun canSend(
        entry: Entry,
        userIsPremium: Boolean,
    ): Boolean = !entry.isPremium || userIsPremium

    /** D-pad row label; unresolved emoji and Premium are named. */
    fun rowLabel(
        entry: Entry,
        userIsPremium: Boolean,
    ): String {
        val emoji = entry.emoji.trim()
        val base = if (emoji.isEmpty()) "✨ Message effect" else "✨$emoji Message effect"
        return when {
            !entry.isPremium -> base
            userIsPremium -> "$base (Premium)"
            else -> "$base (Premium only)"
        }
    }
}
