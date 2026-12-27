package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MemberModerationContext
import com.teleflip.app.model.MemberRestrictionPolicy
import com.teleflip.app.model.ModerationDuration
import com.teleflip.app.model.UiText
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
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "🔇 Restricted",
                    loadingLabel = "⏳ Loading restricted members...",
                    loadingSubtitle = "Fetching restricted list from Telegram...",
                ),
        ) { complete ->
            telegramManager.loadRestrictedMembers(chat.id) { members, error ->
                val result =
                    when {
                        error != null -> AsyncMenuResult.Error(error)
                        members.isEmpty() ->
                            AsyncMenuResult.Empty(
                                message = "✓ No restricted members in ${chat.title}",
                                title = "🔇 Restricted (0)",
                            )
                        else -> {
                            val options =
                                members.mapIndexed { idx, member ->
                                    MenuOption(
                                        idx + 1,
                                        UiText.resource(
                                            R.string.menu_member_moderation_dialogs_option,
                                            member.name,
                                            MemberRestrictionPolicy.restrictedUntilLabel(member.restrictedUntilDate),
                                        ),
                                    ) {
                                        showRestrictedMemberActionsMenu(chat, member)
                                    }
                                }
                            AsyncMenuResult.Loaded(options, title = "🔇 Restricted (${members.size})")
                        }
                    }
                complete(result)
            }
        }
    }

    private fun showRestrictedMemberActionsMenu(
        chat: ChatModel,
        member: GroupMember,
    ) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_member_moderation_dialogs_edit_restrictions)) {
                    telegramManager.loadMemberModerationContext(chat.id, member.userId) { context, error ->
                        if (context != null) {
                            openRestrictMemberEditor(
                                chat = chat,
                                member = member,
                                context = context,
                                onBack = { showRestrictedMemberActionsMenu(chat, member) },
                            )
                        } else {
                            notify(error ?: "Could not load member restrictions", true)
                        }
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_member_moderation_dialogs_remove_restrictions)) {
                    liftRestrictions(chat, member)
                },
                MenuOption(3, UiText.resource(R.string.menu_member_moderation_dialogs_cancel)) {},
            )
        OptionsMenuDialog(
            context = activity,
            title = "${member.name} (${MemberRestrictionPolicy.restrictedUntilLabel(member.restrictedUntilDate)})",
            options = options,
            onCancel = { showRestrictedMembersMenu(chat) },
        ).show()
    }

    fun openRestrictMemberEditor(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        onBack: (() -> Unit)? = null,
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
        showRestrictMemberMenu(chat, member, context, draft, page = 0, onBack = onBack)
    }

    private fun showRestrictMemberMenu(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        draft: RestrictionDraft,
        page: Int,
        onBack: (() -> Unit)? = null,
    ) {
        var currentDraft = draft
        var dialogRef: OptionsMenuDialog? = null

        fun saveDraft() {
            dialogRef?.dismiss()
            saveRestrictions(chat, member, currentDraft)
        }

        val primaryKeys = MemberRestrictionPolicy.PRIMARY_PERMISSION_KEYS
        val secondaryKeys = GroupInfoEditPolicy.PermissionKey.values().filterNot { it in primaryKeys }
        val page1PermissionCount = if (draft.isCurrentlyRestricted) primaryKeys.size else primaryKeys.size + 1
        val orderedKeys = primaryKeys + secondaryKeys

        fun buildOptions(): List<MenuOption> {
            val options = mutableListOf<MenuOption>()

            fun addToggleOption(key: GroupInfoEditPolicy.PermissionKey) {
                val allowed = currentDraft.permissions.isAllowed(key)
                options.add(
                    MenuOption(options.size + 1, GroupInfoEditPolicy.permissionMenuLabel(key, allowed)) {
                        currentDraft = currentDraft.copy(permissions = currentDraft.permissions.withPermission(key, !allowed))
                        dialogRef?.updateOptions(buildOptions(), preserveFocus = true)
                    },
                )
            }

            options.add(
                MenuOption(
                    options.size + 1,
                    MemberRestrictionPolicy.durationRowLabel(currentDraft.duration, currentDraft.existingUntilDate),
                ) {
                    val returnPage = dialogRef?.currentPage ?: page
                    dialogRef?.dismiss()
                    showRestrictionDurationMenu(chat, member, context, currentDraft, returnPage, onBack)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_member_moderation_dialogs_mute_all_messages)) {
                    currentDraft = currentDraft.copy(permissions = MemberRestrictionPolicy.allMutedPermissions())
                    dialogRef?.updateOptions(buildOptions(), preserveFocus = true)
                },
            )
            orderedKeys.take(page1PermissionCount).forEach(::addToggleOption)
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_member_moderation_dialogs_save_restrictions)) {
                    saveDraft()
                },
            )
            if (currentDraft.isCurrentlyRestricted) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_member_moderation_dialogs_remove_restrictions)) {
                        dialogRef?.dismiss()
                        liftRestrictions(chat, member)
                    },
                )
            }
            orderedKeys.drop(page1PermissionCount).forEach(::addToggleOption)
            return options
        }

        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Restrict: ${member.name}",
                options = buildOptions(),
                initialPage = page,
                onCancel = onBack,
                dismissOnSelect = false,
                leftLabel = "Save",
                onLeft = { saveDraft() },
            )
        dialogRef = dialog
        dialog.show()
    }

    private fun showRestrictionDurationMenu(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        draft: RestrictionDraft,
        returnPage: Int,
        onBack: (() -> Unit)? = null,
    ) {
        val options =
            ModerationDuration.values().mapIndexed { idx, duration ->
                MenuOption(
                    idx + 1,
                    MemberRestrictionPolicy.durationMenuLabel(duration, draft.duration),
                ) {
                    val updated = draft.copy(duration = duration)
                    showRestrictMemberMenu(chat, member, context, updated, page = returnPage, onBack = onBack)
                }
            }
        OptionsMenuDialog(
            activity,
            "Restriction Duration: ${member.name}",
            options,
            onCancel = { showRestrictMemberMenu(chat, member, context, draft, page = returnPage, onBack = onBack) },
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
        onBack: (() -> Unit)? = null,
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
        showAdminRightsMenu(chat, member, context, editableKeys, draft, page = 0, onBack = onBack)
    }

    private fun showAdminRightsMenu(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        editableKeys: List<AdminRightsPolicy.AdminRightKey>,
        draft: AdminRightsDraft,
        page: Int,
        onBack: (() -> Unit)? = null,
    ) {
        var currentDraft = draft
        var dialogRef: OptionsMenuDialog? = null

        fun saveDraft() {
            dialogRef?.dismiss()
            saveAdminRights(chat, member, context, currentDraft)
        }

        fun buildOptions(): List<MenuOption> {
            val options = mutableListOf<MenuOption>()
            if (!context.isChannel) {
                options.add(
                    MenuOption(options.size + 1, AdminRightsPolicy.customTitleRowLabel(currentDraft.customTitle)) {
                        val returnPage = dialogRef?.currentPage ?: page
                        dialogRef?.dismiss()
                        openCustomTitleDialog(chat, member, context, editableKeys, currentDraft, returnPage, onBack)
                    },
                )
            }
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_member_moderation_dialogs_save_admin_rights)) {
                    saveDraft()
                },
            )
            if (currentDraft.targetIsAdmin) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_member_moderation_dialogs_demote_to_member)) {
                        dialogRef?.dismiss()
                        demoteAdmin(chat, member)
                    },
                )
            }
            editableKeys.forEach { key ->
                val granted = currentDraft.rights.isGranted(key)
                options.add(
                    MenuOption(options.size + 1, AdminRightsPolicy.rightMenuLabel(key, granted)) {
                        currentDraft = currentDraft.copy(rights = currentDraft.rights.withRight(key, !granted))
                        dialogRef?.updateOptions(buildOptions(), preserveFocus = true)
                    },
                )
            }
            return options
        }

        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Admin Rights: ${member.name}",
                options = buildOptions(),
                initialPage = page,
                onCancel = onBack,
                dismissOnSelect = false,
                leftLabel = "Save",
                onLeft = { saveDraft() },
            )
        dialogRef = dialog
        dialog.show()
    }

    private fun openCustomTitleDialog(
        chat: ChatModel,
        member: GroupMember,
        context: MemberModerationContext,
        editableKeys: List<AdminRightsPolicy.AdminRightKey>,
        draft: AdminRightsDraft,
        returnPage: Int,
        onBack: (() -> Unit)? = null,
    ) {
        KeypadTextDialog(
            activity,
            "Custom title (max ${AdminRightsPolicy.MAX_CUSTOM_TITLE_LENGTH} chars, empty clears)",
            initial = draft.customTitle,
            onCancel = {
                showAdminRightsMenu(chat, member, context, editableKeys, draft, page = returnPage, onBack = onBack)
            },
        ) { rawValue ->
            val cleaned = AdminRightsPolicy.cleanCustomTitle(rawValue)
            if (cleaned == null) {
                notify("Custom title must be ${AdminRightsPolicy.MAX_CUSTOM_TITLE_LENGTH} characters or fewer", true)
                showAdminRightsMenu(chat, member, context, editableKeys, draft, page = returnPage, onBack = onBack)
            } else {
                val updated = draft.copy(customTitle = cleaned)
                showAdminRightsMenu(chat, member, context, editableKeys, updated, page = returnPage, onBack = onBack)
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
}
