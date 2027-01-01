package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import kotlinx.coroutines.Job

/**
 * Single-slot view binding for an active screen in `MainActivity`.
 *
 * All per-screen view, adapter, focus-list, softkey-updater, view-scoped
 * coroutine job, and [KeypadInputEngine] references live inside the active
 * subclass so replacing the binding via [ScreenBindingHost.swapScreenBinding]
 * structurally releases the previous hierarchy for garbage collection.
 */
sealed class ScreenViewBinding {
    abstract val rootView: View

    var isUnbound: Boolean = false
        protected set

    open fun commitInputEngines() {}

    abstract fun unbind()
}

class LoginBinding(
    override val rootView: View,
) : ScreenViewBinding() {
    val livLoginInput: LabeledInputView? = rootView.findViewById(R.id.liv_login_input)
    val livRegisterFirstName: LabeledInputView? = rootView.findViewById(R.id.liv_register_first_name)
    val livRegisterLastName: LabeledInputView? = rootView.findViewById(R.id.liv_register_last_name)
    val etLoginInput: EditText? = livLoginInput?.editText
    val etRegisterFirstName: EditText? = livRegisterFirstName?.editText
    val etRegisterLastName: EditText? = livRegisterLastName?.editText
    val ivQrCode: ImageView? = rootView.findViewById(R.id.iv_login_qr)

    var loginInputEngine: KeypadInputEngine? = null
    var registerFirstNameEngine: KeypadInputEngine? = null
    var registerLastNameEngine: KeypadInputEngine? = null
    var qrGenerationJob: Job? = null
    var resendCountdownJob: Job? = null

    override fun commitInputEngines() {
        loginInputEngine?.commitCurrentChar()
        registerFirstNameEngine?.commitCurrentChar()
        registerLastNameEngine?.commitCurrentChar()
    }

    override fun unbind() {
        if (isUnbound) return
        isUnbound = true
        qrGenerationJob?.cancel()
        qrGenerationJob = null
        resendCountdownJob?.cancel()
        resendCountdownJob = null
        ivQrCode?.setImageDrawable(null)
        loginInputEngine?.release()
        loginInputEngine = null
        registerFirstNameEngine?.release()
        registerFirstNameEngine = null
        registerLastNameEngine?.release()
        registerLastNameEngine = null
    }
}

class ChatListBinding(
    override val rootView: View,
) : ScreenViewBinding() {
    val rvChats: RecyclerView? = rootView.findViewById(R.id.rv_chats)
    var chatListAdapter: ChatListAdapter? = null
    var tabDebounceJob: Job? = null

    override fun unbind() {
        if (isUnbound) return
        isUnbound = true
        tabDebounceJob?.cancel()
        tabDebounceJob = null
        rvChats?.adapter = null
        chatListAdapter = null
    }
}

class CallsBinding(
    override val rootView: View,
) : ScreenViewBinding() {
    val rvCalls: RecyclerView? = rootView.findViewById(R.id.rv_calls)
    val layoutTabs: View? = rootView.findViewById(R.id.layout_calls_tabs)
    val tabAll: TextView? = rootView.findViewById(R.id.tab_calls_all)
    val tabMissed: TextView? = rootView.findViewById(R.id.tab_calls_missed)
    val emptyLayout: View? = rootView.findViewById(R.id.layout_calls_empty)
    val emptyTitle: TextView? = rootView.findViewById(R.id.tv_calls_empty_title)
    val emptySubtitle: TextView? = rootView.findViewById(R.id.tv_calls_empty_subtitle)
    val btnRetry: View? = rootView.findViewById(R.id.btn_calls_retry)
    val progressView: ProgressBar? = rootView.findViewById(R.id.progress_calls)
    var adapter: CallLogAdapter? = null

    override fun unbind() {
        if (isUnbound) return
        isUnbound = true
        rvCalls?.adapter = null
        adapter = null
    }
}

class InlineBotDrawerBinding(
    conversationView: View,
    val etComposeInput: EditText?,
) {
    val drawerContainer: View? = conversationView.findViewById(R.id.layout_inline_bot_drawer)
    val tvHeader: TextView? = conversationView.findViewById(R.id.tv_inline_drawer_header)
    val btnSwitchPm: Button? = conversationView.findViewById(R.id.btn_inline_switch_pm)
    val tvStatus: TextView? = conversationView.findViewById(R.id.tv_inline_drawer_status)
    val rvResults: RecyclerView? = conversationView.findViewById(R.id.rv_inline_results)
    var adapter: InlineBotResultAdapter? = null
    var debounceJob: Job? = null

    fun unbind() {
        debounceJob?.cancel()
        debounceJob = null
        rvResults?.adapter = null
        adapter = null
    }
}

class ConversationBinding(
    override val rootView: View,
    val chatId: Long,
    private val onClearWallpaperState: (() -> Unit)? = null,
    private val onUnbindInlineDrawer: (() -> Unit)? = null,
) : ScreenViewBinding() {
    val rvMessages: RecyclerView? = rootView.findViewById(R.id.rv_messages)
    val etComposeInput: EditText? = rootView.findViewById(R.id.et_message_input)
    val tvConvSubtitle: TextView? = rootView.findViewById(R.id.tv_conv_subtitle)
    val ivConvAvatar: ImageView? = rootView.findViewById(R.id.iv_conv_avatar)
    val layoutTopBannerSlot: View? = rootView.findViewById(R.id.layout_top_banner_slot)
    val tvTopBannerCounter: TextView? = rootView.findViewById(R.id.tv_top_banner_counter)
    val layoutVoiceChatBanner: View? = rootView.findViewById(R.id.layout_voice_chat_banner)
    val tvVoiceChatBannerText: TextView? = rootView.findViewById(R.id.tv_voice_chat_banner_text)
    val tvVoiceChatBannerAction: TextView? = rootView.findViewById(R.id.tv_voice_chat_banner_action)
    val layoutInChatSearchBanner: View? = rootView.findViewById(R.id.layout_in_chat_search_banner)
    val tvInChatSearchQuery: TextView? = rootView.findViewById(R.id.tv_in_chat_search_query)
    val tvInChatSearchCounter: TextView? = rootView.findViewById(R.id.tv_in_chat_search_counter)
    val btnInChatSearchPrev: Button? = rootView.findViewById(R.id.btn_in_chat_search_prev)
    val btnInChatSearchNext: Button? = rootView.findViewById(R.id.btn_in_chat_search_next)
    val btnInChatSearchList: Button? = rootView.findViewById(R.id.btn_in_chat_search_list)
    val btnInChatSearchClose: Button? = rootView.findViewById(R.id.btn_in_chat_search_close)
    val layoutJumpControls: View? = rootView.findViewById(R.id.layout_jump_controls)
    val layoutBottomContextSlot: View? = rootView.findViewById(R.id.layout_bottom_context_slot)
    val layoutReplyEditBar: View? = rootView.findViewById(R.id.layout_reply_edit_bar)
    val btnCancelReplyEdit: Button? = rootView.findViewById(R.id.btn_cancel_reply_edit)
    val btnJumpBack: Button? = rootView.findViewById(R.id.btn_jump_back)
    val btnJumpToBottom: Button? = rootView.findViewById(R.id.btn_jump_to_bottom)
    val layoutUnreadJumpBar: View? = rootView.findViewById(R.id.layout_unread_jump_bar)
    val btnJumpUnreadMention: Button? = rootView.findViewById(R.id.btn_jump_unread_mention)
    val btnJumpUnreadReaction: Button? = rootView.findViewById(R.id.btn_jump_unread_reaction)
    val btnSendMessage: Button? = rootView.findViewById(R.id.btn_send)
    val tvReplyEditPreview: TextView? = rootView.findViewById(R.id.tv_reply_edit_preview)
    val layoutChatActionBanner: View? = rootView.findViewById(R.id.layout_chat_action_banner)
    val tvActionBannerText: TextView? = rootView.findViewById(R.id.tv_action_banner_text)
    val btnActionBannerPrimary: Button? = rootView.findViewById(R.id.btn_action_banner_primary)
    val btnActionBannerSecondary: Button? = rootView.findViewById(R.id.btn_action_banner_secondary)
    val btnActionBannerDismiss: Button? = rootView.findViewById(R.id.btn_action_banner_dismiss)
    val layoutTranslationBanner: View? = rootView.findViewById(R.id.layout_translation_banner)
    val tvTranslationBannerText: TextView? = rootView.findViewById(R.id.tv_translation_banner_text)
    val tvTranslationBannerLang: TextView? = rootView.findViewById(R.id.tv_translation_banner_lang)
    val layoutPinnedBanner: View? = rootView.findViewById(R.id.layout_pinned_banner)
    val tvPinnedBannerText: TextView? = rootView.findViewById(R.id.tv_pinned_banner_text)
    val layoutSavedFilterBanner: View? = rootView.findViewById(R.id.layout_saved_filter_banner)
    val tvSavedFilterBannerText: TextView? = rootView.findViewById(R.id.tv_saved_filter_banner_text)
    val layoutSlowModeBanner: View? = rootView.findViewById(R.id.layout_slow_mode_banner)
    val tvSlowModeBannerText: TextView? = rootView.findViewById(R.id.tv_slow_mode_banner_text)
    val layoutPaidMessageBanner: View? = rootView.findViewById(R.id.layout_paid_message_banner)
    val tvPaidMessageBannerText: TextView? = rootView.findViewById(R.id.tv_paid_message_banner_text)
    val layoutVoiceRecording: LinearLayout? = rootView.findViewById(R.id.layout_voice_recording)
    val layoutCompose: LinearLayout? = rootView.findViewById(R.id.layout_compose)
    val tvRecordIcon: TextView? = rootView.findViewById(R.id.tv_record_icon)
    val tvRecordTimer: TextView? = rootView.findViewById(R.id.tv_record_timer)
    val tvRecordStatus: TextView? = rootView.findViewById(R.id.tv_record_status)

    var messageAdapter: MessageAdapter? = null
    var composeInputEngine: KeypadInputEngine? = null
    var draftSyncJob: Job? = null

    // Draft-guard state (Joe, Dec 31, 2026): the draft restored when
    // this conversation opened, when it opened, and whether the user
    // has edited the compose box since. DraftGuardPolicy uses these
    // to keep an opening key press from sending the draft and to
    // keep Back from erasing a draft nobody touched.
    var restoredDraftText: String = ""
    var openedAtMs: Long = 0L
    var composeEditedSinceRestore: Boolean = false
    var draftSendGuardArmed: Boolean = false
    var inlineBotDrawer: InlineBotDrawerBinding? = null

    override fun commitInputEngines() {
        composeInputEngine?.commitCurrentChar()
    }

    override fun unbind() {
        if (isUnbound) return
        isUnbound = true
        draftSyncJob?.cancel()
        draftSyncJob = null
        onUnbindInlineDrawer?.invoke()
        inlineBotDrawer?.unbind()
        inlineBotDrawer = null
        onClearWallpaperState?.invoke()
        rvMessages?.background = null
        rvMessages?.adapter = null
        messageAdapter = null
        ivConvAvatar?.clearCoilImage()
        composeInputEngine?.release()
        composeInputEngine = null
    }
}

class SettingsBinding(
    override val rootView: View,
) : ScreenViewBinding() {
    val settingsInputEngines: MutableMap<Int, KeypadInputEngine> = mutableMapOf()
    var settingsFocusControls: List<View> = emptyList()
    var settingsSoftkeyUpdater: ((View?) -> Unit)? = null
    var activeSettingsCategory: SettingsCategory? = null
    var navigateSettingsBack: (() -> Boolean)? = null
    var handleSettingsKeypadShortcut: ((Int) -> Boolean)? = null
    var currentUserJob: Job? = null
    var storageLabelsJob: Job? = null
    var proxyLabelJob: Job? = null
    var mcpLabelJob: Job? = null
    var bugReportsJob: Job? = null
    var defaultReactionJob: Job? = null
    var mcpControlDialog: McpControlDialog? = null
    var onUnbindVoiceModel: (() -> Unit)? = null

    override fun commitInputEngines() {
        settingsInputEngines.values.forEach { it.commitCurrentChar() }
    }

    override fun unbind() {
        if (isUnbound) return
        isUnbound = true
        onUnbindVoiceModel?.invoke()
        onUnbindVoiceModel = null
        mcpControlDialog?.let { dialog ->
            if (dialog.isShowing) {
                dialog.dismiss()
            }
        }
        mcpControlDialog = null
        currentUserJob?.cancel()
        currentUserJob = null
        storageLabelsJob?.cancel()
        storageLabelsJob = null
        proxyLabelJob?.cancel()
        proxyLabelJob = null
        mcpLabelJob?.cancel()
        mcpLabelJob = null
        bugReportsJob?.cancel()
        bugReportsJob = null
        defaultReactionJob?.cancel()
        defaultReactionJob = null
        settingsInputEngines.values.forEach { it.release() }
        settingsInputEngines.clear()
        settingsFocusControls = emptyList()
        settingsSoftkeyUpdater = null
        activeSettingsCategory = null
        navigateSettingsBack = null
        handleSettingsKeypadShortcut = null
    }
}

class ProfileBinding(
    override val rootView: View,
) : ScreenViewBinding() {
    val ivAvatar: ImageView? = rootView.findViewById(R.id.iv_profile_avatar)
    var profileFocusControls: List<View> = emptyList()
    var profileSoftkeyUpdater: ((View?) -> Unit)? = null

    override fun unbind() {
        if (isUnbound) return
        isUnbound = true
        ivAvatar?.clearCoilImage()
        profileFocusControls = emptyList()
        profileSoftkeyUpdater = null
    }
}

class PasscodeLockBinding(
    override val rootView: View,
) : ScreenViewBinding() {
    val tvPasscodeDots: TextView? = rootView.findViewById(R.id.tv_passcode_dots)
    val tvPasscodeError: TextView? = rootView.findViewById(R.id.tv_passcode_error)
    val btnPasscodeForgot: Button? = rootView.findViewById(R.id.btn_passcode_forgot)
    var unlockJob: Job? = null

    override fun unbind() {
        if (isUnbound) return
        isUnbound = true
        unlockJob?.cancel()
        unlockJob = null
    }
}
