package com.teleflip.app.model

/**
 * Invite-link creation and management (parity queue C3).
 *
 * Joining through a link already worked; creating one did not.
 * TDLib's `CreateChatInviteLink` makes a link for a group or
 * channel, `GetChatInviteLinks` lists the ones Joe created, and
 * `RevokeChatInviteLink` kills one (revoking the primary link
 * replaces it with a fresh one). Creating links needs the creator,
 * an administrator with `canInviteUsers`, or — in groups where
 * members may invite — any member (`ChatPermissions.canInviteUsers`).
 * Channels never let plain members create links.
 */
object InviteLinkPolicy {
    /** Telegram caps invite-link names at 32 characters. */
    const val MAX_NAME_LENGTH = 32

    /** Telegram caps invite-link member limits at 99,999 (0 means unlimited). */
    const val MAX_MEMBER_LIMIT = 99_999

    /** Upper bound for custom expiration input in days. */
    const val MAX_EXPIRATION_DAYS = 3_650

    const val SECONDS_PER_HOUR = 3_600L
    const val SECONDS_PER_DAY = 86_400L
    const val SECONDS_PER_WEEK = 604_800L

    /** One invite link as the list and action menus show it. */
    data class InviteLinkInfo(
        val link: String,
        val name: String = "",
        val isPrimary: Boolean = false,
        val memberCount: Int = 0,
        val memberLimit: Int = 0,
        val expirationDate: Int = 0,
        val createsJoinRequest: Boolean = false,
        val pendingJoinRequestCount: Int = 0,
    )

    /** Mutable configuration state used while creating or editing a link. */
    data class LinkDraft(
        val name: String = "",
        val createsJoinRequest: Boolean = false,
        val expirationDate: Int = 0,
        val expirationLabel: String = "Never",
        val memberLimit: Int = 0,
    )

    /** Secondary links can be edited; Telegram forbids editing primary links. */
    fun canEdit(info: InviteLinkInfo): Boolean = !info.isPrimary

    /** True when [limit] is within Telegram's allowed 0..99,999 range. */
    fun isValidMemberLimit(limit: Int): Boolean = limit in 0..MAX_MEMBER_LIMIT

    /** Parse a custom member-limit string; blank means unlimited (0). */
    fun parseMemberLimit(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0
        val parsed = trimmed.toIntOrNull() ?: return null
        return if (isValidMemberLimit(parsed)) parsed else null
    }

    /** Telegram requires memberLimit to be 0 whenever createsJoinRequest is true. */
    fun effectiveMemberLimit(
        memberLimit: Int,
        createsJoinRequest: Boolean,
    ): Int = if (createsJoinRequest) 0 else memberLimit

    /** Compute Unix epoch seconds for a relative duration, or 0 for never. */
    fun expirationTimestamp(
        durationSeconds: Long,
        nowSeconds: Long = System.currentTimeMillis() / 1_000L,
    ): Int {
        if (durationSeconds <= 0L) return 0
        return (nowSeconds + durationSeconds).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** Parse a positive custom expiration day count, or null if invalid. */
    fun parseCustomExpirationDays(raw: String): Int? {
        val days = raw.trim().toIntOrNull() ?: return null
        return if (days in 1..MAX_EXPIRATION_DAYS) days else null
    }

    /** Why links cannot be managed here, or null when they can. */
    fun refusalReason(
        selfStatus: GroupInfoEditPolicy.SelfStatus,
        adminCanInviteUsers: Boolean,
        memberCanInviteUsers: Boolean,
        isGroupOrChannel: Boolean,
    ): String? =
        when {
            !isGroupOrChannel ->
                "Invite links only work in groups and channels"
            selfStatus == GroupInfoEditPolicy.SelfStatus.CREATOR -> null
            selfStatus == GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR &&
                adminCanInviteUsers -> null
            selfStatus == GroupInfoEditPolicy.SelfStatus.MEMBER &&
                memberCanInviteUsers -> null
            else -> "You need the Invite users permission to manage invite links"
        }

    /** Trimmed link name, or null when it is over the cap. */
    fun cleanName(raw: String): String? {
        val name = raw.trim()
        return if (name.length <= MAX_NAME_LENGTH) name else null
    }

    /** List-row label: name (or kind), joins so far, join requests. */
    fun linkLabel(info: InviteLinkInfo): String {
        val title =
            when {
                info.name.isNotBlank() -> info.name
                info.isPrimary -> "Primary link"
                else -> "Invite link"
            }
        val parts = mutableListOf(title)
        parts.add(
            if (info.memberLimit > 0) {
                "${info.memberCount}/${info.memberLimit} joined"
            } else {
                "${info.memberCount} joined"
            },
        )
        if (info.createsJoinRequest) parts.add("join requests")
        if (info.pendingJoinRequestCount > 0) {
            parts.add("${info.pendingJoinRequestCount} waiting")
        }
        if (info.expirationDate > 0) {
            val date =
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                    .format(java.util.Date(info.expirationDate * 1000L))
            parts.add("expires $date")
        }
        return parts.joinToString(" • ")
    }

    /** Confirm-menu heading spelling out what revoking does. */
    fun revokeConfirmTitle(info: InviteLinkInfo): String =
        if (info.isPrimary) {
            "Revoke the primary link? A new primary link replaces it; " +
                "the old one stops working."
        } else {
            "Revoke this invite link? Anyone holding it can no longer join with it."
        }
}
