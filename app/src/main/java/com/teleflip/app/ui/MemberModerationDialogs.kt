package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MemberModerationContext
import com.teleflip.app.model.MemberRestrictionPolicy
import com.teleflip.app.model.ModerationDuration
import com.teleflip.app.telegram.TelegramManager

/**
 * Paginated D-pad moderation dialogs for per-member restrictions,
 * the restricted-members list, and granular administrator rights.
 *
 * All menus use [OptionsMenuDialog] (9 rows/page, 1-9 keypad select,
 * left/right or star/pound paging) and [KeypadTextDialog] for T9
 * custom-title entry. Draft toggle states stay in memory across page
 * turns and submit a single TDLib status mutation on Save.
 */
internal class MemberModerationDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
) {
    private data class RestrictionDraft(
        val permissions: GroupInfoEditPolicy.MemberPermissions,
        val duration: ModerationDuration?,
        val existingUntilDate: Int,
        val isCurrentlyRestricted: Boolean,
    )

    private data class AdminRightsDraft(
        val rights: AdminRightsPolicy.AdminRights,
        val customTitle: String,
        val targetIsAdmin: Boolean,
    )

    fun showRestrictedMembersMenu(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadRestrictedMembers(chat.id) { members, error ->
            if (error != null) {
                notify(error, true)
                return@loadRestrictedMembers
            }
            if (members.isEmpty()) {
                notify("No restricted members in ${chat.title}", false)
                return@loadRestrictedMembers
            }
            val options =
                members.mapIndexed { idx, member ->
                    MenuOption(
                        idx + 1,
                        "🔇 ${member.name} (${MemberRestrictionPolicy.restrictedUntilLabel(member.restrictedUntilDate)})",
                    ) {
                        showRestrictedMemberActionsMenu(chat, member)
                    }
                }
            OptionsMenuDialog(activity, "🔇 Restricted (${members.size})", options).show()
        }
    }

    private fun showRestrictedMemberActionsMenu(
        chat: ChatModel,
        member: GroupMember,
    ) {
        val options =
            listOf(
                MenuOption(1, "✏️ Edit Restrictions...") {
                    telegramManager.loadMemberModerationContext(chat.id, member.userId) { context, error ->
                        if (context != null) {
                            openRestrictMemberEditor(chat, member, context)
                        } else {
                            notify(error ?: "Could not load member restrictions", true)
                        }
                    }
                },
                MenuOption(2, "🔓 Remove Restrictions") {
                    liftRestrictions(chat, member)
                },
                MenuOption(3, "Cancel") {},
            )
        OptionsMenuDialog(
            activity,
            "${member.name} (${MemberRestrictionPolicy.restrictedUntilLabel(member.restrictedUntilDate)})",
            options,
        ).show()
    }

    fun openRestrictMemberEditor(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
    ) {
        val refusal =
            MemberRestrictionPolicy.refusalReason(
                selfStatus = context.selfStatus,
                adminCanRestrictMembers =
                    context.selfAdminRights?.isGranted(AdminRightsPolicy.AdminRightKey.RESTRICT_MEMBERS) == true,
                isSupergroup = context.isSupergroup,
                isChannel = context.isChannel,
                targetIsCreator = context.targetIsCreator,
                targetIsSelf = context.targetIsSelf,
            )
        if (refusal != null) {
            notify(refusal, true)
            return
        }
        val initialDuration =
            when {
                !context.targetIsRestricted -> ModerationDuration.ONE_DAY
                context.targetRestrictedUntilDate <= 0 -> ModerationDuration.FOREVER
                else -> null
            }
        val draft =
            RestrictionDraft(
                permissions = context.targetPermissions,
                duration = initialDuration,
                existingUntilDate = context.targetRestrictedUntilDate,
                isCurrentlyRestricted = context.targetIsRestricted,
            )
        showRestrictMemberMenu(chat, member, context, draft, page = 0)
    }

    private fun showRestrictMemberMenu(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        draft: RestrictionDraft,
        page: Int,
    ) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(
                options.size + 1,
                MemberRestrictionPolicy.durationRowLabel(draft.duration, draft.existingUntilDate),
            ) {
                showRestrictionDurationMenu(chat, member, context, draft, page)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🔇 Mute all messages") {
                val muted = draft.copy(permissions = MemberRestrictionPolicy.allMutedPermissions())
                showRestrictMemberMenu(chat, member, context, muted, page = 0)
            },
        )

        val primaryKeys = MemberRestrictionPolicy.PRIMARY_PERMISSION_KEYS
        val secondaryKeys = GroupInfoEditPolicy.PermissionKey.values().filterNot { it in primaryKeys }
        val page1PermissionCount = if (draft.isCurrentlyRestricted) primaryKeys.size else primaryKeys.size + 1
        val orderedKeys = primaryKeys + secondaryKeys

        orderedKeys.take(page1PermissionCount).forEach { key ->
            options.add(restrictionToggleOption(options.size, chat, member, context, draft, key))
        }
        options.add(
            MenuOption(options.size + 1, "✅ Save Restrictions") {
                saveRestrictions(chat, member, draft)
            },
        )
        if (draft.isCurrentlyRestricted) {
            options.add(
                MenuOption(options.size + 1, "🔓 Remove Restrictions") {
                    liftRestrictions(chat, member)
                },
            )
        }
        orderedKeys.drop(page1PermissionCount).forEach { key ->
            options.add(restrictionToggleOption(options.size, chat, member, context, draft, key))
        }

        OptionsMenuDialog(activity, "Restrict: ${member.name}", options, initialPage = page).show()
    }

    private fun restrictionToggleOption(
        index: Int,
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        draft: RestrictionDraft,
        key: GroupInfoEditPolicy.PermissionKey,
    ): MenuOption {
        val allowed = draft.permissions.isAllowed(key)
        return MenuOption(
            index + 1,
            GroupInfoEditPolicy.permissionMenuLabel(key, allowed),
        ) {
            val updated = draft.copy(permissions = draft.permissions.withPermission(key, !allowed))
            showRestrictMemberMenu(chat, member, context, updated, page = index / PAGE_SIZE)
        }
    }

    private fun showRestrictionDurationMenu(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        draft: RestrictionDraft,
        returnPage: Int,
    ) {
        val options =
            ModerationDuration.values().mapIndexed { idx, duration ->
                MenuOption(
                    idx + 1,
                    MemberRestrictionPolicy.durationMenuLabel(duration, draft.duration),
                ) {
                    val updated = draft.copy(duration = duration)
                    showRestrictMemberMenu(chat, member, context, updated, page = returnPage)
                }
            }
        OptionsMenuDialog(
            activity,
            "Restriction Duration: ${member.name}",
            options,
            onCancel = { showRestrictMemberMenu(chat, member, context, draft, page = returnPage) },
        ).show()
    }

    private fun saveRestrictions(
        chat: ChatModel,
        member: GroupMember,
        draft: RestrictionDraft,
    ) {
        val untilDate =
            draft.duration?.let { MemberRestrictionPolicy.expiryTimestamp(it) }
                ?: draft.existingUntilDate
        telegramManager.restrictChatMember(
            chat.id,
            member.userId,
            draft.permissions,
            untilDate,
        ) { ok, err ->
            notify(
                if (ok) "Restrictions saved for ${member.name}" else err ?: "Could not save restrictions",
                !ok,
            )
        }
    }

    private fun liftRestrictions(
        chat: ChatModel,
        member: GroupMember,
    ) {
        telegramManager.unrestrictChatMember(chat.id, member.userId) { ok, err ->
            notify(
                if (ok) "Removed restrictions for ${member.name}" else err ?: "Could not remove restrictions",
                !ok,
            )
        }
    }

    fun openAdminRightsEditor(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
    ) {
        val refusal = context.adminRightsRefusal
        if (refusal != null) {
            notify(refusal, true)
            return
        }
        val callerRights = context.selfAdminRights ?: AdminRightsPolicy.AdminRights.empty()
        val editableKeys = AdminRightsPolicy.editableKeys(callerRights, context.isChannel)
        if (editableKeys.isEmpty()) {
            notify("You have no administrator rights to delegate", true)
            return
        }
        val initialRights =
            (context.targetAdminRights ?: AdminRightsPolicy.AdminRights.empty())
                .clampTo(callerRights, context.isChannel)
        val draft =
            AdminRightsDraft(
                rights = initialRights,
                customTitle = context.targetCustomTitle,
                targetIsAdmin = context.targetIsAdmin,
            )
        showAdminRightsMenu(chat, member, context, editableKeys, draft, page = 0)
    }

    private fun showAdminRightsMenu(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        editableKeys: List<AdminRightsPolicy.AdminRightKey>,
        draft: AdminRightsDraft,
        page: Int,
    ) {
        val options = mutableListOf<MenuOption>()
        if (!context.isChannel) {
            options.add(
                MenuOption(options.size + 1, AdminRightsPolicy.customTitleRowLabel(draft.customTitle)) {
                    openCustomTitleDialog(chat, member, context, editableKeys, draft, page)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "✅ Save Admin Rights") {
                saveAdminRights(chat, member, context, draft)
            },
        )
        if (draft.targetIsAdmin) {
            options.add(
                MenuOption(options.size + 1, "⬇️ Demote to Member") {
                    demoteAdmin(chat, member)
                },
            )
        }
        editableKeys.forEach { key ->
            val idx = options.size
            val granted = draft.rights.isGranted(key)
            options.add(
                MenuOption(idx + 1, AdminRightsPolicy.rightMenuLabel(key, granted)) {
                    val updated = draft.copy(rights = draft.rights.withRight(key, !granted))
                    showAdminRightsMenu(chat, member, context, editableKeys, updated, page = idx / PAGE_SIZE)
                },
            )
        }
        OptionsMenuDialog(activity, "Admin Rights: ${member.name}", options, initialPage = page).show()
    }

    private fun openCustomTitleDialog(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        editableKeys: List<AdminRightsPolicy.AdminRightKey>,
        draft: AdminRightsDraft,
        returnPage: Int,
    ) {
        KeypadTextDialog(
            activity,
            "Custom title (max ${AdminRightsPolicy.MAX_CUSTOM_TITLE_LENGTH} chars, empty clears)",
            initial = draft.customTitle,
            onCancel = {
                showAdminRightsMenu(chat, member, context, editableKeys, draft, page = returnPage)
            },
        ) { rawValue ->
            val cleaned = AdminRightsPolicy.cleanCustomTitle(rawValue)
            if (cleaned == null) {
                notify("Custom title must be ${AdminRightsPolicy.MAX_CUSTOM_TITLE_LENGTH} characters or fewer", true)
                showAdminRightsMenu(chat, member, context, editableKeys, draft, page = returnPage)
            } else {
                val updated = draft.copy(customTitle = cleaned)
                showAdminRightsMenu(chat, member, context, editableKeys, updated, page = returnPage)
            }
        }.show()
    }

    private fun saveAdminRights(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        draft: AdminRightsDraft,
    ) {
        val titleToSend = if (context.isChannel) null else draft.customTitle
        telegramManager.setChatMemberAdminRights(
            chat.id,
            member.userId,
            draft.rights,
            titleToSend,
        ) { ok, err ->
            notify(
                if (ok) "Admin rights updated for ${member.name}" else err ?: "Could not update admin rights",
                !ok,
            )
        }
    }

    private fun demoteAdmin(
        chat: ChatModel,
        member: GroupMember,
    ) {
        telegramManager.demoteChatMember(chat.id, member.userId) { ok, err ->
            notify(
                if (ok) "Demoted ${member.name} to member" else err ?: "Could not demote administrator",
                !ok,
            )
        }
    }

    companion object {
        private const val PAGE_SIZE = 9
    }
}
