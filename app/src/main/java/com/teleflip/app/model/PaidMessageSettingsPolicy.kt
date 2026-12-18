package com.teleflip.app.model

/**
 * Admin paid-message pricing settings for supergroups and channels
 * (`SetChatPaidMessageStarCount`). Kept in its own object so
 * [GroupInfoEditPolicy] stays within Detekt's function budget.
 */
object PaidMessageSettingsPolicy {
    /** Telegram allows configuring 0 (off) up to 10,000 Stars per message. */
    const val MAX_STAR_COUNT: Long = 10_000L

    /** Quick D-pad presets offered before the custom-amount dialog. */
    val PRESETS: List<Long> = listOf(0L, 10L, 25L, 50L, 100L, 250L, 500L, 1000L)

    fun canSet(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
        isSupergroup: Boolean,
        canEnablePaidMessages: Boolean,
        currentStarCount: Long,
    ): Boolean {
        val hasRight =
            when (status) {
                GroupInfoEditPolicy.SelfStatus.CREATOR -> true
                GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR -> adminCanChangeInfo
                GroupInfoEditPolicy.SelfStatus.MEMBER, GroupInfoEditPolicy.SelfStatus.OTHER -> false
            }
        return isSupergroup && hasRight && (canEnablePaidMessages || currentStarCount > 0L)
    }

    fun isValidStarCount(starCount: Long): Boolean = starCount in 0L..MAX_STAR_COUNT

    fun parseCustomStarCount(raw: String): Long? {
        val parsed = raw.trim().toLongOrNull() ?: return null
        return parsed.takeIf { isValidStarCount(it) }
    }

    fun label(starCount: Long): String =
        when {
            starCount <= 0L -> "Off"
            starCount == 1L -> "1 Star"
            else -> "$starCount Stars"
        }

    fun rowLabel(currentStarCount: Long): String = "⭐ Paid Messages (${label(currentStarCount)})..."

    fun menuLabel(
        starCount: Long,
        currentStarCount: Long,
    ): String {
        val marker = if (starCount == currentStarCount) "✅" else "⭐"
        return "$marker ${label(starCount)}"
    }
}
