package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.InlineBotResult

/**
 * RecyclerView adapter for the compose-integrated inline bot drawer.
 *
 * Displays normalized [InlineBotResult] rows with content type badge, title,
 * and subtitle, plus an optional trailing "Load more…" row when TDLib returns
 * a non-blank `nextOffset`.
 */
class InlineBotResultAdapter(
    private val onResultFocused: (InlineBotResult) -> Unit,
    private val onResultSelected: (InlineBotResult) -> Unit,
    private val onLoadMoreFocused: () -> Unit,
    private val onLoadMoreSelected: () -> Unit,
) : RecyclerView.Adapter<InlineBotResultAdapter.RowHolder>() {
    private val items = mutableListOf<InlineBotResult>()
    private var hasMore: Boolean = false
    private var loadingMore: Boolean = false

    fun submitResults(
        results: List<InlineBotResult>,
        hasMorePages: Boolean,
        isLoadingMore: Boolean = false,
    ) {
        items.clear()
        items.addAll(results)
        hasMore = hasMorePages
        loadingMore = isLoadingMore
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): InlineBotResult? = items.getOrNull(position)

    fun isLoadMoreRow(position: Int): Boolean = hasMore && position == items.size

    override fun getItemCount(): Int = items.size + if (hasMore) 1 else 0

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): RowHolder {
        val view =
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_inline_bot_result, parent, false)
        return RowHolder(view)
    }

    override fun onBindViewHolder(
        holder: RowHolder,
        position: Int,
    ) {
        if (isLoadMoreRow(position)) {
            holder.bindLoadMore(loadingMore, onLoadMoreFocused, onLoadMoreSelected)
        } else {
            holder.bindResult(items[position], onResultFocused, onResultSelected)
        }
    }

    class RowHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvBadge: TextView = itemView.findViewById(R.id.tv_inline_badge)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_inline_title)
        private val tvSubtitle: TextView = itemView.findViewById(R.id.tv_inline_subtitle)

        fun bindResult(
            item: InlineBotResult,
            onFocused: (InlineBotResult) -> Unit,
            onSelected: (InlineBotResult) -> Unit,
        ) {
            tvBadge.text = item.type.badge
            tvTitle.text = item.title
            if (item.subtitle.isBlank()) {
                tvSubtitle.visibility = View.GONE
            } else {
                tvSubtitle.visibility = View.VISIBLE
                tvSubtitle.text = item.subtitle
            }
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onFocused(item)
            }
            itemView.setOnClickListener { onSelected(item) }
        }

        fun bindLoadMore(
            isLoading: Boolean,
            onFocused: () -> Unit,
            onSelected: () -> Unit,
        ) {
            tvBadge.text = "…"
            tvTitle.text = if (isLoading) "Loading more results…" else "Load more results"
            tvSubtitle.visibility = View.GONE
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onFocused()
            }
            itemView.setOnClickListener {
                if (!isLoading) onSelected()
            }
        }
    }
}
