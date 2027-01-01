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
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.browser.BioLinkExtractor
import com.teleflip.app.browser.BrowserUrl
import com.teleflip.app.model.BlockedChatLabel
import com.teleflip.app.model.BotPrivacyPolicyLabel
import com.teleflip.app.model.ChatMetadataPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the profile screen reads/writes. */
class ProfileScreenState(
    val telegramManager: () -> TelegramManager,
    val activeChat: () -> ChatModel?,
    val setCurrentScreen: (Screen) -> Unit,
    val swapScreenBinding: (ProfileBinding) -> Unit,
    val activeDialogCount: () -> Int = { 0 },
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
    val openLink: (String) -> Unit = {},
)

/** Sibling dialog/screen flows the profile screen opens. */
class ProfileScreenDialogs(
    val chatHistoryDialogs: () -> ChatHistoryDialogs,
    val chatListOptionsDialogs: () -> ChatListOptionsDialogs,
    val chatMuteBlockedUsersDialogs: () -> ChatMuteBlockedUsersDialogs,
    val groupAdminDialogs: () -> GroupAdminDialogs,
    val forumTopicDialogs: () -> ForumTopicDialogs,
    val inCallScreen: () -> InCallScreen,
    val mediaMessageActions: () -> MediaMessageActions,
    val storiesDialogs: (() -> StoriesDialogs)? = null,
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
        val view = LayoutInflater.from(activity).inflate(R.layout.view_profile, views.mainContainer(), false)
        val binding = ProfileBinding(view)
        state.swapScreenBinding(binding)
        state.setCurrentScreen(Screen.PROFILE)

        val layoutAvatarContainer = view.findViewById<View>(R.id.layout_profile_avatar_container)
        val ivAvatar = binding.ivAvatar ?: view.findViewById(R.id.iv_profile_avatar)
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
        val tvHighlights = view.findViewById<TextView>(R.id.tv_profile_highlights)

        val btnTgCall = view.findViewById<Button>(R.id.btn_profile_tg_call)
        val btnCellCall = view.findViewById<Button>(R.id.btn_profile_cell_call)
        val btnSecretChat = view.findViewById<Button>(R.id.btn_profile_secret_chat)
        val btnEncryptionKey = view.findViewById<Button>(R.id.btn_profile_encryption_key)
        val btnSelfDestruct = view.findViewById<Button>(R.id.btn_profile_self_destruct)
        val btnMembers = view.findViewById<Button>(R.id.btn_profile_members)
        val btnForumTopics = view.findViewById<Button>(R.id.btn_profile_forum_topics)
        val btnSendMsg = view.findViewById<Button>(R.id.btn_profile_send_msg)
        val btnPrivacyPolicy = view.findViewById<Button>(R.id.btn_profile_privacy_policy)
        val btnToggleMute = view.findViewById<Button>(R.id.btn_profile_toggle_mute)
        val btnAddContact = view.findViewById<Button>(R.id.btn_profile_add_contact)
        val btnEditContact = view.findViewById<Button>(R.id.btn_profile_edit_contact)
        val btnDeleteContact = view.findViewById<Button>(R.id.btn_profile_delete_contact)
        val btnBlock = view.findViewById<Button>(R.id.btn_profile_block_user)
        val btnPostedStories = view.findViewById<Button>(R.id.btn_profile_posted_stories)
        val btnGroupsInCommon = view.findViewById<Button>(R.id.btn_profile_groups_in_common)
        val btnMediaPhotosVideos = view.findViewById<Button>(R.id.btn_profile_media_photos_videos)
        val btnMediaFiles = view.findViewById<Button>(R.id.btn_profile_media_files)
        val btnMediaLinks = view.findViewById<Button>(R.id.btn_profile_media_links)
        val btnMediaMusic = view.findViewById<Button>(R.id.btn_profile_media_music)
        val btnMediaVoice = view.findViewById<Button>(R.id.btn_profile_media_voice)
        val btnSearch = view.findViewById<Button>(R.id.btn_profile_search)
        val btnExportHistory = view.findViewById<Button>(R.id.btn_profile_export_history)
        val btnMoreDetails = view.findViewById<Button>(R.id.btn_profile_more_details)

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
        var isMainBlocked = chat.blockListState == BlockedChatLabel.MAIN

        layoutAvatarContainer?.setOnClickListener {
            openProfilePhotoGallery(chat, currentProfile)
        }

        val dialAction =
            View.OnClickListener {
                val phone = tvPhone.text.toString().trim()
                if (phone.isNotEmpty()) {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                    } catch (e: Exception) {
                        actions.notify(
                            com.teleflip.app.model.UserErrorFormatter.formatException(e, "Could not open phone dialer."),
                            true,
                        )
                    }
                }
            }
        rowPhone?.setOnClickListener(dialAction)
        btnCellCall?.setOnClickListener(dialAction)

        val activateUsername: () -> Unit = {
            val displayName = currentProfile?.title?.takeIf { it.isNotBlank() } ?: chat.title
            activateProfileUsername(
                activity = activity,
                telegramManager = state.telegramManager(),
                displayName = displayName,
                rawUsername = tvUsername.text.toString().trim(),
                actions = actions,
            )
        }

        rowUsername?.setOnClickListener { activateUsername() }

        val activateBio: () -> Unit = {
            activateProfileBio(activity, tvBio.text.toString().trim(), actions)
        }

        rowBio?.setOnClickListener { activateBio() }

        bindProfileHighlights(chat, tvHighlights)
        btnPrivacyPolicy?.setOnClickListener { openBotPrivacyPolicy(activity, actions.notify, chat) }
        btnMoreDetails?.setOnClickListener { openChatDetailsDialog(chat) }

        val focusableControls =
            listOfNotNull(
                layoutAvatarContainer,
                rowPhone,
                rowUsername,
                rowBio,
                btnTgCall,
                btnCellCall,
                btnSecretChat,
                btnEncryptionKey,
                btnSelfDestruct,
                btnMembers,
                btnForumTopics,
                btnSendMsg,
                btnPrivacyPolicy,
                btnToggleMute,
                btnAddContact,
                btnEditContact,
                btnDeleteContact,
                btnBlock,
                btnPostedStories,
                btnGroupsInCommon,
                btnMediaPhotosVideos,
                btnMediaFiles,
                btnMediaLinks,
                btnMediaMusic,
                btnMediaVoice,
                btnSearch,
                btnExportHistory,
                btnMoreDetails,
            )

        binding.profileFocusControls = focusableControls

        fun canMutateScreenFocus(): Boolean = !binding.isUnbound && state.activeDialogCount() <= 0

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
            val bioSoftkeyLabel =
                if (BioLinkExtractor.extract(tvBio.text.toString()).isNotEmpty()) "Options" else "Copy"

            val config =
                when (focusedView?.id) {
                    R.id.layout_profile_avatar_container ->
                        ProfileSoftkeyAction("View", "View", { openProfilePhotoGallery(chat, currentProfile) })
                    R.id.layout_profile_phone_row -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(rowPhone) })
                    R.id.btn_profile_cell_call -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(btnCellCall) })
                    R.id.layout_profile_username_row -> ProfileSoftkeyAction("Options", "Options", activateUsername)
                    R.id.layout_profile_bio_row -> ProfileSoftkeyAction(bioSoftkeyLabel, bioSoftkeyLabel, activateBio)
                    R.id.btn_profile_tg_call -> {
                        val callAction: () -> Unit = {
                            val userId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
                            dialogs.inCallScreen().initiateAudioCall(userId)
                        }
                        ProfileSoftkeyAction("Call", "Call", callAction)
                    }
                    R.id.btn_profile_secret_chat -> ProfileSoftkeyAction("Start", "Start", { btnSecretChat.performClick() })
                    R.id.btn_profile_encryption_key -> ProfileSoftkeyAction("Verify", "Verify", { btnEncryptionKey.performClick() })
                    R.id.btn_profile_self_destruct -> ProfileSoftkeyAction("Timer", "Timer", { btnSelfDestruct.performClick() })
                    R.id.btn_profile_members -> ProfileSoftkeyAction("Members", "Members", { btnMembers.performClick() })
                    R.id.btn_profile_forum_topics -> ProfileSoftkeyAction("Topics", "Topics", { btnForumTopics.performClick() })
                    R.id.btn_profile_send_msg -> ProfileSoftkeyAction("Open", "Open", { btnSendMsg.performClick() })
                    R.id.btn_profile_privacy_policy -> ProfileSoftkeyAction("Open", "Open", { btnPrivacyPolicy?.performClick() })
                    R.id.btn_profile_toggle_mute -> {
                        val isMuted = currentProfile?.isMuted ?: chat.isMuted
                        val label = if (isMuted) "Unmute" else "Mute"
                        ProfileSoftkeyAction(label, label, { btnToggleMute.performClick() })
                    }
                    R.id.btn_profile_add_contact -> ProfileSoftkeyAction("Add", "Add", { btnAddContact.performClick() })
                    R.id.btn_profile_edit_contact -> ProfileSoftkeyAction("Edit", "Edit", { btnEditContact.performClick() })
                    R.id.btn_profile_delete_contact -> ProfileSoftkeyAction("Delete", "Delete", { btnDeleteContact.performClick() })
                    R.id.btn_profile_block_user -> {
                        val label = if (isMainBlocked) "Unblock" else "Block"
                        ProfileSoftkeyAction(label, label, { btnBlock.performClick() })
                    }
                    R.id.btn_profile_posted_stories -> ProfileSoftkeyAction("Open", "Select", { btnPostedStories.performClick() })
                    R.id.btn_profile_groups_in_common -> ProfileSoftkeyAction("Open", "Open", { btnGroupsInCommon?.performClick() })
                    R.id.btn_profile_media_photos_videos,
                    R.id.btn_profile_media_files,
                    R.id.btn_profile_media_links,
                    R.id.btn_profile_media_music,
                    R.id.btn_profile_media_voice,
                    -> ProfileSoftkeyAction("Open", "Open", { focusedView.performClick() })
                    R.id.btn_profile_search -> ProfileSoftkeyAction("Search", "Search", { btnSearch.performClick() })
                    R.id.btn_profile_export_history -> ProfileSoftkeyAction("Export", "Export", { btnExportHistory.performClick() })
                    R.id.btn_profile_more_details -> ProfileSoftkeyAction("Details", "Details", { btnMoreDetails?.performClick() })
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

        btnAddContact?.visibility = View.GONE
        btnEditContact?.visibility = View.GONE
        btnDeleteContact?.visibility = View.GONE

        applyChatTypeProfileLayout(chat, view)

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
                if (binding.isUnbound) return@showChatMuteDialog
                val updatedProfile = currentProfile?.copy(isMuted = newMuted)
                currentProfile = updatedProfile
                btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                if (canMutateScreenFocus()) {
                    updateProfileSoftkeysForView(btnToggleMute)
                }
            }
        }

        fun syncBlockButton() {
            if (chat.chatType != ChatType.DIRECT && chat.chatType != ChatType.BOT) {
                btnBlock?.visibility = View.GONE
                return
            }
            btnBlock?.visibility = View.VISIBLE
            btnBlock?.setText(resolveBlockButtonTextRes(chat.chatType, isMainBlocked))
            btnBlock?.setOnClickListener {
                val targetUserId =
                    currentProfile?.userId?.takeIf { it > 0L }
                        ?: state.telegramManager().getDirectChatUserId(chat.id)
                        ?: chat.id
                val targetName = currentProfile?.title?.takeIf { it.isNotBlank() } ?: chat.title
                val onToggled: (Boolean) -> Unit = { nowBlocked ->
                    if (!binding.isUnbound) {
                        isMainBlocked = nowBlocked
                        val newState = if (nowBlocked) BlockedChatLabel.MAIN else BlockedChatLabel.NONE
                        currentProfile = currentProfile?.copy(blockListState = newState)
                        syncBlockButton()
                        bindProfileHighlights(chat.copy(blockListState = newState), tvHighlights)
                        if (canMutateScreenFocus()) {
                            updateProfileSoftkeysForView(btnBlock)
                        }
                    }
                }
                if (isMainBlocked) {
                    dialogs.chatMuteBlockedUsersDialogs().confirmUnblockUser(targetUserId, targetName) {
                        onToggled(false)
                    }
                } else {
                    dialogs.chatMuteBlockedUsersDialogs().confirmBlockUser(targetUserId, targetName) {
                        onToggled(true)
                    }
                }
            }
        }

        syncBlockButton()
        btnSelfDestruct?.visibility = View.VISIBLE
        val ttlLabel = actions.formatAutoDeleteTimer(chat.selfDestructTimerSec)
        btnSelfDestruct?.let { it.text = it.context.getString(R.string.ui_profilescreenflow_auto_delete_timer, ttlLabel) }

        btnSecretChat?.setOnClickListener {
            val targetUserId = state.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
            state.telegramManager().startSecretChat(chat.title, targetUserId) { secretChat, err ->
                if (secretChat != null) {
                    actions.notify("🔒 Secret Chat started with ${secretChat.title}", false)
                    actions.openConversation(secretChat)
                } else {
                    actions.notify(
                        UserErrorFormatter.formatCallbackError(err, "Unable to start Secret Chat"),
                        true,
                    )
                }
            }
        }
        btnEncryptionKey?.setOnClickListener {
            openEncryptionKeyDialog(activity, state.telegramManager(), actions, chat, binding)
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
        bindPostedStoriesButton(
            btnPostedStories = btnPostedStories,
            chat = chat,
            binding = binding,
            telegramManager = state.telegramManager(),
            storiesDialogs = dialogs.storiesDialogs,
            resolveTitle = { currentProfile?.title ?: chat.title },
        )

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

        binding.profileSoftkeyUpdater = ::updateProfileSoftkeysForView

        actions.updateActiveCallOverlay()
        updateProfileFocusChaining()

        val initialFocus =
            if (btnSendMsg?.visibility == View.VISIBLE) {
                btnSendMsg
            } else {
                focusableControls.firstOrNull { it.visibility == View.VISIBLE }
            }
        initialFocus?.let {
            if (canMutateScreenFocus()) {
                updateProfileSoftkeysForView(it)
            }
            it.post {
                if (canMutateScreenFocus()) {
                    it.requestFocus()
                }
            }
        }

        state.telegramManager().loadChatProfile(chat.id) { profile ->
            if (binding.isUnbound) return@loadChatProfile
            currentProfile = profile
            tvTitle.text = profile.title
            tvStatus.text = profile.statusText
            tvPremium.visibility = if (profile.isPremium) View.VISIBLE else View.GONE

            if (chat.chatType == ChatType.DIRECT && profile.phoneNumber.isNotBlank()) {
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
            } else if (chat.chatType == ChatType.BOT && chat.publicUsername.isNotBlank()) {
                rowUsername.visibility = View.VISIBLE
                tvUsername.text =
                    activity.getString(
                        R.string.ui_profilescreenflow_username_handle,
                        chat.publicUsername.removePrefix("@"),
                    )
            } else {
                rowUsername.visibility = View.GONE
            }

            val resolvedBio =
                if (chat.chatType == ChatType.BOT) {
                    resolveBotBio(chat, profile.bio)
                } else {
                    profile.bio.trim()
                }
            if (resolvedBio.isNotBlank()) {
                rowBio.visibility = View.VISIBLE
                tvBio.text = resolvedBio
            } else {
                rowBio.visibility = View.GONE
            }

            btnToggleMute.text = if (profile.isMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
            btnToggleMute.setOnClickListener {
                dialogs.chatMuteBlockedUsersDialogs().showChatMuteDialog(profile.chatId, profile.isMuted, profile.title) { newMuted ->
                    if (binding.isUnbound) return@showChatMuteDialog
                    val updatedProfile = currentProfile?.copy(isMuted = newMuted) ?: profile
                    currentProfile = updatedProfile
                    btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                    if (canMutateScreenFocus()) {
                        updateProfileSoftkeysForView(btnToggleMute)
                    }
                }
            }

            val syncContactButtons: (ChatProfile) -> Unit = { activeProfile ->
                updateContactButtonsVisibility(
                    profile = activeProfile,
                    btnAddContact = btnAddContact,
                    btnEditContact = btnEditContact,
                    btnDeleteContact = btnDeleteContact,
                )
            }
            syncContactButtons(profile)

            val applySavedContact: (ChatProfile, String, String, String) -> Unit = { active, first, last, phone ->
                if (!binding.isUnbound) {
                    val updatedTitle = "$first $last".trim().ifBlank { active.title }
                    val updatedPhone = phone.ifBlank { active.phoneNumber }
                    val updatedProfile =
                        active.copy(
                            title = updatedTitle,
                            firstName = first,
                            lastName = last,
                            phoneNumber = updatedPhone,
                            isContact = true,
                        )
                    currentProfile = updatedProfile
                    tvTitle.text = updatedTitle
                    if (updatedPhone.isNotBlank()) {
                        rowPhone.visibility = View.VISIBLE
                        btnCellCall.visibility = View.VISIBLE
                        tvPhone.text = updatedPhone
                    }
                    syncContactButtons(updatedProfile)
                    updateProfileFocusChaining()
                    if (canMutateScreenFocus()) {
                        restoreVisibleProfileFocus(btnEditContact, btnSendMsg, focusableControls, ::updateProfileSoftkeysForView)
                    }
                }
            }

            btnAddContact?.setOnClickListener {
                val active = currentProfile ?: profile
                showProfileContactDialog(active, ContactDialogMode.ADD_FROM_PROFILE) { first, last, phone ->
                    applySavedContact(active, first, last, phone)
                }
            }
            btnEditContact?.setOnClickListener {
                val active = currentProfile ?: profile
                showProfileContactDialog(active, ContactDialogMode.EDIT_CONTACT) { first, last, phone ->
                    applySavedContact(active, first, last, phone)
                }
            }
            btnDeleteContact?.setOnClickListener {
                val active = currentProfile ?: profile
                confirmProfileDeleteContact(active) {
                    if (binding.isUnbound) return@confirmProfileDeleteContact
                    val updatedProfile = active.copy(isContact = false)
                    currentProfile = updatedProfile
                    syncContactButtons(updatedProfile)
                    updateProfileFocusChaining()
                    if (canMutateScreenFocus()) {
                        restoreVisibleProfileFocus(btnAddContact, btnSendMsg, focusableControls, ::updateProfileSoftkeysForView)
                    }
                }
            }

            isMainBlocked = profile.blockListState == BlockedChatLabel.MAIN
            bindProfileHighlights(chat.copy(blockListState = profile.blockListState), tvHighlights)
            syncBlockButton()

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

            updateGroupsInCommonButton(
                btnGroupsInCommon = btnGroupsInCommon,
                chat = chat,
                profile = profile,
                onOpenGroupsInCommon = {
                    openGroupsInCommonPicker(
                        activity = activity,
                        telegramManager = state.telegramManager(),
                        actions = actions,
                        chat = chat,
                        profile = profile,
                        binding = binding,
                    )
                },
            )

            updateProfileFocusChaining()

            if (canMutateScreenFocus()) {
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

    private fun showProfileContactDialog(
        profile: ChatProfile,
        mode: ContactDialogMode,
        onSaved: (first: String, last: String, phone: String) -> Unit,
    ) {
        actions.commitActiveInputEngines()
        val initialFirst = profile.firstName.ifBlank { profile.title }
        AddContactDialog(
            context = activity,
            timeoutMs = state.telegramManager().keypadTimeoutMs,
            mode = mode,
            initialFirstName = initialFirst,
            initialLastName = profile.lastName,
            initialPhoneNumber = profile.phoneNumber,
        ) { first, last, phone ->
            state.telegramManager().saveContact(
                userId = profile.userId,
                firstName = first,
                lastName = last,
                phoneNumber = phone,
            ) { success, err ->
                if (success) {
                    val displayName = "$first $last".trim()
                    val msg =
                        if (mode == ContactDialogMode.EDIT_CONTACT) {
                            "Contact updated: $displayName"
                        } else {
                            "Contact added: $displayName"
                        }
                    actions.notify(msg, false)
                    onSaved(first, last, phone)
                } else {
                    actions.notify(
                        UserErrorFormatter.formatCallbackError(err, "Could not save contact."),
                        true,
                    )
                }
            }
        }.show()
    }

    private fun confirmProfileDeleteContact(
        profile: ChatProfile,
        onDeleted: () -> Unit,
    ) {
        actions.commitActiveInputEngines()
        val displayName = "${profile.firstName} ${profile.lastName}".trim().ifBlank { profile.title }
        PromptDialog(
            activity,
            PromptSpec(
                title = "Delete Contact?",
                message = "Remove $displayName from your Telegram contacts?",
                positive =
                    PromptAction("Delete") {
                        state.telegramManager().removeContact(profile.userId) { success, err ->
                            if (success) {
                                actions.notify("Contact deleted: $displayName", false)
                                onDeleted()
                            } else {
                                actions.notify(
                                    UserErrorFormatter.formatCallbackError(err, "Could not delete contact."),
                                    true,
                                )
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
                destructive = true,
            ),
        ).show()
    }

    private fun openProfilePhotoGallery(
        chat: ChatModel,
        profile: ChatProfile?,
    ) {
        ProfilePhotoGalleryLauncher.open(
            activity = activity,
            chat = chat,
            profile = profile,
            telegramManager = state.telegramManager(),
            mediaMessageActions = dialogs.mediaMessageActions(),
            notify = actions.notify,
        )
    }

    private fun openChatDetailsDialog(chat: ChatModel) {
        actions.commitActiveInputEngines()
        ChatDetailsDialog(
            context = activity,
            chat = chat,
            onCopied = { actions.notify("Copied chat details to clipboard", false) },
        ).show()
    }
}

private fun openEncryptionKeyDialog(
    activity: AppCompatActivity,
    telegramManager: TelegramManager,
    actions: ProfileScreenActions,
    chat: ChatModel,
    binding: ProfileBinding,
) {
    telegramManager.getSecretChatKeyHash(chat.secretChatId) { keyHash, err ->
        if (binding.isUnbound || activity.isFinishing || activity.isDestroyed) return@getSecretChatKeyHash
        if (keyHash != null && keyHash.isNotEmpty()) {
            actions.commitActiveInputEngines()
            EncryptionKeyDialog(
                context = activity,
                contactName = chat.title,
                keyHash = keyHash,
                onCopied = { actions.notify("Fingerprint copied", false) },
            ).show()
        } else {
            actions.notify(
                UserErrorFormatter.formatCallbackError(err, "Unable to load encryption key"),
                true,
            )
        }
    }
}

private fun openGroupsInCommonPicker(
    activity: AppCompatActivity,
    telegramManager: TelegramManager,
    actions: ProfileScreenActions,
    chat: ChatModel,
    profile: ChatProfile,
    binding: ProfileBinding,
) {
    val targetUserId =
        profile.userId.takeIf { it > 0L }
            ?: telegramManager.getDirectChatUserId(chat.id)
            ?: chat.id
    telegramManager.loadGroupsInCommon(targetUserId) { groups, err ->
        if (binding.isUnbound || activity.isFinishing || activity.isDestroyed) return@loadGroupsInCommon
        if (err != null) {
            actions.notify(
                UserErrorFormatter.formatCallbackError(
                    err,
                    activity.getString(R.string.ui_profile_groups_in_common_error),
                ),
                true,
            )
            return@loadGroupsInCommon
        }
        if (groups.isEmpty()) {
            actions.notify(activity.getString(R.string.ui_profile_groups_in_common_empty), false)
            return@loadGroupsInCommon
        }
        actions.commitActiveInputEngines()
        val options =
            groups.mapIndexed { index, groupChat ->
                MenuOption(
                    id = index + 1,
                    title = groupChat.title,
                    centerSoftkeyLabel = "Open",
                ) {
                    actions.openConversation(groupChat)
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = activity.getString(R.string.ui_profile_groups_in_common_count, groups.size),
            options = options,
            centerSoftkeyLabel = "Open",
        ).show()
    }
}

private fun openBotPrivacyPolicy(
    activity: AppCompatActivity,
    notify: (String, Boolean) -> Unit,
    chat: ChatModel,
) {
    val rawUrl = BotPrivacyPolicyLabel.normalize(chat.botPrivacyPolicyUrl)
    if (rawUrl.isEmpty()) return
    val normalizedUrl = BrowserUrl.normalize(rawUrl)
    val opened =
        if (normalizedUrl != null) {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl)))
                true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    if (!opened) {
        copyProfileText(activity, notify, "Privacy Policy", rawUrl, "Copied privacy policy URL to clipboard")
    }
}

private fun bindPostedStoriesButton(
    btnPostedStories: Button?,
    chat: ChatModel,
    binding: ProfileBinding,
    telegramManager: TelegramManager,
    storiesDialogs: (() -> StoriesDialogs)?,
    resolveTitle: () -> String,
) {
    if (btnPostedStories == null) return
    if (chat.isSecretChat) {
        btnPostedStories.visibility = View.GONE
        return
    }
    btnPostedStories.visibility = View.VISIBLE
    btnPostedStories.text = btnPostedStories.context.getString(R.string.layout_view_profile_posted_stories)
    btnPostedStories.setOnClickListener {
        storiesDialogs?.invoke()?.showPostedStories(chat.id, resolveTitle())
    }
    telegramManager.fetchPostedStories(chat.id, fromStoryId = 0, limit = 1) { _, total, error ->
        if (!binding.isUnbound && error == null && total > 0) {
            btnPostedStories.text = btnPostedStories.context.getString(R.string.ui_profile_posted_stories_count, total)
        }
    }
}

private fun updateGroupsInCommonButton(
    btnGroupsInCommon: Button?,
    chat: ChatModel,
    profile: ChatProfile,
    onOpenGroupsInCommon: () -> Unit,
) {
    if (btnGroupsInCommon == null) return
    if (chat.chatType == ChatType.DIRECT && profile.groupInCommonCount > 0) {
        btnGroupsInCommon.visibility = View.VISIBLE
        btnGroupsInCommon.text =
            btnGroupsInCommon.context.getString(
                R.string.ui_profile_groups_in_common_count,
                profile.groupInCommonCount,
            )
        btnGroupsInCommon.setOnClickListener { onOpenGroupsInCommon() }
    } else {
        btnGroupsInCommon.visibility = View.GONE
        btnGroupsInCommon.setOnClickListener(null)
    }
}

private fun updateContactButtonsVisibility(
    profile: ChatProfile,
    btnAddContact: Button?,
    btnEditContact: Button?,
    btnDeleteContact: Button?,
) {
    val isDirectUser = profile.chatType == ChatType.DIRECT && profile.userId > 0L
    if (!isDirectUser) {
        btnAddContact?.visibility = View.GONE
        btnEditContact?.visibility = View.GONE
        btnDeleteContact?.visibility = View.GONE
        return
    }
    btnAddContact?.visibility = if (profile.isContact) View.GONE else View.VISIBLE
    btnEditContact?.visibility = if (profile.isContact) View.VISIBLE else View.GONE
    btnDeleteContact?.visibility = if (profile.isContact) View.VISIBLE else View.GONE
}

private fun restoreVisibleProfileFocus(
    preferred: View?,
    fallback: View?,
    focusableControls: List<View>,
    updateSoftkeys: (View?) -> Unit,
) {
    val target =
        when {
            preferred != null && preferred.visibility == View.VISIBLE -> preferred
            fallback != null && fallback.visibility == View.VISIBLE -> fallback
            else -> focusableControls.firstOrNull { it.visibility == View.VISIBLE }
        }
    target?.let {
        updateSoftkeys(it)
        it.requestFocus()
    }
}

private fun applyChatTypeProfileLayout(
    chat: ChatModel,
    root: View,
) {
    val tvBioLabel = root.findViewById<TextView>(R.id.tv_profile_bio_label)
    val btnTgCall = root.findViewById<Button>(R.id.btn_profile_tg_call)
    val btnCellCall = root.findViewById<Button>(R.id.btn_profile_cell_call)
    val btnSecretChat = root.findViewById<Button>(R.id.btn_profile_secret_chat)
    val btnEncryptionKey = root.findViewById<Button>(R.id.btn_profile_encryption_key)
    val btnMembers = root.findViewById<Button>(R.id.btn_profile_members)
    val btnForumTopics = root.findViewById<Button>(R.id.btn_profile_forum_topics)
    val btnPrivacyPolicy = root.findViewById<Button>(R.id.btn_profile_privacy_policy)
    val btnBlock = root.findViewById<Button>(R.id.btn_profile_block_user)

    when (chat.chatType) {
        ChatType.DIRECT -> {
            btnTgCall?.visibility = View.VISIBLE
            btnSecretChat?.visibility = if (chat.isSecretChat) View.GONE else View.VISIBLE
            btnEncryptionKey?.visibility = if (chat.isSecretChat && chat.secretChatId != 0) View.VISIBLE else View.GONE
            btnMembers?.visibility = View.GONE
            btnForumTopics?.visibility = View.GONE
            btnPrivacyPolicy?.visibility = View.GONE
            btnBlock?.visibility = View.VISIBLE
            btnBlock?.setText(R.string.layout_view_profile_block_user)
            tvBioLabel?.setText(R.string.layout_view_profile_bio_description)
        }
        ChatType.BOT -> applyBotProfileLayout(chat, root)
        ChatType.GROUP -> {
            btnTgCall?.visibility = View.GONE
            btnCellCall?.visibility = View.GONE
            btnSecretChat?.visibility = View.GONE
            btnEncryptionKey?.visibility = View.GONE
            btnMembers?.visibility = View.VISIBLE
            btnForumTopics?.visibility = View.VISIBLE
            btnPrivacyPolicy?.visibility = View.GONE
            btnBlock?.visibility = View.GONE
            tvBioLabel?.setText(R.string.ui_profilescreenflow_group_info)
        }
        ChatType.CHANNEL -> {
            btnTgCall?.visibility = View.GONE
            btnCellCall?.visibility = View.GONE
            btnSecretChat?.visibility = View.GONE
            btnEncryptionKey?.visibility = View.GONE
            btnMembers?.visibility = View.VISIBLE
            btnForumTopics?.visibility = if (chat.viewAsTopics || chat.hasForumTabs) View.VISIBLE else View.GONE
            btnPrivacyPolicy?.visibility = View.GONE
            btnBlock?.visibility = View.GONE
            tvBioLabel?.setText(R.string.ui_profilescreenflow_channel_info)
        }
    }
}

private fun applyBotProfileLayout(
    chat: ChatModel,
    root: View,
) {
    root.findViewById<View>(R.id.layout_profile_phone_row)?.visibility = View.GONE
    root.findViewById<Button>(R.id.btn_profile_tg_call)?.visibility = View.GONE
    root.findViewById<Button>(R.id.btn_profile_cell_call)?.visibility = View.GONE
    root.findViewById<Button>(R.id.btn_profile_secret_chat)?.visibility = View.GONE
    root.findViewById<Button>(R.id.btn_profile_encryption_key)?.visibility = View.GONE
    root.findViewById<Button>(R.id.btn_profile_members)?.visibility = View.GONE
    root.findViewById<Button>(R.id.btn_profile_forum_topics)?.visibility = View.GONE
    root.findViewById<Button>(R.id.btn_profile_block_user)?.apply {
        visibility = View.VISIBLE
        setText(R.string.ui_profilescreenflow_block_bot)
    }
    root.findViewById<TextView>(R.id.tv_profile_bio_label)?.setText(R.string.ui_profilescreenflow_about_bot)

    val rowBio = root.findViewById<View>(R.id.layout_profile_bio_row)
    val tvBio = root.findViewById<TextView>(R.id.tv_profile_bio)
    val botBio = resolveBotBio(chat, fallbackBio = "")
    if (botBio.isNotEmpty()) {
        rowBio?.visibility = View.VISIBLE
        tvBio?.text = botBio
    } else {
        rowBio?.visibility = View.GONE
    }

    val username = chat.publicUsername.trim().removePrefix("@")
    if (username.isNotEmpty()) {
        root.findViewById<View>(R.id.layout_profile_username_row)?.visibility = View.VISIBLE
        root.findViewById<TextView>(R.id.tv_profile_username)?.text =
            root.context.getString(R.string.ui_profilescreenflow_username_handle, username)
    }

    val policyUrl = BotPrivacyPolicyLabel.normalize(chat.botPrivacyPolicyUrl)
    root.findViewById<Button>(R.id.btn_profile_privacy_policy)?.visibility =
        if (policyUrl.isNotEmpty()) View.VISIBLE else View.GONE
}

private fun resolveBotBio(
    chat: ChatModel,
    fallbackBio: String,
): String = chat.botDescription.trim().ifEmpty { chat.botShortDescription.trim() }.ifEmpty { fallbackBio.trim() }

private fun bindProfileHighlights(
    chat: ChatModel,
    tvHighlights: TextView?,
) {
    val highlights = ChatMetadataPolicy.profileHighlights(chat)
    if (highlights.isEmpty()) {
        tvHighlights?.visibility = View.GONE
        tvHighlights?.text = ""
        tvHighlights?.contentDescription = null
        return
    }
    tvHighlights?.visibility = View.VISIBLE
    tvHighlights?.text = highlights.joinToString(separator = " · ")
    tvHighlights?.contentDescription = highlights.joinToString(separator = ", ")
}

private fun resolveBlockButtonTextRes(
    chatType: ChatType,
    isMainBlocked: Boolean,
): Int =
    when {
        chatType == ChatType.BOT && isMainBlocked -> R.string.ui_profilescreenflow_unblock_bot
        chatType == ChatType.BOT -> R.string.ui_profilescreenflow_block_bot
        isMainBlocked -> R.string.ui_profilescreenflow_unblock_user
        else -> R.string.layout_view_profile_block_user
    }

private fun activateProfileUsername(
    activity: AppCompatActivity,
    telegramManager: TelegramManager,
    displayName: String,
    rawUsername: String,
    actions: ProfileScreenActions,
) {
    if (rawUsername.isEmpty()) return
    val shareUrl = ContactsFilterPolicy.profileQrUrl(rawUsername)
    if (shareUrl == null) {
        copyProfileText(activity, actions.notify, "Username", rawUsername, "Copied $rawUsername to clipboard")
        return
    }
    val options =
        listOf(
            MenuOption(1, activity.getString(R.string.ui_profilescreenflow_show_qr_code)) {
                actions.commitActiveInputEngines()
                ProfileQrDialog(
                    context = activity,
                    telegramManager = telegramManager,
                    targetProfile = ProfileQrDialog.Target(displayName = displayName, shareUrl = shareUrl),
                    onCopyLink = { copiedUrl ->
                        actions.notify("Copied $copiedUrl to clipboard", false)
                    },
                ).show()
            },
            MenuOption(2, activity.getString(R.string.ui_profilescreenflow_copy_share_link)) {
                copyProfileText(activity, actions.notify, "Share Link", shareUrl, "Copied $shareUrl to clipboard")
            },
            MenuOption(3, activity.getString(R.string.ui_profilescreenflow_copy_username)) {
                copyProfileText(activity, actions.notify, "Username", rawUsername, "Copied $rawUsername to clipboard")
            },
        )
    OptionsMenuDialog(
        activity,
        activity.getString(R.string.ui_profilescreenflow_username_actions_title),
        options,
    ).show()
}

private fun activateProfileBio(
    activity: AppCompatActivity,
    bio: String,
    actions: ProfileScreenActions,
) {
    if (bio.isEmpty()) return
    val urls = BioLinkExtractor.extract(bio)
    if (urls.isEmpty()) {
        copyProfileText(activity, actions.notify, "Bio", bio, "Copied bio to clipboard")
        return
    }
    val options = mutableListOf<MenuOption>()
    options.add(
        MenuOption(1, activity.getString(R.string.ui_profilescreenflow_copy_bio)) {
            copyProfileText(activity, actions.notify, "Bio", bio, "Copied bio to clipboard")
        },
    )
    urls.forEachIndexed { index, url ->
        options.add(
            MenuOption(index + 2, activity.getString(R.string.ui_profilescreenflow_open_bio_link, url)) {
                actions.openLink(url)
            },
        )
    }
    OptionsMenuDialog(
        activity,
        activity.getString(R.string.ui_profilescreenflow_bio_actions_title),
        options,
    ).show()
}

private fun copyProfileText(
    activity: AppCompatActivity,
    notify: (String, Boolean) -> Unit,
    clipLabel: String,
    rawText: String?,
    toastMessage: String,
) {
    val text = rawText?.trim().orEmpty()
    if (text.isNotEmpty()) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(clipLabel, text))
        notify(toastMessage, false)
    }
}
