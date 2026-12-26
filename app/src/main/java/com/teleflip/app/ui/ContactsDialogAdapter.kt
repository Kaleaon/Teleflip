// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.res.ColorStateList
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ContactModel
import com.teleflip.app.telegram.formatLastSeenMillis

/**
 * RecyclerView adapter for [ContactsDialog] rendering 1-based numbered contact
 * rows with online/offline status dots and focused action hints.
 */
internal class ContactsDialogAdapter(
    private val onContactSelected: (ContactModel, String) -> Unit,
) : RecyclerView.Adapter<ContactsDialogAdapter.ContactViewHolder>() {
    private var items: List<ContactModel> = emptyList()

    fun submitList(contacts: List<ContactModel>) {
        items = contacts
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): ContactModel? = items.getOrNull(position)

    fun currentItems(): List<ContactModel> = items

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ContactViewHolder {
        val view =
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_contact_row, parent, false)
        return ContactViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ContactViewHolder,
        position: Int,
    ) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    inner class ContactViewHolder(
        itemView: View,
    ) : RecyclerView.ViewHolder(itemView) {
        private val statusDot: View = itemView.findViewById(R.id.view_contact_status_dot)
        private val tvName: TextView = itemView.findViewById(R.id.tv_contact_name)
        private val tvSubtitle: TextView = itemView.findViewById(R.id.tv_contact_subtitle)
        private val tvRowHint: TextView = itemView.findViewById(R.id.tv_contact_row_hint)

        fun bind(
            contact: ContactModel,
            position: Int,
        ) {
            val ctx = itemView.context
            val displayName = ContactsFilterPolicy.displayName(contact)
            val numberPrefix = "${position + 1}. "
            tvName.text = "$numberPrefix$displayName"

            val lastSeenLabel =
                if (!contact.isOnline && contact.lastSeenMillis != null) {
                    formatLastSeenMillis(
                        contact.lastSeenMillis,
                        is24Hour = DateFormat.is24HourFormat(ctx),
                    )
                } else {
                    null
                }
            val subtitle = ContactsFilterPolicy.formatSubtitle(contact, lastSeenLabel)
            if (subtitle.isNotEmpty()) {
                tvSubtitle.text = subtitle
                tvSubtitle.visibility = View.VISIBLE
            } else {
                tvSubtitle.visibility = View.GONE
            }

            val dotColor =
                ContextCompat.getColor(
                    ctx,
                    if (contact.isOnline) R.color.online_indicator else R.color.offline_indicator,
                )
            statusDot.backgroundTintList = ColorStateList.valueOf(dotColor)

            tvRowHint.visibility = if (itemView.hasFocus()) View.VISIBLE else View.GONE
            itemView.onFocusChangeListener =
                View.OnFocusChangeListener { _, hasFocus ->
                    tvRowHint.visibility = if (hasFocus) View.VISIBLE else View.GONE
                }

            itemView.contentDescription =
                if (subtitle.isNotEmpty()) "$displayName, $subtitle" else displayName
            itemView.setOnClickListener { onContactSelected(contact, displayName) }
        }
    }
}
