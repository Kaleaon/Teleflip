package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.GroupCallParticipantModel

class GroupCallParticipantAdapter(
    private val onParticipantFocused: (GroupCallParticipantModel) -> Unit,
    private val onParticipantClicked: (GroupCallParticipantModel) -> Unit,
) : ListAdapter<GroupCallParticipantModel, GroupCallParticipantAdapter.ViewHolder>(DIFF) {
    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ViewHolder {
        val view =
            LayoutInflater
                .from(parent.context)
                .inflate(R.layout.item_group_call_participant, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
    ) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvAvatar: TextView = itemView.findViewById(R.id.tv_participant_avatar)
        private val tvName: TextView = itemView.findViewById(R.id.tv_participant_name)
        private val tvStatus: TextView = itemView.findViewById(R.id.tv_participant_status)

        fun bind(item: GroupCallParticipantModel) {
            val ctx = itemView.context
            tvAvatar.text = item.avatarLetters
            tvName.text = item.displayName

            val (statusRes, colorAttr) =
                when {
                    item.isSpeaking -> R.string.group_voice_chat_participant_speaking to R.attr.tfTextAccent
                    item.isHandRaised -> R.string.group_voice_chat_participant_hand_raised to R.attr.tfFocusGold
                    item.isEffectivelyMuted -> R.string.group_voice_chat_participant_muted to R.attr.tfTextSecondary
                    else -> R.string.group_voice_chat_participant_listening to R.attr.tfTextSecondary
                }
            tvStatus.setText(statusRes)
            tvStatus.setTextColor(ThemeApplier.resolveColor(ctx, colorAttr))
            tvAvatar.setTextColor(
                ThemeApplier.resolveColor(
                    ctx,
                    if (item.isSpeaking || item.isHandRaised) colorAttr else R.attr.tfTextPrimary,
                ),
            )

            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onParticipantFocused(item)
            }
            itemView.setOnClickListener {
                onParticipantClicked(item)
            }
        }
    }

    companion object {
        private val DIFF =
            object : DiffUtil.ItemCallback<GroupCallParticipantModel>() {
                override fun areItemsTheSame(
                    oldItem: GroupCallParticipantModel,
                    newItem: GroupCallParticipantModel,
                ): Boolean = oldItem.key == newItem.key

                override fun areContentsTheSame(
                    oldItem: GroupCallParticipantModel,
                    newItem: GroupCallParticipantModel,
                ): Boolean = oldItem == newItem
            }
    }
}
