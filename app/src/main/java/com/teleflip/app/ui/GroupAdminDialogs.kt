package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.browser.KeypadInputType
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupSettingsLabels
import com.teleflip.app.model.MemberBanPolicy
import com.teleflip.app.model.MemberJoinedLabel
import com.teleflip.app.model.MemberRestrictionPolicy
import com.teleflip.app.model.ModerationDuration
import com.teleflip.app.model.PaidMessageSettingsPolicy
import com.teleflip.app.model.SlowModePolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramManager

/**
 * Host seam for [GroupAdminDialogs]: the neighbouring menus the
 * members list links out to, conversation opening, and the group
 * photo picker (its pending-chat id and activity-result launcher
 * stay in `MainActivity`) arrive through here.
 */
interface GroupAdminHost {
    fun showAddMember(chat: ChatModel)

    fun showInviteLinks(chat: ChatModel)

    fun showJoinRequests(chat: ChatModel)

    fun showChatStatistics(chat: ChatModel)

    fun showChatBoost(chat: ChatModel)

    fun showRecentActions(chat: ChatModel)

    fun openConversation(chat: ChatModel)

    /** False when the system file picker is unavailable. */
    fun launchGroupPhotoPicker(chatId: Long): Boolean
}

/**
 * Group-admin menus: members list, group info editing, member
 * permissions, per-member admin actions, ban / banned list /
 * unban.
 *
 * CODE-01 slice 8 (standards gap list §5): extracted verbatim
 * from `MainActivity`. Neighbouring flows arrive through
 * [GroupAdminHost]; toasts go through [notify]. Behaviour
 * unchanged: the same menus, the same `TelegramManager` calls.
 */
class GroupAdminDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: GroupAdminHost,
) {
    private val moderationDialogs =
        MemberModerationDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
            commitInputEngines = commitInputEngines,
        )

    private val settingsDialogs =
        GroupSettingsDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
            commitInputEngines = commitInputEngines,
        )

    fun showDirectMessagesSettings(chat: ChatModel) {
        settingsDialogs.showDirectMessagesSettings(chat)
    }

    fun showGroupMembersMenu(chat: ChatModel) {
        commitInputEngines()
        GroupMembersDialog(
            context = activity,
            loadMembersPage = { offset, limit, callback ->
                telegramManager.loadGroupMembersPage(chat.id, offset, limit, callback)
            },
            loadAdministrators = { callback ->
                telegramManager.loadGroupAdministrators(chat.id, callback)
            },
            searchMembers = { query, limit, callback ->
                telegramManager.searchGroupMembers(chat.id, query, limit, callback)
            },
            onMemberSelected = { member ->
                showMemberAdminActionsMenu(chat, member)
            },
            onOpenTools = {
                showGroupManagementToolsMenu(chat)
            },
            onError = { error ->
                notify(UserErrorFormatter.formatCallbackError(error, "Could not load group members."), true)
            },
        ).show()
    }

    private fun showGroupManagementToolsMenu(chat: ChatModel) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_group_admin_dialogs_add_member_to_group)) {
                    host.showAddMember(chat)
                },
                MenuOption(2, UiText.resource(R.string.menu_group_admin_dialogs_banned_members)) {
                    showBannedMembersMenu(chat)
                },
                MenuOption(3, UiText.resource(R.string.menu_group_admin_dialogs_restricted_members)) {
                    moderationDialogs.showRestrictedMembersMenu(chat)
                },
                MenuOption(4, UiText.resource(R.string.menu_group_admin_dialogs_invite_links)) {
                    host.showInviteLinks(chat)
                },
                MenuOption(5, UiText.resource(R.string.menu_group_admin_dialogs_join_requests)) {
                    host.showJoinRequests(chat)
                },
                MenuOption(6, UiText.resource(R.string.menu_group_admin_dialogs_statistics)) {
                    host.showChatStatistics(chat)
                },
                MenuOption(7, UiText.resource(R.string.menu_group_admin_dialogs_boosts_giveaways)) {
                    host.showChatBoost(chat)
                },
                MenuOption(8, UiText.resource(R.string.menu_group_admin_dialogs_recent_actions)) {
                    host.showRecentActions(chat)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "🛠️ Group Tools",
            options = options,
            onCancel = { showGroupMembersMenu(chat) },
        ).show()
    }

    fun showGroupInfoEditMenu(chat: ChatModel) {
        commitInputEngines()
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "Edit Info: ${chat.title}",
                    loadingLabel = "⏳ Loading group info...",
                    loadingSubtitle = "Fetching chat settings from Telegram...",
                ),
        ) { complete ->
            telegramManager.loadGroupInfo(chat.id) { info, error ->
                val result =
                    when {
                        info == null ->
                            AsyncMenuResult.Error(UserErrorFormatter.formatCallbackError(error, "Could not load group info."))
                        !info.hasAnyEditableControl ->
                            AsyncMenuResult.Empty(
                                message = "⚠ You need the Change info permission to edit this chat",
                                title = "Edit Info: ${info.title}",
                            )
                        else ->
                            AsyncMenuResult.Loaded(buildGroupInfoMenuOptions(chat, info), title = "Edit Info: ${info.title}")
                    }
                complete(result)
            }
        }
    }

    private fun buildGroupInfoMenuOptions(
        chat: ChatModel,
        info: GroupInfoEditPolicy.Info,
    ): MutableList<MenuOption> {
        val options =
            if (info.canEdit) {
                groupInfoEditOptions(chat, info)
            } else {
                mutableListOf()
            }
        if (info.canManageGroupSettings) {
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.entryRowLabel(info.isChannel),
                ) {
                    settingsDialogs.showGroupSettingsMenu(
                        chat = chat,
                        onBack = { showGroupInfoEditMenu(chat) },
                    )
                },
            )
        }
        if (info.canManagePermissions && info.permissions != null) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_group_admin_dialogs_member_permissions)) {
                    showGroupPermissionsMenu(chat, info)
                },
            )
        }
        val slowModeDelay = info.slowModeDelay
        if (info.canSetSlowMode && slowModeDelay != null) {
            options.add(
                MenuOption(
                    options.size + 1,
                    SlowModePolicy.rowLabel(slowModeDelay),
                ) {
                    showGroupSlowModeMenu(chat, info)
                },
            )
        }
        val paidStarCount = info.paidMessageStarCount
        if (info.canSetPaidMessages && paidStarCount != null) {
            options.add(
                MenuOption(
                    options.size + 1,
                    PaidMessageSettingsPolicy.rowLabel(paidStarCount),
                ) {
                    showGroupPaidMessagesMenu(chat, info)
                },
            )
        }
        val autoTranslationEnabled = info.hasAutomaticTranslation
        if (info.canToggleAutomaticTranslation && autoTranslationEnabled != null) {
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupInfoEditPolicy.automaticTranslationMenuLabel(autoTranslationEnabled),
                ) {
                    val targetState = !autoTranslationEnabled
                    telegramManager.updateChannelAutomaticTranslation(chat.id, targetState) { ok, err ->
                        if (ok) {
                            notify(
                                if (targetState) {
                                    "Channel auto-translation enabled"
                                } else {
                                    "Channel auto-translation disabled"
                                },
                                false,
                            )
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(err, "Could not update channel auto-translation."),
                                true,
                            )
                        }
                    }
                },
            )
        }
        return options
    }

    /** Title/description/photo rows, offered only with the change-info right. */
    private fun groupInfoEditOptions(
        chat: ChatModel,
        info: GroupInfoEditPolicy.Info,
    ): MutableList<MenuOption> {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_group_admin_dialogs_edit_title)) {
                KeypadTextDialog(
                    activity,
                    "Group title",
                    initial = info.title,
                ) { value ->
                    telegramManager.updateGroupTitle(chat.id, value) { ok, err ->
                        if (ok) {
                            notify("Title updated", false)
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(err, "Could not change the title."), true)
                        }
                    }
                }.show()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_group_admin_dialogs_edit_description)) {
                KeypadTextDialog(
                    activity,
                    "Group description (empty clears it)",
                    initial = info.description,
                ) { value ->
                    telegramManager.updateGroupDescription(
                        chat.id,
                        value,
                    ) { ok, err ->
                        if (ok) {
                            notify("Description updated", false)
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(err, "Could not change the description."),
                                true,
                            )
                        }
                    }
                }.show()
            },
        )
        options.add(
            MenuOption(
                options.size + 1,
                GroupInfoEditPolicy.photoMenuLabel(info.hasPhoto),
            ) {
                if (!host.launchGroupPhotoPicker(chat.id)) {
                    notify(
                        "System file picker unavailable on this device",
                        true,
                    )
                }
            },
        )
        if (info.hasPhoto) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = UiText.resource(R.string.menu_group_admin_dialogs_remove_photo),
                    isDestructive = true,
                    requiresConfirmation = true,
                    confirmTitle = "Remove Group Photo?",
                    confirmMessage = "Remove the photo for ${info.title}?",
                    confirmLabel = "Remove Photo",
                ) {
                    telegramManager.removeGroupPhoto(chat.id) { ok, err ->
                        if (ok) {
                            notify("Photo removed", false)
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(err, "Could not remove the photo."), true)
                        }
                    }
                },
            )
        }
        return options
    }

    /**
     * C1 slice 3: one toggle row per member permission. Picking a
     * row flips it, then the menu reloads from TDLib so what Joe
     * sees is the state that actually landed.
     */
    private fun showGroupPermissionsMenu(
        chat: ChatModel,
        info: GroupInfoEditPolicy.Info,
        page: Int = 0,
    ) {
        val permissions = info.permissions
        if (permissions == null) {
            notify("Member permissions are unavailable", true)
            return
        }
        val options =
            GroupInfoEditPolicy.PermissionKey.values().mapIndexed { index, key ->
                val allowed = permissions.isAllowed(key)
                MenuOption(
                    index + 1,
                    GroupInfoEditPolicy.permissionMenuLabel(key, allowed),
                ) {
                    telegramManager.updateGroupPermission(chat.id, key, !allowed) { ok, err ->
                        if (ok) {
                            notify(
                                "${key.label}: ${if (!allowed) "allowed" else "not allowed"}",
                                false,
                            )
                            telegramManager.loadGroupInfo(chat.id) { fresh, _ ->
                                if (fresh != null && fresh.canManagePermissions) {
                                    showGroupPermissionsMenu(chat, fresh, key.ordinal / 9)
                                }
                            }
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(err, "Could not change member permissions."),
                                true,
                            )
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, "Member Permissions: ${info.title}", options, page).show()
    }

    /**
     * C1 slice 4: one row per fixed slow-mode step, the step in
     * force marked. Picking a row sets it, then the menu reloads
     * from TDLib so what Joe sees is the state that landed.
     */
    private fun showGroupSlowModeMenu(
        chat: ChatModel,
        info: GroupInfoEditPolicy.Info,
    ) {
        val current = info.slowModeDelay
        if (current == null) {
            notify("Slow mode is unavailable for this chat", true)
            return
        }
        val options =
            SlowModePolicy.DELAYS.mapIndexed { index, delay ->
                MenuOption(
                    index + 1,
                    SlowModePolicy.menuLabel(delay, current),
                ) {
                    telegramManager.updateGroupSlowMode(chat.id, delay) { ok, err ->
                        if (ok) {
                            notify(
                                "Slow mode: ${SlowModePolicy.label(delay)}",
                                false,
                            )
                            telegramManager.loadGroupInfo(chat.id) { fresh, _ ->
                                if (fresh != null && fresh.canSetSlowMode) {
                                    showGroupSlowModeMenu(chat, fresh)
                                }
                            }
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(err, "Could not change slow mode."), true)
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, "Slow Mode: ${info.title}", options).show()
    }

    private fun showGroupPaidMessagesMenu(
        chat: ChatModel,
        info: GroupInfoEditPolicy.Info,
    ) {
        val current = info.paidMessageStarCount
        if (current == null) {
            notify("Paid messages are unavailable for this chat", true)
            return
        }
        val options =
            PaidMessageSettingsPolicy.PRESETS.mapIndexed { index, starCount ->
                MenuOption(
                    index + 1,
                    PaidMessageSettingsPolicy.menuLabel(starCount, current),
                ) {
                    applyGroupPaidMessageStarCount(chat, starCount)
                }
            }.toMutableList()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_group_admin_dialogs_custom_amount)) {
                KeypadTextDialog(
                    activity,
                    "Stars per message (0 to ${PaidMessageSettingsPolicy.MAX_STAR_COUNT})",
                    initial = if (current > 0L) current.toString() else "",
                    numeric = true,
                    numericProfile = KeypadInputType.INTEGER,
                ) { raw ->
                    val parsed = PaidMessageSettingsPolicy.parseCustomStarCount(raw)
                    if (parsed == null) {
                        notify(
                            "Enter a whole number from 0 to ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}",
                            true,
                        )
                    } else {
                        applyGroupPaidMessageStarCount(chat, parsed)
                    }
                }.show()
            },
        )
        OptionsMenuDialog(activity, "Paid Messages: ${info.title}", options).show()
    }

    private fun applyGroupPaidMessageStarCount(
        chat: ChatModel,
        starCount: Long,
    ) {
        telegramManager.updateGroupPaidMessageStarCount(chat.id, starCount) { ok, err ->
            if (ok) {
                notify(
                    "Paid messages: ${PaidMessageSettingsPolicy.label(starCount)}",
                    false,
                )
                telegramManager.loadGroupInfo(chat.id) { fresh, _ ->
                    if (fresh != null && fresh.canSetPaidMessages) {
                        showGroupPaidMessagesMenu(chat, fresh)
                    }
                }
            } else {
                notify(UserErrorFormatter.formatCallbackError(err, "Could not update paid message price."), true)
            }
        }
    }

    private fun showMemberAdminActionsMenu(
        chat: ChatModel,
        member: com.teleflip.app.model.GroupMember,
    ) {
        val title = member.name + MemberJoinedLabel.titleSuffix(member.joinedChatDate)?.resolve(activity).orEmpty()
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = title,
                    loadingLabel = "⏳ Loading member actions...",
                ),
        ) { complete ->
            telegramManager.loadMemberModerationContext(chat.id, member.userId) { context, error ->
                val options = mutableListOf<MenuOption>()
                options.add(
                    MenuOption(1, UiText.resource(R.string.menu_group_admin_dialogs_message, member.name)) {
                        // By user id, not display name: name resolution
                        // (SearchPublicChat) only finds public usernames,
                        // so this silently did nothing for most members.
                        telegramManager.openDirectChat(member.userId) { directChat, openError ->
                            if (directChat != null) {
                                host.openConversation(directChat)
                            } else {
                                notify(
                                    UserErrorFormatter.formatCallbackError(openError, "Could not open a chat with ${member.name}."),
                                    true,
                                )
                            }
                        }
                    },
                )
                if (!member.isCreator && context?.targetIsSelf != true) {
                    if (context != null && context.canRestrictMembers) {
                        options.add(
                            MenuOption(options.size + 1, UiText.resource(R.string.menu_group_admin_dialogs_restrict_mute)) {
                                moderationDialogs.openRestrictMemberEditor(
                                    chat = chat,
                                    member = member,
                                    context = context,
                                    onBack = { showMemberAdminActionsMenu(chat, member) },
                                )
                            },
                        )
                    }
                    val adminActionLabel = if (member.isAdmin) "🛡️ Edit Admin Rights..." else "🛡️ Promote to Admin..."
                    options.add(
                        MenuOption(options.size + 1, adminActionLabel) {
                            if (context != null) {
                                moderationDialogs.openAdminRightsEditor(
                                    chat = chat,
                                    member = member,
                                    context = context,
                                    onBack = { showMemberAdminActionsMenu(chat, member) },
                                )
                            } else {
                                notify(
                                    UserErrorFormatter.formatCallbackError(error, "Could not load administrator permissions."),
                                    true,
                                )
                            }
                        },
                    )
                    options.add(
                        MenuOption(
                            id = options.size + 1,
                            title = UiText.resource(R.string.menu_group_admin_dialogs_remove_from, chat.title),
                            isDestructive = true,
                            requiresConfirmation = true,
                            confirmTitle = "Remove Member?",
                            confirmMessage = "Remove ${member.name} from ${chat.title}?",
                            confirmLabel = "Remove Member",
                        ) {
                            telegramManager.removeChatMember(chat.id, member.userId) { success ->
                                notify(
                                    if (success) "Removed ${member.name}" else "Could not remove member",
                                    !success,
                                )
                            }
                        },
                    )
                    options.add(
                        MenuOption(options.size + 1, UiText.resource(R.string.menu_group_admin_dialogs_ban_from, chat.title)) {
                            showBanConfirmMenu(chat, member)
                        },
                    )
                }
                complete(AsyncMenuResult.Loaded(options, title = title))
            }
        }
    }

    /** C2: D-pad timed or permanent ban confirm, since it blocks rejoining. */
    private fun showBanConfirmMenu(
        chat: ChatModel,
        member: com.teleflip.app.model.GroupMember,
    ) {
        val options = mutableListOf<MenuOption>()
        ModerationDuration.values().forEachIndexed { idx, duration ->
            options.add(
                MenuOption(idx + 1, MemberBanPolicy.timedBanMenuLabel(duration)) {
                    val untilDate = MemberRestrictionPolicy.expiryTimestamp(duration)
                    telegramManager.banChatMember(chat.id, member.userId, untilDate) { ok, err ->
                        val successMsg =
                            if (duration == ModerationDuration.FOREVER) {
                                "Banned ${member.name}"
                            } else {
                                "Banned ${member.name} for ${duration.label}"
                            }
                        notify(
                            if (ok) successMsg else UserErrorFormatter.formatCallbackError(err, "Could not ban member."),
                            !ok,
                        )
                    }
                },
            )
        }
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_group_admin_dialogs_cancel)) {})
        OptionsMenuDialog(
            activity,
            MemberBanPolicy.banConfirmTitle(member.name, chat.title),
            options,
        ).show()
    }

    /** C2: banned list with per-person unban; basic groups explain. */
    internal fun showBannedMembersMenu(chat: ChatModel) {
        commitInputEngines()
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "🚫 Banned",
                    loadingLabel = "⏳ Loading banned members...",
                    loadingSubtitle = "Fetching banned list from Telegram...",
                ),
        ) { complete ->
            telegramManager.loadBannedMembers(chat.id) { members, error ->
                val result =
                    when {
                        error != null ->
                            AsyncMenuResult.Error(UserErrorFormatter.formatCallbackError(error, "Could not load banned members."))
                        members.isEmpty() ->
                            AsyncMenuResult.Empty("✓ No banned members in ${chat.title}", title = "🚫 Banned (0)")
                        else -> {
                            val options =
                                members.mapIndexed { idx, member ->
                                    MenuOption(
                                        idx + 1,
                                        UiText.resource(
                                            R.string.menu_group_admin_dialogs_option_2,
                                            member.name,
                                            MemberBanPolicy.bannedUntilLabel(member.bannedUntilDate),
                                        ),
                                    ) {
                                        showUnbanConfirmMenu(chat, member)
                                    }
                                }
                            AsyncMenuResult.Loaded(options, title = "🚫 Banned (${members.size})")
                        }
                    }
                complete(result)
            }
        }
    }

    private fun showUnbanConfirmMenu(
        chat: ChatModel,
        member: com.teleflip.app.model.GroupMember,
    ) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_group_admin_dialogs_unban, member.name)) {
                    telegramManager.unbanChatMember(chat.id, member.userId) { ok, err ->
                        notify(
                            if (ok) "Unbanned ${member.name}" else UserErrorFormatter.formatCallbackError(err, "Could not unban member."),
                            !ok,
                        )
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_group_admin_dialogs_cancel)) {},
            )
        OptionsMenuDialog(
            activity,
            MemberBanPolicy.unbanConfirmTitle(member.name, chat.title),
            options,
        ).show()
    }
}
