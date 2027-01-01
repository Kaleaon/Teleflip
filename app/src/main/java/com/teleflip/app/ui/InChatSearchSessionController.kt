// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.InChatSearchSession
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.telegram.TelegramManager

/** Live view providers for the compact in-chat search banner. */
class InChatSearchBannerViews(
    val layoutBanner: () -> View?,
    val tvQuery: () -> TextView?,
    val tvCounter: () -> TextView?,
    val btnPrev: () -> Button?,
    val btnNext: () -> Button?,
    val btnList: () -> Button?,
    val btnClose: () -> Button?,
) {
    fun buttons(): List<Button> = listOfNotNull(btnPrev(), btnNext(), btnList(), btnClose())
}

/** Host callbacks for [InChatSearchSessionController]. */
@Suppress("LongParameterList")
class InChatSearchSessionHost(
    val activeChatId: () -> Long?,
    val isConversationVisible: () -> Boolean,
    val currentFocus: () -> View?,
    val searchChatMessagesFiltered: (
        TelegramManager.ChatMessageSearchParams,
        (SearchOutcome<MessageSearchResult>) -> Unit,
    ) -> Unit,
    val focusLoadedMessage: (Long) -> Boolean,
    val jumpToUnloadedMessage: (Long, Long) -> Unit,
    val reopenSearchDialog: (InChatSearchSession) -> Unit,
    val restoreFocusToMessages: () -> Unit,
    val announce: (String) -> Unit,
    val showToast: (String, Boolean) -> Unit,
    val onSessionStateChanged: () -> Unit,
)

/**
 * Owns the active chat-scoped search session on the conversation screen:
 * renders the compact top search banner, steps between matches (`4`/`6` or
 * `Prev`/`Next`), loads older match pages via `searchChatMessagesFiltered`
 * when stepping past the loaded list, jumps to unloaded messages via
 * `jumpToMessage`, reopens `SearchDialog` on `List`, and clears on `9`,
 * `Close`, Back/RSK, or chat exit.
 */
class InChatSearchSessionController(
    private val views: InChatSearchBannerViews,
    private val host: InChatSearchSessionHost,
) {
    var activeSession: InChatSearchSession? = null
        private set

    var isLoadingMore: Boolean = false
        private set

    private var requestToken: Long = 0L

    fun isActive(): Boolean = activeSession != null

    fun isActiveForChat(chatId: Long?): Boolean = chatId != null && activeSession?.chatId == chatId

    fun bindBannerViews() {
        views.btnPrev()?.setOnClickListener { stepPrevious() }
        views.btnNext()?.setOnClickListener { stepNext() }
        views.btnList()?.setOnClickListener { reopenMatchList() }
        views.btnClose()?.setOnClickListener { clearSession(restoreFocus = true, announce = true) }
        renderBanner()
    }

    fun startSession(
        session: InChatSearchSession,
        navigateToCurrent: Boolean = true,
    ) {
        val normalized = session.normalized()
        if (normalized.results.isEmpty()) {
            clearSession(restoreFocus = false, announce = false)
            return
        }
        activeSession = normalized
        isLoadingMore = false
        requestToken++
        renderBanner()
        host.onSessionStateChanged()
        if (navigateToCurrent) {
            navigateToCurrentMatch(announce = true)
        } else {
            host.announce(normalized.accessibilityAnnouncement())
        }
    }

    fun stepPrevious(): Boolean {
        val session = activeSession ?: return false
        if (!session.canStepPrev) {
            host.announce("First match")
            return true
        }
        val updated = session.withIndex(session.currentIndex - 1)
        activeSession = updated
        renderBanner()
        navigateToCurrentMatch(announce = true)
        return true
    }

    fun stepNext(): Boolean {
        val session = activeSession ?: return false
        if (session.currentIndex < session.results.lastIndex) {
            val updated = session.withIndex(session.currentIndex + 1)
            activeSession = updated
            renderBanner()
            navigateToCurrentMatch(announce = true)
            return true
        }
        if (session.hasMorePages) {
            loadNextPageAndStep(session)
            return true
        }
        host.announce("Last match")
        return true
    }

    fun reopenMatchList(): Boolean {
        val session = activeSession ?: return false
        host.reopenSearchDialog(session)
        return true
    }

    fun clearSession(
        restoreFocus: Boolean = true,
        announce: Boolean = true,
    ): Boolean {
        if (activeSession == null) return false
        val hadFocusInBanner = isFocusInsideBanner()
        activeSession = null
        isLoadingMore = false
        requestToken++
        renderBanner()
        host.onSessionStateChanged()
        if (announce) {
            host.announce("Search closed")
        }
        if (restoreFocus || hadFocusInBanner) {
            host.restoreFocusToMessages()
        }
        return true
    }

    fun clearIfDifferentChat(chatId: Long?) {
        val current = activeSession ?: return
        if (chatId == null || current.chatId != chatId) {
            clearSession(restoreFocus = false, announce = false)
        }
    }

    fun focusFirstButton(): Boolean {
        if (activeSession == null || views.layoutBanner()?.visibility != View.VISIBLE) return false
        val target = views.buttons().firstOrNull { it.visibility == View.VISIBLE && it.isEnabled } ?: return false
        return if (target.requestFocus()) true else target.requestFocusFromTouch()
    }

    private fun loadNextPageAndStep(session: InChatSearchSession) {
        if (isLoadingMore) return
        val remaining = session.remainingCapacity
        if (remaining <= 0) {
            activeSession = session.normalized()
            renderBanner()
            host.announce("Last match")
            return
        }
        isLoadingMore = true
        val token = ++requestToken
        renderBanner()
        val params =
            TelegramManager.ChatMessageSearchParams(
                chatId = session.chatId,
                query = session.query,
                attachmentFilter = session.attachmentFilter,
                senderUserId = session.senderUserId,
                senderNameFilter = session.senderName,
                minDate = session.dateBounds.minDateSec,
                maxDate = session.dateBounds.maxDateSec,
                fromMessageId = session.nextFromMessageId,
                limit = minOf(PAGE_SIZE, remaining),
            )
        host.searchChatMessagesFiltered(params) { outcome ->
            if (token != requestToken || activeSession?.chatId != session.chatId) return@searchChatMessagesFiltered
            isLoadingMore = false
            val latest = activeSession ?: return@searchChatMessagesFiltered
            if (outcome is SearchOutcome.Failure) {
                renderBanner()
                host.showToast(outcome.error.paginationRetryText, true)
                return@searchChatMessagesFiltered
            }
            val merged =
                latest.appendPage(
                    newItems = outcome.items,
                    newNextFromMessageId = outcome.nextFromMessageId,
                    newTotalCount = outcome.totalCount,
                )
            val addedCount = merged.results.size - latest.results.size
            if (addedCount > 0) {
                val stepped = merged.withIndex(latest.results.size)
                activeSession = stepped
                renderBanner()
                navigateToCurrentMatch(announce = true)
            } else {
                activeSession = merged
                renderBanner()
                host.announce("Last match")
            }
        }
    }

    private fun navigateToCurrentMatch(announce: Boolean) {
        val session = activeSession ?: return
        val match = session.currentMatch ?: return
        if (announce) {
            host.announce(session.accessibilityAnnouncement())
        }
        if (!host.focusLoadedMessage(match.messageId)) {
            host.jumpToUnloadedMessage(match.chatId, match.messageId)
        }
    }

    private fun renderBanner() {
        val banner = views.layoutBanner() ?: return
        val session = activeSession
        val shouldShow = session != null && host.activeChatId() == session.chatId && host.isConversationVisible()
        if (!shouldShow || session == null) {
            banner.visibility = View.GONE
            return
        }
        val queryLabel = session.displayQueryLabel()
        val counterLabel = if (isLoadingMore) "${session.counterText()}…" else session.counterText()
        views.tvQuery()?.let { tvQuery ->
            tvQuery.text = tvQuery.context.getString(R.string.ui_in_chat_search_query, queryLabel)
        }
        views.tvCounter()?.text = counterLabel
        views.tvCounter()?.contentDescription = session.accessibilityAnnouncement()
        val btnPrev = views.btnPrev()
        val btnNext = views.btnNext()
        val prevEnabled = session.canStepPrev
        val nextEnabled = session.canStepNext && !isLoadingMore
        val focusedButtonDisabled =
            (!prevEnabled && isButtonFocused(btnPrev)) ||
                (!nextEnabled && isButtonFocused(btnNext))
        btnPrev?.isEnabled = prevEnabled
        btnNext?.isEnabled = nextEnabled
        banner.visibility = View.VISIBLE
        if (focusedButtonDisabled) {
            focusFirstButton()
        }
    }

    private fun isButtonFocused(button: View?): Boolean = button != null && (button.isFocused || button.hasFocus() || host.currentFocus() === button)

    private fun isFocusInsideBanner(): Boolean {
        val banner = views.layoutBanner() ?: return false
        if (banner.hasFocus()) return true
        var current: View? = host.currentFocus()
        while (current != null) {
            if (current === banner) return true
            current = current.parent as? View
        }
        return false
    }

    companion object {
        const val PAGE_SIZE = 20
    }
}
