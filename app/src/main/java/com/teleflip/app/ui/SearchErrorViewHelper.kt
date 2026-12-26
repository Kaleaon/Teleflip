// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.View
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.SearchErrorReason
import com.teleflip.app.model.SearchOutcome

/**
 * Owns empty-state, full-screen error card, and partial-failure banner views
 * for [SearchDialog] so [SearchDialog] stays under Detekt class/function limits.
 */
internal class SearchErrorViewHelper(
    val bannerPartialError: TextView,
    val layoutEmpty: View,
    private val tvEmptyTitle: TextView,
    val layoutError: View,
    private val tvErrorTitle: TextView,
    private val tvErrorDetail: TextView,
    val btnSearchRetry: TextView,
    onRetry: () -> Unit,
) {
    init {
        AccessibilitySemantics.applyButtonRole(btnSearchRetry)
        AccessibilitySemantics.applyButtonRole(bannerPartialError)
        btnSearchRetry.setOnClickListener { onRetry() }
        bannerPartialError.setOnClickListener { onRetry() }
    }

    fun isPartialBannerVisible(): Boolean = bannerPartialError.visibility == View.VISIBLE

    fun isRetryButtonVisible(): Boolean = layoutError.visibility == View.VISIBLE && btnSearchRetry.visibility == View.VISIBLE

    fun isPartialBannerView(view: View?): Boolean = view === bannerPartialError

    fun isRetryButtonView(view: View?): Boolean = view === btnSearchRetry

    fun isActionableErrorView(view: View?): Boolean = isPartialBannerView(view) || isRetryButtonView(view)

    fun hideErrorUi() {
        layoutError.visibility = View.GONE
        bannerPartialError.visibility = View.GONE
    }

    fun hideAllStatus() {
        hideErrorUi()
        layoutEmpty.visibility = View.GONE
    }

    fun setPromptText(isMessagesTab: Boolean) {
        tvEmptyTitle.text =
            if (isMessagesTab) {
                "Type a keyword or choose a filter"
            } else {
                "Type a keyword to search"
            }
    }

    @Suppress("DEPRECATION")
    fun showEmptyMessage(message: String) {
        layoutError.visibility = View.GONE
        layoutEmpty.visibility = View.VISIBLE
        tvEmptyTitle.text = message
        tvEmptyTitle.announceForAccessibility(message)
    }

    @Suppress("DEPRECATION")
    fun showErrorState(reason: SearchErrorReason) {
        layoutEmpty.visibility = View.GONE
        bannerPartialError.visibility = View.GONE
        tvErrorTitle.text = reason.title
        tvErrorDetail.text = reason.detail
        layoutError.visibility = View.VISIBLE
        btnSearchRetry.requestLayout()
        if (!btnSearchRetry.requestFocus()) {
            btnSearchRetry.post {
                if (isRetryButtonVisible()) {
                    btnSearchRetry.requestFocus()
                }
            }
        }
        layoutError.announceForAccessibility("${reason.title}. ${reason.detail}")
    }

    @Suppress("DEPRECATION")
    fun showPartialBanner(reason: SearchErrorReason) {
        layoutError.visibility = View.GONE
        layoutEmpty.visibility = View.GONE
        bannerPartialError.text = bannerPartialError.context.getString(R.string.ui_searcherrorviewhelper_text, reason.partialBannerText)
        bannerPartialError.contentDescription = "${reason.partialBannerText}. Press OK to retry."
        bannerPartialError.visibility = View.VISIBLE
        bannerPartialError.announceForAccessibility(reason.partialBannerText)
    }

    @Suppress("DEPRECATION")
    fun announceRetryingSearch() {
        layoutError.announceForAccessibility("Retrying search")
    }

    fun <T> renderOutcome(
        outcome: SearchOutcome<T>,
        maxItems: Int,
        emptyMessage: () -> String,
        submitItems: (List<T>) -> Unit,
        onNonFailureRendered: () -> Unit,
    ) {
        when (outcome) {
            is SearchOutcome.Failure -> {
                submitItems(emptyList())
                showErrorState(outcome.error)
            }
            is SearchOutcome.Partial -> {
                submitItems(outcome.items.take(maxItems))
                showPartialBanner(outcome.error)
                onNonFailureRendered()
            }
            is SearchOutcome.Success -> {
                hideErrorUi()
                val truncated = outcome.items.take(maxItems)
                submitItems(truncated)
                if (truncated.isEmpty()) {
                    showEmptyMessage(emptyMessage())
                } else {
                    layoutEmpty.visibility = View.GONE
                }
                onNonFailureRendered()
            }
        }
    }

    fun renderMergedChatOutcomes(
        chatOutcome: SearchOutcome<ChatModel>,
        publicOutcome: SearchOutcome<ChatModel>,
        maxItems: Int,
        trimmed: String,
        submitItems: (List<ChatModel>) -> Unit,
        onNonFailureRendered: () -> Unit,
    ) {
        val merged = (chatOutcome.items + publicOutcome.items).distinctBy { it.id }.take(maxItems)
        val firstError = outcomeError(chatOutcome) ?: outcomeError(publicOutcome)
        if (merged.isNotEmpty()) {
            submitItems(merged)
            if (firstError != null) {
                showPartialBanner(firstError)
            } else {
                hideAllStatus()
            }
            onNonFailureRendered()
        } else if (firstError != null) {
            submitItems(emptyList())
            showErrorState(firstError)
        } else {
            hideErrorUi()
            submitItems(emptyList())
            showEmptyMessage("No chats found for \"$trimmed\"")
            onNonFailureRendered()
        }
    }

    private fun outcomeError(outcome: SearchOutcome<*>): SearchErrorReason? =
        when (outcome) {
            is SearchOutcome.Failure -> outcome.error
            is SearchOutcome.Partial -> outcome.error
            is SearchOutcome.Success -> null
        }

    companion object {
        fun attach(
            dialog: SearchDialog,
            onRetry: () -> Unit,
        ): SearchErrorViewHelper =
            SearchErrorViewHelper(
                bannerPartialError = dialog.findViewById(R.id.banner_search_partial_error),
                layoutEmpty = dialog.findViewById(R.id.layout_search_empty),
                tvEmptyTitle = dialog.findViewById(R.id.tv_search_empty_title),
                layoutError = dialog.findViewById(R.id.layout_search_error),
                tvErrorTitle = dialog.findViewById(R.id.tv_search_error_title),
                tvErrorDetail = dialog.findViewById(R.id.tv_search_error_detail),
                btnSearchRetry = dialog.findViewById(R.id.btn_search_retry),
                onRetry = onRetry,
            )
    }
}
