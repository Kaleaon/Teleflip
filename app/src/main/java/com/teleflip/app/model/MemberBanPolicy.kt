package com.teleflip.app.model

/**
 * Ban / unban members (parity queue C2).
 *
 * Removing a member (`ChatMemberStatusLeft`) only takes them out;
 * they can rejoin from any invite link. Banning
 * (`ChatMemberStatusBanned`, `bannedUntilDate` 0 = forever) also
 * blocks rejoining until an admin unbans them. Bans exist only in
 * supergroups and channels — a basic group has no banned list —
 * and need the creator or an administrator with
 * `canRestrictMembers`. The owner can never be banned, and Joe
 * cannot ban himself. Unbanning sets the status back to left, the
 * official-client behaviour: the person may rejoin, but is not
 * silently put back in the chat.
 */
object MemberBanPolicy {
    /** Why a ban/unban cannot go ahead, or null when it can. */
    fun refusalReason(
        selfStatus: GroupInfoEditPolicy.SelfStatus,
        adminCanRestrictMembers: Boolean,
        isSupergroup: Boolean,
        targetIsCreator: Boolean,
        targetIsSelf: Boolean,
    ): String? =
        when {
            !isSupergroup ->
                "Bans only work in supergroups and channels, not basic groups"
            targetIsSelf -> "You cannot ban yourself"
            targetIsCreator -> "The group owner cannot be banned"
            selfStatus == GroupInfoEditPolicy.SelfStatus.CREATOR -> null
            selfStatus == GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR &&
                adminCanRestrictMembers -> null
            else -> "You need the Restrict members permission to ban or unban"
        }

    /** Banned-list row suffix: forever, or the date the ban lifts. */
    fun bannedUntilLabel(bannedUntilDate: Int): String {
        if (bannedUntilDate <= 0) return "banned forever"
        val date =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(bannedUntilDate * 1000L))
        return "banned until $date"
    }

    /** Confirm-menu heading spelling out what a ban does. */
    fun banConfirmTitle(
        memberName: String,
        chatTitle: String,
    ): String = "Ban $memberName from $chatTitle? They cannot rejoin until unbanned."

    /** Confirm-menu heading spelling out what an unban does. */
    fun unbanConfirmTitle(
        memberName: String,
        chatTitle: String,
    ): String = "Unban $memberName? They can rejoin $chatTitle, but are not added back."

    /** Timed-ban menu option label for a given [ModerationDuration]. */
    fun timedBanMenuLabel(duration: ModerationDuration): String =
        if (duration == ModerationDuration.FOREVER) {
            "⛔ Ban permanently"
        } else {
            "⏱️ Ban for ${duration.label}"
        }
}
