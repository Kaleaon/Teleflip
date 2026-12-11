package com.teleflip.app.model

/**
 * Group and channel statistics (parity queue C6).
 *
 * TDLib's `GetChatStatistics` returns a supergroup or channel
 * summary for its administrators: member/message/viewer counts
 * with the previous period for comparison, top senders,
 * administrators and inviters in groups, and mean views/shares/
 * reactions plus recent post interactions in channels. The
 * graphs in the same payload are pictures; on a keypad phone the
 * numbers themselves are the useful part, so they render as
 * plain D-pad menu rows.
 */
object ChatStatisticsPolicy {
    /** One measured value with its previous-period comparison. */
    data class Value(
        val value: Double = 0.0,
        val previousValue: Double = 0.0,
        val growthRatePercentage: Double = 0.0,
    )

    /** A top sender/administrator/inviter row, name resolved. */
    data class TopInfo(
        val name: String = "",
        val count: Int = 0,
        val detail: String = "",
    )

    /** Supergroup summary as the statistics menu shows it. */
    data class SupergroupStats(
        val periodStart: Int = 0,
        val periodEnd: Int = 0,
        val memberCount: Value = Value(),
        val messageCount: Value = Value(),
        val viewerCount: Value = Value(),
        val senderCount: Value = Value(),
        val topSenders: List<TopInfo> = emptyList(),
        val topAdministrators: List<TopInfo> = emptyList(),
        val topInviters: List<TopInfo> = emptyList(),
    )

    /** Channel summary as the statistics menu shows it. */
    data class ChannelStats(
        val periodStart: Int = 0,
        val periodEnd: Int = 0,
        val memberCount: Value = Value(),
        val meanMessageViewCount: Value = Value(),
        val meanMessageShareCount: Value = Value(),
        val meanMessageReactionCount: Value = Value(),
        val meanStoryViewCount: Value = Value(),
        val meanStoryShareCount: Value = Value(),
        val meanStoryReactionCount: Value = Value(),
        val enabledNotificationsPercentage: Double = 0.0,
        val recentInteractions: List<String> = emptyList(),
    )

    /** Why statistics cannot be shown here, or null when they can. */
    fun refusalReason(
        selfStatus: GroupInfoEditPolicy.SelfStatus,
        isSupergroup: Boolean,
    ): String? =
        when {
            !isSupergroup ->
                "Statistics only exist for supergroups and channels"
            selfStatus == GroupInfoEditPolicy.SelfStatus.CREATOR -> null
            selfStatus == GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR -> null
            else ->
                "Statistics are only shown to this chat's administrators"
        }

    /** "2026-12-04 to 2026-12-11", or empty when unknown. */
    fun periodLabel(
        startDate: Int,
        endDate: Int,
    ): String {
        if (startDate <= 0 || endDate <= 0) return ""
        val format =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val start = format.format(java.util.Date(startDate * 1000L))
        val end = format.format(java.util.Date(endDate * 1000L))
        return "$start to $end"
    }

    /** Count row: "Members: 1,234 (was 1,100, +12.2%)". */
    fun valueLine(
        label: String,
        value: Value,
    ): String = "$label: ${countLabel(value.value)}${comparison(value, ::countLabel)}"

    /** Mean row: "Views per post: 812.5 (was 700.0, +16.1%)". */
    fun meanLine(
        label: String,
        value: Value,
    ): String = "$label: ${meanLabel(value.value)}${comparison(value, ::meanLabel)}"

    /** Recent channel post/story interaction row. */
    fun interactionLine(
        isStory: Boolean,
        viewCount: Int,
        forwardCount: Int,
        reactionCount: Int,
    ): String {
        val kind = if (isStory) "Story" else "Post"
        return "👁️ $kind: $viewCount views, " +
            "$forwardCount shares, $reactionCount reactions"
    }

    /** Every supergroup row, in menu order. */
    fun supergroupLines(stats: SupergroupStats): List<String> {
        val lines = mutableListOf<String>()
        periodLabel(stats.periodStart, stats.periodEnd)
            .takeIf { it.isNotEmpty() }
            ?.let { lines.add("📅 $it") }
        lines.add(valueLine("👥 Members", stats.memberCount))
        lines.add(valueLine("💬 Messages", stats.messageCount))
        lines.add(valueLine("👁️ Viewers", stats.viewerCount))
        lines.add(valueLine("✍️ Senders", stats.senderCount))
        if (stats.topSenders.isNotEmpty()) {
            lines.add("Top senders:")
            stats.topSenders.forEach { sender ->
                val name = sender.name.ifBlank { "Telegram user" }
                val detail =
                    if (sender.detail.isNotBlank()) {
                        " (${sender.detail})"
                    } else {
                        ""
                    }
                lines.add("✍️ $name: ${sender.count} messages$detail")
            }
        }
        if (stats.topAdministrators.isNotEmpty()) {
            lines.add("Top administrators:")
            stats.topAdministrators.forEach { admin ->
                val name = admin.name.ifBlank { "Telegram user" }
                lines.add("🛡️ $name: ${admin.detail}")
            }
        }
        if (stats.topInviters.isNotEmpty()) {
            lines.add("Top inviters:")
            stats.topInviters.forEach { inviter ->
                val name = inviter.name.ifBlank { "Telegram user" }
                lines.add("➕ $name: added ${inviter.count} members")
            }
        }
        return lines
    }

    /** Every channel row, in menu order. */
    fun channelLines(stats: ChannelStats): List<String> {
        val lines = mutableListOf<String>()
        periodLabel(stats.periodStart, stats.periodEnd)
            .takeIf { it.isNotEmpty() }
            ?.let { lines.add("📅 $it") }
        lines.add(valueLine("👥 Members", stats.memberCount))
        lines.add(meanLine("👁️ Views per post", stats.meanMessageViewCount))
        lines.add(meanLine("↗️ Shares per post", stats.meanMessageShareCount))
        lines.add(
            meanLine("❤️ Reactions per post", stats.meanMessageReactionCount),
        )
        lines.add(meanLine("👁️ Views per story", stats.meanStoryViewCount))
        lines.add(meanLine("↗️ Shares per story", stats.meanStoryShareCount))
        lines.add(
            meanLine("❤️ Reactions per story", stats.meanStoryReactionCount),
        )
        lines.add(
            "🔔 Notifications on: " +
                "${meanLabel(stats.enabledNotificationsPercentage)}%",
        )
        if (stats.recentInteractions.isNotEmpty()) {
            lines.add("Recent posts and stories:")
            lines.addAll(stats.recentInteractions)
        }
        return lines
    }

    private fun countLabel(value: Double): String =
        java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)
            .format(value)

    private fun meanLabel(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)

    private fun comparison(
        value: Value,
        format: (Double) -> String,
    ): String {
        if (value.previousValue == 0.0 && value.growthRatePercentage == 0.0) {
            return ""
        }
        val growth =
            String.format(
                java.util.Locale.US,
                "%+.1f%%",
                value.growthRatePercentage,
            )
        return " (was ${format(value.previousValue)}, $growth)"
    }
}
