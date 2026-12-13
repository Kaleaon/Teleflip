// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.calls.CallLabels
import com.teleflip.app.calls.CallLogEntry
import com.teleflip.app.calls.CallOutcome

class CallLogDiffCallback : DiffUtil.ItemCallback<CallLogEntry>() {
    override fun areItemsTheSame(
        oldItem: CallLogEntry,
        newItem: CallLogEntry,
    ): Boolean = oldItem.messageId == newItem.messageId

    override fun areContentsTheSame(
        oldItem: CallLogEntry,
        newItem: CallLogEntry,
    ): Boolean = oldItem == newItem
}

class CallLogAdapter(
    private val onCallFocused: ((CallLogEntry) -> Unit)? = null,
    private val onCallSelected: (CallLogEntry) -> Unit = {},
) : RecyclerView.Adapter<CallLogAdapter.CallLogViewHolder>() {
    private val differ = BoundedListDiffer(this, CallLogDiffCallback())

    val currentList: List<CallLogEntry>
        get() = differ.currentList

    private var attachedRecyclerView: RecyclerView? = null

    override fun getItemCount(): Int = currentList.size

    fun getItemAt(position: Int): CallLogEntry? = if (position in 0 until currentList.size) currentList[position] else null

    fun getPositionForMessageId(messageId: Long): Int = currentList.indexOfFirst { it.messageId == messageId }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        attachedRecyclerView = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        super.onDetachedFromRecyclerView(recyclerView)
        if (attachedRecyclerView == recyclerView) {
            attachedRecyclerView = null
        }
    }

    fun submitList(
        newItems: List<CallLogEntry>?,
        commitCallback: Runnable? = null,
    ) {
        val rv = attachedRecyclerView
        var focusedMsgId: Long? = null
        var oldPos = -1

        if (rv != null && rv.hasFocus()) {
            val focusedChild = rv.focusedChild
            if (focusedChild != null) {
                oldPos = rv.getChildAdapterPosition(focusedChild)
                if (oldPos in 0 until currentList.size) {
                    focusedMsgId = currentList[oldPos].messageId
                }
            }
        }

        differ.submitList(
            newItems,
            Runnable {
                if (rv != null && focusedMsgId != null) {
                    val list = currentList
                    var targetPos = list.indexOfFirst { it.messageId == focusedMsgId }
                    if (targetPos == -1 && list.isNotEmpty() && oldPos != -1) {
                        targetPos = oldPos.coerceIn(0, list.size - 1)
                    }
                    if (targetPos != -1 && list.isNotEmpty()) {
                        restoreFocusTo(rv, targetPos)
                    }
                }
                commitCallback?.run()
            },
        )
    }

    private fun restoreFocusTo(
        rv: RecyclerView,
        targetPos: Int,
    ) {
        rv.post {
            val focusedChild = rv.focusedChild
            if (focusedChild != null && rv.getChildAdapterPosition(focusedChild) == targetPos) {
                return@post
            }
            rv.scrollToPosition(targetPos)
            val vh = rv.findViewHolderForAdapterPosition(targetPos)
            if (vh != null) {
                vh.itemView.requestFocus()
            } else {
                val listener =
                    object : RecyclerView.OnChildAttachStateChangeListener {
                        override fun onChildViewAttachedToWindow(view: View) {
                            if (rv.getChildAdapterPosition(view) == targetPos) {
                                view.requestFocus()
                                rv.removeOnChildAttachStateChangeListener(this)
                            }
                        }

                        override fun onChildViewDetachedFromWindow(view: View) {
                            // no-op
                        }
                    }
                rv.addOnChildAttachStateChangeListener(listener)
            }
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): CallLogViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.view_call_log_item, parent, false)
        return CallLogViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: CallLogViewHolder,
        position: Int,
    ) {
        holder.bind(currentList[position])
    }

    inner class CallLogViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivAvatar: ImageView = itemView.findViewById(R.id.iv_call_log_avatar)
        private val tvAvatar: TextView = itemView.findViewById(R.id.tv_call_log_avatar)
        private val tvPeerName: TextView = itemView.findViewById(R.id.tv_call_peer_name)
        private val tvTime: TextView = itemView.findViewById(R.id.tv_call_time)
        private val tvStatus: TextView = itemView.findViewById(R.id.tv_call_status)

        fun bind(entry: CallLogEntry) {
            val context = itemView.context
            ivAvatar.contentDescription = ContentDescriptionFormatter.getAvatarDescription(context, entry.peerName)
            ivAvatar.loadCircularAvatarOrFallback(entry.avatarFilePath, entry.avatarLetters, tvAvatar)

            tvPeerName.text = entry.peerName
            tvTime.text = entry.timeLabel
            tvStatus.text =
                CallLabels.historyStatusLabel(
                    isOutgoing = entry.isOutgoing,
                    isVideo = entry.isVideo,
                    outcome = entry.outcome,
                    durationSec = entry.durationSec,
                )

            val isMissedOrDeclined =
                entry.outcome == CallOutcome.MISSED || entry.outcome == CallOutcome.DECLINED
            val statusColorRes = if (isMissedOrDeclined) R.color.text_error else R.color.text_secondary
            tvStatus.setTextColor(ContextCompat.getColor(context, statusColorRes))

            itemView.setOnClickListener {
                onCallSelected(entry)
            }
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    onCallFocused?.invoke(entry)
                }
            }
        }
    }
}
