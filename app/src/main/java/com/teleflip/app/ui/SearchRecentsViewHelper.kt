// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Manages the Recent Searches chip row, persisted query store, and Recent Chats
 * blank-state loading for [SearchDialog] so [SearchDialog] stays under Detekt limits.
 */
internal class SearchRecentsViewHelper(
    private val context: Context,
    private val recentQueriesContainer: View,
    private val recentChipsRow: LinearLayout,
    private val recentChatsHeader: TextView,
    private val onQuerySelected: (String) -> Unit,
) {
    private val queryStore = RecentSearchQueryStore(context)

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
        val hasRecentQueries = renderQueries(queryStore.getRecentQueries())
        recentChatsHeader.visibility = View.GONE
        layoutEmpty.visibility = if (hasRecentQueries) View.GONE else View.VISIBLE

        telegramManager.getRecentlyOpenedChats(RECENT_CHATS_LIMIT) { recentChats ->
            if (!isStillBlankChatsState()) return@getRecentlyOpenedChats
            onRecentChatsLoaded(recentChats)
            val hasRecentChats = recentChats.isNotEmpty()
            recentChatsHeader.visibility = if (hasRecentChats) View.VISIBLE else View.GONE
            layoutEmpty.visibility = if (hasRecentQueries || hasRecentChats) View.GONE else View.VISIBLE
        }
    }

    fun renderQueries(queries: List<String>): Boolean {
        recentChipsRow.removeAllViews()
        if (queries.isEmpty()) {
            recentQueriesContainer.visibility = View.GONE
            return false
        }
        val density = context.resources.displayMetrics.density
        val padH = (10 * density).toInt()
        val padV = (4 * density).toInt()
        val gap = (6 * density).toInt()
        val textColor = resolvePrimaryTextColor()

        for ((index, query) in queries.withIndex()) {
            val chip =
                TextView(context).apply {
                    text = "🕒 $query"
                    tag = query
                    contentDescription = "Recent search: $query"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(textColor)
                    setBackgroundResource(R.drawable.bg_tab_indicator)
                    setPadding(padH, padV, padH, padV)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    maxEms = 14
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    setOnClickListener { onQuerySelected(query) }
                }
            val lp =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (index < queries.lastIndex) marginEnd = gap
                }
            recentChipsRow.addView(chip, lp)
        }
        recentQueriesContainer.visibility = View.VISIBLE
        return true
    }

    fun hideAll() {
        recentChipsRow.removeAllViews()
        recentQueriesContainer.visibility = View.GONE
        recentChatsHeader.visibility = View.GONE
    }

    fun visibleChipViews(): List<View> {
        if (recentQueriesContainer.visibility != View.VISIBLE) return emptyList()
        return (0 until recentChipsRow.childCount).map { recentChipsRow.getChildAt(it) }
    }

    fun isChipView(view: View?): Boolean = view != null && view.parent === recentChipsRow

    private fun resolvePrimaryTextColor(): Int {
        val typedValue = TypedValue()
        return if (context.theme.resolveAttribute(R.attr.tfTextPrimary, typedValue, true)) {
            typedValue.data
        } else {
            ContextCompat.getColor(context, R.color.text_primary)
        }
    }

    companion object {
        private const val RECENT_CHATS_LIMIT = 20

        fun attach(
            dialog: SearchDialog,
            onQuerySelected: (String) -> Unit,
        ): SearchRecentsViewHelper =
            SearchRecentsViewHelper(
                context = dialog.context,
                recentQueriesContainer = dialog.findViewById(R.id.layout_search_recent_queries),
                recentChipsRow = dialog.findViewById(R.id.layout_search_recent_query_chips),
                recentChatsHeader = dialog.findViewById(R.id.tv_search_recent_chats_header),
                onQuerySelected = onQuerySelected,
            )
    }
}
