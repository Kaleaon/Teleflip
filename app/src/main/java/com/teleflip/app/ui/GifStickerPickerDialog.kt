package com.teleflip.app.ui

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaSearchPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.telegram.TelegramManager
import java.io.File

data class PickerItem(
    val id: String,
    val title: String,
    val emoji: String = "",
    val filePath: String? = null,
    val fileId: Int = 0,
    val isGif: Boolean = false,
    val rawSticker: StickerItem? = null,
    val rawGif: SavedGifItem? = null,
)

data class PickerPack(
    val title: String,
    val isGif: Boolean,
    val items: List<PickerItem>,
    val searchQuery: String? = null,
    val isSearching: Boolean = false,
)

class GifStickerPickerDialog(
    context: Context,
    private val chat: ChatModel,
    private val telegramManager: TelegramManager,
    private val initialIsGif: Boolean = true,
    private val onSendSticker: ((StickerItem) -> Unit)? = null,
    private val onSendGif: ((SavedGifItem) -> Unit)? = null,
) : BaseDialog(context) {
    internal val packs = mutableListOf<PickerPack>()
    internal var currentPackIndex: Int = 0
        private set

    internal val packCount: Int
        get() = packs.size

    internal val currentPack: PickerPack?
        get() = packs.getOrNull(currentPackIndex)

    private var adapter: PickerGridAdapter? = null

    companion object {
        private const val GRID_COLUMNS = 3

        private val REACTION_GIFS =
            listOf(
                "🎉 Party / Celebration",
                "👋 Hello / Wave",
                "👏 Applause / Bravo",
                "🤣 Laughing Out Loud",
                "👍 Thumbs Up",
                "🔥 Fire / Awesome",
                "💃 Dance / Groove",
                "🤝 Deal / Handshake",
            )

        private val POPULAR_STICKERS =
            listOf(
                "👍" to "Thumbs Up",
                "❤️" to "Red Heart",
                "😂" to "Laughing",
                "🔥" to "Fire",
                "🎉" to "Celebrate",
                "🙏" to "Thank You",
                "😎" to "Cool",
                "🚀" to "Rocket",
                "👏" to "Applause",
                "💯" to "100",
                "🤔" to "Thinking",
                "😢" to "Crying",
            )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_gif_sticker_picker)

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        buildInitialPacks()

        setupSoftkeys(
            left = "Prev",
            center = "Send",
            right = "Next",
            onLeft = { prevPack() },
            onCenter = { sendFocusedItem() },
            onRight = { nextPack() },
        )

        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)
        rv?.layoutManager = GridLayoutManager(context, GRID_COLUMNS)
        adapter =
            PickerGridAdapter(emptyList()) { item ->
                sendItem(item)
            }
        rv?.adapter = adapter

        updatePackDisplay()
        loadRemotePacks()
    }

    private fun buildInitialPacks() {
        packs.clear()

        // 1. Saved GIFs Pack
        val localGifs = telegramManager.getLocalSavedGifs()
        val savedGifItems =
            localGifs.mapIndexed { idx, gif ->
                PickerItem(
                    id = "saved_gif_${gif.fileId}_$idx",
                    title = gif.caption.ifBlank { "GIF #${idx + 1}" },
                    filePath = gif.filePath,
                    fileId = gif.fileId,
                    isGif = true,
                    rawGif = gif,
                )
            }
        packs.add(PickerPack("Saved GIFs", isGif = true, items = savedGifItems))

        // 2. Popular Reaction GIFs Pack
        val reactionItems =
            REACTION_GIFS.mapIndexed { idx, title ->
                PickerItem(
                    id = "reaction_gif_$idx",
                    title = title,
                    isGif = true,
                )
            }
        packs.add(PickerPack("Reaction GIFs", isGif = true, items = reactionItems))

        // 3. Saved Stickers Pack
        val localStickers = telegramManager.getLocalSavedStickers()
        val savedStickerItems =
            localStickers.mapIndexed { idx, st ->
                PickerItem(
                    id = "saved_sticker_${st.fileId}_$idx",
                    title = if (st.emoji.isNotBlank()) "${st.emoji} Sticker" else "Sticker #${idx + 1}",
                    emoji = st.emoji,
                    filePath = st.filePath,
                    fileId = st.fileId,
                    isGif = false,
                    rawSticker = st,
                )
            }
        packs.add(PickerPack("Saved Stickers", isGif = false, items = savedStickerItems))

        // 4. Popular Emoji Stickers Pack
        val popularStickerItems =
            POPULAR_STICKERS.mapIndexed { idx, (emoji, name) ->
                PickerItem(
                    id = "popular_sticker_$idx",
                    title = "$emoji $name",
                    emoji = emoji,
                    isGif = false,
                )
            }
        packs.add(PickerPack("Popular Stickers", isGif = false, items = popularStickerItems))

        // Select initial pack index based on whether opened as GIF or Sticker
        currentPackIndex =
            if (initialIsGif) {
                0
            } else {
                val stickerIndex = packs.indexOfFirst { !it.isGif }
                if (stickerIndex >= 0) stickerIndex else 0
            }
    }

    private fun loadRemotePacks() {
        telegramManager.loadSavedGifs { gifs ->
            if (gifs.isNotEmpty()) {
                val packIdx = packs.indexOfFirst { it.title == "Saved GIFs" }
                val items =
                    gifs.mapIndexed { idx, gif ->
                        PickerItem(
                            id = "saved_gif_${gif.fileId}_$idx",
                            title = gif.caption.ifBlank { "GIF #${idx + 1}" },
                            filePath = gif.filePath,
                            fileId = gif.fileId,
                            isGif = true,
                            rawGif = gif,
                        )
                    }
                if (packIdx >= 0) {
                    packs[packIdx] = PickerPack("Saved GIFs", isGif = true, items = items)
                    if (currentPackIndex == packIdx) {
                        updatePackDisplay()
                    }
                }
            }
        }

        telegramManager.loadSavedStickers { stickers ->
            if (stickers.isNotEmpty()) {
                val packIdx = packs.indexOfFirst { it.title == "Saved Stickers" }
                val items =
                    stickers.mapIndexed { idx, st ->
                        PickerItem(
                            id = "saved_st_${st.fileId}_$idx",
                            title = if (st.emoji.isNotBlank()) "${st.emoji} Sticker" else "Sticker #${idx + 1}",
                            emoji = st.emoji,
                            filePath = st.filePath,
                            fileId = st.fileId,
                            isGif = false,
                            rawSticker = st,
                        )
                    }
                if (packIdx >= 0) {
                    packs[packIdx] = PickerPack("Saved Stickers", isGif = false, items = items)
                    if (currentPackIndex == packIdx) {
                        updatePackDisplay()
                    }
                }
            }
        }

        telegramManager.loadInstalledStickers { sets ->
            if (sets.isNotEmpty()) {
                val installedPacks =
                    sets.map { set ->
                        val items =
                            set.stickers.mapIndexed { idx, st ->
                                PickerItem(
                                    id = "set_${set.id}_${st.fileId}_$idx",
                                    title = if (st.emoji.isNotBlank()) "${st.emoji} ${st.setName}" else "Sticker #${idx + 1}",
                                    emoji = st.emoji,
                                    filePath = st.filePath,
                                    fileId = st.fileId,
                                    isGif = false,
                                    rawSticker = st,
                                )
                            }
                        PickerPack("📦 ${set.title}", isGif = false, items = items)
                    }
                // Insert installed packs before Popular Stickers
                val popularIdx = packs.indexOfLast { it.title == "Popular Stickers" }
                val insertAt = if (popularIdx >= 0) popularIdx else packs.size
                packs.addAll(insertAt, installedPacks)
                updatePackDisplay()
            }
        }
    }

    internal fun nextPack() {
        if (packs.isEmpty()) return
        currentPackIndex = (currentPackIndex + 1) % packs.size
        updatePackDisplay()
    }

    internal fun prevPack() {
        if (packs.isEmpty()) return
        currentPackIndex = (currentPackIndex - 1 + packs.size) % packs.size
        updatePackDisplay()
    }

    /** '*' opens keyword search for whichever kind of pack is showing. */
    private fun openSearch() {
        val isGif = currentPack?.isGif ?: initialIsGif
        KeypadTextDialog(
            context = context,
            title = if (isGif) "Search GIFs" else "Search stickers",
            submitLabel = "Search",
        ) { raw -> performSearch(raw, isGif) }.show()
    }

    internal fun performSearch(
        rawQuery: String,
        isGif: Boolean,
    ) {
        val query = MediaSearchPolicy.normalizeQuery(rawQuery)
        if (query.isEmpty()) return
        showSearchPack(
            PickerPack(
                title = MediaSearchPolicy.packTitle(isGif, query),
                isGif = isGif,
                items = emptyList(),
                searchQuery = query,
                isSearching = true,
            ),
        )
        if (isGif) {
            telegramManager.searchInlineGifs(query, chat.id) { gifs ->
                val items =
                    gifs.mapIndexed { idx, gif ->
                        PickerItem(
                            id = "search_gif_${gif.fileId}_$idx",
                            title = gif.caption.ifBlank { "GIF #${idx + 1}" },
                            filePath = gif.filePath,
                            fileId = gif.fileId,
                            isGif = true,
                            rawGif = gif,
                        )
                    }
                showSearchPack(searchPack(isGif, query, items))
            }
        } else {
            telegramManager.searchStickers(query) { stickers ->
                val items =
                    stickers.mapIndexed { idx, st ->
                        PickerItem(
                            id = "search_st_${st.fileId}_$idx",
                            title = if (st.emoji.isNotBlank()) "${st.emoji} Sticker" else "Sticker #${idx + 1}",
                            emoji = st.emoji,
                            filePath = st.filePath,
                            fileId = st.fileId,
                            isGif = false,
                            rawSticker = st,
                        )
                    }
                showSearchPack(searchPack(isGif, query, items))
            }
        }
    }

    private fun searchPack(
        isGif: Boolean,
        query: String,
        items: List<PickerItem>,
    ): PickerPack =
        PickerPack(
            title = MediaSearchPolicy.packTitle(isGif, query),
            isGif = isGif,
            items = items,
            searchQuery = query,
        )

    /** One search pack at a time: a new search replaces the old one. */
    private fun showSearchPack(pack: PickerPack) {
        val existing = packs.indexOfFirst { it.searchQuery != null }
        if (existing >= 0) {
            packs[existing] = pack
            currentPackIndex = existing
        } else {
            packs.add(0, pack)
            currentPackIndex = 0
        }
        updatePackDisplay()
    }

    private fun updatePackDisplay() {
        val pack = currentPack ?: return
        val titleView = findViewById<TextView>(R.id.tv_picker_title)
        val packNameView = findViewById<TextView>(R.id.tv_picker_pack_name)
        val emptyView = findViewById<TextView>(R.id.tv_picker_empty)
        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)

        titleView?.text = "Pack ${currentPackIndex + 1}/${packs.size}"
        packNameView?.text = pack.title

        if (pack.items.isEmpty()) {
            emptyView?.visibility = View.VISIBLE
            emptyView?.text =
                when {
                    pack.isSearching -> "Searching…"
                    pack.searchQuery != null -> MediaSearchPolicy.emptyText(pack.isGif, pack.searchQuery)
                    else -> "No ${if (pack.isGif) "GIFs" else "stickers"} saved yet"
                }
            adapter?.submitItems(emptyList())
        } else {
            emptyView?.visibility = View.GONE
            adapter?.submitItems(pack.items)
            rv?.scrollToPosition(0)
            rv?.post {
                rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }
    }

    private fun focusedItem(): PickerItem? {
        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)
        val pack = currentPack ?: return null
        if (pack.items.isEmpty()) return null

        val focused = rv?.findFocus()
        if (rv != null && focused != null) {
            val vh = rv.findContainingViewHolder(focused)
            val pos = vh?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
            if (pos in pack.items.indices) {
                return pack.items[pos]
            }
        }
        return pack.items.firstOrNull()
    }

    internal fun sendFocusedItem() {
        focusedItem()?.let { sendItem(it) }
    }

    /**
     * Every GIF gets a popup: Center on a GIF in the picker previews it
     * full-screen and animated before sending; Center in the preview sends
     * it, Back closes the preview without sending.
     */
    private fun showGifPreview(item: PickerItem) {
        val path = item.filePath ?: return
        val preview = Dialog(context)
        val container =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 16, 16, 16)
            }
        val title =
            TextView(context).apply {
                text = item.title.ifBlank { "GIF" }
                textSize = 18f
            }
        val image =
            ImageView(context).apply {
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1f,
                    )
                scaleType = ImageView.ScaleType.FIT_CENTER
                load(File(path))
            }
        val hint =
            TextView(context).apply {
                text = "Center: Send • Back: Close"
                textSize = 14f
            }
        container.addView(title)
        container.addView(image)
        container.addView(hint)
        preview.setContentView(container)
        preview.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) {
                false
            } else if (SoftkeyUtils.isCenterKey(keyCode) || keyCode == KeyEvent.KEYCODE_CALL) {
                preview.dismiss()
                sendItem(item)
                true
            } else if (keyCode == KeyEvent.KEYCODE_BACK || SoftkeyUtils.isSoftRightKey(keyCode)) {
                preview.dismiss()
                true
            } else {
                false
            }
        }
        preview.show()
    }

    private fun sendItem(item: PickerItem) {
        dismiss()
        if (item.isGif) sendGifItem(item) else sendStickerItem(item)
    }

    private fun sendGifItem(item: PickerItem) {
        if (onSendGif != null) {
            onSendGif.invoke(item.rawGif ?: SavedGifItem(item.fileId, item.filePath, 0, item.title))
            return
        }
        val route =
            MediaSearchPolicy.gifSendRoute(
                queryId = item.rawGif?.queryId ?: 0L,
                resultId = item.rawGif?.resultId.orEmpty(),
                fileId = item.fileId,
                filePath = item.filePath,
            )
        when (route) {
            MediaSearchPolicy.GifSendRoute.INLINE_RESULT ->
                telegramManager.sendInlineQueryResult(
                    chat.id,
                    item.rawGif?.queryId ?: 0L,
                    item.rawGif?.resultId.orEmpty(),
                )
            MediaSearchPolicy.GifSendRoute.SAVED_ANIMATION ->
                telegramManager.sendSavedAnimation(
                    chat.id,
                    item.fileId,
                    item.rawGif?.durationSeconds ?: 0,
                    item.title,
                )
            MediaSearchPolicy.GifSendRoute.DOCUMENT ->
                telegramManager.sendDocument(chat.id, item.filePath.orEmpty(), item.title)
            MediaSearchPolicy.GifSendRoute.TEXT ->
                telegramManager.sendMessage(chat.id, "🎞️ [${item.title}]")
        }
    }

    private fun sendStickerItem(item: PickerItem) {
        if (onSendSticker != null) {
            onSendSticker.invoke(item.rawSticker ?: StickerItem(item.fileId, item.emoji, item.filePath, item.title))
        } else if (item.fileId > 0) {
            telegramManager.sendSticker(chat.id, item.fileId, item.emoji)
        } else if (item.emoji.isNotBlank()) {
            telegramManager.sendStickerEmoji(chat.id, item.emoji)
        } else if (!item.filePath.isNullOrBlank()) {
            telegramManager.sendLocalSticker(chat.id, item.filePath)
        } else {
            telegramManager.sendMessage(chat.id, item.title)
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

        return when {
            SoftkeyUtils.isSoftLeftKey(keyCode) -> {
                prevPack()
                true
            }
            SoftkeyUtils.isSoftRightKey(keyCode) -> {
                nextPack()
                true
            }
            SoftkeyUtils.isCenterKey(keyCode) || keyCode == KeyEvent.KEYCODE_CALL -> {
                val item = focusedItem()
                if (item != null && item.isGif && !item.filePath.isNullOrBlank()) {
                    showGifPreview(item)
                } else {
                    sendFocusedItem()
                }
                true
            }
            keyCode == KeyEvent.KEYCODE_STAR || keyCode == KeyEvent.KEYCODE_SEARCH -> {
                openSearch()
                true
            }
            keyCode == KeyEvent.KEYCODE_BACK -> {
                dismiss()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onBackPressed() {
        dismiss()
    }

    private class PickerGridAdapter(
        private var items: List<PickerItem>,
        private val onItemClick: (PickerItem) -> Unit,
    ) : RecyclerView.Adapter<PickerGridAdapter.PickerViewHolder>() {
        fun submitItems(newItems: List<PickerItem>) {
            this.items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): PickerViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_gif_sticker_picker, parent, false)
            return PickerViewHolder(view, onItemClick)
        }

        override fun onBindViewHolder(
            holder: PickerViewHolder,
            position: Int,
        ) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        class PickerViewHolder(
            itemView: View,
            private val onItemClick: (PickerItem) -> Unit,
        ) : RecyclerView.ViewHolder(itemView) {
            private val ivThumb: ImageView = itemView.findViewById(R.id.iv_picker_thumb)
            private val tvEmoji: TextView = itemView.findViewById(R.id.tv_picker_emoji)
            private val tvCaption: TextView = itemView.findViewById(R.id.tv_picker_caption)

            fun bind(item: PickerItem) {
                tvCaption.text = item.title

                val path = item.filePath
                if (!path.isNullOrBlank() && File(path).exists()) {
                    ivThumb.visibility = View.VISIBLE
                    tvEmoji.visibility = View.GONE
                    ivThumb.load(File(path))
                } else if (item.emoji.isNotBlank()) {
                    ivThumb.visibility = View.GONE
                    tvEmoji.visibility = View.VISIBLE
                    tvEmoji.text = item.emoji
                } else {
                    ivThumb.visibility = View.GONE
                    tvEmoji.visibility = View.VISIBLE
                    tvEmoji.text = if (item.isGif) "🎞️" else "🎨"
                }

                itemView.contentDescription = item.title
                itemView.setOnClickListener {
                    onItemClick(item)
                }
            }
        }
    }
}
