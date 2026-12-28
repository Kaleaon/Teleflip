package com.teleflip.app.model

/**
 * Packed botInfo state for ChatModel (slice
 * 514). Slices 433-437 folded five
 * `TdApi.BotInfo` presence flags
 * (hasMediaPreviews, canManageEmojiStatus,
 * menuButton, affiliateProgram and
 * verificationParameters) as separate Boolean
 * ChatModel slots; with the synthetic
 * constructor at the JVM 255-slot limit,
 * the five now pack into one mask (bits
 * 1/2/4/8/16 in that order), freeing four
 * slots. The cache still stores the five
 * flags separately, so re-encoding the
 * in-memory state loses nothing persisted.
 * Menu text/url, program terms/IDs and
 * verification organization/icon/description
 * are never stored or shown. Display only;
 * rendering never opens the bot, its menu
 * or any link, and never marks read.
 */
object BotInfoStateLabel {
    /** Mask from the five slice 433-437 flags. */
    fun stateOf(
        hasMediaPreviews: Boolean,
        canManageEmojiStatus: Boolean,
        hasMenuButton: Boolean,
        hasAffiliateProgram: Boolean,
        canVerifyAccounts: Boolean,
    ): Int =
        (if (hasMediaPreviews) 1 else 0) +
            (if (canManageEmojiStatus) 2 else 0) +
            (if (hasMenuButton) 4 else 0) +
            (if (hasAffiliateProgram) 8 else 0) +
            (if (canVerifyAccounts) 16 else 0)

    /** Slice 433 media-previews flag from a packed state. */
    fun hasMediaPreviewsOf(botInfoState: Int): Boolean = botInfoState and 1 != 0

    /** Slice 434 emoji-status flag from a packed state. */
    fun canManageEmojiStatusOf(botInfoState: Int): Boolean = botInfoState and 2 != 0

    /** Slice 435 menu-button flag from a packed state. */
    fun hasMenuButtonOf(botInfoState: Int): Boolean = botInfoState and 4 != 0

    /** Slice 436 affiliate-program flag from a packed state. */
    fun hasAffiliateProgramOf(botInfoState: Int): Boolean = botInfoState and 8 != 0

    /** Slice 437 can-verify flag from a packed state. */
    fun canVerifyAccountsOf(botInfoState: Int): Boolean = botInfoState and 16 != 0
}
