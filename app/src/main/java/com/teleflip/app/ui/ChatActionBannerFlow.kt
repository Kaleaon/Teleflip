package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatActionBarInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Live view getters for [ChatActionBannerFlow]. */
class ChatActionBannerViews(
    val layoutActionBanner: () -> View?,
    val tvActionBannerText: () -> TextView?,
    val btnPrimary: () -> Button?,
    val btnSecondary: () -> Button?,
    val btnDismiss: () -> Button?,
)

/** Host callbacks [ChatActionBannerFlow] uses to reach MainActivity dialogs and softkeys. */
@Suppress("LongParameterList")
class ChatActionBannerActions(
    val audioCaptureMode: () -> AudioCaptureMode,
    val softkeyManager: () -> SoftkeyManager,
    val conversationRightSoftkeyLabel: () -> String,
    val handleConversationRightSoftkey: () -> Unit,
    val clearFocusedMessageId: () -> Unit,
    val restoreFocusAfterBannerHidden: () -> Unit,
    val commitInputEngines: () -> Unit,
    val notify: (String, Boolean) -> Unit,
    val showReportChatMenu: (ChatModel) -> Unit,
    val confirmBlockUser: (Long, String) -> Unit,
    val showAddMemberToGroupMenu: (ChatModel) -> Unit,
)

private data class ActionBannerSpec(
    val label: String,
    val primaryLabel: String,
    val secondaryLabel: String? = null,
    val onPrimary: () -> Unit,
    val onSecondary: (() -> Unit)? = null,
)

/**
 * In-chat D-pad-focusable action banner below the conversation header.
 * Renders all 7 `TdApi.ChatActionBar` variants with direct TDLib actions,
 * confirmation dialogs for destructive or phone-sharing actions, softkey
 * updates, and clean focus restoration when dismissed or hidden live.
 */
class ChatActionBannerFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: () -> TelegramManager,
    private val views: ChatActionBannerViews,
    private val actions: ChatActionBannerActions,
    private val onTopBannerStateChanged: ((Boolean) -> Unit)? = null,
) {
    fun isVisible(): Boolean = views.layoutActionBanner()?.visibility == View.VISIBLE

    fun isViewInsideBanner(view: View?): Boolean {
        val id = view?.id ?: return false
        return id == R.id.layout_chat_action_banner ||
            id == R.id.btn_action_banner_primary ||
            id == R.id.btn_action_banner_secondary ||
            id == R.id.btn_action_banner_dismiss
    }

    fun visibleButtons(): List<Button> =
        listOfNotNull(
            views.btnPrimary()?.takeIf { it.visibility == View.VISIBLE },
            views.btnSecondary()?.takeIf { it.visibility == View.VISIBLE },
            views.btnDismiss()?.takeIf { it.visibility == View.VISIBLE },
        )

    fun focusBannerPrimary(): Boolean {
        if (!isVisible()) return false
        val target = visibleButtons().firstOrNull() ?: return false
        actions.clearFocusedMessageId()
        return if (target.requestFocus()) {
            true
        } else {
            target.requestFocusFromTouch()
        }
    }

    fun updateActionBanner(chat: ChatModel) {
        val info = effectiveActionBarInfo(chat)
        val container = views.layoutActionBanner() ?: return
        if (info == null) {
            hideBanner(container)
            return
        }
        val spec = buildSpec(chat, info)
        if (spec == null) {
            hideBanner(container)
            return
        }
        bindBannerViews(container, chat, spec)
    }

    private fun effectiveActionBarInfo(chat: ChatModel): ChatActionBarInfo? =
        chat.actionBarInfo?.takeIf { it.state != 0 }
            ?: if (chat.actionBarState != 0) ChatActionBarInfo(state = chat.actionBarState) else null

    private fun hideBanner(container: View) {
        val coordinator = onTopBannerStateChanged
        if (coordinator != null) {
            coordinator(false)
            return
        }
        val hadFocus = container.hasFocus() || isViewInsideBanner(activity.currentFocus)
        container.visibility = View.GONE
        if (hadFocus) {
            actions.restoreFocusAfterBannerHidden()
        }
    }

    private fun bindBannerViews(
        container: View,
        chat: ChatModel,
        spec: ActionBannerSpec,
    ) {
        val secondaryHadFocus = views.btnSecondary()?.hasFocus() == true
        if (onTopBannerStateChanged == null) {
            container.visibility = View.VISIBLE
        }
        views.tvActionBannerText()?.text = spec.label

        val btnPrimary = views.btnPrimary()
        btnPrimary?.visibility = View.VISIBLE
        btnPrimary?.text = spec.primaryLabel
        btnPrimary?.setOnClickListener { spec.onPrimary() }
        bindButtonFocus(btnPrimary, spec.primaryLabel, chat, isDismiss = false)

        val btnSecondary = views.btnSecondary()
        if (spec.secondaryLabel != null && spec.onSecondary != null) {
            btnSecondary?.visibility = View.VISIBLE
            btnSecondary?.text = spec.secondaryLabel
            btnSecondary?.setOnClickListener { spec.onSecondary.invoke() }
            bindButtonFocus(btnSecondary, spec.secondaryLabel, chat, isDismiss = false)
        } else {
            btnSecondary?.visibility = View.GONE
            btnSecondary?.setOnClickListener(null)
            if (secondaryHadFocus) {
                btnPrimary?.requestFocus()
            }
        }

        val btnDismiss = views.btnDismiss()
        btnDismiss?.visibility = View.VISIBLE
        btnDismiss?.setOnClickListener { dismissActionBanner(chat) }
        bindButtonFocus(btnDismiss, "Dismiss", chat, isDismiss = true)

        onTopBannerStateChanged?.invoke(true)
        refreshSoftkeysIfFocused(chat, spec)
    }

    private fun refreshSoftkeysIfFocused(
        chat: ChatModel,
        spec: ActionBannerSpec,
    ) {
        if (actions.audioCaptureMode() != AudioCaptureMode.NONE) return
        when {
            views.btnPrimary()?.hasFocus() == true ->
                applyBannerSoftkeys(chat, spec.primaryLabel, views.btnPrimary(), isDismiss = false)
            views.btnSecondary()?.hasFocus() == true && spec.secondaryLabel != null ->
                applyBannerSoftkeys(chat, spec.secondaryLabel, views.btnSecondary(), isDismiss = false)
            views.btnDismiss()?.hasFocus() == true ->
                applyBannerSoftkeys(chat, "Dismiss", views.btnDismiss(), isDismiss = true)
        }
    }

    private fun bindButtonFocus(
        button: Button?,
        centerLabel: String,
        chat: ChatModel,
        isDismiss: Boolean,
    ) {
        button?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && actions.audioCaptureMode() == AudioCaptureMode.NONE) {
                actions.clearFocusedMessageId()
                applyBannerSoftkeys(chat, centerLabel, button, isDismiss)
            }
        }
    }

    private fun applyBannerSoftkeys(
        chat: ChatModel,
        centerLabel: String,
        button: Button?,
        isDismiss: Boolean,
    ) {
        actions.softkeyManager().update(
            left = if (isDismiss) "" else "Dismiss",
            center = centerLabel,
            right = actions.conversationRightSoftkeyLabel(),
            onLeft = if (isDismiss) null else ({ dismissActionBanner(chat) }),
            onCenter = {
                button?.performClick()
                Unit
            },
            onRight = { actions.handleConversationRightSoftkey() },
        )
    }

    private fun buildSpec(
        chat: ChatModel,
        info: ChatActionBarInfo,
    ): ActionBannerSpec? =
        when (info.state) {
            STATE_REPORT_SPAM ->
                ActionBannerSpec(
                    label = "Unknown sender",
                    primaryLabel = "Report",
                    secondaryLabel = if (info.canUnarchive) "Unarchive" else null,
                    onPrimary = { actions.showReportChatMenu(chat) },
                    onSecondary = if (info.canUnarchive) ({ unarchiveChat(chat) }) else null,
                )
            STATE_ADD_CONTACT ->
                ActionBannerSpec(
                    label = "Not in contacts",
                    primaryLabel = "Add",
                    onPrimary = { showAddContactDialog(chat) },
                )
            STATE_SHARE_PHONE ->
                ActionBannerSpec(
                    label = "Share phone number?",
                    primaryLabel = "Share",
                    onPrimary = { confirmSharePhoneNumber(chat) },
                )
            STATE_REPORT_ADD_BLOCK ->
                ActionBannerSpec(
                    label = "Unknown sender",
                    primaryLabel = "Add",
                    secondaryLabel = "Report/Block",
                    onPrimary = { showAddContactDialog(chat) },
                    onSecondary = { showReportOrBlockMenu(chat, info.canUnarchive) },
                )
            STATE_INVITE_MEMBERS ->
                ActionBannerSpec(
                    label = "Invite members",
                    primaryLabel = "Invite",
                    onPrimary = { actions.showAddMemberToGroupMenu(chat) },
                )
            STATE_JOIN_REQUEST ->
                ActionBannerSpec(
                    label = formatJoinRequestLabel(info),
                    primaryLabel = "Info",
                    onPrimary = { showJoinRequestInfoDialog(chat, info) },
                )
            STATE_BOT_INVITE ->
                ActionBannerSpec(
                    label = "Bot invite",
                    primaryLabel = "Report",
                    secondaryLabel = "Block",
                    onPrimary = { actions.showReportChatMenu(chat) },
                    onSecondary = { confirmBlockSender(chat) },
                )
            else -> null
        }

    private fun dismissActionBanner(chat: ChatModel) {
        actions.commitInputEngines()
        telegramManager().removeChatActionBar(chat.id) { success, err ->
            if (success) {
                views.layoutActionBanner()?.let { hideBanner(it) }
                actions.notify("Banner dismissed", false)
            } else {
                actions.notify(UserErrorFormatter.formatCallbackError(err, "Failed to dismiss banner"), true)
            }
        }
    }

    private fun resolveTargetUserId(chat: ChatModel): Long = telegramManager().getDirectChatUserId(chat.id) ?: chat.id

    private fun confirmBlockSender(chat: ChatModel) {
        actions.commitInputEngines()
        actions.confirmBlockUser(resolveTargetUserId(chat), chat.title)
    }

    private fun unarchiveChat(chat: ChatModel) {
        actions.commitInputEngines()
        telegramManager().toggleChatArchived(chat.id, true) { stillArchived ->
            val msg = if (!stillArchived) "Chat unarchived" else "Could not unarchive chat"
            actions.notify(msg, stillArchived)
        }
    }

    private fun showReportOrBlockMenu(
        chat: ChatModel,
        canUnarchive: Boolean,
    ) {
        actions.commitInputEngines()
        val options =
            mutableListOf(
                MenuOption(1, UiText.resource(R.string.menu_chat_action_banner_flow_report_spam)) { actions.showReportChatMenu(chat) },
                MenuOption(2, UiText.resource(R.string.menu_chat_action_banner_flow_block_user)) { confirmBlockSender(chat) },
            )
        if (canUnarchive) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_action_banner_flow_unarchive_chat)) { unarchiveChat(chat) },
            )
        }
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_action_banner_flow_cancel)) {})
        OptionsMenuDialog(activity, "Unknown Sender Actions", options).show()
    }

    private fun showAddContactDialog(chat: ChatModel) {
        actions.commitInputEngines()
        val parts = chat.title.trim().split(Regex("\\s+"), limit = 2)
        val initialFirst = parts.getOrNull(0).orEmpty().ifBlank { chat.title }
        val initialLast = parts.getOrNull(1).orEmpty()
        val targetUserId = resolveTargetUserId(chat)
        AddContactDialog(
            context = activity,
            timeoutMs = telegramManager().keypadTimeoutMs,
            mode = ContactDialogMode.ADD_FROM_PROFILE,
            initialFirstName = initialFirst,
            initialLastName = initialLast,
        ) { first, last, phone ->
            telegramManager().saveContact(
                userId = targetUserId,
                firstName = first,
                lastName = last,
                phoneNumber = phone,
            ) { success, err ->
                if (success) {
                    val displayName = "$first $last".trim()
                    actions.notify("Contact added: $displayName", false)
                } else {
                    actions.notify(UserErrorFormatter.formatCallbackError(err, "Could not save contact."), true)
                }
            }
        }.show()
    }

    private fun confirmSharePhoneNumber(chat: ChatModel) {
        actions.commitInputEngines()
        val targetUserId = resolveTargetUserId(chat)
        PromptDialog(
            activity,
            PromptSpec(
                title = "Share Phone Number",
                message = "Share your phone number with ${chat.title}?",
                positive =
                    PromptAction("Share") {
                        telegramManager().sharePhoneNumber(targetUserId) { success, err ->
                            if (success) {
                                actions.notify("Phone number shared with ${chat.title}", false)
                            } else {
                                actions.notify(
                                    UserErrorFormatter.formatCallbackError(err, "Failed to share phone number"),
                                    true,
                                )
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun formatJoinRequestLabel(info: ChatActionBarInfo): String {
        val kind = if (info.joinRequestIsChannel) "channel" else "group"
        val title = info.joinRequestTitle.trim()
        return if (title.isNotEmpty()) {
            "Join $kind: $title"
        } else {
            "Join $kind request"
        }
    }

    private fun showJoinRequestInfoDialog(
        chat: ChatModel,
        info: ChatActionBarInfo,
    ) {
        actions.commitInputEngines()
        val kind = if (info.joinRequestIsChannel) "channel" else "group"
        val target = info.joinRequestTitle.trim().ifEmpty { "this $kind" }
        val dateSuffix =
            if (info.joinRequestDate > 0) {
                val formatted =
                    SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                        .format(Date(info.joinRequestDate.toLong() * MILLIS_PER_SECOND))
                " on $formatted"
            } else {
                ""
            }
        val message =
            "${chat.title} messaged you regarding your request to join the $kind \"$target\"$dateSuffix."
        PromptDialog(
            activity,
            PromptSpec(
                title = "Join Request",
                message = message,
                positive = PromptAction("Dismiss") { dismissActionBanner(chat) },
                negative = PromptAction("Close"),
            ),
        ).show()
    }

    companion object {
        const val STATE_REPORT_SPAM = 1
        const val STATE_ADD_CONTACT = 2
        const val STATE_SHARE_PHONE = 3
        const val STATE_REPORT_ADD_BLOCK = 4
        const val STATE_INVITE_MEMBERS = 5
        const val STATE_JOIN_REQUEST = 6
        const val STATE_BOT_INVITE = 7
        private const val MILLIS_PER_SECOND = 1000L
    }
}
