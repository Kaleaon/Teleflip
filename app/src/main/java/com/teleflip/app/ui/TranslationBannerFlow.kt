package com.teleflip.app.ui

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.TranslationLanguagePolicy
import com.teleflip.app.model.UiText

class TranslationBannerViews(
    val layoutTranslationBanner: () -> View?,
    val tvTranslationBannerText: () -> TextView?,
    val tvTranslationBannerLang: () -> TextView?,
    val layoutPinnedBanner: () -> View?,
    val rvMessages: () -> RecyclerView?,
    val messageAdapter: () -> MessageAdapter?,
)

interface TranslationBannerHost {
    fun restoreFocusAfterBannerHidden()

    fun refreshFocusedBannerSoftkeys(chat: ChatModel)

    fun showToast(
        message: String,
        isError: Boolean,
    )

    fun keypadTimeoutMs(): Long
}

/**
 * Manages the top conversation translation banner (`layout_translation_banner`),
 * its click toggle, LSK Options menu (Switch Language, Hide Bar), and visible-window
 * translation requests backed by [ChatTranslationCoordinator].
 */
class TranslationBannerFlow(
    private val activity: AppCompatActivity,
    private val coordinator: ChatTranslationCoordinator,
    private val views: TranslationBannerViews,
    private val host: TranslationBannerHost,
    private val onTopBannerStateChanged: ((Boolean) -> Unit)? = null,
) {
    fun updateBanner(chat: ChatModel) {
        val banner = views.layoutTranslationBanner() ?: return
        if (!coordinator.shouldShowBanner(chat)) {
            if (onTopBannerStateChanged != null) {
                onTopBannerStateChanged.invoke(false)
            } else {
                val hadFocus = banner.hasFocus()
                banner.visibility = View.GONE
                if (hadFocus) {
                    restoreFocusFromTranslationBanner()
                }
            }
            return
        }

        val lang = coordinator.targetLanguage()
        val isTranslated = coordinator.isChatTranslated(chat.id)
        val label = TranslationLanguagePolicy.bannerLabel(lang, isTranslated)
        val badge = TranslationLanguagePolicy.badgeCode(lang)

        if (onTopBannerStateChanged == null) {
            banner.visibility = View.VISIBLE
        }
        banner.isFocusable = true
        banner.isClickable = true
        banner.contentDescription = label
        views.tvTranslationBannerText()?.text = label
        views.tvTranslationBannerLang()?.text = badge

        banner.setOnClickListener {
            toggleTranslation(chat)
        }
        onTopBannerStateChanged?.invoke(true)
        if (banner.hasFocus()) {
            host.refreshFocusedBannerSoftkeys(chat)
        }
    }

    fun toggleTranslation(chat: ChatModel) {
        val adapter = views.messageAdapter()
        val messages = adapter?.currentList.orEmpty()
        val (firstVisible, lastVisible) = visibleRange()
        coordinator.toggleChatTranslation(chat.id, messages, firstVisible, lastVisible)
        updateBanner(chat)
    }

    fun requestVisibleTranslationsIfActive(
        chat: ChatModel,
        messagesOverride: List<MessageModel>? = null,
    ) {
        if (!coordinator.isChatTranslated(chat.id)) return
        val messages = messagesOverride ?: views.messageAdapter()?.currentList.orEmpty()
        if (messages.isEmpty()) return
        val (firstVisible, lastVisible) = visibleRange()
        coordinator.requestTranslationsForWindow(chat.id, messages, firstVisible, lastVisible)
    }

    fun showTranslationOptionsMenu(chat: ChatModel) {
        val lang = coordinator.targetLanguage()
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_translation_banner_flow_switch_language, TranslationLanguagePolicy.badgeCode(lang))) {
                    showSwitchLanguageMenu(chat)
                },
                MenuOption(2, UiText.resource(R.string.menu_translation_banner_flow_hide_translation_bar)) {
                    coordinator.hideBar(chat.id)
                    updateBanner(chat)
                    host.showToast("Translation bar hidden for this chat", false)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "🌐 Translation Options",
            options = options,
            onCancel = { views.layoutTranslationBanner()?.post { views.layoutTranslationBanner()?.requestFocus() } },
        ).show()
    }

    private fun showSwitchLanguageMenu(chat: ChatModel) {
        val activeCode = coordinator.targetLanguage()
        val options = mutableListOf<MenuOption>()
        TranslationLanguagePolicy.COMMON_LANGUAGES.forEachIndexed { idx, lang ->
            val check = if (lang.code.equals(activeCode, ignoreCase = true)) "✓ " else ""
            options.add(
                MenuOption(
                    idx + 1,
                    UiText.resource(
                        R.string.menu_translation_banner_flow_option,
                        check,
                        lang.displayName,
                        TranslationLanguagePolicy.badgeCode(lang.code),
                    ),
                ) {
                    applyNewLanguage(chat, lang.code)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_translation_banner_flow_custom_language_code)) {
                KeypadTextDialog(
                    context = activity,
                    title = "Target language code (en, es, fr…)",
                    initial = activeCode,
                    timeoutMs = host.keypadTimeoutMs(),
                ) { raw ->
                    val trimmed = raw.trim()
                    if (!TranslationLanguagePolicy.isValidCode(trimmed)) {
                        host.showToast("Use a language code such as en, es or fr", true)
                    } else {
                        applyNewLanguage(chat, trimmed)
                    }
                }.show()
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = "🌐 Switch Language",
            options = options,
            onCancel = { views.layoutTranslationBanner()?.post { views.layoutTranslationBanner()?.requestFocus() } },
        ).show()
    }

    private fun applyNewLanguage(
        chat: ChatModel,
        newCode: String,
    ) {
        val messages = views.messageAdapter()?.currentList.orEmpty()
        val (firstVisible, lastVisible) = visibleRange()
        coordinator.switchTargetLanguage(chat.id, newCode, messages, firstVisible, lastVisible)
        updateBanner(chat)
        host.showToast("Translation language set to ${TranslationLanguagePolicy.displayLabel(newCode)}", false)
        views.layoutTranslationBanner()?.post { views.layoutTranslationBanner()?.requestFocus() }
    }

    private fun visibleRange(): Pair<Int, Int> {
        val lm = views.rvMessages()?.layoutManager as? LinearLayoutManager
        val first = lm?.findFirstVisibleItemPosition() ?: -1
        val last = lm?.findLastVisibleItemPosition() ?: -1
        return first to last
    }

    private fun restoreFocusFromTranslationBanner() {
        val pinned = views.layoutPinnedBanner()
        if (pinned != null && pinned.visibility == View.VISIBLE) {
            pinned.requestFocus()
        } else {
            host.restoreFocusAfterBannerHidden()
        }
    }
}
