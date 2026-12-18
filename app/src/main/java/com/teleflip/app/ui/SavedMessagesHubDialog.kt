// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R

data class SavedHubRow(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val action: () -> Unit,
)

/**
 * Keypad-first Saved Messages hub dialog matching the approved
 * TeleFlip Dark/Light Saved Messages mockup: warm gold paged header,
 * 1–9 numbered rows with optional subtitle preview, D-pad & digit
 * selection, Left/Right paging, and Options / Select / Back softkeys.
 */
class SavedMessagesHubDialog(
    context: Context,
    private var items: List<SavedHubRow>,
    private var totalCountLabel: String = "",
    private var statusMessage: String? = null,
    private val onOptions: (() -> Unit)? = null,
    private val onCancel: (() -> Unit)? = null,
) : BaseDialog(context) {
    private var recyclerView: RecyclerView? = null
    internal var currentPage: Int = 0
        private set

    private val pageCount: Int
        get() = ((items.size + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)

    private val visibleItems: List<SavedHubRow>
        get() = items.drop(currentPage * PAGE_SIZE).take(PAGE_SIZE)

    fun updateContent(
        newItems: List<SavedHubRow>,
        newCountLabel: String = totalCountLabel,
        newStatus: String? = statusMessage,
    ) {
        items = newItems
        totalCountLabel = newCountLabel
        statusMessage = newStatus
        currentPage = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        if (isShowing) {
            renderPage(preserveFocus = true)
        }
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_saved_messages_hub)

        val rv = findViewById<RecyclerView>(R.id.rv_saved_hub_items)
        recyclerView = rv
        rv?.layoutManager = LinearLayoutManager(context)
        rv?.itemAnimator = null
        rv?.adapter = HubAdapter()

        renderPage(preserveFocus = false)
        setupSoftkeys(
            left = if (onOptions != null) "Options" else "",
            center = "Select",
            right = "Back",
            onLeft = {
                if (onOptions != null) {
                    dismiss()
                    onOptions.invoke()
                }
            },
            onCenter = { activateFocusedRow() },
            onRight = {
                onCancel?.invoke()
                dismiss()
            },
        )
    }

    override fun onBackPressed() {
        onCancel?.invoke()
        dismiss()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val handled =
            when {
                isPageKey(keyCode) && pageCount > 1 -> handlePageKey(keyCode, event)
                keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> handleDigitKey(keyCode, event)
                else -> false
            }
        return handled || super.onKeyDown(keyCode, event)
    }

    private fun isPageKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_POUND ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_STAR

    private fun handlePageKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.repeatCount == 0) {
            val step = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_POUND) 1 else -1
            currentPage = (currentPage + step + pageCount) % pageCount
            renderPage(preserveFocus = false)
        }
        return true
    }

    private fun handleDigitKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.repeatCount > 0) return true
        val index = keyCode - KeyEvent.KEYCODE_1
        return if (index in visibleItems.indices) {
            val row = visibleItems[index]
            dismiss()
            row.action.invoke()
            true
        } else {
            false
        }
    }

    private fun activateFocusedRow() {
        val rv = recyclerView ?: return
        val focused = currentFocus ?: window?.decorView?.findFocus()
        val vh = focused?.let { rv.findContainingViewHolder(it) }
        val pos = vh?.bindingAdapterPosition ?: 0
        if (pos in visibleItems.indices) {
            val row = visibleItems[pos]
            dismiss()
            row.action.invoke()
        }
    }

    private fun renderPage(preserveFocus: Boolean) {
        val titleText =
            if (pageCount > 1) {
                "🔖 Saved Messages · Page ${currentPage + 1}/$pageCount"
            } else {
                "🔖 Saved Messages"
            }
        findViewById<TextView>(R.id.tv_saved_hub_title)?.text = titleText

        val tvCount = findViewById<TextView>(R.id.tv_saved_hub_count)
        tvCount?.text = totalCountLabel
        tvCount?.visibility = if (totalCountLabel.isNotBlank()) View.VISIBLE else View.GONE

        val tvStatus = findViewById<TextView>(R.id.tv_saved_hub_status)
        tvStatus?.text = statusMessage.orEmpty()
        tvStatus?.visibility = if (!statusMessage.isNullOrBlank()) View.VISIBLE else View.GONE

        val hintText =
            if (pageCount > 1) {
                "◄/►: Pages · 1–9: Select · RSK: Back"
            } else {
                "1–9: Select · RSK: Back"
            }
        findViewById<TextView>(R.id.tv_saved_hub_hint)?.text = hintText

        val rv = recyclerView ?: return
        val focusedPos =
            if (preserveFocus) {
                val focused = currentFocus ?: window?.decorView?.findFocus()
                focused?.let { rv.findContainingViewHolder(it)?.bindingAdapterPosition } ?: 0
            } else {
                0
            }
        rv.adapter?.notifyDataSetChanged()
        val targetPos = focusedPos.coerceIn(0, (visibleItems.size - 1).coerceAtLeast(0))
        if (!preserveFocus) {
            rv.scrollToPosition(0)
        }
        rv.post {
            rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
        }
    }

    private inner class HubAdapter : RecyclerView.Adapter<HubAdapter.RowViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): RowViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_saved_messages_hub, parent, false)
            return RowViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: RowViewHolder,
            position: Int,
        ) {
            val row = visibleItems[position]
            val numberedTitle = "${position + 1}. ${row.title}"
            holder.tvTitle.text = numberedTitle
            if (row.subtitle.isNotBlank()) {
                holder.tvSubtitle.text = row.subtitle
                holder.tvSubtitle.visibility = View.VISIBLE
                holder.itemView.contentDescription = "$numberedTitle, ${row.subtitle}"
            } else {
                holder.tvSubtitle.visibility = View.GONE
                holder.itemView.contentDescription = numberedTitle
            }
            holder.itemView.setOnClickListener {
                dismiss()
                row.action.invoke()
            }
        }

        override fun getItemCount(): Int = visibleItems.size

        inner class RowViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvTitle: TextView = view.findViewById(R.id.tv_saved_hub_row_title)
            val tvSubtitle: TextView = view.findViewById(R.id.tv_saved_hub_row_subtitle)
        }
    }

    companion object {
        private const val PAGE_SIZE = 9
    }
}
