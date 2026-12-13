package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the profile screen reads/writes. */
class ProfileScreenState(
    val telegramManager: () -> TelegramManager,
    val activeChat: () -> ChatModel?,
    val setCurrentScreen: (Screen) -> Unit,
    val setProfileFocusControls: (List<View>) -> Unit,
    val setProfileSoftkeyUpdater: (((View?) -> Unit)?) -> Unit,
)

/** Live MainActivity views the profile screen renders into. */
class ProfileScreenViews(
    val mainContainer: () -> FrameLayout,
    val softkeyManager: () -> SoftkeyManager,
)

/** MainActivity actions the profile screen calls back into. */
class ProfileScreenActions(
    val commitActiveInputEngines: () -> Unit,
    val openConversation: (ChatModel) -> Unit,
    val showChatListScreen: () -> Unit,
    val rebuildProfileFocusChain: (List<View>) -> Unit,
    val updateActiveCallOverlay: () -> Unit,
    val formatAutoDeleteTimer: (Int) -> String,
    val showSelfDestructTimerMenu: (ChatModel) -> Unit,
    val notify: (msg: String, isError: Boolean) -> Unit,
)

/** Sibling dialog/screen flows the profile screen opens. */
class ProfileScreenDialogs(
    val chatHistoryDialogs: () -> ChatHistoryDialogs,
    val chatListOptionsDialogs: () -> ChatListOptionsDialogs,
    val chatMuteBlockedUsersDialogs: () -> ChatMuteBlockedUsersDialogs,
    val groupAdminDialogs: () -> GroupAdminDialogs,
    val forumTopicDialogs: () -> ForumTopicDialogs,
    val inCallScreen: () -> InCallScreen,
)

/**
 * Profile / chat-info screen render verbatim. Extracted from
 * `MainActivity` (CODE-01 slice 62); the delegating stub there
 * keeps call sites (incl. reflection tests) unchanged, and live
 * state/views/sibling flows arrive as providers so constructing
 * this holder forces nothing early.
 */
class ProfileScreenFlow(
    private val activity: AppCompatActivity,
    private val state: ProfileScreenState,
    private val views: ProfileScreenViews,
    private val actions: ProfileScreenActions,
    private val dialogs: ProfileScreenDialogs,
) {
    private data class ProfileSoftkeyAction(
        val left: String,
        val center: String,
        val onLeft: () -> Unit,
        val onCenter: () -> Unit = onLeft,
    )

    fun renderProfileScreen(chat: ChatModel) {
        actions.commitActiveInputEngines()
        state.setCurrentScreen(Screen.PROFILE)
        views.mainContainer().removeAllViews()

        val view = LayoutInflater.from(activity).inflate(R.layout.view_profile, views.mainContainer(), true)

        val ivAvatar = view.findViewById<ImageView>(R.id.iv_profile_avatar)
        val tvAvatar = view.findViewById<TextView>(R.id.tv_profile_avatar)
        val tvTitle = view.findViewById<TextView>(R.id.tv_profile_title)
        val tvStatus = view.findViewById<TextView>(R.id.tv_profile_status)
        val tvPremium = view.findViewById<TextView>(R.id.tv_profile_premium)

        val rowPhone = view.findViewById<View>(R.id.layout_profile_phone_row)
        val tvPhone = view.findViewById<TextView>(R.id.tv_profile_phone)
        val rowUsername = view.findViewById<View>(R.id.layout_profile_username_row)
        val tvUsername = view.findViewById<TextView>(R.id.tv_profile_username)
        val rowBio = view.findViewById<View>(R.id.layout_profile_bio_row)
        val tvBio = view.findViewById<TextView>(R.id.tv_profile_bio)
        val tvBioLabel = view.findViewById<TextView>(R.id.tv_profile_bio_label)

        val btnTgCall = view.findViewById<Button>(R.id.btn_profile_tg_call)
        val btnCellCall = view.findViewById<Button>(R.id.btn_profile_cell_call)
        val btnSecretChat = view.findViewById<Button>(R.id.btn_profile_secret_chat)
        val btnSelfDestruct = view.findViewById<Button>(R.id.btn_profile_self_destruct)
        val btnMembers = view.findViewById<Button>(R.id.btn_profile_members)
        val btnForumTopics = view.findViewById<Button>(R.id.btn_profile_forum_topics)
        val btnSendMsg = view.findViewById<Button>(R.id.btn_profile_send_msg)
        val btnToggleMute = view.findViewById<Button>(R.id.btn_profile_toggle_mute)
        val btnBlock = view.findViewById<Button>(R.id.btn_profile_block_user)
        val btnMediaPhotosVideos = view.findViewById<Button>(R.id.btn_profile_media_photos_videos)
        val btnMediaFiles = view.findViewById<Button>(R.id.btn_profile_media_files)
        val btnMediaLinks = view.findViewById<Button>(R.id.btn_profile_media_links)
        val btnMediaMusic = view.findViewById<Button>(R.id.btn_profile_media_music)
        val btnMediaVoice = view.findViewById<Button>(R.id.btn_profile_media_voice)
        val btnSearch = view.findViewById<Button>(R.id.btn_profile_search)
        val btnExportHistory = view.findViewById<Button>(R.id.btn_profile_export_history)

        val sharedMediaButtons =
            listOf(
                btnMediaPhotosVideos to SearchFilterPolicy.AttachmentFilter.MEDIA,
                btnMediaFiles to SearchFilterPolicy.AttachmentFilter.FILES,
                btnMediaLinks to SearchFilterPolicy.AttachmentFilter.LINKS,
                btnMediaMusic to SearchFilterPolicy.AttachmentFilter.MUSIC,
                btnMediaVoice to SearchFilterPolicy.AttachmentFilter.VOICE,
            )
        sharedMediaButtons.forEach { (button, filter) ->
            button?.setOnClickListener { dialogs.chatHistoryDialogs().showSearchInChatDialog(chat, filter) }
        }

        var currentProfile: ChatProfile? = null

        val dialAction =
            View.OnClickListener {
                val phone = tvPhone.text.toString().trim()
                if (phone.isNotEmpty()) {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                    } catch (e: Exception) {
                        actions.notify("Could not open dialer: ${e.message}", true)
                    }
                }
            }
        rowPhone?.setOnClickListener(dialAction)
        btnCellCall?.setOnClickListener(dialAction)

        rowUsername?.setOnClickListener {
            val uname = tvUsername.text.toString().trim()
            if (uname.isNotEmpty()) {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Username", uname))
                actions.notify("Copied $uname to clipboard", false)
            }
        }

        rowBio?.setOnClickListener {
            val bio = tvBio.text.toString().trim()
            if (bio.isNotEmpty()) {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Bio", bio))
                actions.notify("Copied bio to clipboard", false)
            }
        }

        val focusableControls =
            listOfNotNull(
                rowPhone,
                rowUsername,
                rowBio,
                btnTgCall,
                btnCellCall,
                btnSecretChat,
                btnSelfDestruct,
                btnMembers,
                btnForumTopics,
                btnSendMsg,
                btnToggleMute,
                btnBlock,
                btnMediaPhotosVideos,
                btnMediaFiles,
                btnMediaLinks,
                btnMediaMusic,
                btnMediaVoice,
                btnSearch,
                btnExportHistory,
            )

        state.setProfileFocusControls(focusableControls)

        fun updateProfileFocusChaining() {
            actions.rebuildProfileFocusChain(focusableControls)
        }

        val onBack: () -> Unit = {
            if (state.activeChat() != null && state.activeChat()?.id == chat.id) {
                actions.openConversation(chat)
            } else {
                actions.showChatListScreen()
            }
        }

        fun updateProfileSoftkeysForView(focusedView: View?) {
            val copyUsername = {
                val uname = tvUsername.text.toString().trim()
                if (uname.isNotEmpty()) {
                    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Username", uname))
                    actions.notify("Copied $uname to clipboard", false)
                }
            }
            val copyBio = {
                val bio = tvBio.text.toString().trim()
                if (bio.isNotEmpty()) {
                    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Bio", bio))
                    actions.notify("Copied bio to clipboard", false)
                }
            }

            val config =
                when (focusedView?.id) {
                    R.id.layout_profile_phone_row -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(rowPhone) })
                    R.id.btn_profile_cell_call -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(btnCellCall) })
                    R.id.layout_profile_username_row -> ProfileSoftkeyAction("Copy", "Copy", copyUsername)
                    R.id.layout_profile_bio_row -> ProfileSoftkeyAction("Copy", "Copy", copyBio)
                    R.id.btn_profile_tg_call -> {
                        val callAction: () -> Unit = {
                            val userId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
                            dialogs.inCallScreen().initiateAudioCall(userId)
                        }
                        ProfileSoftkeyAction("Call", "Call", callAction)
                    }
                    R.id.btn_profile_secret_chat -> ProfileSoftkeyAction("Start", "Start", { btnSecretChat.performClick() })
                    R.id.btn_profile_self_destruct -> ProfileSoftkeyAction("Timer", "Timer", { btnSelfDestruct.performClick() })
                    R.id.btn_profile_members -> ProfileSoftkeyAction("Members", "Members", { btnMembers.performClick() })
                    R.id.btn_profile_forum_topics -> ProfileSoftkeyAction("Topics", "Topics", { btnForumTopics.performClick() })
                    R.id.btn_profile_send_msg -> ProfileSoftkeyAction("Open", "Open", { btnSendMsg.performClick() })
                    R.id.btn_profile_toggle_mute -> {
                        val isMuted = currentProfile?.isMuted ?: chat.isMuted
                        val label = if (isMuted) "Unmute" else "Mute"
                        ProfileSoftkeyAction(label, label, { btnToggleMute.performClick() })
                    }
                    R.id.btn_profile_block_user -> ProfileSoftkeyAction("Block", "Block", { btnBlock.performClick() })
                    R.id.btn_profile_media_photos_videos,
                    R.id.btn_profile_media_files,
                    R.id.btn_profile_media_links,
                    R.id.btn_profile_media_music,
                    R.id.btn_profile_media_voice,
                    -> ProfileSoftkeyAction("Open", "Open", { focusedView.performClick() })
                    R.id.btn_profile_search -> ProfileSoftkeyAction("Search", "Search", { btnSearch.performClick() })
                    R.id.btn_profile_export_history -> ProfileSoftkeyAction("Export", "Export", { btnExportHistory.performClick() })
                    else -> {
                        val defaultLabel = if (chat.chatType == ChatType.DIRECT) "Call" else "Select"
                        val defaultLeftAction: () -> Unit = {
                            if (chat.chatType == ChatType.DIRECT) {
                                val userId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
                                dialogs.inCallScreen().initiateAudioCall(userId)
                            } else {
                                activity.currentFocus?.performClick()
                            }
                        }
                        ProfileSoftkeyAction(defaultLabel, "Select", defaultLeftAction, { activity.currentFocus?.performClick() })
                    }
                }

            views.softkeyManager().update(
                left = config.left,
                center = config.center,
                right = "Back",
                onLeft = config.onLeft,
                onCenter = config.onCenter,
                onRight = onBack,
            )
            actions.updateActiveCallOverlay()
        }

        btnExportHistory?.setOnClickListener {
            dialogs.chatListOptionsDialogs().showChatExportFormatDialog(chat.id, chat.title)
        }

        if (chat.chatType == ChatType.DIRECT) {
            btnSecretChat?.visibility = if (chat.isSecretChat) View.GONE else View.VISIBLE
            btnMembers?.visibility = View.GONE
            btnForumTopics?.visibility = View.GONE
            btnBlock?.visibility = View.VISIBLE
        } else {
            btnSecretChat?.visibility = View.GONE
            btnMembers?.visibility = View.VISIBLE
            btnForumTopics?.visibility = View.VISIBLE
            btnBlock?.visibility = View.GONE
            btnTgCall?.visibility = View.GONE
            btnCellCall?.visibility = View.GONE
            tvBioLabel.text = "Group / Channel Info"
        }

        btnTgCall?.setOnClickListener {
            val userId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
            dialogs.inCallScreen().initiateAudioCall(userId)
        }

        btnSendMsg?.setOnClickListener {
            actions.openConversation(chat)
        }

        btnSearch?.setOnClickListener {
            dialogs.chatHistoryDialogs().showSearchInChatDialog(chat)
        }

        btnToggleMute?.setOnClickListener {
            dialogs.chatMuteBlockedUsersDialogs().showChatMuteDialog(chat.id, chat.isMuted, chat.title) { newMuted ->
                val updatedProfile = currentProfile?.copy(isMuted = newMuted)
                currentProfile = updatedProfile
                btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                updateProfileSoftkeysForView(btnToggleMute)
            }
        }

        if (chat.chatType == ChatType.DIRECT) {
            btnBlock?.setOnClickListener {
                val targetUserId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
                dialogs.chatMuteBlockedUsersDialogs().confirmBlockUser(targetUserId, chat.title)
            }
        }
        btnSelfDestruct?.visibility = View.VISIBLE
        val ttlLabel = actions.formatAutoDeleteTimer(chat.selfDestructTimerSec)
        btnSelfDestruct?.text = "⏱️ Auto-Delete Timer: $ttlLabel"

        btnSecretChat?.setOnClickListener {
            val targetUserId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
            state.telegramManager().startSecretChat(chat.title, targetUserId) { secretChat, err ->
                if (secretChat != null) {
                    actions.notify("🔒 Secret Chat started with ${secretChat.title}", false)
                    actions.openConversation(secretChat)
                } else {
                    actions.notify(err ?: "Unable to start Secret Chat", true)
                }
            }
        }
        btnSelfDestruct?.setOnClickListener {
            actions.showSelfDestructTimerMenu(chat)
        }
        btnMembers?.setOnClickListener {
            dialogs.groupAdminDialogs().showGroupMembersMenu(chat)
        }
        btnForumTopics?.setOnClickListener {
            dialogs.forumTopicDialogs().showForumTopicsMenu(chat)
        }

        tvTitle.text = chat.title
        tvPremium.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
        ivAvatar.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvAvatar)

        focusableControls.forEach { control ->
            control.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    updateProfileSoftkeysForView(v)
                }
            }
        }

        state.setProfileSoftkeyUpdater(::updateProfileSoftkeysForView)

        actions.updateActiveCallOverlay()
        updateProfileFocusChaining()

        val initialFocus =
            if (btnSendMsg?.visibility == View.VISIBLE) {
                btnSendMsg
            } else {
                focusableControls.firstOrNull { it.visibility == View.VISIBLE }
            }
        initialFocus?.let {
            updateProfileSoftkeysForView(it)
            it.post {
                it.requestFocus()
            }
        }

        state.telegramManager().loadChatProfile(chat.id) { profile ->
            currentProfile = profile
            tvTitle.text = profile.title
            tvStatus.text = profile.statusText
            tvPremium.visibility = if (profile.isPremium) View.VISIBLE else View.GONE

            if (profile.phoneNumber.isNotBlank()) {
                rowPhone.visibility = View.VISIBLE
                btnCellCall.visibility = View.VISIBLE
                tvPhone.text = profile.phoneNumber
            } else {
                rowPhone.visibility = View.GONE
                btnCellCall.visibility = View.GONE
            }

            if (profile.username.isNotBlank()) {
                rowUsername.visibility = View.VISIBLE
                tvUsername.text = profile.username
            } else {
                rowUsername.visibility = View.GONE
            }

            if (profile.bio.isNotBlank()) {
                rowBio.visibility = View.VISIBLE
                tvBio.text = profile.bio
            } else {
                rowBio.visibility = View.GONE
            }

            btnToggleMute.text = if (profile.isMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
            btnToggleMute.setOnClickListener {
                dialogs.chatMuteBlockedUsersDialogs().showChatMuteDialog(profile.chatId, profile.isMuted, profile.title) { newMuted ->
                    val updatedProfile = currentProfile?.copy(isMuted = newMuted) ?: profile
                    currentProfile = updatedProfile
                    btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                    updateProfileSoftkeysForView(btnToggleMute)
                }
            }

            if (chat.chatType == ChatType.DIRECT) {
                btnBlock?.visibility = View.VISIBLE
                btnBlock?.setOnClickListener {
                    val targetUserId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
                    dialogs.chatMuteBlockedUsersDialogs().confirmBlockUser(targetUserId, chat.title)
                }
            } else {
                btnBlock?.visibility = View.GONE
            }

            btnTgCall.setOnClickListener {
                val userId = state.telegramManager().getDirectChatUserId(profile.chatId) ?: profile.chatId
                dialogs.inCallScreen().initiateAudioCall(userId)
            }

            btnSendMsg.setOnClickListener {
                actions.openConversation(chat)
            }

            btnSearch.setOnClickListener {
                dialogs.chatHistoryDialogs().showSearchInChatDialog(chat)
            }

            updateProfileFocusChaining()

            val focused = activity.currentFocus
            if (focused != null && focused.visibility == View.VISIBLE && focusableControls.contains(focused)) {
                updateProfileSoftkeysForView(focused)
            } else if (activity.currentFocus == null || activity.currentFocus?.visibility != View.VISIBLE) {
                val fallbackFocus =
                    if (btnSendMsg?.visibility == View.VISIBLE) {
                        btnSendMsg
                    } else {
                        focusableControls.firstOrNull { it.visibility == View.VISIBLE }
                    }
                fallbackFocus?.let {
                    updateProfileSoftkeysForView(it)
                    it.requestFocus()
                }
            }
        }
    }
}
