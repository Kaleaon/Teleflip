package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import com.teleflip.app.R
import com.teleflip.app.media.TgsDecoder
import java.io.File

class EmojiGridAdapter(
    entries: List<EmojiPickerEntry>,
    private val onItemClick: (EmojiPickerEntry) -> Unit,
    private val onItemFocused: (Int) -> Unit = {},
    private val onItemBound: (Int, EmojiPickerEntry) -> Unit = { _, _ -> },
) : RecyclerView.Adapter<EmojiGridAdapter.ViewHolder>() {
    private val items: MutableList<EmojiPickerEntry> = entries.toMutableList()

    fun getItemOrNull(position: Int): EmojiPickerEntry? = items.getOrNull(position)

    fun updateFilePath(
        fileId: Int,
        filePath: String,
    ): Boolean {
        var updated = false
        for (index in items.indices) {
            val entry = items[index]
            if (entry is EmojiPickerEntry.Custom && entry.sticker.fileId == fileId) {
                items[index] = entry.copy(sticker = entry.sticker.copy(filePath = filePath))
                notifyItemChanged(index, PAYLOAD_THUMBNAIL)
                updated = true
            }
        }
        return updated
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_emoji_grid, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.any { it == PAYLOAD_THUMBNAIL }) {
            holder.bindEntry(items[position])
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
    ) {
        val entry = items[position]
        holder.bindEntry(entry)
        onItemBound(position, entry)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.clearImage()
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivCustomEmoji: ImageView = view.findViewById(R.id.iv_emoji_custom)
        val tvGlyph: TextView = view.findViewById(R.id.tv_emoji_glyph)
        private var boundEntry: EmojiPickerEntry? = null

        init {
            view.setOnClickListener {
                boundEntry?.let(onItemClick)
            }
            view.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onItemFocused(pos)
                    }
                }
            }
        }

        fun bindEntry(entry: EmojiPickerEntry) {
            boundEntry = entry
            when (entry) {
                is EmojiPickerEntry.Unicode -> {
                    clearImage()
                    ivCustomEmoji.visibility = View.GONE
                    tvGlyph.visibility = View.VISIBLE
                    tvGlyph.text = entry.emoji
                    itemView.contentDescription =
                        ContentDescriptionFormatter.getSymbolDescription(itemView.context, entry.emoji)
                }
                is EmojiPickerEntry.Custom -> {
                    val sticker = entry.sticker
                    val glyph = sticker.emoji.ifBlank { CustomEmojiDraftTracker.DEFAULT_CUSTOM_EMOJI_GLYPH }
                    itemView.contentDescription =
                        if (sticker.setName.isNotBlank()) "$glyph ${sticker.setName}" else glyph
                    val path = sticker.filePath
                    if (!path.isNullOrBlank()) {
                        val sizePx = (CUSTOM_EMOJI_SIZE_DP * itemView.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                        ivCustomEmoji.visibility = View.VISIBLE
                        tvGlyph.visibility = View.GONE
                        ivCustomEmoji.load(File(path)) {
                            size(sizePx, sizePx)
                            setParameter(TgsDecoder.PARAM_STATIC_FRAME, true)
                            listener(
                                onError = { _, _ ->
                                    ivCustomEmoji.setImageDrawable(null)
                                    showFallback(glyph)
                                },
                            )
                        }
                    } else {
                        clearImage()
                        showFallback(glyph)
                    }
                }
            }
        }

        fun clearImage() {
            ivCustomEmoji.dispose()
            ivCustomEmoji.setImageDrawable(null)
        }

        private fun showFallback(glyph: String) {
            ivCustomEmoji.visibility = View.GONE
            tvGlyph.visibility = View.VISIBLE
            tvGlyph.text = glyph
        }
    }

    companion object {
        private const val PAYLOAD_THUMBNAIL = "PAYLOAD_THUMBNAIL"
        private const val CUSTOM_EMOJI_SIZE_DP = 32
    }
}
