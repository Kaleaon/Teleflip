package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.InviteLinkPolicy
import com.teleflip.app.model.JoinRequestPolicy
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
                notify(error, true)
                return@loadInviteLinks
            }
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "➕ Create Invite Link...") {
                    KeypadTextDialog(
                        activity,
                        "Link name (optional, empty is fine)",
                    ) { value ->
                        telegramManager.createInviteLink(chat.id, value) { info, err ->
                            if (info != null) {
                                copyInviteLink(info.link)
                                notify("Invite link created and copied", false)
                                showInviteLinkActionsMenu(chat, info)
                            } else {
                                notify(err ?: "Could not create invite link", true)
                            }
                        }
                    }.show()
                },
            )
            links.forEachIndexed { idx, info ->
                options.add(
                    MenuOption(
                        idx + 2,
                        "🔗 ${InviteLinkPolicy.linkLabel(info)}",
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
        val options =
            listOf(
                MenuOption(1, "📋 Copy Link") {
                    copyInviteLink(info.link)
                    notify("Invite link copied: ${info.link}", false)
                },
                MenuOption(2, "⛔ Revoke Link...") {
                    showRevokeInviteLinkMenu(chat, info)
                },
                MenuOption(3, "Back to Invite Links") {
                    showInviteLinksMenu(chat)
                },
            )
        OptionsMenuDialog(
            activity,
            InviteLinkPolicy.linkLabel(info),
            options,
        ).show()
    }

    private fun showRevokeInviteLinkMenu(
        chat: ChatModel,
        info: InviteLinkPolicy.InviteLinkInfo,
    ) {
        val options =
            listOf(
                MenuOption(1, "⛔ Revoke this link") {
                    telegramManager.revokeInviteLink(chat.id, info.link) { ok, err ->
                        val message =
                            if (ok) {
                                "Invite link revoked"
                            } else {
                                err ?: "Could not revoke invite link"
                            }
                        notify(message, !ok)
                        if (ok) showInviteLinksMenu(chat)
                    }
                },
                MenuOption(2, "Cancel") {},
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
                notify(error, true)
                return@loadJoinRequests
            }
            if (requests.isEmpty()) {
                notify("No join requests waiting for ${chat.title}", false)
                return@loadJoinRequests
            }
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "✅ Approve All (${requests.size})...") {
                    showProcessAllJoinRequestsMenu(chat, requests.size, true)
                },
            )
            options.add(
                MenuOption(2, "⛔ Decline All (${requests.size})...") {
                    showProcessAllJoinRequestsMenu(chat, requests.size, false)
                },
            )
            requests.forEachIndexed { idx, info ->
                options.add(
                    MenuOption(
                        idx + 3,
                        "🙋 ${JoinRequestPolicy.requestLabel(info)}",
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
                MenuOption(1, "✅ Approve...") {
                    showProcessJoinRequestMenu(chat, info, true)
                },
                MenuOption(2, "⛔ Decline...") {
                    showProcessJoinRequestMenu(chat, info, false)
                },
                MenuOption(3, "Back to Join Requests") {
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
                                else -> err ?: "Could not handle join request"
                            }
                        notify(message, !ok)
                        if (ok) showJoinRequestsMenu(chat)
                    }
                },
                MenuOption(2, "Cancel") {},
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
                                else -> err ?: "Could not handle join requests"
                            }
                        notify(message, !ok)
                        if (ok) showJoinRequestsMenu(chat)
                    }
                },
                MenuOption(2, "Cancel") {},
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
                    MenuOption(idx + 1, "👤 Add $name") {
                        telegramManager.addChatMember(chat.id, contact.userId) { success, err ->
                            if (success) {
                                notify("Added $name to ${chat.title}", false)
                            } else {
                                notify("Could not add member: ${err ?: "Failed"}", true)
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
