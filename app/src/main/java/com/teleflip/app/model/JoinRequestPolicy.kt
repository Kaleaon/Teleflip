package com.teleflip.app.model

/**
 * Join-request handling (parity queue C4).
 *
 * Invite links that create join requests (C3 shows the waiting
 * counts) left Joe with no way to act on them. TDLib's
 * `GetChatJoinRequests` lists who is waiting, `ProcessChatJoinRequest`
 * approves or declines one person, and `ProcessChatJoinRequests`
 * handles every pending request at once. Seeing and processing
 * requests needs the creator or an administrator with
 * `canInviteUsers` — plain members never can, even in groups where
 * members may create invite links.
 */
object JoinRequestPolicy {
    /** One pending request as the list and action menus show it. */
    data class RequestInfo(
        val userId: Long,
        val name: String = "",
        val username: String = "",
        val bio: String = "",
        val date: Int = 0,
    )

    /** Why requests cannot be handled here, or null when they can. */
    fun refusalReason(
        selfStatus: GroupInfoEditPolicy.SelfStatus,
        adminCanInviteUsers: Boolean,
        isGroupOrChannel: Boolean,
    ): String? =
        when {
            !isGroupOrChannel ->
                "Join requests only exist in groups and channels"
            selfStatus == GroupInfoEditPolicy.SelfStatus.CREATOR -> null
            selfStatus == GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR &&
                adminCanInviteUsers -> null
            else ->
                "You need the Invite users administrator permission " +
                    "to handle join requests"
        }

    /** Display name, falling back to username, then a plain label. */
    fun displayName(info: RequestInfo): String =
        when {
            info.name.isNotBlank() -> info.name
            info.username.isNotBlank() -> "@${info.username}"
            else -> "Telegram user"
        }

    /** List-row label: who, when they asked, and their bio if any. */
    fun requestLabel(info: RequestInfo): String {
        val parts = mutableListOf(displayName(info))
        if (info.name.isNotBlank() && info.username.isNotBlank()) {
            parts.add("@${info.username}")
        }
        if (info.date > 0) {
            val date =
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                    .format(java.util.Date(info.date * 1000L))
            parts.add("asked $date")
        }
        val bio = info.bio.trim().replace(Regex("\\s+"), " ")
        if (bio.isNotEmpty()) {
            parts.add(if (bio.length > 60) bio.take(57) + "..." else bio)
        }
        return parts.joinToString(" • ")
    }

    /** Confirm-menu heading spelling out what approving does. */
    fun approveConfirmTitle(
        info: RequestInfo,
        chatTitle: String,
    ): String {
        return "Approve ${displayName(info)}? They join $chatTitle right away."
    }

    /** Confirm-menu heading spelling out what declining does. */
    fun declineConfirmTitle(
        info: RequestInfo,
        chatTitle: String,
    ): String {
        return "Decline ${displayName(info)}? They stay out of $chatTitle " +
            "and can ask again later."
    }

    /** Confirm-menu heading for handling every pending request. */
    fun processAllConfirmTitle(
        count: Int,
        approve: Boolean,
        chatTitle: String,
    ): String {
        val people = if (count == 1) "1 person" else "$count people"
        return if (approve) {
            "Approve all $people waiting to join $chatTitle?"
        } else {
            "Decline all $people waiting to join $chatTitle? " +
                "They can ask again later."
        }
    }
}
