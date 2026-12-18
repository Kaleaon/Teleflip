package com.teleflip.app.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared duration presets for timed bans and per-member restrictions.
 * `seconds == 0` represents a permanent ban or indefinite restriction.
 */
enum class ModerationDuration(
    val seconds: Int,
    val label: String,
) {
    ONE_HOUR(3600, "1 hour"),
    ONE_DAY(86400, "1 day"),
    SEVEN_DAYS(604800, "7 days"),
    FOREVER(0, "Forever"),
}

/**
 * Snapshot of the chat, caller, and target member state needed to
 * render and guard the member moderation menus.
 */
data class MemberModerationContext(
    val isSupergroup: Boolean,
    val isChannel: Boolean,
    val selfStatus: GroupInfoEditPolicy.SelfStatus,
    val selfAdminRights: AdminRightsPolicy.AdminRights?,
    val targetIsSelf: Boolean,
    val targetIsCreator: Boolean,
    val targetIsAdmin: Boolean,
    val targetIsRestricted: Boolean,
    val targetCanBeEdited: Boolean,
    val targetPermissions: GroupInfoEditPolicy.MemberPermissions,
    val targetRestrictedUntilDate: Int,
    val targetAdminRights: AdminRightsPolicy.AdminRights?,
    val targetCustomTitle: String,
) {
    val canRestrictMembers: Boolean
        get() =
            MemberRestrictionPolicy.refusalReason(
                selfStatus = selfStatus,
                adminCanRestrictMembers =
                    selfAdminRights?.isGranted(AdminRightsPolicy.AdminRightKey.RESTRICT_MEMBERS) == true,
                isSupergroup = isSupergroup,
                isChannel = isChannel,
                targetIsCreator = targetIsCreator,
                targetIsSelf = targetIsSelf,
            ) == null

    val adminRightsRefusal: String?
        get() =
            AdminRightsPolicy.refusalReason(
                selfStatus = selfStatus,
                adminCanPromoteMembers =
                    selfAdminRights?.isGranted(AdminRightsPolicy.AdminRightKey.PROMOTE_MEMBERS) == true,
                isSupergroup = isSupergroup,
                targetIsCreator = targetIsCreator,
                targetIsSelf = targetIsSelf,
                targetIsAdmin = targetIsAdmin,
                targetCanBeEdited = targetCanBeEdited,
            )
}

/**
 * Per-member restriction / mute policy for supergroups.
 *
 * Telegram only supports per-member `ChatMemberStatusRestricted` in
 * supergroups (not basic groups and not broadcast channels), and requires
 * the group owner or an administrator with `canRestrictMembers`.
 */
object MemberRestrictionPolicy {
    /**
     * Most common restriction toggles shown on Page 1 of the editor,
     * keeping the remaining `ChatPermissions` flags on subsequent pages.
     */
    val PRIMARY_PERMISSION_KEYS: List<GroupInfoEditPolicy.PermissionKey> =
        listOf(
            GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES,
            GroupInfoEditPolicy.PermissionKey.SEND_PHOTOS,
            GroupInfoEditPolicy.PermissionKey.SEND_VIDEOS,
            GroupInfoEditPolicy.PermissionKey.SEND_DOCUMENTS,
            GroupInfoEditPolicy.PermissionKey.SEND_OTHER,
        )

    /** Why restricting/unrestricting cannot go ahead, or null when allowed. */
    fun refusalReason(
        selfStatus: GroupInfoEditPolicy.SelfStatus,
        adminCanRestrictMembers: Boolean,
        isSupergroup: Boolean,
        isChannel: Boolean,
        targetIsCreator: Boolean,
        targetIsSelf: Boolean,
    ): String? =
        when {
            !isSupergroup ->
                "Member restrictions only work in supergroups, not basic groups"
            isChannel ->
                "Member restrictions are not supported in channels"
            targetIsSelf -> "You cannot restrict yourself"
            targetIsCreator -> "The group owner cannot be restricted"
            selfStatus == GroupInfoEditPolicy.SelfStatus.CREATOR -> null
            selfStatus == GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR &&
                adminCanRestrictMembers -> null
            else -> "You need the Restrict members permission to restrict members"
        }

    /**
     * Computes the TDLib Unix expiry timestamp (in seconds) for [duration].
     * Returns 0 for [ModerationDuration.FOREVER].
     */
    fun expiryTimestamp(
        duration: ModerationDuration,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Int {
        if (duration == ModerationDuration.FOREVER || duration.seconds <= 0) return 0
        val expiry = nowEpochSeconds + duration.seconds.toLong()
        return expiry.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    /** Restricted-list row suffix: forever, or the date the restriction lifts. */
    fun restrictedUntilLabel(restrictedUntilDate: Int): String {
        if (restrictedUntilDate <= 0) return "restricted forever"
        val date =
            SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .format(Date(restrictedUntilDate * 1000L))
        return "restricted until $date"
    }

    /** Duration picker row label, marking the active choice. */
    fun durationMenuLabel(
        duration: ModerationDuration,
        selected: ModerationDuration?,
    ): String {
        val marker = if (duration == selected) "✅" else "⏱️"
        return "$marker ${duration.label}"
    }

    /** Duration summary row shown at the top of the restriction editor. */
    fun durationRowLabel(
        selected: ModerationDuration?,
        existingUntilDate: Int,
    ): String =
        when {
            selected != null -> "⏱️ Duration: ${selected.label}..."
            existingUntilDate > 0 -> {
                val date =
                    SimpleDateFormat("yyyy-MM-dd", Locale.US)
                        .format(Date(existingUntilDate * 1000L))
                "⏱️ Duration: until $date..."
            }
            else -> "⏱️ Duration: ${ModerationDuration.FOREVER.label}..."
        }

    /** All member permissions disabled (quick "Mute all messages" action). */
    fun allMutedPermissions(): GroupInfoEditPolicy.MemberPermissions =
        GroupInfoEditPolicy.MemberPermissions(
            List(GroupInfoEditPolicy.PermissionKey.values().size) { false },
        )
}
