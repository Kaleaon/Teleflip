package com.teleflip.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.BuildConfig
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.browser.LinkRoutingMode
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.control.McpControl
import com.teleflip.app.mcp.control.McpControlState
import com.teleflip.app.model.ChangePhonePolicy
import com.teleflip.app.model.ProfilePhotoPolicy
import com.teleflip.app.model.TranslationLanguagePolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.notifications.TeleFlipNotificationService
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.storage.MediaCacheSizeOptions
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.DownloadManagerPolicy
import com.teleflip.app.telegram.PrivacyRulePolicy
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.accountTtl
import com.teleflip.app.telegram.archiveChatListSettings
import com.teleflip.app.telegram.canArchiveAndMuteNonContacts
import com.teleflip.app.telegram.defaultMessageAutoDeleteTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.net.URI

/** Session/screen state the settings render reads/writes. */
class SettingsRenderStateA(
    val telegramManager: () -> TelegramManager,
    val setCurrentScreen: (Screen) -> Unit,
    val mainContainer: () -> FrameLayout,
    val softkeyManager: () -> SoftkeyManager,
    val swapScreenBinding: (SettingsBinding) -> Unit,
    val settingsCenterLabels: () -> Map<Int, String>,
    val extraReopenSettings: String,
)

/** Constants the settings render reads. */
class SettingsRenderStateB(
    val bytesPerMb: Long,
    val reqPhonePerm: Int,
)

/** Sibling dialog holders the settings render opens. */
class SettingsRenderDialogsA(
    val featureMenus: () -> TelegramFeatureMenus,
    val contactsProfileDialogs: () -> ContactsProfileDialogs,
    val accountSwitchDialogs: () -> AccountSwitchDialogs,
    val chatMuteBlockedUsersDialogs: () -> ChatMuteBlockedUsersDialogs,
    val passcodeLockDialogs: () -> PasscodeLockDialogs,
    val voiceModelSettings: () -> VoiceModelSettings,
    val storageSettingsDialogs: () -> StorageSettingsDialogs,
    val downloadManagerDialogs: () -> DownloadManagerDialogs,
    val sessionBackupDialogs: () -> SessionBackupDialogs,
)

/** Self-update holder the settings render opens. */
class SettingsRenderDialogsB(
    val selfUpdateReportFlow: () -> SelfUpdateReportFlow,
)

/** MainActivity actions the settings render calls. */
class SettingsRenderActionsA(
    val commitActiveInputEngines: () -> Unit,
    val showChatFoldersManagerDialog: ((() -> Unit)?) -> Unit,
    val showActiveSessionsMenu: () -> Unit,
    val showToast: (String, Boolean) -> Unit,
    val showAskQuestionDialog: () -> Unit,
    val showChatListScreen: () -> Unit,
    val showLoginScreen: (AuthState) -> Unit,
    val showLogoutConfirmation: (onAfterLogout: () -> Unit, onCancel: (() -> Unit)?) -> Unit,
    val updateActiveCallOverlay: () -> Unit,
)

/** Focus-chain and diagnostics/test actions the settings render calls. */
class SettingsRenderActionsB(
    val rebuildProfileFocusChain: (List<View>) -> Unit,
    val showMcpTestDialog: () -> Unit = {},
    val ensureMcpControlHostRegistered: () -> Unit = {},
)

/**
 * Settings screen render (account, storage, theme, keypad,
 * credentials, softkeys) verbatim. Extracted from
 * `MainActivity` (CODE-01 slice 68); the delegating stub there
 * keeps the call sites (and the reflection test) unchanged,
 * and live state/actions arrive as providers so constructing
 * this holder forces nothing early.
 */
class SettingsRenderFlow(
    private val activity: AppCompatActivity,
    private val stateA: SettingsRenderStateA,
    private val stateB: SettingsRenderStateB,
    private val dialogsA: SettingsRenderDialogsA,
    private val dialogsB: SettingsRenderDialogsB,
    private val actionsA: SettingsRenderActionsA,
    private val actionsB: SettingsRenderActionsB,
) {
    private data class SettingsStorageSnapshot(
        val storageType: com.teleflip.app.storage.StorageLocationType,
        val sdBlocked: Boolean,
        val autoDownloadSummary: String,
        val keepMedia: com.teleflip.app.storage.KeepMediaDuration,
        val mediaCacheMaxBytes: Long,
        val chatCacheMaxBytes: Long,
        val saveSummary: String,
    )

    private var pendingInitialCategory: SettingsCategory? = null
    private var pendingInitialFocusViewId: Int? = null

    fun renderSettingsScreen(
        initialCategory: SettingsCategory?,
        initialFocusViewId: Int? = null,
    ) {
        pendingInitialCategory = initialCategory
        pendingInitialFocusViewId = initialFocusViewId
        renderSettingsScreen()
    }

    fun renderSettingsScreen() {
        val initialCategory = pendingInitialCategory
        val initialFocusViewId = pendingInitialFocusViewId
        pendingInitialCategory = null
        pendingInitialFocusViewId = null

        val view = LayoutInflater.from(activity).inflate(R.layout.view_settings, stateA.mainContainer(), false)
        val binding = SettingsBinding(view)
        stateA.swapScreenBinding(binding)
        stateA.setCurrentScreen(Screen.SETTINGS)

        val layoutProfileCard = view.findViewById<View>(R.id.layout_settings_profile_card)
        val btnLogout = view.findViewById<Button>(R.id.btn_logout)
        val tvUser = view.findViewById<TextView>(R.id.tv_settings_user)
        val tvStatus = view.findViewById<TextView>(R.id.tv_settings_status)

        var btnProfilePhoto: Button? = null
        var btnChangePhone: Button? = null

        stateA.telegramManager().loadCurrentUser()
        binding.currentUserJob =
            activity.lifecycleScope.launch {
                stateA.telegramManager().currentUser.collectLatest { profile ->
                    if (profile != null) {
                        val name = "${profile.firstName} ${profile.lastName}".trim().ifBlank { "User #${profile.userId}" }
                        val phone = if (profile.phoneNumber.isNotBlank()) " (${profile.phoneNumber})" else ""
                        tvUser?.let { it.text = it.context.getString(R.string.ui_settingsrenderflow_account, name, phone) }
                        val handle = if (profile.username.isNotBlank()) "@${profile.username} • " else ""
                        val bio = profile.bio.ifBlank { activity.getString(R.string.ui_none) }
                        tvStatus?.text = activity.getString(R.string.ui_settings_bio, handle, bio)
                        btnProfilePhoto?.text =
                            ProfilePhotoPolicy.settingsLabel(profile.profilePhotoId)
                        btnChangePhone?.text =
                            ChangePhonePolicy.settingsLabel(profile.phoneNumber)
                    }
                }
            }

        AccessibilitySemantics.applyButtonRole(layoutProfileCard)
        layoutProfileCard?.setOnClickListener { dialogsA.contactsProfileDialogs().showEditProfileMenu() }
        btnLogout?.setOnClickListener {
            actionsA.showLogoutConfirmation(
                { actionsA.showLoginScreen(AuthState.WaitPhoneNumber()) },
                { btnLogout.post { btnLogout.requestFocus() } },
            )
        }

        @SuppressLint("MissingInflatedId")
        val doSave = {
            actionsA.commitActiveInputEngines()
            val devContainer = view.findViewById<View>(SettingsCategory.DEVELOPER_API.containerId)
            val etId = devContainer?.findViewById<LabeledInputView>(R.id.liv_api_id)?.editText
            val etHash = devContainer?.findViewById<LabeledInputView>(R.id.liv_api_hash)?.editText
            val idStr = etId?.text?.toString()?.trim().orEmpty()
            val hashStr = etHash?.text?.toString()?.trim().orEmpty()
            if (idStr.isNotEmpty() && hashStr.isNotEmpty()) {
                stateA.telegramManager().apiId = idStr.toIntOrNull() ?: stateA.telegramManager().apiId
                stateA.telegramManager().apiHash = hashStr
                actionsA.showToast("Saved! Reconnecting...", false)
                stateA.telegramManager().retryConnection()
                actionsA.showChatListScreen()
            } else {
                actionsA.showToast("Saved!", false)
            }
        }

        val exitSettings: () -> Unit = {
            if (stateA.telegramManager().authState.value is AuthState.Ready) {
                actionsA.showChatListScreen()
            } else {
                actionsA.showLoginScreen(stateA.telegramManager().authState.value)
            }
        }

        val bindCategory: (SettingsCategory, View) -> Unit = { category, container ->
            when (category) {
                SettingsCategory.ACCOUNT_PROFILE ->
                    bindAccountCategory(container) { photoBtn, phoneBtn ->
                        btnProfilePhoto = photoBtn
                        btnChangePhone = phoneBtn
                    }
                SettingsCategory.NOTIFICATIONS_CONTACTS -> bindNotificationsCategory(container, binding)
                SettingsCategory.PRIVACY_SECURITY -> bindPrivacyCategory(container, binding)
                SettingsCategory.APPEARANCE_KEYPAD -> bindAppearanceCategory(container, binding)
                SettingsCategory.STORAGE_MEDIA -> bindStorageCategory(container, binding)
                SettingsCategory.BACKUP_SUPPORT -> bindBackupCategory(container, binding)
                SettingsCategory.DEVELOPER_API -> bindDeveloperCategory(container, view, binding, doSave)
            }
        }

        SettingsHubNavigator(
            activity = activity,
            view = view,
            binding = binding,
            stateA = stateA,
            actionsA = actionsA,
            actionsB = actionsB,
            doSave = doSave,
            exitSettings = exitSettings,
            bindCategory = bindCategory,
        ).attach(initialCategory, initialFocusViewId)
    }

    private fun bindAccountCategory(
        container: View,
        onProfileViewsBound: (Button?, Button?) -> Unit,
    ) {
        val btnProfilePhoto = container.findViewById<Button>(R.id.btn_profile_photo)
        val btnMyQrCode = container.findViewById<Button>(R.id.btn_my_qr_code)
        val btnChangePhone = container.findViewById<Button>(R.id.btn_change_phone)
        val btnAccounts = container.findViewById<Button>(R.id.btn_accounts)
        val btnChatFolders = container.findViewById<Button>(R.id.btn_chat_folders)
        val btnStarSubscriptions = container.findViewById<Button>(R.id.btn_star_subscriptions)

        onProfileViewsBound(btnProfilePhoto, btnChangePhone)
        stateA.telegramManager().currentUser.value?.let { profile ->
            btnProfilePhoto?.text = ProfilePhotoPolicy.settingsLabel(profile.profilePhotoId)
            btnChangePhone?.text = ChangePhonePolicy.settingsLabel(profile.phoneNumber)
        }

        btnProfilePhoto?.setOnClickListener { dialogsA.contactsProfileDialogs().showProfilePhotoMenu() }
        btnMyQrCode?.setOnClickListener { dialogsA.contactsProfileDialogs().showProfileQrDialog() }
        btnChangePhone?.setOnClickListener { dialogsA.contactsProfileDialogs().showChangePhoneFlow() }

        // Accounts (parity B12 slice 2): label names the active
        // slot and the count against the 3-account cap; selecting
        // opens the D-pad account list (switch / add account).
        val activeSlot = com.teleflip.app.storage.AccountSlots.activeSlot(activity)
        btnAccounts?.text =
            com.teleflip.app.model.AccountListLabels.settingsLabel(
                activeSlot = activeSlot,
                occupied = com.teleflip.app.storage.AccountSlots.occupiedSlots(activity),
                savedLabel = com.teleflip.app.storage.AccountSlots.label(activity, activeSlot),
            )
        btnAccounts?.setOnClickListener { dialogsA.accountSwitchDialogs().showAccountsDialog() }

        fun updateChatFoldersLabel() {
            val count = stateA.telegramManager().chatFolders.value.size
            btnChatFolders?.text = if (count > 0) "📁 Chat Folders ($count)" else "📁 Chat Folders"
        }
        updateChatFoldersLabel()
        btnChatFolders?.setOnClickListener {
            actionsA.showChatFoldersManagerDialog {
                updateChatFoldersLabel()
            }
        }
        btnStarSubscriptions?.setOnClickListener { dialogsA.featureMenus().starSubscriptions.openSubscriptions() }
    }

    private fun bindNotificationsCategory(
        container: View,
        binding: SettingsBinding,
    ) {
        val btnBgPush = container.findViewById<Button>(R.id.btn_toggle_bg_notifications)
        val btnNotificationScopes = container.findViewById<Button>(R.id.btn_notification_scopes)
        val btnSyncContacts = container.findViewById<Button>(R.id.btn_sync_contacts)
        val btnDeleteSyncedContacts = container.findViewById<Button>(R.id.btn_delete_synced_contacts)

        updateBgPushButton(btnBgPush, stateA.telegramManager().backgroundPushEnabled)
        btnBgPush?.setOnClickListener {
            val newState = !stateA.telegramManager().backgroundPushEnabled
            stateA.telegramManager().backgroundPushEnabled = newState
            updateBgPushButton(btnBgPush, newState)
            TeleFlipNotificationService.startOrStop(activity, newState)
            actionsA.showToast(if (newState) "Closed-flip background notifications enabled" else "Background notifications disabled", false)
        }
        btnNotificationScopes?.setOnClickListener {
            dialogsA.chatMuteBlockedUsersDialogs().showNotificationScopesMenu()
        }

        updateSyncContactsButton(btnSyncContacts, stateA.telegramManager().syncContactsEnabled)
        btnSyncContacts?.setOnClickListener {
            val newState = !stateA.telegramManager().syncContactsEnabled
            stateA.telegramManager().syncContactsEnabled = newState
            updateSyncContactsButton(btnSyncContacts, newState)
            if (newState) {
                val hasPerm =
                    ContextCompat.checkSelfPermission(
                        activity,
                        Manifest.permission.READ_CONTACTS,
                    ) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) {
                    // Joe toggled sync on himself: always import, even
                    // if the phonebook fingerprint is unchanged.
                    stateA.telegramManager().syncContacts(force = true)
                    actionsA.showToast("Contact sync enabled", false)
                } else {
                    ActivityCompat.requestPermissions(
                        activity,
                        arrayOf(Manifest.permission.READ_CONTACTS),
                        stateB.reqPhonePerm,
                    )
                }
            } else {
                actionsA.showToast("Contact sync disabled", false)
            }
        }
        bindDeleteSyncedContactsButton(
            activity = activity,
            btnDeleteSyncedContacts = btnDeleteSyncedContacts,
            btnSyncContacts = btnSyncContacts,
            binding = binding,
            telegramManager = stateA.telegramManager(),
            showToast = actionsA.showToast,
        )
    }

    private fun bindPrivacyCategory(
        container: View,
        binding: SettingsBinding,
    ) {
        val btnTelegramPrivacy = container.findViewById<Button>(R.id.btn_telegram_privacy)
        val btnArchiveMuteNonContacts = container.findViewById<Button>(R.id.btn_archive_mute_non_contacts)
        val btnKeepUnmutedArchived = container.findViewById<Button>(R.id.btn_keep_unmuted_archived)
        val btnKeepFolderChatsArchived = container.findViewById<Button>(R.id.btn_keep_folder_chats_archived)
        val btnDefaultAutoDelete = container.findViewById<Button>(R.id.btn_default_auto_delete)
        val btnAccountTtl = container.findViewById<Button>(R.id.btn_account_ttl)
        val btnTwoStep = container.findViewById<Button>(R.id.btn_two_step)
        val btnActiveSessions = container.findViewById<Button>(R.id.btn_active_sessions)
        val btnConnectedWebsites = container.findViewById<Button>(R.id.btn_connected_websites)
        val btnBlockedUsers = container.findViewById<Button>(R.id.btn_blocked_users)
        val btnPasscodeLock = container.findViewById<Button>(R.id.btn_passcode_lock)
        val btnProxySettings = container.findViewById<Button>(R.id.btn_proxy_settings)

        btnTelegramPrivacy?.setOnClickListener { dialogsA.featureMenus().privacy() }
        bindArchiveSettingsButtons(
            activity = activity,
            stateA = stateA,
            dialogsA = dialogsA,
            buttons =
                ArchiveSettingsButtons(
                    archiveMute = btnArchiveMuteNonContacts,
                    keepUnmuted = btnKeepUnmutedArchived,
                    keepFolderChats = btnKeepFolderChatsArchived,
                ),
            binding = binding,
        )
        bindDefaultAutoDeleteButton(activity, stateA, dialogsA, btnDefaultAutoDelete, binding)
        bindAccountTtlButton(activity, stateA, dialogsA, btnAccountTtl, binding)
        btnTwoStep?.setOnClickListener { dialogsA.featureMenus().twoStep() }
        btnActiveSessions?.setOnClickListener { actionsA.showActiveSessionsMenu() }
        btnConnectedWebsites?.setOnClickListener { dialogsA.contactsProfileDialogs().showConnectedWebsitesMenu() }
        btnBlockedUsers?.setOnClickListener { dialogsA.chatMuteBlockedUsersDialogs().showBlockedUsersDialog() }

        fun updatePasscodeLabel() {
            val isEnabled = PasscodeManager.isEnabled(activity)
            val timeoutLabel = PasscodeManager.getAutoLockLabel(activity)
            btnPasscodeLock?.text = if (isEnabled) "🔒 App Passcode: ON ($timeoutLabel)" else "🔒 App Passcode Lock: OFF"
        }
        updatePasscodeLabel()
        btnPasscodeLock?.setOnClickListener {
            dialogsA.passcodeLockDialogs().showPasscodeSettingsDialog {
                updatePasscodeLabel()
            }
        }

        fun updateProxyLabel() {
            binding.proxyLabelJob?.cancel()
            binding.proxyLabelJob =
                activity.lifecycleScope.launch {
                    val enabledProxy =
                        withContext(Dispatchers.IO) {
                            stateA.telegramManager().getEnabledProxy()
                        }
                    if (binding.isUnbound || activity.isDestroyed) return@launch
                    btnProxySettings?.text =
                        if (enabledProxy != null) {
                            "🌐 Proxy: [${enabledProxy.type.name}] ${enabledProxy.server}:${enabledProxy.port}"
                        } else {
                            "🌐 Proxy Settings: Disabled"
                        }
                }
        }
        updateProxyLabel()
        btnProxySettings?.setOnClickListener {
            com.teleflip.app.ui.ProxySettingsDialog(activity, stateA.telegramManager(), stateA.telegramManager().keypadTimeoutMs) {
                updateProxyLabel()
            }.show()
        }
    }

    private fun bindAppearanceCategory(
        container: View,
        binding: SettingsBinding,
    ) {
        val btnTheme = container.findViewById<Button>(R.id.btn_theme)
        val btnNightMode = container.findViewById<Button>(R.id.btn_night_mode)
        val btnFontSize = container.findViewById<Button>(R.id.btn_font_size)
        val btnReduceMotion = container.findViewById<Button>(R.id.btn_reduce_motion)
        val btnTranslationLanguage = container.findViewById<Button>(R.id.btn_translation_language)
        val btnKeypadTimeout = container.findViewById<Button>(R.id.btn_keypad_timeout)
        val btnUndoTimeout = container.findViewById<Button>(R.id.btn_undo_timeout)
        val btnQuickReaction = container.findViewById<Button>(R.id.btn_quick_reaction)
        val btnLinkRouting = container.findViewById<Button>(R.id.btn_link_routing)
        val btnSingleKeyShortcuts = container.findViewById<Button>(R.id.btn_single_key_shortcuts)
        val btnKeypad = container.findViewById<Button>(R.id.btn_keypad)

        // Theme picker (1.1.0 scope, Joe-reported 1.0.7 bug (f)):
        // cycle button like the other Settings controls — D-pad +
        // soft-key only, no radio list. Stores the next palette and
        // recreates so setTheme() picks it up; onCreate re-opens
        // Settings (EXTRA_REOPEN_SETTINGS) so Joe stays put.
        btnTheme?.text = str(R.string.ui_settingsrenderflow_theme, ThemePalettes.labelFor(ThemeApplier.currentPaletteId(activity)))
        btnTheme?.setOnClickListener {
            val next = ThemePalettes.next(ThemeApplier.currentPaletteId(activity))
            ThemeApplier.storePalette(activity, next.id)
            recreateInAppearanceCategory(R.id.btn_theme)
        }

        // Night mode (parity §3.2): opens a keypad menu with Off, On,
        // System Default, Scheduled, and custom Start/End Hour pickers;
        // stores the mode/schedule and recreates so ThemeApplier resolves
        // the effective palette. The manual palette choice is never
        // rewritten, so Off restores it exactly.
        btnNightMode?.text =
            str(
                R.string.ui_settings_night_mode,
                NightModePolicy.labelFor(
                    id = ThemeApplier.currentNightModeId(activity),
                    startHour = ThemeApplier.currentNightStartHour(activity),
                    endHour = ThemeApplier.currentNightEndHour(activity),
                ),
            )
        btnNightMode?.setOnClickListener {
            showNightModeSettingsDialog(
                activity = activity,
                onApplied = { recreateInAppearanceCategory(R.id.btn_night_mode) },
                onCancel = { btnNightMode.post { btnNightMode.requestFocus() } },
            )
        }

        // Font size (parity B6): cycle button like Theme — stores
        // the next size and recreates so attachBaseContext re-wraps
        // at the new scale; Settings re-opens after the recreate.
        btnFontSize?.text = str(R.string.ui_settings_font_size, FontSizePolicy.labelFor(FontSizeApplier.currentOptionId(activity)))
        btnFontSize?.setOnClickListener {
            val next = FontSizePolicy.next(FontSizeApplier.currentOptionId(activity))
            FontSizeApplier.storeOption(activity, next.id)
            recreateInAppearanceCategory(R.id.btn_font_size)
        }

        bindReduceMotionButton(activity, btnReduceMotion, actionsA.showToast)

        bindTranslationLanguageButton(
            activity = activity,
            btnTranslationLanguage = btnTranslationLanguage,
            telegramManager = stateA.telegramManager(),
            showToast = actionsA.showToast,
        )

        fun updateKeypadTimeoutLabel() {
            btnKeypadTimeout?.let {
                it.text =
                    it.context.getString(
                        R.string.ui_settingsrenderflow_multi_tap_timeout,
                        keypadTimeoutLabel(stateA.telegramManager().keypadTimeoutMs),
                    )
            }
        }
        updateKeypadTimeoutLabel()
        btnKeypadTimeout?.setOnClickListener {
            showKeypadTimeoutDialog(
                activity = activity,
                btnKeypadTimeout = btnKeypadTimeout,
                binding = binding,
                telegramManager = stateA.telegramManager(),
                showToast = actionsA.showToast,
                onChanged = { updateKeypadTimeoutLabel() },
            )
        }
        bindUndoTimeoutButton(
            activity = activity,
            btnUndoTimeout = btnUndoTimeout,
            telegramManager = stateA.telegramManager(),
            showToast = actionsA.showToast,
        )

        bindQuickReactionButton(
            activity = activity,
            btnQuickReaction = btnQuickReaction,
            binding = binding,
            telegramManager = stateA.telegramManager(),
            showToast = actionsA.showToast,
        )
        bindLinkRoutingButton(
            activity = activity,
            button = btnLinkRouting,
            binding = binding,
            showToast = actionsA.showToast,
        )
        bindSingleKeyShortcutsButton(
            button = btnSingleKeyShortcuts,
            telegramManager = stateA.telegramManager(),
            showToast = actionsA.showToast,
        )

        // Keypad reference (standards gap A11Y-02): the README keypad
        // map, reachable from the phone — read-only dialog, D-pad
        // scrolls the text, RSK/Back closes.
        btnKeypad?.setOnClickListener { KeypadReferenceDialog(activity).show() }
    }

    private fun bindStorageCategory(
        container: View,
        binding: SettingsBinding,
    ) {
        val btnStorageLocation = container.findViewById<Button>(R.id.btn_storage_location)
        val btnAutoDownload = container.findViewById<Button>(R.id.btn_auto_download)
        val btnDownloads = container.findViewById<Button>(R.id.btn_downloads)
        val btnKeepMedia = container.findViewById<Button>(R.id.btn_keep_media)
        val btnMediaCacheLimit = container.findViewById<Button>(R.id.btn_media_cache_limit)
        val btnChatCacheSize = container.findViewById<Button>(R.id.btn_chat_cache_size)
        val btnSaveToGallery = container.findViewById<Button>(R.id.btn_save_to_gallery)
        val btnStorageUsage = container.findViewById<Button>(R.id.btn_storage_usage)
        val btnNetworkUsage = container.findViewById<Button>(R.id.btn_network_usage)
        val btnClearCache = container.findViewById<Button>(R.id.btn_clear_cache)
        val btnVoiceModel = container.findViewById<Button>(R.id.btn_voice_model)
        val btnRaiseToListen = container.findViewById<Button>(R.id.btn_raise_to_listen)

        fun updateStorageLabels() {
            binding.storageLabelsJob?.cancel()
            binding.storageLabelsJob =
                activity.lifecycleScope.launch {
                    val snapshot =
                        withContext(Dispatchers.IO) {
                            SettingsStorageSnapshot(
                                storageType = com.teleflip.app.storage.StorageManager.getRequestedStorageType(activity),
                                sdBlocked = com.teleflip.app.storage.StorageManager.isTdMediaStorageBlocked(activity),
                                autoDownloadSummary =
                                    com.teleflip.app.storage.AutoDownloadPolicy.formatSettingsSummary(
                                        com.teleflip.app.storage.StorageManager.getAutoDownloadConfig(activity),
                                    ),
                                keepMedia = com.teleflip.app.storage.StorageManager.getKeepMediaDuration(activity),
                                mediaCacheMaxBytes = com.teleflip.app.storage.StorageManager.getMediaCacheMaxBytes(activity),
                                chatCacheMaxBytes = stateA.telegramManager().getChatCacheMaxBytes(),
                                saveSummary =
                                    com.teleflip.app.storage.AutoSaveGalleryPolicy.formatSettingsSummary(
                                        com.teleflip.app.storage.StorageManager.getAutoSaveGalleryConfig(activity),
                                    ),
                            )
                        }
                    if (binding.isUnbound || activity.isDestroyed) return@launch
                    val storageLabel =
                        if (snapshot.storageType == com.teleflip.app.storage.StorageLocationType.SD_CARD) {
                            if (snapshot.sdBlocked) "MicroSD Card (unavailable; restart)" else "MicroSD Card"
                        } else {
                            "Internal Storage"
                        }
                    btnStorageLocation?.text = str(R.string.ui_settingsrenderflow_storage, storageLabel)
                    btnAutoDownload?.text =
                        if (snapshot.sdBlocked) "📥 Auto-Download: Paused (SD)" else "📥 Auto-Download: ${snapshot.autoDownloadSummary}"
                    btnKeepMedia?.text = str(R.string.ui_settingsrenderflow_keep_media, snapshot.keepMedia.label)
                    btnMediaCacheLimit?.text = str(R.string.ui_settings_media_cache_limit, MediaCacheSizeOptions.labelFor(snapshot.mediaCacheMaxBytes))
                    btnChatCacheSize?.text = str(R.string.ui_settingsrenderflow_chat_cache_size, ChatCacheSizeOptions.labelFor(snapshot.chatCacheMaxBytes))
                    btnSaveToGallery?.text = str(R.string.ui_settings_save_to_downloads, snapshot.saveSummary)
                }
        }
        updateStorageLabels()

        btnStorageLocation?.setOnClickListener { dialogsA.storageSettingsDialogs().showStorageLocationDialog { updateStorageLabels() } }
        btnAutoDownload?.setOnClickListener { dialogsA.storageSettingsDialogs().showAutoDownloadDialog { updateStorageLabels() } }
        // Download manager (parity B8): label carries the live count
        // at render time; the list itself re-reads progress on open.
        val progressValues = stateA.telegramManager().downloadProgress.value.values
        btnDownloads?.text =
            DownloadManagerPolicy.settingsLabel(
                activeCount = progressValues.count { it.isActive },
                failedCount = progressValues.count { it.isFailed },
            )
        btnDownloads?.setOnClickListener { dialogsA.downloadManagerDialogs().showDownloadManager() }
        btnKeepMedia?.setOnClickListener { dialogsA.storageSettingsDialogs().showKeepMediaDialog { updateStorageLabels() } }
        btnMediaCacheLimit?.setOnClickListener { dialogsA.storageSettingsDialogs().showMediaCacheLimitDialog { updateStorageLabels() } }
        btnChatCacheSize?.setOnClickListener { dialogsA.storageSettingsDialogs().showChatCacheSizeDialog { updateStorageLabels() } }
        btnSaveToGallery?.setOnClickListener { dialogsA.storageSettingsDialogs().showSaveToDownloadsDialog { updateStorageLabels() } }
        btnStorageUsage?.setOnClickListener {
            dialogsA.storageSettingsDialogs().showStorageUsageDialog { updateStorageLabels() }
        }
        btnNetworkUsage?.setOnClickListener {
            dialogsA.storageSettingsDialogs().showNetworkUsageDialog()
        }
        btnClearCache?.setOnClickListener {
            stateA.telegramManager().clearMediaCache { _, freed ->
                actionsA.showToast("Cleared media cache (${ChatCacheSizeOptions.formatBytes(freed)} freed)", false)
            }
        }
        // On-device voice model (parity B10 slice 2): label carries
        // the download state; selecting downloads/cancels/manages it.
        val voiceModel = dialogsA.voiceModelSettings()
        btnVoiceModel?.text = voiceModel.settingsLabel()
        if (btnVoiceModel != null) {
            binding.onUnbindVoiceModel = { voiceModel.detachLabelUpdater() }
            voiceModel.refreshModelState { label -> btnVoiceModel.text = label }
        }
        btnVoiceModel?.setOnClickListener {
            voiceModel.onSettingsClick { label -> btnVoiceModel.text = label }
        }
        bindRaiseToListenButton(
            activity = activity,
            button = btnRaiseToListen,
            showToast = actionsA.showToast,
        )
    }

    private fun bindBackupCategory(
        container: View,
        binding: SettingsBinding,
    ) {
        val btnBackupSession = container.findViewById<Button>(R.id.btn_backup_session)
        val btnRestoreSession = container.findViewById<Button>(R.id.btn_restore_session)
        val btnCheckUpdates = container.findViewById<Button>(R.id.btn_check_updates)
        val btnAskQuestion = container.findViewById<Button>(R.id.btn_ask_question)
        val btnTelegramFaq = container.findViewById<Button>(R.id.btn_telegram_faq)
        val btnSendBugReports = container.findViewById<Button>(R.id.btn_send_bug_reports)
        val btnDiagnostics = container.findViewById<Button>(R.id.btn_diagnostics)

        // Session backup / restore (parity A1): copies the signed-in
        // session to the public TeleFlipBackup folder (SD card when
        // selected) so an erase/reinstall can restore it; the confirm
        // dialogs carry the sensitivity warning.
        btnBackupSession?.setOnClickListener { dialogsA.sessionBackupDialogs().showBackupConfirm() }
        btnRestoreSession?.setOnClickListener { dialogsA.sessionBackupDialogs().showRestoreConfirm() }

        // 1.0.7 self-update: manual check from Settings. The label shows
        // the installed version so Joe can see what he is running.
        btnCheckUpdates?.text = activity.getString(R.string.ui_settingsrenderflow_check_for_updates_v, BuildConfig.VERSION_NAME)
        btnCheckUpdates?.setOnClickListener { dialogsB.selfUpdateReportFlow().runManualUpdateCheck() }

        btnAskQuestion?.setOnClickListener { actionsA.showAskQuestionDialog() }
        btnTelegramFaq?.setOnClickListener { com.teleflip.app.ui.TelegramFaqDialog(activity).show() }

        // Bug reports (queue item 6): manual send from Settings — the
        // manual mail-composer fallback. Reports now flush
        // automatically (launch / after capture / on reconnect); this
        // entry stays for when Joe wants to send one by mail instead.
        // The label carries the queued count so Joe can see what is
        // waiting without opening anything.
        fun updateBugReportsLabel() {
            binding.bugReportsJob?.cancel()
            binding.bugReportsJob =
                activity.lifecycleScope.launch {
                    val count =
                        withContext(Dispatchers.IO) {
                            AdbReporter.pendingReportCount()
                        }
                    if (binding.isUnbound || activity.isDestroyed) return@launch
                    btnSendBugReports?.text =
                        if (count > 0) {
                            "📧 Send Bug Reports ($count queued)"
                        } else {
                            "📧 Send Bug Reports"
                        }
                }
        }
        updateBugReportsLabel()
        btnSendBugReports?.setOnClickListener {
            dialogsB.selfUpdateReportFlow().sendOldestQueuedReport { updateBugReportsLabel() }
        }
        btnDiagnostics?.setOnClickListener { DiagnosticsDialog(activity).show() }
    }

    private fun str(
        resId: Int,
        vararg args: Any,
    ): String = activity.getString(resId, *args)

    private fun bindDeveloperCategory(
        container: View,
        rootView: View,
        binding: SettingsBinding,
        doSave: () -> Unit,
    ) {
        val livId: LabeledInputView? = container.findViewById(R.id.liv_api_id)
        val livHash: LabeledInputView? = container.findViewById(R.id.liv_api_hash)
        val etId = livId?.editText
        val etHash = livHash?.editText
        val btnSave = container.findViewById<Button>(R.id.btn_save_config)
        val btnMcpSettings = container.findViewById<Button>(R.id.btn_mcp_settings)
        val btnMcpControl = container.findViewById<Button>(R.id.btn_mcp_control)
        val tvSettingsInputMode = rootView.findViewById<TextView>(R.id.tv_settings_input_mode)

        binding.settingsInputEngines.clear()
        listOfNotNull(livId, livHash).forEach { liv ->
            val field = liv.editText
            val modeIndicator = tvSettingsInputMode ?: liv.modeView
            val engine =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = modeIndicator,
                    timeoutMs = stateA.telegramManager().keypadTimeoutMs,
                    onSymbolRequested = {
                        com.teleflip.app.ui.SymbolsDialog(activity) { sym ->
                            binding.settingsInputEngines[field.id]?.insertSymbol(sym)
                        }.show()
                    },
                )
            if (liv === livId) {
                engine.isModeSwitchingEnabled = false
                engine.setMode(InputMode.NUMERIC)
            } else if (liv === livHash) {
                engine.setMode(InputMode.LOWER)
            }
            binding.settingsInputEngines[field.id] = engine
        }

        etId?.setText(activity.getString(R.string.ui_number_format, stateA.telegramManager().apiId))
        etHash?.setText(stateA.telegramManager().apiHash)
        btnSave?.setOnClickListener { doSave() }

        bindMcpSpeechServerButton(btnMcpSettings, binding)
        bindMcpControlButton(
            activity = activity,
            btnMcpControl = btnMcpControl,
            binding = binding,
            ensureMcpControlHostRegistered = actionsB.ensureMcpControlHostRegistered,
        )
    }

    private fun bindMcpSpeechServerButton(
        btnMcpSettings: Button?,
        binding: SettingsBinding,
    ) {
        fun updateMcpLabel() {
            binding.mcpLabelJob?.cancel()
            binding.mcpLabelJob =
                activity.lifecycleScope.launch {
                    val config =
                        withContext(Dispatchers.IO) {
                            McpStorage.getConfig(activity)
                        }
                    if (binding.isUnbound || activity.isDestroyed) return@launch
                    val normalized = McpConfig.normalizeServerUrl(config.serverUrl)
                    btnMcpSettings?.text =
                        when {
                            normalized == null -> "🎤 Speech Server: Not set up"
                            !config.enabled -> "🎤 Speech Server: Disabled"
                            else -> "🎤 Speech Server: ${URI(normalized).host ?: normalized}"
                        }
                }
        }
        updateMcpLabel()
        btnMcpSettings?.setOnClickListener {
            McpSettingsDialog(
                context = activity,
                timeoutMs = stateA.telegramManager().keypadTimeoutMs,
                onChanged = { updateMcpLabel() },
                onOpenSpeechTest = { actionsB.showMcpTestDialog() },
            ).show()
        }
    }

    private fun recreateInAppearanceCategory(focusedViewId: Int) {
        activity.intent.putExtra(stateA.extraReopenSettings, true)
        activity.intent.putExtra(EXTRA_REOPEN_SETTINGS_CATEGORY, SettingsCategory.APPEARANCE_KEYPAD.name)
        activity.intent.putExtra(EXTRA_REOPEN_SETTINGS_FOCUS_ID, focusedViewId)
        activity.recreate()
    }

    companion object {
        internal const val EXTRA_REOPEN_SETTINGS_CATEGORY: String = "com.teleflip.app.extra.REOPEN_SETTINGS_CATEGORY"
        internal const val EXTRA_REOPEN_SETTINGS_FOCUS_ID: String = "com.teleflip.app.extra.REOPEN_SETTINGS_FOCUS_ID"
    }
}

private const val TIMEOUT_FAST_MS = 300L
private const val TIMEOUT_NORMAL_MS = 500L
private const val TIMEOUT_SLOW_MS = 900L
private val KEYPAD_TIMEOUT_OPTIONS =
    listOf(
        TIMEOUT_FAST_MS to "300 ms (Fast)",
        TIMEOUT_NORMAL_MS to "500 ms (Normal)",
        TIMEOUT_SLOW_MS to "900 ms (Slow)",
    )

private fun keypadTimeoutLabel(timeoutMs: Long): String =
    when (timeoutMs) {
        TIMEOUT_FAST_MS -> "300 ms (Fast)"
        TIMEOUT_SLOW_MS -> "900 ms (Slow)"
        else -> "500 ms (Normal)"
    }

@Suppress("LongParameterList")
private fun showKeypadTimeoutDialog(
    activity: AppCompatActivity,
    btnKeypadTimeout: Button,
    binding: SettingsBinding,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
    onChanged: () -> Unit,
) {
    val rawTimeout = telegramManager.keypadTimeoutMs
    val activeTimeout =
        if (rawTimeout == TIMEOUT_FAST_MS || rawTimeout == TIMEOUT_SLOW_MS) {
            rawTimeout
        } else {
            TIMEOUT_NORMAL_MS
        }
    val menuOptions =
        KEYPAD_TIMEOUT_OPTIONS.mapIndexed { idx, (ms, label) ->
            val check = if (ms == activeTimeout) "✓ " else ""
            MenuOption(idx + 1, UiText.resource(R.string.menu_settings_render_flow_option, check, label)) {
                telegramManager.keypadTimeoutMs = ms
                binding.settingsInputEngines.values.forEach { it.timeoutMs = ms }
                onChanged()
                showToast("Multi-tap timeout set to $label", false)
                btnKeypadTimeout.post { btnKeypadTimeout.requestFocus() }
            }
        }
    OptionsMenuDialog(
        context = activity,
        title = "⏱ Multi-tap Timeout",
        options = menuOptions,
        onCancel = { btnKeypadTimeout.post { btnKeypadTimeout.requestFocus() } },
    ).show()
}

private fun bindMcpControlButton(
    activity: AppCompatActivity,
    btnMcpControl: Button?,
    binding: SettingsBinding,
    ensureMcpControlHostRegistered: () -> Unit,
) {
    fun updateMcpControlLabel() {
        btnMcpControl?.text =
            when {
                !McpControlState.isActive || !McpControl.enabled -> "\uD83D\uDD79 MCP Controls: Off"
                McpControl.peerOnline -> "\uD83D\uDD79 MCP Controls: On, agent connected"
                McpControl.connected -> "\uD83D\uDD79 MCP Controls: On, relay connected"
                else -> "\uD83D\uDD79 MCP Controls: On, connecting"
            }
    }
    updateMcpControlLabel()
    btnMcpControl?.setOnClickListener {
        binding.mcpControlDialog?.let { existing ->
            if (existing.isShowing) existing.dismiss()
        }
        val dialog =
            McpControlDialog(
                context = activity,
                onChanged = { updateMcpControlLabel() },
                onBeforeEnable = ensureMcpControlHostRegistered,
            )
        dialog.setOnDismissListener {
            if (binding.mcpControlDialog == dialog) {
                binding.mcpControlDialog = null
            }
        }
        binding.mcpControlDialog = dialog
        dialog.show()
    }
}

private fun applySettingsSwitch(
    button: Button?,
    enabled: Boolean,
    label: String,
) {
    AccessibilitySemantics.applyToggle(
        view = button,
        checked = enabled,
        role = AccessibilitySemantics.ToggleRole.SWITCH,
        label = label,
    )
}

private fun updateBgPushButton(
    button: Button?,
    enabled: Boolean,
) {
    button?.text =
        if (enabled) {
            "🔔 Closed-Flip Background Push: ON"
        } else {
            "🔕 Closed-Flip Background Push: OFF"
        }
    applySettingsSwitch(button, enabled, "Closed-Flip Background Push")
}

private fun updateSyncContactsButton(
    button: Button?,
    enabled: Boolean,
) {
    button?.text = if (enabled) "👥 Sync Contacts: ON" else "👥 Sync Contacts: OFF"
    applySettingsSwitch(button, enabled, "Sync Contacts")
}

private fun bindLinkRoutingButton(
    activity: AppCompatActivity,
    button: Button?,
    binding: SettingsBinding,
    showToast: (String, Boolean) -> Unit,
) {
    if (button == null) return

    fun render(mode: LinkRoutingMode) {
        button.text = activity.getString(R.string.ui_settings_link_routing_label, mode.label)
    }

    fun restoreFocus() {
        if (!binding.isUnbound && !activity.isDestroyed) {
            button.post { button.requestFocus() }
        }
    }
    val orderedModes =
        listOf(
            LinkRoutingMode.NATIVE_APPS_FIRST,
            LinkRoutingMode.IN_APP_BROWSER,
            LinkRoutingMode.EXTERNAL_BROWSER,
        )
    render(BrowserStorage.getLinkRoutingMode(activity))
    button.setOnClickListener {
        val current = BrowserStorage.getLinkRoutingMode(activity)
        val options =
            orderedModes.mapIndexed { index, mode ->
                val titleRes =
                    if (mode == current) {
                        R.string.ui_settings_link_routing_option_selected
                    } else {
                        R.string.ui_settings_link_routing_option
                    }
                MenuOption(index + 1, activity.getString(titleRes, mode.label)) {
                    BrowserStorage.setLinkRoutingMode(activity, mode)
                    render(mode)
                    showToast(activity.getString(R.string.ui_settings_link_routing_updated, mode.label), false)
                    restoreFocus()
                }
            }
        OptionsMenuDialog(
            activity,
            activity.getString(R.string.ui_settings_link_routing_title),
            options,
            onCancel = { restoreFocus() },
        ).show()
    }
}

private fun bindSingleKeyShortcutsButton(
    button: Button?,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
) {
    fun render(enabled: Boolean) {
        button?.text = KeypadShortcutPolicy.settingsLabel(enabled)
        applySettingsSwitch(button, enabled, KeypadShortcutPolicy.accessibilityLabel())
    }
    render(telegramManager.singleKeyShortcutsEnabled)
    button?.setOnClickListener {
        val newState = !telegramManager.singleKeyShortcutsEnabled
        telegramManager.singleKeyShortcutsEnabled = newState
        render(newState)
        showToast(
            if (newState) "Single-key shortcuts enabled" else "Single-key shortcuts disabled",
            false,
        )
    }
}

private fun bindRaiseToListenButton(
    activity: AppCompatActivity,
    button: Button?,
    showToast: (String, Boolean) -> Unit,
) {
    fun render(enabled: Boolean) {
        button?.text = com.teleflip.app.media.RaiseToListenPolicy.settingsLabel(enabled)
        applySettingsSwitch(button, enabled, com.teleflip.app.media.RaiseToListenPolicy.accessibilityLabel())
    }
    render(com.teleflip.app.media.RaiseToListenPolicy.isEnabled(activity))
    button?.setOnClickListener {
        val newState = !com.teleflip.app.media.RaiseToListenPolicy.isEnabled(activity)
        com.teleflip.app.media.RaiseToListenPolicy.setEnabled(activity, newState)
        render(newState)
        val msgRes =
            if (newState) {
                R.string.voice_raise_to_listen_enabled_toast
            } else {
                R.string.voice_raise_to_listen_disabled_toast
            }
        showToast(activity.getString(msgRes), false)
    }
}

private fun bindReduceMotionButton(
    activity: AppCompatActivity,
    btnReduceMotion: Button?,
    showToast: (String, Boolean) -> Unit,
) {
    updateReduceMotionButton(
        btnReduceMotion,
        com.teleflip.app.media.AnimationMotionPolicy.isReduceMotionEnabled(activity),
    )
    btnReduceMotion?.setOnClickListener {
        val newState = !com.teleflip.app.media.AnimationMotionPolicy.isReduceMotionEnabled(activity)
        com.teleflip.app.media.AnimationMotionPolicy.setReduceMotionEnabled(activity, newState)
        updateReduceMotionButton(btnReduceMotion, newState)
        showToast(
            if (newState) "Reduce Motion enabled" else "Reduce Motion disabled",
            false,
        )
    }
}

private fun updateReduceMotionButton(
    button: Button?,
    enabled: Boolean,
) {
    button?.text = if (enabled) "🎞️ Reduce Motion: ON" else "🎞️ Reduce Motion: OFF"
    applySettingsSwitch(button, enabled, "Reduce Motion")
}

private fun bindDeleteSyncedContactsButton(
    activity: AppCompatActivity,
    btnDeleteSyncedContacts: Button?,
    btnSyncContacts: Button?,
    binding: SettingsBinding,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
) {
    if (btnDeleteSyncedContacts == null) return
    val restoreFocus: () -> Unit = {
        if (!binding.isUnbound && !activity.isDestroyed) {
            btnDeleteSyncedContacts.post { btnDeleteSyncedContacts.requestFocus() }
        }
    }
    btnDeleteSyncedContacts.setOnClickListener {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Delete Synced Contacts?",
                message =
                    "Delete all synced contacts from Telegram servers and turn off Sync Contacts? " +
                        "Local phone contacts will not be affected.",
                positive =
                    PromptAction("Delete") {
                        telegramManager.clearImportedContacts { success, err ->
                            if (success) {
                                telegramManager.syncContactsEnabled = false
                                if (!binding.isUnbound && !activity.isDestroyed) {
                                    updateSyncContactsButton(btnSyncContacts, false)
                                }
                                showToast("Synced contacts deleted", false)
                            } else {
                                val detail = err?.takeIf { it.isNotBlank() } ?: "Unknown error"
                                showToast("Error deleting synced contacts: $detail. Reconnect and try again.", true)
                            }
                            restoreFocus()
                        }
                    },
                negative = PromptAction("Cancel"),
                destructive = true,
                onCancel = restoreFocus,
            ),
        ).show()
    }
}

private fun bindDefaultAutoDeleteButton(
    activity: AppCompatActivity,
    stateA: SettingsRenderStateA,
    dialogsA: SettingsRenderDialogsA,
    btnDefaultAutoDelete: Button?,
    binding: SettingsBinding,
) {
    if (btnDefaultAutoDelete == null) return
    var currentSeconds: Int? = null
    stateA.telegramManager().features.defaultMessageAutoDeleteTime { result ->
        result.onSuccess { timer ->
            activity.runOnUiThread {
                if (binding.isUnbound || activity.isDestroyed) return@runOnUiThread
                currentSeconds = timer.time
                btnDefaultAutoDelete.text =
                    btnDefaultAutoDelete.context.getString(
                        R.string.ui_settingsrenderflow_default_auto_delete,
                        PrivacyRulePolicy.formatDefaultAutoDelete(timer.time),
                    )
            }
        }
    }
    btnDefaultAutoDelete.setOnClickListener {
        dialogsA.featureMenus().privacyMenus.openDefaultAutoDeleteTimer(
            cachedSeconds = currentSeconds,
            onUpdated = { updatedSeconds ->
                currentSeconds = updatedSeconds
                if (!binding.isUnbound && !activity.isDestroyed) {
                    btnDefaultAutoDelete.text =
                        btnDefaultAutoDelete.context.getString(
                            R.string.ui_settingsrenderflow_default_auto_delete,
                            PrivacyRulePolicy.formatDefaultAutoDelete(updatedSeconds),
                        )
                    btnDefaultAutoDelete.post { btnDefaultAutoDelete.requestFocus() }
                }
            },
            onCancel = {
                if (!binding.isUnbound && !activity.isDestroyed) {
                    btnDefaultAutoDelete.post { btnDefaultAutoDelete.requestFocus() }
                }
            },
        )
    }
}

private fun bindAccountTtlButton(
    activity: AppCompatActivity,
    stateA: SettingsRenderStateA,
    dialogsA: SettingsRenderDialogsA,
    btnAccountTtl: Button?,
    binding: SettingsBinding,
) {
    if (btnAccountTtl == null) return
    var currentTtlDays: Int? = null
    stateA.telegramManager().features.accountTtl { result ->
        result.onSuccess { ttl ->
            activity.runOnUiThread {
                if (binding.isUnbound || activity.isDestroyed) return@runOnUiThread
                currentTtlDays = ttl.days
                btnAccountTtl.text = btnAccountTtl.context.getString(R.string.ui_settingsrenderflow_account_auto_delete, PrivacyRulePolicy.formatTtl(ttl.days))
            }
        }
    }
    btnAccountTtl.setOnClickListener {
        dialogsA.featureMenus().privacyMenus.openAccountTtl(
            cachedDays = currentTtlDays,
            onUpdated = { updatedDays ->
                currentTtlDays = updatedDays
                if (!binding.isUnbound && !activity.isDestroyed) {
                    btnAccountTtl.text =
                        btnAccountTtl.context.getString(
                            R.string.ui_settingsrenderflow_account_auto_delete,
                            PrivacyRulePolicy.formatTtl(updatedDays),
                        )
                    btnAccountTtl.post { btnAccountTtl.requestFocus() }
                }
            },
            onCancel = {
                if (!binding.isUnbound && !activity.isDestroyed) {
                    btnAccountTtl.post { btnAccountTtl.requestFocus() }
                }
            },
        )
    }
}

private val UNDO_TIMEOUT_OPTIONS =
    listOf(
        5 to "5s (Default)",
        15 to "15s",
        30 to "30s",
        60 to "60s",
        0 to "Manual (Off)",
    )

private fun undoTimeoutLabel(seconds: Int): String = UNDO_TIMEOUT_OPTIONS.firstOrNull { it.first == seconds }?.second ?: "5s (Default)"

private fun bindUndoTimeoutButton(
    activity: AppCompatActivity,
    btnUndoTimeout: Button?,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
) {
    if (btnUndoTimeout == null) return

    fun updateLabel() {
        btnUndoTimeout.text =
            btnUndoTimeout.context.getString(
                R.string.ui_settingsrenderflow_undo_timeout,
                undoTimeoutLabel(telegramManager.undoTimeoutSeconds),
            )
    }
    updateLabel()
    btnUndoTimeout.setOnClickListener {
        showUndoTimeoutDialog(activity, btnUndoTimeout, telegramManager, showToast) {
            updateLabel()
        }
    }
}

private fun showUndoTimeoutDialog(
    activity: AppCompatActivity,
    btnUndoTimeout: Button,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
    onChanged: () -> Unit,
) {
    val activeSeconds = telegramManager.undoTimeoutSeconds
    val menuOptions =
        UNDO_TIMEOUT_OPTIONS.mapIndexed { idx, (seconds, label) ->
            val check = if (seconds == activeSeconds) "✓ " else ""
            MenuOption(idx + 1, UiText.resource(R.string.menu_settings_render_flow_option_2, check, label)) {
                telegramManager.undoTimeoutSeconds = seconds
                onChanged()
                showToast("Undo timeout set to $label", false)
                btnUndoTimeout.post { btnUndoTimeout.requestFocus() }
            }
        }
    OptionsMenuDialog(
        context = activity,
        title = "↩ Undo Timeout",
        options = menuOptions,
        onCancel = { btnUndoTimeout.post { btnUndoTimeout.requestFocus() } },
    ).show()
}

private fun bindTranslationLanguageButton(
    activity: AppCompatActivity,
    btnTranslationLanguage: Button?,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
) {
    if (btnTranslationLanguage == null) return

    fun updateLabel() {
        btnTranslationLanguage.text =
            TranslationLanguagePolicy.settingsButtonLabel(
                telegramManager.translationTargetLanguage,
            )
    }
    updateLabel()
    btnTranslationLanguage.setOnClickListener {
        showTranslationLanguageDialog(activity, btnTranslationLanguage, telegramManager, showToast) {
            updateLabel()
        }
    }
}

private fun showTranslationLanguageDialog(
    activity: AppCompatActivity,
    btnTranslationLanguage: Button,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
    onChanged: () -> Unit,
) {
    val activeCode = telegramManager.translationTargetLanguage
    val options = mutableListOf<MenuOption>()
    TranslationLanguagePolicy.COMMON_LANGUAGES.forEachIndexed { idx, lang ->
        val check = if (lang.code.equals(activeCode, ignoreCase = true)) "✓ " else ""
        options.add(
            MenuOption(
                idx + 1,
                UiText.resource(
                    R.string.menu_settings_render_flow_option_3,
                    check,
                    lang.displayName,
                    TranslationLanguagePolicy.badgeCode(lang.code),
                ),
            ) {
                telegramManager.translationTargetLanguage = lang.code
                onChanged()
                showToast("Translation language set to ${TranslationLanguagePolicy.displayLabel(lang.code)}", false)
                btnTranslationLanguage.post { btnTranslationLanguage.requestFocus() }
            },
        )
    }
    options.add(
        MenuOption(options.size + 1, UiText.resource(R.string.menu_settings_render_flow_custom_language_code)) {
            KeypadTextDialog(
                context = activity,
                title = "Target language code (en, es, fr…)",
                initial = activeCode,
                timeoutMs = telegramManager.keypadTimeoutMs,
            ) { raw ->
                val trimmed = raw.trim()
                if (!TranslationLanguagePolicy.isValidCode(trimmed)) {
                    showToast("Use a language code such as en, es or fr", true)
                } else {
                    telegramManager.translationTargetLanguage = trimmed
                    onChanged()
                    showToast("Translation language set to ${TranslationLanguagePolicy.displayLabel(trimmed)}", false)
                }
                btnTranslationLanguage.post { btnTranslationLanguage.requestFocus() }
            }.show()
        },
    )
    OptionsMenuDialog(
        context = activity,
        title = "🌐 Translation Language",
        options = options,
        onCancel = { btnTranslationLanguage.post { btnTranslationLanguage.requestFocus() } },
    ).show()
}

private fun bindQuickReactionButton(
    activity: AppCompatActivity,
    btnQuickReaction: Button?,
    binding: SettingsBinding,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
) {
    if (btnQuickReaction == null) return

    fun updateLabel(emoji: String) {
        val displayEmoji = emoji.ifBlank { com.teleflip.app.telegram.ReactionMapper.DEFAULT_REACTION_EMOJI }
        btnQuickReaction.text = btnQuickReaction.context.getString(R.string.ui_settingsrenderflow_quick_reaction, displayEmoji)
    }
    updateLabel(telegramManager.defaultReactionEmoji.value)
    binding.defaultReactionJob?.cancel()
    binding.defaultReactionJob =
        activity.lifecycleScope.launch {
            telegramManager.defaultReactionEmoji.collectLatest { emoji ->
                if (!binding.isUnbound && !activity.isDestroyed) {
                    updateLabel(emoji)
                }
            }
        }
    btnQuickReaction.setOnClickListener {
        showQuickReactionDialog(activity, btnQuickReaction, telegramManager, showToast) { emoji ->
            updateLabel(emoji)
        }
    }
}

private fun showQuickReactionDialog(
    activity: AppCompatActivity,
    btnQuickReaction: Button,
    telegramManager: TelegramManager,
    showToast: (String, Boolean) -> Unit,
    onChanged: (String) -> Unit,
) {
    val activeEmoji =
        telegramManager.defaultReactionEmoji.value.ifBlank {
            com.teleflip.app.telegram.ReactionMapper.DEFAULT_REACTION_EMOJI
        }
    val menuOptions =
        com.teleflip.app.telegram.ReactionMapper.DEFAULT_REACTION_CHOICES.mapIndexed { idx, (emoji, label) ->
            val check = if (emoji == activeEmoji) "✓ " else ""
            MenuOption(idx + 1, UiText.resource(R.string.menu_settings_render_flow_option_4, check, label)) {
                telegramManager.setDefaultReactionType(emoji) { ok, err ->
                    onChanged(telegramManager.defaultReactionEmoji.value)
                    if (ok) {
                        showToast("Quick reaction set to $emoji", false)
                    } else if (!err.isNullOrBlank()) {
                        showToast(err, true)
                    }
                }
                onChanged(telegramManager.defaultReactionEmoji.value)
                btnQuickReaction.post { btnQuickReaction.requestFocus() }
            }
        }
    OptionsMenuDialog(
        context = activity,
        title = "⚡ Quick Reaction",
        options = menuOptions,
        onCancel = { btnQuickReaction.post { btnQuickReaction.requestFocus() } },
    ).show()
}

private data class ArchiveSettingsButtons(
    val archiveMute: Button?,
    val keepUnmuted: Button?,
    val keepFolderChats: Button?,
)

private fun renderArchiveButtonLabels(
    activity: AppCompatActivity,
    binding: SettingsBinding,
    buttons: ArchiveSettingsButtons,
    settings: TdApi.ArchiveChatListSettings?,
    isAvailable: Boolean?,
) {
    if (binding.isUnbound || activity.isDestroyed) return
    if (isAvailable == false) {
        buttons.archiveMute?.text =
            activity.getString(
                R.string.ui_settingsrenderflow_archive_mute,
                PrivacyRulePolicy.formatArchiveMuteNonContactsLabel(enabled = null, available = false),
            )
    } else if (isAvailable == true && settings != null) {
        buttons.archiveMute?.text =
            activity.getString(
                R.string.ui_settingsrenderflow_archive_mute,
                PrivacyRulePolicy.formatArchiveMuteNonContactsLabel(
                    enabled = settings.archiveAndMuteNewChatsFromUnknownUsers,
                    available = true,
                ),
            )
    }
    if (settings != null) {
        buttons.keepUnmuted?.text =
            activity.getString(
                R.string.ui_settingsrenderflow_keep_unmuted,
                PrivacyRulePolicy.formatKeepUnmutedArchivedLabel(settings.keepUnmutedChatsArchived),
            )
        buttons.keepFolderChats?.text =
            activity.getString(
                R.string.ui_settingsrenderflow_keep_folder_chats,
                PrivacyRulePolicy.formatKeepFolderChatsArchivedLabel(settings.keepChatsFromFoldersArchived),
            )
    }
}

private fun restoreArchiveButtonFocus(
    activity: AppCompatActivity,
    binding: SettingsBinding,
    button: Button,
) {
    if (!binding.isUnbound && !activity.isDestroyed) {
        button.post { button.requestFocus() }
    }
}

private fun bindArchiveSettingsButtons(
    activity: AppCompatActivity,
    stateA: SettingsRenderStateA,
    dialogsA: SettingsRenderDialogsA,
    buttons: ArchiveSettingsButtons,
    binding: SettingsBinding,
) {
    if (buttons.archiveMute == null && buttons.keepUnmuted == null && buttons.keepFolderChats == null) return
    var currentSettings: TdApi.ArchiveChatListSettings? = null
    var isAvailable: Boolean? = null
    var hasUserUpdated = false

    fun renderLabels() {
        renderArchiveButtonLabels(activity, binding, buttons, currentSettings, isAvailable)
    }

    val features = stateA.telegramManager().features
    features.archiveChatListSettings { settingsResult ->
        activity.runOnUiThread {
            if (binding.isUnbound || activity.isDestroyed) return@runOnUiThread
            settingsResult.onSuccess { settings ->
                if (!hasUserUpdated) {
                    currentSettings = settings
                    renderLabels()
                }
            }
        }
    }
    features.canArchiveAndMuteNonContacts { canResult ->
        activity.runOnUiThread {
            if (binding.isUnbound || activity.isDestroyed) return@runOnUiThread
            canResult.onSuccess { available ->
                isAvailable = available
                renderLabels()
            }
        }
    }

    buttons.archiveMute?.setOnClickListener {
        dialogsA.featureMenus().privacyMenus.toggleArchiveAndMuteNonContacts(
            cachedSettings = currentSettings,
            available = isAvailable,
            onUpdated = { updated ->
                currentSettings = updated
                isAvailable = true
                hasUserUpdated = true
                renderLabels()
            },
            onUnavailable = {
                isAvailable = false
                renderLabels()
            },
            onDone = { restoreArchiveButtonFocus(activity, binding, buttons.archiveMute) },
        )
    }
    buttons.keepUnmuted?.setOnClickListener {
        dialogsA.featureMenus().privacyMenus.toggleKeepUnmutedChatsArchived(
            cachedSettings = currentSettings,
            onUpdated = { updated ->
                currentSettings = updated
                hasUserUpdated = true
                renderLabels()
            },
            onDone = { restoreArchiveButtonFocus(activity, binding, buttons.keepUnmuted) },
        )
    }
    buttons.keepFolderChats?.setOnClickListener {
        dialogsA.featureMenus().privacyMenus.toggleKeepChatsFromFoldersArchived(
            cachedSettings = currentSettings,
            onUpdated = { updated ->
                currentSettings = updated
                hasUserUpdated = true
                renderLabels()
            },
            onDone = { restoreArchiveButtonFocus(activity, binding, buttons.keepFolderChats) },
        )
    }
}
