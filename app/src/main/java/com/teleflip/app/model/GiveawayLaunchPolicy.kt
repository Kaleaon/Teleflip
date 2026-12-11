package com.teleflip.app.model

/**
 * Giveaway creation (parity queue D3): launching a prepaid
 * giveaway that is already paid for and waiting on a chat.
 * Buying a brand-new giveaway needs a store/Stars payment,
 * which TeleFlip does not do — no Play Store on the device —
 * so this covers the launch half only, and says so in the UI.
 * Pure labels and date math; the TDLib call lives in the
 * manager, the D-pad menus in MainActivity.
 */
object GiveawayLaunchPolicy {
    /** How long a launched giveaway can run, in days. */
    val durationDays: List<Int> = listOf(1, 3, 7)

    /** Winners-selection timestamp [days] after [nowSeconds]. */
    fun selectionDate(
        nowSeconds: Long,
        days: Int,
    ): Int {
        val safeDays = if (days in durationDays) days else durationDays.first()
        return (nowSeconds + safeDays * 86_400L).toInt()
    }

    /** "3 winners × 3 months of Premium", shared by the rows. */
    fun prizeSummary(prepaid: GiveawayBoostPolicy.Prepaid): String {
        val winners =
            if (prepaid.winnerCount == 1) {
                "1 winner"
            } else {
                "${prepaid.winnerCount} winners"
            }
        return "$winners × " +
            GiveawayBoostPolicy.prizeLabel(
                prepaid.monthCount,
                prepaid.starCount,
            )
    }

    /** Launch row shown under the boost status lines. */
    fun launchLabel(prepaid: GiveawayBoostPolicy.Prepaid): String = "🎁 Launch giveaway: ${prizeSummary(prepaid)}..."

    /** One duration choice in the launch menu. */
    fun durationLabel(days: Int): String =
        if (days == 1) {
            "Winners picked in 1 day"
        } else {
            "Winners picked in $days days"
        }

    /**
     * Plain-words summary on the confirm menu: what launches,
     * when winners are picked, and the fixed choices (all
     * members eligible, winners list public) so nothing about
     * the launch is a surprise.
     */
    fun confirmLabel(
        prepaid: GiveawayBoostPolicy.Prepaid,
        days: Int,
    ): String =
        "Launch ${prizeSummary(prepaid)} — " +
            "${durationLabel(days).lowercase()}, " +
            "all members eligible, winners list public. " +
            "This uses the prepaid giveaway; nothing new is bought."
}
