// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Manages the Recent Searches chip row, persisted query store, and Recent Chats
 * blank-state loading and clearing for [SearchDialog] so [SearchDialog] stays under Detekt limits.
 */
@Suppress("LongParameterList")
internal class SearchRecentsViewHelper(
    private val context: Context,
    private val recentQueriesContainer: View,
    private val recentChipsRow: LinearLayout,
    val btnClearRecentQueries: TextView,
    private val recentChatsHeaderContainer: View,
    private val recentChatsHeader: TextView,
    val btnClearRecentChats: TextView,
    private val onQuerySelected: (String) -> Unit,
    private val onQueryRemoved: (String, Int) -> Unit = { _, _ -> },
    private val onClearRecentQueries: () -> Unit = {},
    private val onClearRecentChats: () -> Unit = {},
) {
    constructor(
        context: Context,
        recentQueriesContainer: View,
        recentChipsRow: LinearLayout,
        recentChatsHeader: TextView,
        onQuerySelected: (String) -> Unit,
    ) : this(
        context = context,
        recentQueriesContainer = recentQueriesContainer,
        recentChipsRow = recentChipsRow,
        btnClearRecentQueries = TextView(context),
        recentChatsHeaderContainer = recentChatsHeader,
        recentChatsHeader = recentChatsHeader,
        btnClearRecentChats = TextView(context),
        onQuerySelected = onQuerySelected,
    )

    private val queryStore = RecentSearchQueryStore(context)
    private var recentsGeneration: Long = 0L

    init {
        AccessibilitySemantics.applyButtonRole(
            btnClearRecentQueries,
            label = context.getString(R.string.ui_searchrecentsviewhelper_clear_searches_cd),
        )
        AccessibilitySemantics.applyButtonRole(
            btnClearRecentChats,
            label = context.getString(R.string.ui_searchrecentsviewhelper_clear_chats_cd),
        )
        btnClearRecentQueries.setOnClickListener { onClearRecentQueries() }
        btnClearRecentChats.setOnClickListener { onClearRecentChats() }
    }

    fun recordQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            queryStore.recordQuery(trimmed)
        }
    }

    fun showBlankState(
        telegramManager: TelegramManager,
        layoutEmpty: View,
        isStillBlankChatsState: () -> Boolean,
        onRecentChatsLoaded: (List<ChatModel>) -> Unit,
    ) {
        val generation = ++recentsGeneration
        val hasRecentQueries = renderQueries(queryStore.getRecentQueries())
        setRecentChatsHeaderVisible(false)
        layoutEmpty.visibility = if (hasRecentQueries) View.GONE else View.VISIBLE

        telegramManager.getRecentlyFoundChats(RECENT_CHATS_LIMIT) { recentChats ->
            if (generation != recentsGeneration || !isStillBlankChatsState()) return@getRecentlyFoundChats
            val hasRecentChats = recentChats.isNotEmpty()
            setRecentChatsHeaderVisible(hasRecentChats)
            updateEmptyStateVisibility(layoutEmpty, hasRecentChats)
            onRecentChatsLoaded(recentChats)
        }
    }

    fun clearAllQueries(
        layoutEmpty: View,
        hasRecentChats: Boolean,
        announce: Boolean = true,
    ): Boolean {
        if (!hasVisibleQueries()) return false
        queryStore.clear()
        renderQueries(emptyList())
        updateEmptyStateVisibility(layoutEmpty, hasRecentChats)
        if (announce) {
            AccessibilityAnnouncer.announce(recentQueriesContainer, "Recent searches cleared")
        }
        return true
    }

    fun removeSingleQuery(
        query: String,
        layoutEmpty: View,
        hasRecentChats: Boolean,
    ): Boolean {
        if (!queryStore.removeQuery(query)) return false
        renderQueries(queryStore.getRecentQueries())
        updateEmptyStateVisibility(layoutEmpty, hasRecentChats)
        AccessibilityAnnouncer.announce(recentQueriesContainer, "Removed recent search $query")
        return true
    }

    fun clearAllRecentChats(
        telegramManager: TelegramManager,
        layoutEmpty: View,
        announce: Boolean = true,
    ): Boolean {
        val hadRecentChats = isClearRecentChatsVisible()
        recentsGeneration++
        setRecentChatsHeaderVisible(false)
        updateEmptyStateVisibility(layoutEmpty, hasRecentChats = false)
        telegramManager.clearRecentlyFoundChats()
        if (hadRecentChats && announce) {
            AccessibilityAnnouncer.announce(recentChatsHeaderContainer, "Recent chats cleared")
        }
        return hadRecentChats
    }

    fun updateRecentChatsVisibility(
        layoutEmpty: View,
        hasRecentChats: Boolean,
    ) {
        setRecentChatsHeaderVisible(hasRecentChats)
        updateEmptyStateVisibility(layoutEmpty, hasRecentChats)
    }

    fun renderQueries(queries: List<String>): Boolean {
        recentChipsRow.removeAllViews()
        if (queries.isEmpty()) {
            recentQueriesContainer.visibility = View.GONE
            return false
        }
        val textColor = resolvePrimaryTextColor()
        val removeActionLabel = context.getString(R.string.ui_searchrecentsviewhelper_remove_query_action)

        for ((index, query) in queries.withIndex()) {
            val chip =
                TextView(context).apply {
                    text = context.getString(R.string.ui_searchrecentsviewhelper_text, query)
                    tag = query
                    contentDescription = "Recent search: $query"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(textColor)
                    setBackgroundResource(R.drawable.bg_tab_indicator)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    maxEms = 14
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    isLongClickable = true
                    setOnFocusChangeListener { _, hasFocus ->
                        text =
                            context.getString(
                                if (hasFocus) {
                                    R.string.ui_searchrecentsviewhelper_text_focused
                                } else {
                                    R.string.ui_searchrecentsviewhelper_text
                                },
                                query,
                            )
                    }
                    setOnClickListener { onQuerySelected(query) }
                    setOnLongClickListener {
                        onQueryRemoved(query, recentChipsRow.indexOfChild(this))
                        true
                    }
                    layoutParams =
                        ScalableControls.wrapContentRowLayoutParams(
                            context = context,
                            marginEndDp = if (index < queries.lastIndex) 6 else 0,
                        )
                    ScalableControls.configureScalableChip(chip = this)
                }
            AccessibilitySemantics.applyButtonRole(chip, label = "Recent search: $query")
            ViewCompat.addAccessibilityAction(chip, removeActionLabel) { _, _ ->
                onQueryRemoved(query, recentChipsRow.indexOfChild(chip))
                true
            }
            recentChipsRow.addView(chip)
        }
        recentQueriesContainer.visibility = View.VISIBLE
        return true
    }

    fun hideAll() {
        recentsGeneration++
        recentChipsRow.removeAllViews()
        recentQueriesContainer.visibility = View.GONE
        setRecentChatsHeaderVisible(false)
    }

    fun visibleChipViews(): List<View> {
        if (recentQueriesContainer.visibility != View.VISIBLE) return emptyList()
        return (0 until recentChipsRow.childCount).map { recentChipsRow.getChildAt(it) }
    }

    fun visibleQueryRowFocusables(): List<View> {
        val chips = visibleChipViews()
        return if (chips.isNotEmpty() && btnClearRecentQueries.visibility == View.VISIBLE) {
            chips + btnClearRecentQueries
        } else {
            chips
        }
    }

    fun hasVisibleQueries(): Boolean = recentQueriesContainer.visibility == View.VISIBLE && recentChipsRow.childCount > 0

    fun isClearRecentChatsVisible(): Boolean = recentChatsHeaderContainer.visibility == View.VISIBLE && btnClearRecentChats.visibility == View.VISIBLE

    fun hasVisibleRecents(): Boolean = hasVisibleQueries() || isClearRecentChatsVisible()

    fun isChipView(view: View?): Boolean = view != null && view.parent === recentChipsRow

    fun isClearQueriesButton(view: View?): Boolean = view === btnClearRecentQueries

    fun isClearChatsButton(view: View?): Boolean = view === btnClearRecentChats

    fun isClearButtonView(view: View?): Boolean = isClearQueriesButton(view) || isClearChatsButton(view)

    fun isRecentControlView(view: View?): Boolean = isChipView(view) || isClearButtonView(view)

    fun chipIndexOf(view: View?): Int = if (view != null && view.parent === recentChipsRow) recentChipsRow.indexOfChild(view) else -1

    fun queryForChip(view: View?): String? = if (isChipView(view)) view?.tag as? String else null

    private fun setRecentChatsHeaderVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        recentChatsHeaderContainer.visibility = visibility
        recentChatsHeader.visibility = visibility
    }

    private fun updateEmptyStateVisibility(
        layoutEmpty: View,
        hasRecentChats: Boolean,
    ) {
        layoutEmpty.visibility = if (hasVisibleQueries() || hasRecentChats) View.GONE else View.VISIBLE
    }

    private fun resolvePrimaryTextColor(): Int = ThemeApplier.resolveColor(context, R.attr.tfTextPrimary)

    companion object {
        private const val RECENT_CHATS_LIMIT = 20

        fun attach(
            dialog: SearchDialog,
            onQuerySelected: (String) -> Unit,
            onQueryRemoved: (String, Int) -> Unit,
            onClearRecentQueries: () -> Unit,
            onClearRecentChats: () -> Unit,
        ): SearchRecentsViewHelper =
            SearchRecentsViewHelper(
                context = dialog.context,
                recentQueriesContainer = dialog.findViewById(R.id.layout_search_recent_queries),
                recentChipsRow = dialog.findViewById(R.id.layout_search_recent_query_chips),
                btnClearRecentQueries = dialog.findViewById(R.id.btn_search_clear_recent_queries),
                recentChatsHeaderContainer = dialog.findViewById(R.id.layout_search_recent_chats_header),
                recentChatsHeader = dialog.findViewById(R.id.tv_search_recent_chats_header),
                btnClearRecentChats = dialog.findViewById(R.id.btn_search_clear_recent_chats),
                onQuerySelected = onQuerySelected,
                onQueryRemoved = onQueryRemoved,
                onClearRecentQueries = onClearRecentQueries,
                onClearRecentChats = onClearRecentChats,
            )
    }
}

internal fun handleBlankRecentsClearPressForDialog(
    dialog: SearchDialog,
    telegramManager: TelegramManager,
): Boolean {
    val focused = dialog.currentFocus
    val focusedQuery = dialog.recentsHelper.queryForChip(focused)
    if (focusedQuery != null) {
        removeRecentQueryForDialog(dialog, focusedQuery, dialog.recentsHelper.chipIndexOf(focused))
        return true
    }
    val focusedChatPos = focusedRecentChatPositionForDialog(dialog, focused)
    if (focusedChatPos != RecyclerView.NO_POSITION) {
        val chat = dialog.chatAdapter?.getItemAt(focusedChatPos)
        if (chat != null) {
            removeRecentChatForDialog(dialog, telegramManager, chat, focusedChatPos)
            return true
        }
    }
    if (dialog.recentsHelper.isClearQueriesButton(focused)) {
        clearRecentQueriesForDialog(dialog)
        return true
    }
    if (dialog.recentsHelper.isClearChatsButton(focused)) {
        clearRecentChatsForDialog(dialog, telegramManager)
        return true
    }
    if (!dialog.recentsHelper.hasVisibleRecents()) return false
    clearAllVisibleRecentsForDialog(dialog, telegramManager)
    return true
}

private fun focusedRecentChatPositionForDialog(
    dialog: SearchDialog,
    focused: View?,
): Int {
    if (focused == null || focused === dialog.etSearchInput) return RecyclerView.NO_POSITION
    if (dialog.isTabView(focused) || dialog.recentsHelper.isRecentControlView(focused)) return RecyclerView.NO_POSITION
    val itemView = dialog.rvResults.findContainingItemView(focused) ?: return RecyclerView.NO_POSITION
    return dialog.rvResults.getChildAdapterPosition(itemView)
}

internal fun removeRecentQueryForDialog(
    dialog: SearchDialog,
    query: String,
    removedIndex: Int,
) {
    val hasRecentChats = (dialog.chatAdapter?.itemCount ?: 0) > 0 && dialog.recentsHelper.isClearRecentChatsVisible()
    if (!dialog.recentsHelper.removeSingleQuery(query, dialog.errorHelper.layoutEmpty, hasRecentChats)) return
    val remainingChips = dialog.recentsHelper.visibleChipViews()
    when {
        remainingChips.isNotEmpty() -> {
            val targetIndex = removedIndex.coerceIn(0, remainingChips.lastIndex)
            remainingChips[targetIndex].requestFocus()
        }
        dialog.recentsHelper.isClearRecentChatsVisible() -> dialog.recentsHelper.btnClearRecentChats.requestFocus()
        else -> dialog.etSearchInput.requestFocus()
    }
}

internal fun clearRecentQueriesForDialog(dialog: SearchDialog) {
    val hasRecentChats = (dialog.chatAdapter?.itemCount ?: 0) > 0 && dialog.recentsHelper.isClearRecentChatsVisible()
    dialog.recentsHelper.clearAllQueries(dialog.errorHelper.layoutEmpty, hasRecentChats)
    if (dialog.recentsHelper.isClearRecentChatsVisible()) {
        dialog.recentsHelper.btnClearRecentChats.requestFocus()
    } else {
        dialog.etSearchInput.requestFocus()
    }
}

internal fun removeRecentChatForDialog(
    dialog: SearchDialog,
    telegramManager: TelegramManager,
    chat: ChatModel,
    removedIndex: Int = dialog.chatAdapter?.getPositionForChatId(chat.id) ?: RecyclerView.NO_POSITION,
) {
    if (!dialog.isBlankGlobalChatsState) return
    val currentChats = dialog.chatAdapter?.currentList.orEmpty()
    val updatedChats = currentChats.filterNot { it.id == chat.id }
    telegramManager.removeRecentlyFoundChat(chat.id)
    AccessibilityAnnouncer.announce(dialog.rvResults, "Removed ${chat.title} from recent chats")
    dialog.recentsHelper.updateRecentChatsVisibility(dialog.errorHelper.layoutEmpty, updatedChats.isNotEmpty())
    dialog.chatAdapter?.submitList(updatedChats) {
        if (!dialog.isShowing || !dialog.isBlankGlobalChatsState) return@submitList
        if (updatedChats.isNotEmpty()) {
            val targetPos = removedIndex.coerceIn(0, updatedChats.lastIndex)
            dialog.keyRouter.focusResultAt(targetPos)
        } else {
            val chips = dialog.recentsHelper.visibleChipViews()
            if (chips.isNotEmpty()) {
                chips.first().requestFocus()
            } else {
                dialog.etSearchInput.requestFocus()
            }
        }
    }
}

internal fun clearRecentChatsForDialog(
    dialog: SearchDialog,
    telegramManager: TelegramManager,
) {
    dialog.recentsHelper.clearAllRecentChats(telegramManager, dialog.errorHelper.layoutEmpty)
    dialog.chatAdapter?.submitList(emptyList())
    val chips = dialog.recentsHelper.visibleChipViews()
    if (chips.isNotEmpty()) {
        chips.first().requestFocus()
    } else {
        dialog.etSearchInput.requestFocus()
    }
}

private fun clearAllVisibleRecentsForDialog(
    dialog: SearchDialog,
    telegramManager: TelegramManager,
) {
    val hadQueries = dialog.recentsHelper.hasVisibleQueries()
    val hadChats = dialog.recentsHelper.isClearRecentChatsVisible()
    if (hadQueries) {
        dialog.recentsHelper.clearAllQueries(dialog.errorHelper.layoutEmpty, hasRecentChats = hadChats, announce = false)
    }
    if (hadChats) {
        dialog.recentsHelper.clearAllRecentChats(telegramManager, dialog.errorHelper.layoutEmpty, announce = false)
        dialog.chatAdapter?.submitList(emptyList())
    }
    val announcement =
        when {
            hadQueries && hadChats -> "Recent searches and chats cleared"
            hadQueries -> "Recent searches cleared"
            else -> "Recent chats cleared"
        }
    AccessibilityAnnouncer.announce(dialog.errorHelper.layoutEmpty, announcement)
    dialog.etSearchInput.requestFocus()
}
