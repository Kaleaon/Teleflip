package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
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

    init {
        setHasStableIds(true)
    }

    fun submitResults(
        results: List<InlineBotResult>,
        hasMorePages: Boolean,
        isLoadingMore: Boolean = false,
    ) {
        val oldItems = items.toList()
        val oldHasMore = hasMore
        val oldLoadingMore = loadingMore
        val newItems = results.toList()
        val diff =
            DiffUtil.calculateDiff(
                object : DiffUtil.Callback() {
                    override fun getOldListSize(): Int = oldItems.size + if (oldHasMore) 1 else 0

                    override fun getNewListSize(): Int = newItems.size + if (hasMorePages) 1 else 0

                    override fun areItemsTheSame(
                        oldItemPosition: Int,
                        newItemPosition: Int,
                    ): Boolean {
                        val oldIsLoadMore = oldHasMore && oldItemPosition == oldItems.size
                        val newIsLoadMore = hasMorePages && newItemPosition == newItems.size
                        return when {
                            oldIsLoadMore || newIsLoadMore -> oldIsLoadMore && newIsLoadMore
                            else ->
                                oldItems[oldItemPosition].id == newItems[newItemPosition].id &&
                                    oldItems[oldItemPosition].queryId == newItems[newItemPosition].queryId
                        }
                    }

                    override fun areContentsTheSame(
                        oldItemPosition: Int,
                        newItemPosition: Int,
                    ): Boolean {
                        val oldIsLoadMore = oldHasMore && oldItemPosition == oldItems.size
                        val newIsLoadMore = hasMorePages && newItemPosition == newItems.size
                        return if (oldIsLoadMore && newIsLoadMore) {
                            oldLoadingMore == isLoadingMore
                        } else {
                            oldItems[oldItemPosition] == newItems[newItemPosition]
                        }
                    }
                },
            )
        items.clear()
        items.addAll(newItems)
        hasMore = hasMorePages
        loadingMore = isLoadingMore
        diff.dispatchUpdatesTo(this)
    }

    fun itemAt(position: Int): InlineBotResult? = items.getOrNull(position)

    fun isLoadMoreRow(position: Int): Boolean = hasMore && position == items.size

    override fun getItemId(position: Int): Long =
        if (isLoadMoreRow(position)) {
            LOAD_MORE_ITEM_ID
        } else {
            val item = items.getOrNull(position)
            if (item == null) {
                RecyclerView.NO_ID
            } else {
                val raw = 31L * item.queryId + item.id.hashCode().toLong()
                if (raw == RecyclerView.NO_ID || raw == LOAD_MORE_ITEM_ID) 1L else raw
            }
        }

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
            tvSubtitle.maxLines =
                if (itemView.hasFocus()) SUBTITLE_MAX_LINES_FOCUSED else SUBTITLE_MAX_LINES_DEFAULT
            val subtitleText = item.subtitle.resolve(itemView.context)
            if (subtitleText.isBlank()) {
                tvSubtitle.visibility = View.GONE
            } else {
                tvSubtitle.visibility = View.VISIBLE
                tvSubtitle.text = subtitleText
            }
            itemView.setOnFocusChangeListener { _, hasFocus ->
                tvSubtitle.maxLines =
                    if (hasFocus) SUBTITLE_MAX_LINES_FOCUSED else SUBTITLE_MAX_LINES_DEFAULT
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
            tvSubtitle.maxLines = SUBTITLE_MAX_LINES_DEFAULT
            tvSubtitle.visibility = View.GONE
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onFocused()
            }
            itemView.setOnClickListener {
                if (!isLoading) onSelected()
            }
        }
    }

    companion object {
        private const val LOAD_MORE_ITEM_ID = Long.MIN_VALUE
        private const val SUBTITLE_MAX_LINES_DEFAULT = 2
        private const val SUBTITLE_MAX_LINES_FOCUSED = 4
    }
}
