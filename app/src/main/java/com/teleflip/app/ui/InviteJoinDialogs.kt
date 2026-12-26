package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.InviteLinkPolicy
import com.teleflip.app.model.JoinRequestPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramManager

/**
 * Group invite links, pending join requests and add-member menus:
 * create/copy/revoke invite links, approve/decline join requests
 * (singly or all), add a contact to the group.
 *
 * CODE-01 slice 10 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify]. Behaviour
 * unchanged: the same menus, the same `TelegramManager` calls.
 */
class InviteJoinDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
) {
    /** C3: own invite links, create, copy, revoke — D-pad menus. */
    fun showInviteLinksMenu(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadInviteLinks(chat.id) { links, error ->
            if (error != null) {
                notify(UserErrorFormatter.formatCallbackError(error, "Could not load invite links"), true)
                return@loadInviteLinks
            }
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, UiText.resource(R.string.menu_invite_join_dialogs_create_invite_link)) {
                    showConfigureInviteLinkMenu(
                        chat = chat,
                        existing = null,
                        draft = InviteLinkPolicy.LinkDraft(),
                    )
                },
            )
            links.forEachIndexed { idx, info ->
                options.add(
                    MenuOption(
                        idx + 2,
                        UiText.resource(R.string.menu_invite_join_dialogs_option, InviteLinkPolicy.linkLabel(info)),
                    ) {
                        showInviteLinkActionsMenu(chat, info)
                    },
                )
            }
            OptionsMenuDialog(
                activity,
                "🔗 Invite Links (${links.size})",
                options,
            ).show()
        }
    }

    private fun showInviteLinkActionsMenu(
        chat: ChatModel,
        info: InviteLinkPolicy.InviteLinkInfo,
    ) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_invite_join_dialogs_copy_link)) {
                copyInviteLink(info.link)
                notify("Invite link copied: ${info.link}", false)
            },
        )
        if (InviteLinkPolicy.canEdit(info)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_invite_join_dialogs_edit_link)) {
                    showConfigureInviteLinkMenu(
                        chat = chat,
                        existing = info,
                        draft = draftFrom(info),
                    )
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_invite_join_dialogs_revoke_link)) {
                showRevokeInviteLinkMenu(chat, info)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_invite_join_dialogs_back_to_invite_links)) {
                showInviteLinksMenu(chat)
            },
        )
        OptionsMenuDialog(
            activity,
            InviteLinkPolicy.linkLabel(info),
            options,
        ).show()
    }

    private fun showConfigureInviteLinkMenu(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        val returnToParent = {
            if (existing == null) {
                showInviteLinksMenu(chat)
            } else {
                showInviteLinkActionsMenu(chat, existing)
            }
        }
        val nameDisplay = draft.name.ifBlank { "(none)" }
        val approvalDisplay = if (draft.createsJoinRequest) "On" else "Off"
        val limitDisplay =
            when {
                draft.createsJoinRequest -> "Off (approval on)"
                draft.memberLimit > 0 -> draft.memberLimit.toString()
                else -> "Unlimited"
            }
        val submitLabel = if (existing == null) "Create Link" else "Save Changes"
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_invite_join_dialogs_name, nameDisplay)) {
                    promptLinkName(chat, existing, draft)
                },
                MenuOption(2, UiText.resource(R.string.menu_invite_join_dialogs_approval, approvalDisplay)) {
                    toggleApproval(chat, existing, draft)
                },
                MenuOption(3, UiText.resource(R.string.menu_invite_join_dialogs_expires, draft.expirationLabel)) {
                    showExpirationPickerMenu(chat, existing, draft)
                },
                MenuOption(4, UiText.resource(R.string.menu_invite_join_dialogs_member_limit, limitDisplay)) {
                    if (draft.createsJoinRequest) {
                        notify("Member limits do not apply when approval is enabled", false)
                        showConfigureInviteLinkMenu(chat, existing, draft)
                    } else {
                        showMemberLimitPickerMenu(chat, existing, draft)
                    }
                },
                MenuOption(5, submitLabel) {
                    submitInviteLinkDraft(chat, existing, draft)
                },
                MenuOption(6, UiText.resource(R.string.menu_invite_join_dialogs_back)) {
                    returnToParent()
                },
            )
        val title = if (existing == null) "Configure Invite Link" else "Edit Invite Link"
        OptionsMenuDialog(
            context = activity,
            title = title,
            options = options,
            onCancel = returnToParent,
        ).show()
    }

    private fun promptLinkName(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Link name (optional, max ${InviteLinkPolicy.MAX_NAME_LENGTH})",
            initial = draft.name,
            onCancel = { showConfigureInviteLinkMenu(chat, existing, draft) },
        ) { value ->
            val cleaned = InviteLinkPolicy.cleanName(value)
            if (cleaned == null) {
                notify(
                    "Link name must be at most ${InviteLinkPolicy.MAX_NAME_LENGTH} characters",
                    true,
                )
                showConfigureInviteLinkMenu(chat, existing, draft)
            } else {
                showConfigureInviteLinkMenu(chat, existing, draft.copy(name = cleaned))
            }
        }.show()
    }

    private fun toggleApproval(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        val nextApproval = !draft.createsJoinRequest
        val updated =
            draft.copy(
                createsJoinRequest = nextApproval,
                memberLimit = InviteLinkPolicy.effectiveMemberLimit(draft.memberLimit, nextApproval),
            )
        if (nextApproval) {
            val message =
                if (draft.memberLimit > 0) {
                    "Approval on — member limit cleared (not used with approval)"
                } else {
                    "Approval on — member limits do not apply"
                }
            notify(message, false)
        }
        showConfigureInviteLinkMenu(chat, existing, updated)
    }

    private fun showExpirationPickerMenu(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        val selectDuration: (Long, String) -> Unit = { durationSeconds, label ->
            val timestamp = InviteLinkPolicy.expirationTimestamp(durationSeconds)
            showConfigureInviteLinkMenu(
                chat,
                existing,
                draft.copy(expirationDate = timestamp, expirationLabel = label),
            )
        }
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_invite_join_dialogs_never)) { selectDuration(0L, "Never") },
                MenuOption(2, UiText.resource(R.string.menu_invite_join_dialogs_1_hour)) {
                    selectDuration(InviteLinkPolicy.SECONDS_PER_HOUR, "1 hour")
                },
                MenuOption(3, UiText.resource(R.string.menu_invite_join_dialogs_1_day)) {
                    selectDuration(InviteLinkPolicy.SECONDS_PER_DAY, "1 day")
                },
                MenuOption(4, UiText.resource(R.string.menu_invite_join_dialogs_1_week)) {
                    selectDuration(InviteLinkPolicy.SECONDS_PER_WEEK, "1 week")
                },
                MenuOption(5, UiText.resource(R.string.menu_invite_join_dialogs_custom_days)) {
                    promptCustomExpirationDays(chat, existing, draft)
                },
                MenuOption(6, UiText.resource(R.string.menu_invite_join_dialogs_back)) {
                    showConfigureInviteLinkMenu(chat, existing, draft)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "Expires",
            options = options,
            onCancel = { showConfigureInviteLinkMenu(chat, existing, draft) },
        ).show()
    }

    private fun promptCustomExpirationDays(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Expires in how many days?",
            numeric = true,
            hint = "1-${InviteLinkPolicy.MAX_EXPIRATION_DAYS}",
            onCancel = { showExpirationPickerMenu(chat, existing, draft) },
        ) { value ->
            val days = InviteLinkPolicy.parseCustomExpirationDays(value)
            if (days == null) {
                notify(
                    "Enter a whole number of days (1–${InviteLinkPolicy.MAX_EXPIRATION_DAYS})",
                    true,
                )
                showExpirationPickerMenu(chat, existing, draft)
            } else {
                val timestamp =
                    InviteLinkPolicy.expirationTimestamp(days * InviteLinkPolicy.SECONDS_PER_DAY)
                val label = if (days == 1) "1 day" else "$days days"
                showConfigureInviteLinkMenu(
                    chat,
                    existing,
                    draft.copy(expirationDate = timestamp, expirationLabel = label),
                )
            }
        }.show()
    }

    private fun showMemberLimitPickerMenu(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        val selectLimit: (Int) -> Unit = { limit ->
            showConfigureInviteLinkMenu(chat, existing, draft.copy(memberLimit = limit))
        }
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_invite_join_dialogs_unlimited)) { selectLimit(0) },
                MenuOption(2, "1") { selectLimit(1) },
                MenuOption(3, "10") { selectLimit(10) },
                MenuOption(4, "50") { selectLimit(50) },
                MenuOption(5, "100") { selectLimit(100) },
                MenuOption(6, UiText.resource(R.string.menu_invite_join_dialogs_custom_count)) {
                    promptCustomMemberLimit(chat, existing, draft)
                },
                MenuOption(7, UiText.resource(R.string.menu_invite_join_dialogs_back)) {
                    showConfigureInviteLinkMenu(chat, existing, draft)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "Member Limit",
            options = options,
            onCancel = { showConfigureInviteLinkMenu(chat, existing, draft) },
        ).show()
    }

    private fun promptCustomMemberLimit(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Member limit (0 for unlimited)",
            initial = if (draft.memberLimit > 0) draft.memberLimit.toString() else "",
            numeric = true,
            hint = "0-${InviteLinkPolicy.MAX_MEMBER_LIMIT}",
            onCancel = { showMemberLimitPickerMenu(chat, existing, draft) },
        ) { value ->
            val parsed = InviteLinkPolicy.parseMemberLimit(value)
            if (parsed == null) {
                notify(
                    "Member limit must be between 0 and ${InviteLinkPolicy.MAX_MEMBER_LIMIT}",
                    true,
                )
                showMemberLimitPickerMenu(chat, existing, draft)
            } else {
                showConfigureInviteLinkMenu(chat, existing, draft.copy(memberLimit = parsed))
            }
        }.show()
    }

    private fun submitInviteLinkDraft(
        chat: ChatModel,
        existing: InviteLinkPolicy.InviteLinkInfo?,
        draft: InviteLinkPolicy.LinkDraft,
    ) {
        val effectiveLimit =
            InviteLinkPolicy.effectiveMemberLimit(draft.memberLimit, draft.createsJoinRequest)
        if (existing == null) {
            telegramManager.createInviteLink(
                chatId = chat.id,
                rawName = draft.name,
                expirationDate = draft.expirationDate,
                memberLimit = effectiveLimit,
                createsJoinRequest = draft.createsJoinRequest,
            ) { info, err ->
                if (info != null) {
                    copyInviteLink(info.link)
                    notify("Invite link created and copied", false)
                    showInviteLinkActionsMenu(chat, info)
                } else {
                    notify(UserErrorFormatter.formatCallbackError(err, "Could not create invite link"), true)
                }
            }
        } else {
            telegramManager.editInviteLink(
                chatId = chat.id,
                inviteLink = existing.link,
                rawName = draft.name,
                expirationDate = draft.expirationDate,
                memberLimit = effectiveLimit,
                createsJoinRequest = draft.createsJoinRequest,
            ) { updated, err ->
                if (updated != null) {
                    notify("Invite link updated", false)
                    showInviteLinkActionsMenu(chat, updated)
                } else {
                    notify(UserErrorFormatter.formatCallbackError(err, "Could not update invite link"), true)
                }
            }
        }
    }

    private fun draftFrom(info: InviteLinkPolicy.InviteLinkInfo): InviteLinkPolicy.LinkDraft {
        val expirationLabel =
            if (info.expirationDate > 0) {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                    .format(java.util.Date(info.expirationDate * 1_000L))
            } else {
                "Never"
            }
        return InviteLinkPolicy.LinkDraft(
            name = info.name,
            createsJoinRequest = info.createsJoinRequest,
            expirationDate = info.expirationDate,
            expirationLabel = expirationLabel,
            memberLimit =
                InviteLinkPolicy.effectiveMemberLimit(info.memberLimit, info.createsJoinRequest),
        )
    }

    private fun showRevokeInviteLinkMenu(
        chat: ChatModel,
        info: InviteLinkPolicy.InviteLinkInfo,
    ) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_invite_join_dialogs_revoke_this_link)) {
                    telegramManager.revokeInviteLink(chat.id, info.link) { ok, err ->
                        val message =
                            if (ok) {
                                "Invite link revoked"
                            } else {
                                UserErrorFormatter.formatCallbackError(err, "Could not revoke invite link")
                            }
                        notify(message, !ok)
                        if (ok) showInviteLinksMenu(chat)
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_invite_join_dialogs_cancel)) {},
            )
        OptionsMenuDialog(
            activity,
            InviteLinkPolicy.revokeConfirmTitle(info),
            options,
        ).show()
    }

    /** C4: pending join requests, approve/decline — D-pad menus. */
    fun showJoinRequestsMenu(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadJoinRequests(chat.id) { requests, error ->
            if (error != null) {
                notify(UserErrorFormatter.formatCallbackError(error, "Could not load join requests"), true)
                return@loadJoinRequests
            }
            if (requests.isEmpty()) {
                notify("No join requests waiting for ${chat.title}", false)
                return@loadJoinRequests
            }
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, UiText.resource(R.string.menu_invite_join_dialogs_approve_all, requests.size)) {
                    showProcessAllJoinRequestsMenu(chat, requests.size, true)
                },
            )
            options.add(
                MenuOption(2, UiText.resource(R.string.menu_invite_join_dialogs_decline_all, requests.size)) {
                    showProcessAllJoinRequestsMenu(chat, requests.size, false)
                },
            )
            requests.forEachIndexed { idx, info ->
                options.add(
                    MenuOption(
                        idx + 3,
                        UiText.resource(R.string.menu_invite_join_dialogs_option_2, JoinRequestPolicy.requestLabel(info)),
                    ) {
                        showJoinRequestActionsMenu(chat, info)
                    },
                )
            }
            OptionsMenuDialog(
                activity,
                "🙋 Join Requests (${requests.size})",
                options,
            ).show()
        }
    }

    private fun showJoinRequestActionsMenu(
        chat: ChatModel,
        info: JoinRequestPolicy.RequestInfo,
    ) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_invite_join_dialogs_approve)) {
                    showProcessJoinRequestMenu(chat, info, true)
                },
                MenuOption(2, UiText.resource(R.string.menu_invite_join_dialogs_decline)) {
                    showProcessJoinRequestMenu(chat, info, false)
                },
                MenuOption(3, UiText.resource(R.string.menu_invite_join_dialogs_back_to_join_requests)) {
                    showJoinRequestsMenu(chat)
                },
            )
        OptionsMenuDialog(
            activity,
            JoinRequestPolicy.requestLabel(info),
            options,
        ).show()
    }

    private fun showProcessJoinRequestMenu(
        chat: ChatModel,
        info: JoinRequestPolicy.RequestInfo,
        approve: Boolean,
    ) {
        val title =
            if (approve) {
                JoinRequestPolicy.approveConfirmTitle(info, chat.title)
            } else {
                JoinRequestPolicy.declineConfirmTitle(info, chat.title)
            }
        val action = if (approve) "✅ Approve" else "⛔ Decline"
        val options =
            listOf(
                MenuOption(1, action) {
                    telegramManager.processJoinRequest(
                        chat.id,
                        info.userId,
                        approve,
                    ) { ok, err ->
                        val name = JoinRequestPolicy.displayName(info)
                        val message =
                            when {
                                ok && approve -> "$name approved"
                                ok -> "$name declined"
                                else -> UserErrorFormatter.formatCallbackError(err, "Could not handle join request")
                            }
                        notify(message, !ok)
                        if (ok) showJoinRequestsMenu(chat)
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_invite_join_dialogs_cancel)) {},
            )
        OptionsMenuDialog(activity, title, options).show()
    }

    private fun showProcessAllJoinRequestsMenu(
        chat: ChatModel,
        count: Int,
        approve: Boolean,
    ) {
        val action = if (approve) "✅ Approve all" else "⛔ Decline all"
        val options =
            listOf(
                MenuOption(1, action) {
                    telegramManager.processAllJoinRequests(
                        chat.id,
                        approve,
                    ) { ok, err ->
                        val message =
                            when {
                                ok && approve -> "All join requests approved"
                                ok -> "All join requests declined"
                                else -> UserErrorFormatter.formatCallbackError(err, "Could not handle join requests")
                            }
                        notify(message, !ok)
                        if (ok) showJoinRequestsMenu(chat)
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_invite_join_dialogs_cancel)) {},
            )
        OptionsMenuDialog(
            activity,
            JoinRequestPolicy.processAllConfirmTitle(count, approve, chat.title),
            options,
        ).show()
    }

    private fun copyInviteLink(link: String) {
        val clipboard =
            activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Invite Link", link))
    }

    fun showAddMemberToGroupMenu(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadContacts { contacts ->
            val options = mutableListOf<MenuOption>()
            contacts.forEachIndexed { idx, contact ->
                val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { contact.phoneNumber }
                options.add(
                    MenuOption(idx + 1, UiText.resource(R.string.menu_invite_join_dialogs_add, name)) {
                        telegramManager.addChatMember(chat.id, contact.userId) { success, err ->
                            if (success) {
                                notify("Added $name to ${chat.title}", false)
                            } else {
                                notify(UserErrorFormatter.formatCallbackError(err, "Could not add member"), true)
                            }
                        }
                    },
                )
            }
            if (options.isEmpty()) {
                notify("No Telegram contacts found", false)
            } else {
                OptionsMenuDialog(activity, "➕ Add Member to ${chat.title}", options).show()
            }
        }
    }
}
