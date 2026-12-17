package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityActionListener
import com.teleflip.app.accessibility.AccessibilityActionManager
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchFilterPolicy

class MessageSearchResultAdapter(
    private val onItemClick: (MessageSearchResult) -> Unit,
    private val onSearchResultAccessibilityAction: ((actionId: Int, result: MessageSearchResult) -> Boolean)? = null,
    private val isChatScoped: Boolean = false,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    companion object {
        const val VIEW_TYPE_ITEM = 0
        const val VIEW_TYPE_LOADING = 1
    }

    private val items = mutableListOf<MessageSearchResult>()

    private val searchResultAccessibilityActionListener =
        AccessibilityActionListener<MessageSearchResult> { actionId, searchResult ->
            if (actionId == R.id.action_search_jump) {
                onItemClick(searchResult)
                true
            } else {
                onSearchResultAccessibilityAction?.invoke(actionId, searchResult) ?: false
            }
        }

    var isLoadingMore: Boolean = false
        private set

    fun submitList(newItems: List<MessageSearchResult>) {
        isLoadingMore = false
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun addMoreItems(moreItems: List<MessageSearchResult>) {
        if (moreItems.isEmpty()) return
        val start = items.size
        items.addAll(moreItems)
        notifyItemRangeInserted(start, moreItems.size)
    }

    fun setLoadingMore(show: Boolean) {
        if (isLoadingMore == show) return
        if (show) {
            isLoadingMore = true
            notifyItemInserted(items.size)
        } else {
            isLoadingMore = false
            notifyItemRemoved(items.size)
        }
    }

    fun getItemAt(position: Int): MessageSearchResult? {
        return items.getOrNull(position)
    }

    override fun getItemViewType(position: Int): Int {
        return if (isLoadingMore && position == items.size) {
            VIEW_TYPE_LOADING
        } else {
            VIEW_TYPE_ITEM
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_LOADING) {
            val view = inflater.inflate(R.layout.item_search_message_loading, parent, false)
            LoadingViewHolder(view)
        } else {
            val view = inflater.inflate(R.layout.view_search_message_item, parent, false)
            ViewHolder(view)
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
    ) {
        if (holder is ViewHolder && position < items.size) {
            holder.bind(items[position])
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        if (holder is ViewHolder) {
            AccessibilityActionManager.clearActions(holder.itemView)
        }
    }

    override fun getItemCount(): Int = items.size + if (isLoadingMore) 1 else 0

    class LoadingViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView)

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_search_chat_title)
        private val tvTime: TextView = itemView.findViewById(R.id.tv_search_message_time)
        private val tvAttachment: TextView = itemView.findViewById(R.id.tv_search_message_attachment)
        private val tvSnippet: TextView = itemView.findViewById(R.id.tv_search_message_snippet)

        fun bind(item: MessageSearchResult) {
            val sender = item.senderName.trim()
            val titleText =
                if (isChatScoped) {
                    sender.ifBlank { item.chatTitle }
                } else if (sender.isNotBlank() && sender != item.chatTitle) {
                    "${item.chatTitle} · $sender"
                } else {
                    item.chatTitle
                }
            val calendarDate =
                item.dateLabel.ifBlank {
                    SearchFilterPolicy.formatCalendarDate(item.dateMillis)
                }
            val timestampText =
                listOf(calendarDate, item.time.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")

            tvTitle.text = titleText
            tvTime.text = timestampText

            val summary = item.attachmentSummary.trim()
            if (summary.isNotEmpty()) {
                tvAttachment.visibility = View.VISIBLE
                tvAttachment.text = summary
            } else {
                tvAttachment.visibility = View.GONE
                tvAttachment.text = ""
            }

            val snippetText = item.text.trim()
            if (snippetText.isNotEmpty() && snippetText != summary) {
                tvSnippet.visibility = View.VISIBLE
                tvSnippet.text = snippetText
            } else if (summary.isEmpty()) {
                tvSnippet.visibility = View.VISIBLE
                tvSnippet.text = snippetText
            } else {
                tvSnippet.visibility = View.GONE
                tvSnippet.text = ""
            }

            itemView.contentDescription =
                listOf(titleText, timestampText, summary, snippetText)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(", ")

            itemView.setOnClickListener {
                onItemClick(item)
            }

            AccessibilityActionManager.bindActions(itemView, item, searchResultAccessibilityActionListener)
        }
    }
}
