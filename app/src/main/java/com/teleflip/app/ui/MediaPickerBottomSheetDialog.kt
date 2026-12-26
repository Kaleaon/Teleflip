package com.teleflip.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.tabs.TabLayout
import com.teleflip.app.R
import com.teleflip.app.model.MediaSearchPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

class MediaPickerBottomSheetDialog : BottomSheetDialogFragment() {
    private var chatId: Long = 0L
    private var replyToMessageId: Long = 0L
    private var onReplyConsumed: (() -> Unit)? = null
    private var telegramManager: TelegramManager? = null

    private lateinit var tabLayoutMedia: TabLayout
    private lateinit var etGifSearch: EditText
    private lateinit var tabLayoutStickerPacks: TabLayout
    private lateinit var rvMediaGrid: RecyclerView
    private lateinit var pbMediaLoading: ProgressBar
    private lateinit var tvEmptyState: TextView
    private lateinit var tvEmptyHint: TextView
    private lateinit var btnShowSavedGifs: Button

    private var currentTabPosition: Int = TAB_STICKERS

    private var installedStickerSets: List<StickerSetModel> = emptyList()
    private var activeStickerPackIndex: Int = 0

    private var savedGifs: List<SavedGifItem> = emptyList()
    private var searchGifs: List<SavedGifItem> = emptyList()
    private var gifSearchJob: Job? = null
    private var gifSearchGeneration: Int = 0
    private val activeGridFileIds = ConcurrentHashMap.newKeySet<Int>()

    private val fileUpdateListener = { file: TdApi.File ->
        val path = file.local?.takeIf { it.isDownloadingCompleted && !it.path.isNullOrEmpty() }?.path
        if (path != null && file.id in activeGridFileIds) {
            activity?.runOnUiThread {
                if (view == null || !isAdded) return@runOnUiThread
                updateMatchingGridItem(file.id, path)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chatId = arguments?.getLong(ARG_CHAT_ID, 0L) ?: 0L
        replyToMessageId = arguments?.getLong(ARG_REPLY_TO_ID, 0L) ?: 0L
        telegramManager = TelegramManager.getInstance(requireContext())
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        val view = inflater.inflate(R.layout.dialog_media_picker, container, false)

        tabLayoutMedia = view.findViewById(R.id.tab_layout_media)
        etGifSearch = view.findViewById(R.id.et_gif_search)
        tabLayoutStickerPacks = view.findViewById(R.id.tab_layout_sticker_packs)
        rvMediaGrid = view.findViewById(R.id.rv_media_grid)
        pbMediaLoading = view.findViewById(R.id.pb_media_loading)
        tvEmptyState = view.findViewById(R.id.tv_empty_state)
        tvEmptyHint = view.findViewById(R.id.tv_empty_hint)
        btnShowSavedGifs = view.findViewById(R.id.btn_show_saved_gifs)

        setupMainTabs()
        setupStickerPackTabs()
        setupGifSearch()
        btnShowSavedGifs.setOnClickListener {
            resetGifSearchToSaved()
        }

        telegramManager?.addFileUpdateListener(fileUpdateListener)

        loadStickersTab()

        return view
    }

    override fun onDestroyView() {
        telegramManager?.removeFileUpdateListener(fileUpdateListener)
        gifSearchJob?.cancel()
        gifSearchGeneration++
        activeGridFileIds.clear()
        if (::rvMediaGrid.isInitialized) {
            rvMediaGrid.adapter = null
        }
        super.onDestroyView()
    }

    private fun setupMainTabs() {
        tabLayoutMedia.addTab(tabLayoutMedia.newTab().setText("Stickers"))
        tabLayoutMedia.addTab(tabLayoutMedia.newTab().setText("GIFs"))
        tabLayoutMedia.addTab(tabLayoutMedia.newTab().setText("Emojis"))

        tabLayoutMedia.addOnTabSelectedListener(
            object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) {
                    val position = tab?.position ?: 0
                    currentTabPosition = position
                    gifSearchJob?.cancel()
                    gifSearchGeneration++
                    hideGifSearchEmptyRecovery()
                    when (position) {
                        TAB_STICKERS -> {
                            etGifSearch.visibility = View.GONE
                            tabLayoutStickerPacks.visibility = View.VISIBLE
                            loadStickersTab()
                        }
                        TAB_GIFS -> {
                            etGifSearch.visibility = View.VISIBLE
                            tabLayoutStickerPacks.visibility = View.GONE
                            loadGifsTab()
                        }
                        TAB_EMOJIS -> {
                            etGifSearch.visibility = View.GONE
                            tabLayoutStickerPacks.visibility = View.GONE
                            loadEmojisTab()
                        }
                    }
                }

                override fun onTabUnselected(tab: TabLayout.Tab?) {
                    // No-op
                }

                override fun onTabReselected(tab: TabLayout.Tab?) {
                    // No-op
                }
            },
        )
    }

    private fun setupStickerPackTabs() {
        tabLayoutStickerPacks.addOnTabSelectedListener(
            object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) {
                    activeStickerPackIndex = tab?.position ?: 0
                    displayStickerPackGrid()
                }

                override fun onTabUnselected(tab: TabLayout.Tab?) {
                    // No-op
                }

                override fun onTabReselected(tab: TabLayout.Tab?) {
                    // No-op
                }
            },
        )
    }

    private fun setupGifSearch() {
        etGifSearch.doAfterTextChanged { s ->
            val query = MediaSearchPolicy.normalizeQuery(s?.toString().orEmpty())
            gifSearchJob?.cancel()
            gifSearchGeneration++
            if (query.isEmpty()) {
                if (currentTabPosition == TAB_GIFS) {
                    loadSavedGifs()
                }
                return@doAfterTextChanged
            }
            gifSearchJob =
                lifecycleScope.launch {
                    delay(GIF_SEARCH_DEBOUNCE_MS)
                    performGifSearch(query)
                }
        }
    }

    private fun resetGifSearchToSaved() {
        gifSearchJob?.cancel()
        gifSearchGeneration++
        hideGifSearchEmptyRecovery()
        if (etGifSearch.text.isNullOrEmpty()) {
            loadSavedGifs()
        } else {
            etGifSearch.setText("")
        }
    }

    private fun hideGifSearchEmptyRecovery() {
        tvEmptyHint.visibility = View.GONE
        btnShowSavedGifs.visibility = View.GONE
    }

    private fun loadStickersTab() {
        pbMediaLoading.visibility = View.VISIBLE
        tvEmptyState.visibility = View.GONE
        hideGifSearchEmptyRecovery()

        telegramManager?.loadInstalledStickers { sets ->
            if (view == null || !isAdded) return@loadInstalledStickers
            pbMediaLoading.visibility = View.GONE
            installedStickerSets = sets

            tabLayoutStickerPacks.removeAllTabs()
            if (sets.isEmpty()) {
                tvEmptyState.setText(R.string.ui_mediapickerbottomsheetdialog_no_installed_stickers_found)
                tvEmptyState.visibility = View.VISIBLE
                activeGridFileIds.clear()
                rvMediaGrid.adapter = null
            } else {
                tvEmptyState.visibility = View.GONE
                sets.forEach { set ->
                    tabLayoutStickerPacks.addTab(tabLayoutStickerPacks.newTab().setText(set.title))
                }
                activeStickerPackIndex = 0
                displayStickerPackGrid()
            }
        }
    }

    private fun displayStickerPackGrid() {
        if (installedStickerSets.isEmpty() || activeStickerPackIndex !in installedStickerSets.indices) {
            activeGridFileIds.clear()
            rvMediaGrid.adapter = null
            return
        }

        val pack = installedStickerSets[activeStickerPackIndex]
        activeGridFileIds.clear()
        pack.stickers.forEach { if (it.fileId > 0) activeGridFileIds.add(it.fileId) }
        rvMediaGrid.layoutManager = GridLayoutManager(requireContext(), GRID_SPAN_STICKERS)
        rvMediaGrid.adapter =
            StickerGridAdapter(pack.stickers) { item ->
                telegramManager?.sendSticker(chatId, item.fileId, item.emoji, replyToMessageId = replyToMessageId)
                consumeReply()
                StatusMessageDispatcher.showStatus(requireContext(), "Sticker sent", isError = false)
                dismiss()
            }
        rvMediaGrid.post {
            rvMediaGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun loadGifsTab() {
        val query = MediaSearchPolicy.normalizeQuery(etGifSearch.text?.toString().orEmpty())
        if (query.isNotEmpty()) {
            performGifSearch(query)
        } else {
            loadSavedGifs()
        }
    }

    private fun isStaleGifResult(generation: Int): Boolean {
        if (view == null || !isAdded) return true
        return generation != gifSearchGeneration || currentTabPosition != TAB_GIFS
    }

    private fun loadSavedGifs() {
        val generation = ++gifSearchGeneration
        pbMediaLoading.visibility = View.VISIBLE
        tvEmptyState.visibility = View.GONE
        hideGifSearchEmptyRecovery()

        telegramManager?.loadSavedGifs { gifs ->
            if (!isStaleGifResult(generation)) {
                pbMediaLoading.visibility = View.GONE
                savedGifs = gifs
                if (gifs.isEmpty()) {
                    loadReactionGifsFallback()
                } else {
                    displayGifGrid(gifs)
                }
            }
        }
    }

    private fun performGifSearch(rawQuery: String) {
        val query = MediaSearchPolicy.normalizeQuery(rawQuery)
        if (query.isEmpty()) {
            loadSavedGifs()
            return
        }

        val generation = ++gifSearchGeneration
        pbMediaLoading.visibility = View.VISIBLE
        tvEmptyState.visibility = View.GONE
        hideGifSearchEmptyRecovery()

        telegramManager?.searchInlineGifs(query, chatId) { results ->
            if (isStaleGifResult(generation)) {
                return@searchInlineGifs
            }
            pbMediaLoading.visibility = View.GONE
            searchGifs = results
            if (results.isEmpty()) {
                activeGridFileIds.clear()
                rvMediaGrid.adapter = null
                tvEmptyState.text = MediaSearchPolicy.emptyText(isGif = true, query = query)
                tvEmptyState.visibility = View.VISIBLE
                tvEmptyHint.visibility = View.VISIBLE
                btnShowSavedGifs.visibility = View.VISIBLE
                btnShowSavedGifs.post {
                    if (view != null && isAdded && btnShowSavedGifs.visibility == View.VISIBLE) {
                        btnShowSavedGifs.requestFocus()
                    }
                }
            } else {
                displayGifGrid(results)
            }
        }
    }

    private fun loadReactionGifsFallback() {
        val reactions =
            listOf(
                SavedGifItem(fileId = 1, caption = "🎉 Celebration"),
                SavedGifItem(fileId = 2, caption = "👋 Wave / Hello"),
                SavedGifItem(fileId = 3, caption = "👏 Applause"),
                SavedGifItem(fileId = 4, caption = "🤣 Laughter"),
                SavedGifItem(fileId = 5, caption = "👍 Thumbs Up"),
                SavedGifItem(fileId = 6, caption = "🔥 Fire"),
                SavedGifItem(fileId = 7, caption = "💃 Dance"),
                SavedGifItem(fileId = 8, caption = "🤝 Deal"),
            )
        displayGifGrid(reactions)
    }

    private fun displayGifGrid(gifs: List<SavedGifItem>) {
        hideGifSearchEmptyRecovery()
        if (gifs.isEmpty()) {
            tvEmptyState.setText(R.string.ui_mediapickerbottomsheetdialog_no_gifs_found)
            tvEmptyState.visibility = View.VISIBLE
            activeGridFileIds.clear()
            rvMediaGrid.adapter = null
            return
        }

        tvEmptyState.visibility = View.GONE
        activeGridFileIds.clear()
        gifs.forEach { if (it.fileId > 0) activeGridFileIds.add(it.fileId) }
        rvMediaGrid.layoutManager = GridLayoutManager(requireContext(), GRID_SPAN_GIFS)
        rvMediaGrid.adapter =
            GifGridAdapter(gifs) { item ->
                if (item.queryId != 0L && item.resultId.isNotEmpty()) {
                    telegramManager?.sendInlineQueryResult(
                        chatId,
                        item.queryId,
                        item.resultId,
                        replyToMessageId = replyToMessageId,
                    )
                } else if (item.filePath != null || item.fileId > MIN_ANIMATION_FILE_ID) {
                    telegramManager?.sendSavedAnimation(
                        chatId,
                        item.fileId,
                        item.durationSeconds,
                        item.caption,
                        replyToMessageId = replyToMessageId,
                    )
                } else {
                    telegramManager?.sendMessage(chatId, "🎞️ [${item.caption}]", replyToMessageId = replyToMessageId)
                }
                consumeReply()
                StatusMessageDispatcher.showStatus(requireContext(), "GIF sent", isError = false)
                dismiss()
            }
        rvMediaGrid.post {
            rvMediaGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun loadEmojisTab() {
        val symbols =
            listOf(
                "😊", "😂", "👍", "❤️", "🔥", "🎉", "👏", "🙏",
                "🥰", "😍", "🤣", "✨", "💯", "😎", "🤔", "🥳",
                "?", "!", "@", "#", "$", "%", "&", "*",
                "(", ")", "-", "+", "=", "/", ":", ";",
                "\"", "'", "<", ">", ",", ".", "~", "_",
            )
        pbMediaLoading.visibility = View.GONE
        tvEmptyState.visibility = View.GONE
        hideGifSearchEmptyRecovery()
        activeGridFileIds.clear()

        rvMediaGrid.layoutManager = GridLayoutManager(requireContext(), GRID_SPAN_EMOJIS)
        rvMediaGrid.adapter =
            SymbolGridAdapter(symbols) { symbol ->
                telegramManager?.sendStickerEmoji(chatId, symbol, replyToMessageId = replyToMessageId)
                consumeReply()
                StatusMessageDispatcher.showStatus(requireContext(), "Emoji $symbol sent", isError = false)
                dismiss()
            }
        rvMediaGrid.post {
            rvMediaGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun consumeReply() {
        if (replyToMessageId != 0L) onReplyConsumed?.invoke()
    }

    private fun updateMatchingGridItem(
        fileId: Int,
        filePath: String,
    ) {
        when (currentTabPosition) {
            TAB_STICKERS -> {
                if (activeStickerPackIndex in installedStickerSets.indices) {
                    val pack = installedStickerSets[activeStickerPackIndex]
                    val updatedStickers =
                        pack.stickers.map { item ->
                            if (item.fileId == fileId) item.copy(filePath = filePath) else item
                        }
                    installedStickerSets =
                        installedStickerSets.toMutableList().apply {
                            this[activeStickerPackIndex] = pack.copy(stickers = updatedStickers)
                        }
                }
                (rvMediaGrid.adapter as? StickerGridAdapter)?.updateFilePath(fileId, filePath)
            }
            TAB_GIFS -> {
                savedGifs = savedGifs.map { if (it.fileId == fileId) it.copy(filePath = filePath) else it }
                searchGifs = searchGifs.map { if (it.fileId == fileId) it.copy(filePath = filePath) else it }
                (rvMediaGrid.adapter as? GifGridAdapter)?.updateFilePath(fileId, filePath)
            }
            else -> {}
        }
    }

    inner class StickerGridAdapter(
        stickers: List<StickerItem>,
        private val onItemClick: (StickerItem) -> Unit,
    ) : RecyclerView.Adapter<StickerGridAdapter.ViewHolder>() {
        private val stickers: MutableList<StickerItem> = stickers.toMutableList()

        fun updateFilePath(
            fileId: Int,
            filePath: String,
        ): Boolean {
            var updated = false
            for (index in stickers.indices) {
                if (stickers[index].fileId == fileId) {
                    stickers[index] = stickers[index].copy(filePath = filePath)
                    notifyItemChanged(index)
                    updated = true
                }
            }
            return updated
        }

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_sticker_grid, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: ViewHolder,
            position: Int,
        ) {
            val sticker = stickers[position]
            val path = sticker.filePath
            holder.itemView.contentDescription = sticker.emoji.ifBlank { "Sticker ${position + 1}" }

            if (!path.isNullOrEmpty()) {
                val stickerPx = (STICKER_TILE_SIZE_DP * holder.ivSticker.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                holder.ivSticker.loadMediaFromFile(path, maxWidthPx = stickerPx, maxHeightPx = stickerPx)
                holder.ivSticker.visibility = View.VISIBLE
                holder.tvEmojiFallback.visibility = View.GONE
            } else if (sticker.emoji.isNotEmpty()) {
                holder.ivSticker.dispose()
                holder.ivSticker.setImageDrawable(null)
                holder.ivSticker.visibility = View.GONE
                holder.tvEmojiFallback.visibility = View.VISIBLE
                holder.tvEmojiFallback.text = sticker.emoji
            } else {
                holder.ivSticker.dispose()
                holder.ivSticker.setImageDrawable(null)
                holder.ivSticker.visibility = View.GONE
                holder.tvEmojiFallback.visibility = View.VISIBLE
                holder.tvEmojiFallback.text = "🖼️"
            }

            holder.itemView.setOnClickListener {
                onItemClick(sticker)
            }
        }

        override fun onViewRecycled(holder: ViewHolder) {
            super.onViewRecycled(holder)
            holder.ivSticker.dispose()
            holder.ivSticker.setImageDrawable(null)
        }

        override fun getItemCount(): Int = stickers.size

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val ivSticker: ImageView = view.findViewById(R.id.iv_sticker_image)
            val tvEmojiFallback: TextView = view.findViewById(R.id.tv_sticker_emoji_fallback)
        }
    }

    inner class GifGridAdapter(
        gifs: List<SavedGifItem>,
        private val onItemClick: (SavedGifItem) -> Unit,
    ) : RecyclerView.Adapter<GifGridAdapter.ViewHolder>() {
        private val gifs: MutableList<SavedGifItem> = gifs.toMutableList()

        fun updateFilePath(
            fileId: Int,
            filePath: String,
        ): Boolean {
            var updated = false
            for (index in gifs.indices) {
                if (gifs[index].fileId == fileId) {
                    gifs[index] = gifs[index].copy(filePath = filePath)
                    notifyItemChanged(index)
                    updated = true
                }
            }
            return updated
        }

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_gif_grid, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: ViewHolder,
            position: Int,
        ) {
            val gif = gifs[position]
            holder.itemView.contentDescription = gif.caption.ifBlank { "GIF ${position + 1}" }
            holder.tvCaption.text = gif.caption.ifBlank { "GIF ${position + 1}" }

            if (!gif.filePath.isNullOrEmpty()) {
                val gifPx = (GIF_TILE_SIZE_DP * holder.ivGif.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                holder.ivGif.loadMediaFromFile(gif.filePath, maxWidthPx = gifPx, maxHeightPx = gifPx)
            } else {
                holder.ivGif.dispose()
                holder.ivGif.setImageResource(android.R.drawable.ic_menu_gallery)
            }

            holder.itemView.setOnClickListener {
                onItemClick(gif)
            }
        }

        override fun onViewRecycled(holder: ViewHolder) {
            super.onViewRecycled(holder)
            holder.ivGif.dispose()
            holder.ivGif.setImageDrawable(null)
        }

        override fun getItemCount(): Int = gifs.size

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val ivGif: ImageView = view.findViewById(R.id.iv_gif_thumbnail)
            val tvCaption: TextView = view.findViewById(R.id.tv_gif_caption)
        }
    }

    inner class SymbolGridAdapter(
        private val symbols: List<String>,
        private val onItemClick: (String) -> Unit,
    ) : RecyclerView.Adapter<SymbolGridAdapter.ViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.dialog_symbol_item, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: ViewHolder,
            position: Int,
        ) {
            val symbol = symbols[position]
            holder.tvSymbol.text = symbol
            holder.itemView.contentDescription = symbol
            holder.itemView.setOnClickListener {
                onItemClick(symbol)
            }
        }

        override fun getItemCount(): Int = symbols.size

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvSymbol: TextView = view.findViewById(R.id.tv_symbol_text)
        }
    }

    companion object {
        private const val ARG_CHAT_ID = "arg_chat_id"
        private const val ARG_REPLY_TO_ID = "arg_reply_to_id"
        private const val TAB_STICKERS = 0
        private const val TAB_GIFS = 1
        private const val TAB_EMOJIS = 2
        private const val GIF_SEARCH_DEBOUNCE_MS = 300L
        private const val GRID_SPAN_STICKERS = 4
        private const val GRID_SPAN_GIFS = 2
        private const val GRID_SPAN_EMOJIS = 4
        private const val MIN_ANIMATION_FILE_ID = 10
        private const val STICKER_TILE_SIZE_DP = 72
        private const val GIF_TILE_SIZE_DP = 100

        fun newInstance(
            chatId: Long,
            replyToMessageId: Long = 0L,
            onReplyConsumed: (() -> Unit)? = null,
        ): MediaPickerBottomSheetDialog {
            val dialog = MediaPickerBottomSheetDialog()
            val args =
                Bundle().apply {
                    putLong(ARG_CHAT_ID, chatId)
                    putLong(ARG_REPLY_TO_ID, replyToMessageId)
                }
            dialog.arguments = args
            dialog.onReplyConsumed = onReplyConsumed
            return dialog
        }
    }
}
