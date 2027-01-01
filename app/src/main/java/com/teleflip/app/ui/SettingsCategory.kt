package com.teleflip.app.ui

import android.view.View
import android.view.ViewStub
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics

/**
 * Top-level Settings Hub categories. Each category maps a keypad
 * shortcut (1-7) to its hub row, lazy `ViewStub`, and inflated subview
 * container in `view_settings.xml`.
 */
enum class SettingsCategory(
    val keyIndex: Int,
    val title: String,
    val hubRowId: Int,
    val stubId: Int,
    val containerId: Int,
    val supportsNumberShortcuts: Boolean = true,
) {
    ACCOUNT_PROFILE(
        keyIndex = 1,
        title = "Account & Profile",
        hubRowId = R.id.row_settings_cat_account,
        stubId = R.id.stub_settings_cat_account,
        containerId = R.id.layout_settings_cat_account,
    ),
    NOTIFICATIONS_CONTACTS(
        keyIndex = 2,
        title = "Notifications & Contacts",
        hubRowId = R.id.row_settings_cat_notifications,
        stubId = R.id.stub_settings_cat_notifications,
        containerId = R.id.layout_settings_cat_notifications,
    ),
    PRIVACY_SECURITY(
        keyIndex = 3,
        title = "Privacy & Security",
        hubRowId = R.id.row_settings_cat_privacy,
        stubId = R.id.stub_settings_cat_privacy,
        containerId = R.id.layout_settings_cat_privacy,
    ),
    APPEARANCE_KEYPAD(
        keyIndex = 4,
        title = "Appearance & Keypad",
        hubRowId = R.id.row_settings_cat_appearance,
        stubId = R.id.stub_settings_cat_appearance,
        containerId = R.id.layout_settings_cat_appearance,
    ),
    STORAGE_MEDIA(
        keyIndex = 5,
        title = "Storage & Media",
        hubRowId = R.id.row_settings_cat_storage,
        stubId = R.id.stub_settings_cat_storage,
        containerId = R.id.layout_settings_cat_storage,
    ),
    BACKUP_SUPPORT(
        keyIndex = 6,
        title = "Backup & Support",
        hubRowId = R.id.row_settings_cat_backup,
        stubId = R.id.stub_settings_cat_backup,
        containerId = R.id.layout_settings_cat_backup,
    ),
    DEVELOPER_API(
        keyIndex = 7,
        title = "Developer & API",
        hubRowId = R.id.row_settings_cat_developer,
        stubId = R.id.stub_settings_cat_developer,
        containerId = R.id.layout_settings_cat_developer,
        supportsNumberShortcuts = false,
    ),
    ;

    companion object {
        fun fromKeyIndex(index: Int): SettingsCategory? = values().firstOrNull { it.keyIndex == index }

        fun fromNameOrNull(name: String?): SettingsCategory? = name?.let { target -> values().firstOrNull { it.name == target } }
    }
}

/**
 * Manages two-level Settings Hub and category subview lazy inflation,
 * visibility, focus chains, softkeys (isolating LSK Save to Developer
 * & API), and 1-9 keypad shortcut dispatch inside `Screen.SETTINGS`.
 */
internal class SettingsHubNavigator(
    private val activity: AppCompatActivity,
    private val view: View,
    private val binding: SettingsBinding,
    private val stateA: SettingsRenderStateA,
    private val actionsA: SettingsRenderActionsA,
    private val actionsB: SettingsRenderActionsB,
    private val doSave: () -> Unit,
    private val exitSettings: () -> Unit,
    private val bindCategory: (SettingsCategory, View) -> Unit,
) {
    private val scrollSettings: ScrollView? = view.findViewById(R.id.scroll_settings)
    private val tvTitle: TextView? = view.findViewById(R.id.tv_settings_title)
    private val tvHint: TextView? = view.findViewById(R.id.tv_settings_hint)
    private val tvInputMode: TextView? = view.findViewById(R.id.tv_settings_input_mode)
    private val layoutHub: View? = view.findViewById(R.id.layout_settings_hub)
    private var livId: LabeledInputView? = null
    private var etId: View? = null
    private var etHash: View? = null
    private val inflatedContainers: MutableMap<SettingsCategory, View> = mutableMapOf()
    private val controlsByCategory: MutableMap<SettingsCategory?, List<View>> =
        mutableMapOf(null to buildHubControlList())

    fun attach(
        initialCategory: SettingsCategory?,
        initialFocusViewId: Int?,
    ) {
        attachFocusListeners(controlsByCategory[null].orEmpty())
        SettingsCategory.values().forEach { category ->
            view.findViewById<View>(category.hubRowId)?.let { row ->
                AccessibilitySemantics.applyButtonRole(row)
                row.setOnClickListener {
                    showCategory(category, null)
                }
            }
        }
        binding.settingsSoftkeyUpdater = ::updateSoftkeysForView
        binding.navigateSettingsBack = ::handleBack
        binding.handleSettingsKeypadShortcut = ::handleKeypadShortcut

        actionsA.updateActiveCallOverlay()
        showCategory(initialCategory, initialFocusViewId)
    }

    private fun attachFocusListeners(controls: List<View>) {
        controls.distinct().forEach { control ->
            val previousListener = control.onFocusChangeListener
            control.setOnFocusChangeListener { v, hasFocus ->
                previousListener?.onFocusChange(v, hasFocus)
                if (hasFocus) {
                    updateSoftkeysForView(v)
                }
            }
        }
    }

    private fun ensureCategoryInflated(category: SettingsCategory): View? {
        inflatedContainers[category]?.let { return it }
        val stub = view.findViewById<ViewStub>(category.stubId)
        val container = stub?.inflate() ?: view.findViewById(category.containerId) ?: return null
        inflatedContainers[category] = container
        bindCategory(category, container)
        if (category == SettingsCategory.DEVELOPER_API) {
            livId = container.findViewById(R.id.liv_api_id)
            etId = livId?.editText
            etHash = container.findViewById<LabeledInputView>(R.id.liv_api_hash)?.editText
        }
        val controls = buildCategoryControlList(category, container)
        controlsByCategory[category] = controls
        attachFocusListeners(controls)
        return container
    }

    private fun handleBack(): Boolean {
        val active = binding.activeSettingsCategory ?: return false
        showCategory(null, active.hubRowId)
        return true
    }

    private fun onRightSoftkey() {
        if (!handleBack()) {
            exitSettings()
        }
    }

    private fun updateSoftkeysForView(focusedView: View?) {
        val inDeveloperApi = binding.activeSettingsCategory == SettingsCategory.DEVELOPER_API
        val isCredentialInput =
            inDeveloperApi &&
                (focusedView == null || (etId != null && focusedView == etId) || (etHash != null && focusedView == etHash))
        val centerLabel =
            if (isCredentialInput) {
                "Save"
            } else {
                stateA.settingsCenterLabels()[focusedView?.id] ?: "Select"
            }
        val onCenterAction: () -> Unit =
            if (isCredentialInput) {
                { doSave() }
            } else {
                { focusedView?.performClick() }
            }
        val onLeftAction: () -> Unit =
            if (inDeveloperApi) {
                doSave
            } else {
                { KeypadReferenceDialog(activity).show() }
            }
        stateA.softkeyManager().update(
            left = if (inDeveloperApi) "Save" else "Help",
            center = centerLabel,
            right = "Back",
            onLeft = onLeftAction,
            onCenter = onCenterAction,
            onRight = ::onRightSoftkey,
        )
        actionsA.updateActiveCallOverlay()
    }

    private fun showCategory(
        category: SettingsCategory?,
        focusViewId: Int?,
    ) {
        binding.activeSettingsCategory = category
        layoutHub?.visibility = if (category == null) View.VISIBLE else View.GONE
        if (category != null) {
            ensureCategoryInflated(category)
        }
        inflatedContainers.forEach { (cat, container) ->
            container.visibility = if (cat == category) View.VISIBLE else View.GONE
        }
        val visibleControls = controlsByCategory[category].orEmpty()
        updateHeader(category, visibleControls.size)
        binding.settingsFocusControls = visibleControls
        actionsB.rebuildProfileFocusChain(visibleControls)
        scrollSettings?.scrollTo(0, 0)

        val focusTarget = resolveCategoryFocusTarget(category, focusViewId, visibleControls)
        updateSoftkeysForView(if (livId != null && focusTarget == livId) etId else focusTarget)
        if (focusTarget?.requestFocus() != true) {
            visibleControls.firstOrNull()?.requestFocus() ?: view.requestFocus()
        }
        actionsA.updateActiveCallOverlay()
    }

    private fun updateHeader(
        category: SettingsCategory?,
        visibleCount: Int,
    ) {
        tvTitle?.text = category?.title ?: "Settings"
        val isDeveloper = category == SettingsCategory.DEVELOPER_API
        tvInputMode?.visibility = View.GONE
        tvHint?.visibility = if (isDeveloper) View.GONE else View.VISIBLE
        tvHint?.text =
            if (category == null) {
                "Keys 1-7"
            } else {
                "Keys 1-${visibleCount.coerceAtMost(MAX_KEYPAD_SHORTCUT)}"
            }
    }

    private fun resolveCategoryFocusTarget(
        category: SettingsCategory?,
        focusViewId: Int?,
        visibleControls: List<View>,
    ): View? {
        if (focusViewId != null) {
            val requested = view.findViewById<View>(focusViewId)
            if (requested != null && requested.visibility == View.VISIBLE) {
                return requested
            }
        }
        return when (category) {
            null -> view.findViewById<View>(R.id.row_settings_cat_account) ?: visibleControls.firstOrNull()
            SettingsCategory.DEVELOPER_API -> livId ?: visibleControls.firstOrNull()
            else -> visibleControls.firstOrNull()
        }
    }

    private fun handleKeypadShortcut(digit: Int): Boolean {
        val activeCategory = binding.activeSettingsCategory
        if (activeCategory == null) {
            val target = SettingsCategory.fromKeyIndex(digit) ?: return false
            showCategory(target, null)
            return true
        }
        if (!activeCategory.supportsNumberShortcuts) return false
        val targetControl = binding.settingsFocusControls.getOrNull(digit - 1) ?: return false
        targetControl.requestFocus()
        targetControl.performClick()
        return true
    }

    private fun buildHubControlList(): List<View> =
        viewsByIds(
            view,
            R.id.layout_settings_profile_card,
            R.id.row_settings_cat_account,
            R.id.row_settings_cat_notifications,
            R.id.row_settings_cat_privacy,
            R.id.row_settings_cat_appearance,
            R.id.row_settings_cat_storage,
            R.id.row_settings_cat_backup,
            R.id.row_settings_cat_developer,
            R.id.btn_logout,
        )

    private fun buildCategoryControlList(
        category: SettingsCategory,
        container: View,
    ): List<View> =
        when (category) {
            SettingsCategory.ACCOUNT_PROFILE ->
                viewsByIds(
                    container,
                    R.id.btn_profile_photo,
                    R.id.btn_my_qr_code,
                    R.id.btn_change_phone,
                    R.id.btn_accounts,
                    R.id.btn_chat_folders,
                    R.id.btn_star_subscriptions,
                )
            SettingsCategory.NOTIFICATIONS_CONTACTS ->
                viewsByIds(
                    container,
                    R.id.btn_toggle_bg_notifications,
                    R.id.btn_notification_scopes,
                    R.id.btn_sync_contacts,
                    R.id.btn_delete_synced_contacts,
                )
            SettingsCategory.PRIVACY_SECURITY ->
                viewsByIds(
                    container,
                    R.id.btn_telegram_privacy,
                    R.id.btn_archive_mute_non_contacts,
                    R.id.btn_keep_unmuted_archived,
                    R.id.btn_keep_folder_chats_archived,
                    R.id.btn_default_auto_delete,
                    R.id.btn_account_ttl,
                    R.id.btn_two_step,
                    R.id.btn_active_sessions,
                    R.id.btn_connected_websites,
                    R.id.btn_blocked_users,
                    R.id.btn_passcode_lock,
                    R.id.btn_proxy_settings,
                )
            SettingsCategory.APPEARANCE_KEYPAD ->
                viewsByIds(
                    container,
                    R.id.btn_theme,
                    R.id.btn_night_mode,
                    R.id.btn_font_size,
                    R.id.btn_reduce_motion,
                    R.id.btn_translation_language,
                    R.id.btn_keypad_timeout,
                    R.id.btn_undo_timeout,
                    R.id.btn_quick_reaction,
                    R.id.btn_link_routing,
                    R.id.btn_single_key_shortcuts,
                    R.id.btn_keypad,
                )
            SettingsCategory.STORAGE_MEDIA ->
                viewsByIds(
                    container,
                    R.id.btn_storage_location,
                    R.id.btn_auto_download,
                    R.id.btn_downloads,
                    R.id.btn_keep_media,
                    R.id.btn_media_cache_limit,
                    R.id.btn_chat_cache_size,
                    R.id.btn_save_to_gallery,
                    R.id.btn_storage_usage,
                    R.id.btn_network_usage,
                    R.id.btn_clear_cache,
                    R.id.btn_voice_model,
                    R.id.btn_raise_to_listen,
                )
            SettingsCategory.BACKUP_SUPPORT ->
                viewsByIds(
                    container,
                    R.id.btn_backup_session,
                    R.id.btn_restore_session,
                    R.id.btn_check_updates,
                    R.id.btn_ask_question,
                    R.id.btn_telegram_faq,
                    R.id.btn_send_bug_reports,
                    R.id.btn_diagnostics,
                )
            SettingsCategory.DEVELOPER_API ->
                listOfNotNull(
                    etId,
                    etHash,
                    container.findViewById(R.id.btn_save_config),
                    container.findViewById(R.id.btn_mcp_settings),
                    container.findViewById(R.id.btn_mcp_control),
                )
        }

    private fun viewsByIds(
        root: View,
        vararg ids: Int,
    ): List<View> = ids.toList().mapNotNull { root.findViewById<View>(it) }

    companion object {
        private const val MAX_KEYPAD_SHORTCUT = 9
    }
}
