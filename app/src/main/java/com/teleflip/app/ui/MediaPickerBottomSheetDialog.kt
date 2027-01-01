package com.teleflip.app.ui

import android.os.Bundle
import android.view.KeyEvent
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
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.tabs.TabLayout
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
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
    private var initialTab: Int = TAB_STICKERS
    private var onReplyConsumed: (() -> Unit)? = null
    private var onInsertEmoji: ((String) -> Unit)? = null
    private var onInsertCustomEmoji: ((StickerItem) -> Unit)? = null
    private var telegramManager: TelegramManager? = null
    private var recentEmojiStore: RecentEmojiStore? = null

    private lateinit var tabLayoutMedia: TabLayout
    private lateinit var etGifSearch: EditText
    private lateinit var tabLayoutStickerPacks: TabLayout
    private lateinit var rvMediaGrid: RecyclerView
    private lateinit var pbMediaLoading: ProgressBar
    private lateinit var tvEmptyState: TextView
    private lateinit var tvEmptyHint: TextView
    private lateinit var btnShowSavedGifs: Button
    private var softkeyManager: SoftkeyManager? = null
    private var searchInputEngine: KeypadInputEngine? = null

    private var currentTabPosition: Int = TAB_STICKERS
    private var suppressSearchListener: Boolean = false
    private var suppressPackTabListener: Boolean = false

    private var installedStickerSets: List<StickerSetModel> = emptyList()
    private var activeStickerPackIndex: Int = 0

    private var installedCustomEmojiSets: List<StickerSetModel> = emptyList()
    private var emojiTabs: List<EmojiPickerTab> = EmojiCatalog.buildTabs(emptyList())
    private var activeEmojiTabIndex: Int = 1
    private var customEmojiSetsLoaded: Boolean = false
    private var emojiSearchGeneration: Long = 0L

    private var savedGifs: List<SavedGifItem> = emptyList()
    private var searchGifs: List<SavedGifItem> = emptyList()
    private var searchJob: Job? = null
    private var gifSearchGeneration: Int = 0
    private val activeGridFileIds = ConcurrentHashMap.newKeySet<Int>()
    private val activeDownloadIds = ConcurrentHashMap.newKeySet<Int>()

    private val fileUpdateListener = { file: TdApi.File ->
        val path = file.local?.takeIf { it.isDownloadingCompleted && !it.path.isNullOrEmpty() }?.path
        if (path != null) {
            activeDownloadIds.remove(file.id)
            if (file.id in activeGridFileIds) {
                activity?.runOnUiThread {
                    if (view == null || !isAdded) return@runOnUiThread
                    updateMatchingGridItem(file.id, path)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        chatId = arguments?.getLong(ARG_CHAT_ID, 0L) ?: 0L
        replyToMessageId = arguments?.getLong(ARG_REPLY_TO_ID, 0L) ?: 0L
        initialTab = (arguments?.getInt(ARG_INITIAL_TAB, TAB_STICKERS) ?: TAB_STICKERS).coerceIn(TAB_STICKERS, TAB_EMOJIS)
        currentTabPosition = initialTab
        telegramManager = TelegramManager.getInstance(requireContext())
        recentEmojiStore = RecentEmojiStore(requireContext())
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
        rvMediaGrid.itemAnimator = null

        setupSoftkeys(view)
        setupMainTabs()
        setupSecondaryTabs()
        setupSearchInput()
        btnShowSavedGifs.setOnClickListener {
            resetGifSearchToSaved()
        }
        telegramManager?.addFileUpdateListener(fileUpdateListener)

        tabLayoutMedia.getTabAt(initialTab)?.select()
        activateTab(initialTab)
        return view
    }

    override fun onStart() {
        super.onStart()
        configureMediaPickerBottomSheet(dialog, resources.displayMetrics, MAX_SHEET_HEIGHT_DP)
        dialog?.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            handleDialogKeyDown(keyCode, event)
        }
    }

    override fun onDestroyView() {
        telegramManager?.removeFileUpdateListener(fileUpdateListener)
        searchJob?.cancel()
        gifSearchGeneration++
        emojiSearchGeneration++
        searchInputEngine?.release()
        searchInputEngine = null
        cancelPendingDownloads()
        activeGridFileIds.clear()
        if (::rvMediaGrid.isInitialized) {
            rvMediaGrid.adapter = null
        }
        super.onDestroyView()
    }

    private fun setupSoftkeys(root: View) {
        val bar = root.findViewById<View>(R.id.softkey_bar)
        val left = root.findViewById<TextView>(R.id.tv_softkey_left)
        val center = root.findViewById<TextView>(R.id.tv_softkey_center)
        val right = root.findViewById<TextView>(R.id.tv_softkey_right)
        if (left != null && center != null && right != null) {
            softkeyManager = SoftkeyManager(bar, left, center, right)
        }
    }

    private fun updateSoftkeys() {
        val manager = softkeyManager ?: return
        applyMediaPickerSoftkeys(
            manager = manager,
            tabPosition = currentTabPosition,
            isSearchClearActive = isSearchClearActive(etGifSearch),
            callbacks =
                MediaPickerSoftkeyCallbacks(
                    onCyclePacks = { cycleSecondaryTab() },
                    onFocusSearch = { etGifSearch.requestFocus() },
                    onTriggerItem = { triggerFocusedGridItem() },
                    onClearSearch = { backspaceSearchChar(etGifSearch, searchInputEngine) { updateSoftkeys() } },
                    onDismiss = { dismiss() },
                ),
        )
    }

    private fun handleDialogKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean =
        dispatchMediaPickerKeyDown(
            keyCode = keyCode,
            event = event,
            context =
                MediaPickerKeyDispatchContext(
                    searchView = etGifSearch,
                    mediaGrid = rvMediaGrid,
                    searchInputEngine = searchInputEngine,
                    softkeyManager = softkeyManager,
                    onFocusFirstGridTile = { focusFirstGridTile() },
                    onSoftkeysUpdated = { updateSoftkeys() },
                    onDismiss = { dismiss() },
                ),
        )

    private fun cycleSecondaryTab() {
        val count = tabLayoutStickerPacks.tabCount
        if (count <= 0) return
        val next = (tabLayoutStickerPacks.selectedTabPosition + 1) % count
        tabLayoutStickerPacks.getTabAt(next)?.select()
    }

    private fun triggerFocusedGridItem() {
        val focused = rvMediaGrid.findFocus() ?: return
        if (rvMediaGrid.findContainingViewHolder(focused) != null) {
            focused.performClick()
        }
    }

    private fun focusFirstGridTile() {
        rvMediaGrid.post {
            rvMediaGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun setupMainTabs() {
        tabLayoutMedia.addTab(tabLayoutMedia.newTab().setText("Stickers"))
        tabLayoutMedia.addTab(tabLayoutMedia.newTab().setText("GIFs"))
        tabLayoutMedia.addTab(tabLayoutMedia.newTab().setText("Emojis"))

        tabLayoutMedia.addOnTabSelectedListener(
            object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) {
                    val position = tab?.position ?: 0
                    if (position != currentTabPosition) {
                        activateTab(position)
                    }
                }

                override fun onTabUnselected(tab: TabLayout.Tab?) {}

                override fun onTabReselected(tab: TabLayout.Tab?) {}
            },
        )
    }

    private fun activateTab(position: Int) {
        currentTabPosition = position
        searchJob?.cancel()
        gifSearchGeneration++
        emojiSearchGeneration++
        hideGifSearchEmptyRecovery()
        cancelPendingDownloads()
        clearSearchTextSilently()
        when (position) {
            TAB_STICKERS -> {
                etGifSearch.visibility = View.GONE
                tabLayoutStickerPacks.visibility = View.VISIBLE
                updateSoftkeys()
                loadStickersTab()
            }
            TAB_GIFS -> {
                etGifSearch.hint = "Search GIFs (@gif)..."
                etGifSearch.visibility = View.VISIBLE
                tabLayoutStickerPacks.visibility = View.GONE
                updateSoftkeys()
                loadGifsTab()
            }
            TAB_EMOJIS -> {
                etGifSearch.hint = "Search emojis..."
                etGifSearch.visibility = View.VISIBLE
                tabLayoutStickerPacks.visibility = View.VISIBLE
                updateSoftkeys()
                loadEmojisTab()
            }
        }
    }

    private fun clearSearchTextSilently() {
        if (etGifSearch.text.isNullOrEmpty()) return
        suppressSearchListener = true
        try {
            etGifSearch.setText("")
        } finally {
            suppressSearchListener = false
        }
    }

    private fun setupSecondaryTabs() {
        tabLayoutStickerPacks.addOnTabSelectedListener(
            object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) {
                    if (suppressPackTabListener) return
                    val pos = tab?.position ?: 0
                    when (currentTabPosition) {
                        TAB_STICKERS -> {
                            activeStickerPackIndex = pos
                            displayStickerPackGrid()
                        }
                        TAB_EMOJIS -> {
                            activeEmojiTabIndex = pos
                            if (etGifSearch.text?.toString()?.trim().isNullOrEmpty()) {
                                displayActiveEmojiTab()
                            }
                        }
                    }
                }

                override fun onTabUnselected(tab: TabLayout.Tab?) {}

                override fun onTabReselected(tab: TabLayout.Tab?) {}
            },
        )
    }

    private fun setupSearchInput() {
        searchInputEngine =
            KeypadInputEngine(
                editText = etGifSearch,
                timeoutMs = telegramManager?.keypadTimeoutMs ?: 1000L,
            )
        searchInputEngine?.addOnFocusChangeListener { _, _ ->
            updateSoftkeys()
        }
        etGifSearch.doAfterTextChanged { s ->
            updateSoftkeys()
            if (suppressSearchListener) return@doAfterTextChanged
            val raw = s?.toString().orEmpty()
            searchJob?.cancel()
            when (currentTabPosition) {
                TAB_GIFS -> {
                    val query = MediaSearchPolicy.normalizeQuery(raw)
                    gifSearchGeneration++
                    if (query.isEmpty()) {
                        loadSavedGifs()
                    } else {
                        searchJob =
                            lifecycleScope.launch {
                                delay(SEARCH_DEBOUNCE_MS)
                                performGifSearch(query)
                            }
                    }
                }
                TAB_EMOJIS -> {
                    val query = raw.trim()
                    emojiSearchGeneration++
                    val generation = emojiSearchGeneration
                    if (query.isEmpty()) {
                        displayActiveEmojiTab()
                    } else {
                        searchJob =
                            lifecycleScope.launch {
                                delay(SEARCH_DEBOUNCE_MS)
                                performEmojiSearch(query, generation)
                            }
                    }
                }
            }
        }
    }

    private fun resetGifSearchToSaved() {
        searchJob?.cancel()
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
            if (view == null || !isAdded || currentTabPosition != TAB_STICKERS) return@loadInstalledStickers
            pbMediaLoading.visibility = View.GONE
            installedStickerSets = sets

            suppressPackTabListener = true
            try {
                tabLayoutStickerPacks.removeAllTabs()
                sets.forEach { set ->
                    tabLayoutStickerPacks.addTab(tabLayoutStickerPacks.newTab().setText(set.title))
                }
            } finally {
                suppressPackTabListener = false
            }

            if (sets.isEmpty()) {
                tvEmptyState.setText(R.string.ui_mediapickerbottomsheetdialog_no_installed_stickers_found)
                tvEmptyState.visibility = View.VISIBLE
                activeGridFileIds.clear()
                rvMediaGrid.adapter = null
            } else {
                tvEmptyState.visibility = View.GONE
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
        focusFirstGridTile()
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
        displayGifGrid(DEFAULT_REACTION_GIFS)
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
        focusFirstGridTile()
    }

    private fun loadEmojisTab() {
        pbMediaLoading.visibility = View.GONE
        tvEmptyState.visibility = View.GONE
        hideGifSearchEmptyRecovery()
        val hasRecent = recentEmojiStore?.loadRecent().orEmpty().isNotEmpty()
        activeEmojiTabIndex = if (hasRecent) 0 else 1
        rebuildEmojiPackTabs()
        displayActiveEmojiTab()

        if (!customEmojiSetsLoaded) {
            telegramManager?.loadInstalledCustomEmojiSets { sets ->
                if (view == null || !isAdded) return@loadInstalledCustomEmojiSets
                customEmojiSetsLoaded = true
                installedCustomEmojiSets = sets
                if (currentTabPosition == TAB_EMOJIS) {
                    rebuildEmojiPackTabs()
                    val query = etGifSearch.text?.toString()?.trim().orEmpty()
                    if (query.isNotEmpty()) {
                        emojiSearchGeneration++
                        performEmojiSearch(query, emojiSearchGeneration)
                    }
                }
            }
        }
    }

    private fun rebuildEmojiPackTabs() {
        emojiTabs = EmojiCatalog.buildTabs(installedCustomEmojiSets)
        val targetIndex = activeEmojiTabIndex.coerceIn(0, emojiTabs.lastIndex.coerceAtLeast(0))
        activeEmojiTabIndex = targetIndex
        suppressPackTabListener = true
        try {
            tabLayoutStickerPacks.removeAllTabs()
            emojiTabs.forEach { tab ->
                tabLayoutStickerPacks.addTab(tabLayoutStickerPacks.newTab().setText(tab.title))
            }
            tabLayoutStickerPacks.getTabAt(targetIndex)?.select()
        } finally {
            suppressPackTabListener = false
        }
    }

    private fun displayActiveEmojiTab() {
        val tab = emojiTabs.getOrNull(activeEmojiTabIndex) ?: return
        val entries =
            when (tab) {
                is EmojiPickerTab.Recent -> recentEmojiStore?.loadRecent().orEmpty()
                is EmojiPickerTab.Category -> tab.emojis.map { EmojiPickerEntry.Unicode(it) }
                is EmojiPickerTab.CustomPack -> tab.set.stickers.map { EmojiPickerEntry.Custom(it) }
            }
        val emptyMsg =
            when (tab) {
                is EmojiPickerTab.Recent -> "No recent emojis yet"
                is EmojiPickerTab.CustomPack -> "No custom emojis in this pack"
                is EmojiPickerTab.Category -> "No emojis found"
            }
        displayEmojiGrid(entries, emptyMsg)
    }

    private fun performEmojiSearch(
        query: String,
        generation: Long,
    ) {
        if (currentTabPosition != TAB_EMOJIS || generation != emojiSearchGeneration) return
        pbMediaLoading.visibility = View.VISIBLE
        tvEmptyState.visibility = View.GONE

        telegramManager?.searchEmojis(query) { unicodeMatches ->
            if (!isEmojiSearchStillValid(generation)) return@searchEmojis
            pbMediaLoading.visibility = View.GONE
            val customMatches =
                EmojiCatalog.filterCustomEmojis(
                    customEmojiSets = installedCustomEmojiSets,
                    query = query,
                    matchedUnicodeEmojis = unicodeMatches.toSet(),
                )
            val combined = unicodeMatches.map { EmojiPickerEntry.Unicode(it) } + customMatches
            displayEmojiGrid(combined, "No emojis found for \"$query\"")
        }
    }

    private fun isEmojiSearchStillValid(generation: Long): Boolean {
        val isAttached = view != null && isAdded
        return isAttached && currentTabPosition == TAB_EMOJIS && generation == emojiSearchGeneration
    }

    private fun displayEmojiGrid(
        entries: List<EmojiPickerEntry>,
        emptyMessage: String,
    ) {
        cancelPendingDownloads()
        pbMediaLoading.visibility = View.GONE
        if (entries.isEmpty()) {
            tvEmptyState.text = emptyMessage
            tvEmptyState.visibility = View.VISIBLE
            activeGridFileIds.clear()
            rvMediaGrid.adapter = null
            return
        }

        tvEmptyState.visibility = View.GONE
        activeGridFileIds.clear()
        entries.forEach { entry ->
            if (entry is EmojiPickerEntry.Custom && entry.sticker.fileId > 0) {
                activeGridFileIds.add(entry.sticker.fileId)
            }
        }
        rvMediaGrid.layoutManager = GridLayoutManager(requireContext(), GRID_SPAN_EMOJIS)
        rvMediaGrid.adapter =
            EmojiGridAdapter(
                entries = entries,
                onItemClick = { entry -> handleEmojiSelected(entry) },
                onItemBound = { _, entry ->
                    if (entry is EmojiPickerEntry.Custom) {
                        requestCustomEmojiThumbnailIfNeeded(entry.sticker)
                    }
                },
            )
        if (!etGifSearch.hasFocus()) {
            focusFirstGridTile()
        }
    }

    private fun handleEmojiSelected(entry: EmojiPickerEntry) {
        when (entry) {
            is EmojiPickerEntry.Unicode -> {
                recentEmojiStore?.recordUnicode(entry.emoji)
                onInsertEmoji?.invoke(entry.emoji)
            }
            is EmojiPickerEntry.Custom -> {
                recentEmojiStore?.recordCustomEmoji(entry.sticker)
                onInsertCustomEmoji?.invoke(entry.sticker)
            }
        }
        dismiss()
    }

    private fun requestCustomEmojiThumbnailIfNeeded(item: StickerItem) {
        val fileId = item.fileId
        if (fileId <= 0 || !item.filePath.isNullOrBlank() || fileId in activeDownloadIds) return
        if (telegramManager?.requestEphemeralFileDownload(fileId, priority = 1) == true) {
            activeDownloadIds.add(fileId)
        }
    }

    private fun cancelPendingDownloads() {
        if (activeDownloadIds.isEmpty()) return
        val toCancel = activeDownloadIds.toList()
        activeDownloadIds.clear()
        toCancel.forEach { fileId ->
            telegramManager?.cancelEphemeralFileDownload(fileId)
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
                installedStickerSets =
                    updateStickerSetAt(installedStickerSets, activeStickerPackIndex, fileId, filePath)
                (rvMediaGrid.adapter as? StickerGridAdapter)?.updateFilePath(fileId, filePath)
            }
            TAB_GIFS -> {
                savedGifs = updateGifListFilePath(savedGifs, fileId, filePath)
                searchGifs = updateGifListFilePath(searchGifs, fileId, filePath)
                (rvMediaGrid.adapter as? GifGridAdapter)?.updateFilePath(fileId, filePath)
            }
            TAB_EMOJIS -> {
                installedCustomEmojiSets =
                    updateAllStickerSetsFilePath(installedCustomEmojiSets, fileId, filePath)
                (rvMediaGrid.adapter as? EmojiGridAdapter)?.updateFilePath(fileId, filePath)
            }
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
            } else {
                holder.ivSticker.dispose()
                holder.ivSticker.setImageDrawable(null)
                holder.ivSticker.visibility = View.GONE
                holder.tvEmojiFallback.visibility = View.VISIBLE
                holder.tvEmojiFallback.text = sticker.emoji.ifEmpty { "🖼️" }
            }
            holder.itemView.setOnClickListener { onItemClick(sticker) }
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
            holder.itemView.setOnClickListener { onItemClick(gif) }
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

    companion object {
        private const val ARG_CHAT_ID = "arg_chat_id"
        private const val ARG_REPLY_TO_ID = "arg_reply_to_id"
        private const val ARG_INITIAL_TAB = "arg_initial_tab"
        const val TAB_STICKERS = 0
        const val TAB_GIFS = 1
        const val TAB_EMOJIS = 2
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val GRID_SPAN_STICKERS = 4
        private const val GRID_SPAN_GIFS = 2
        private const val GRID_SPAN_EMOJIS = 4
        private const val MIN_ANIMATION_FILE_ID = 10
        private const val STICKER_TILE_SIZE_DP = 72
        private const val GIF_TILE_SIZE_DP = 100
        private const val MAX_SHEET_HEIGHT_DP = 520

        fun newInstance(
            chatId: Long,
            replyToMessageId: Long = 0L,
            initialTab: Int = TAB_STICKERS,
            onInsertEmoji: ((String) -> Unit)? = null,
            onInsertCustomEmoji: ((StickerItem) -> Unit)? = null,
            onReplyConsumed: (() -> Unit)? = null,
        ): MediaPickerBottomSheetDialog {
            val dialog = MediaPickerBottomSheetDialog()
            dialog.arguments =
                Bundle().apply {
                    putLong(ARG_CHAT_ID, chatId)
                    putLong(ARG_REPLY_TO_ID, replyToMessageId)
                    putInt(ARG_INITIAL_TAB, initialTab)
                }
            dialog.onInsertEmoji = onInsertEmoji
            dialog.onInsertCustomEmoji = onInsertCustomEmoji
            dialog.onReplyConsumed = onReplyConsumed
            return dialog
        }
    }
}

private val DEFAULT_REACTION_GIFS =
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

private data class MediaPickerSoftkeyCallbacks(
    val onCyclePacks: () -> Unit,
    val onFocusSearch: () -> Unit,
    val onTriggerItem: () -> Unit,
    val onClearSearch: () -> Unit,
    val onDismiss: () -> Unit,
)

private data class MediaPickerKeyDispatchContext(
    val searchView: EditText,
    val mediaGrid: RecyclerView,
    val searchInputEngine: KeypadInputEngine?,
    val softkeyManager: SoftkeyManager?,
    val onFocusFirstGridTile: () -> Unit,
    val onSoftkeysUpdated: () -> Unit,
    val onDismiss: () -> Unit,
)

private fun configureMediaPickerBottomSheet(
    dialog: android.app.Dialog?,
    displayMetrics: android.util.DisplayMetrics,
    maxSheetHeightDp: Int,
) {
    val bottomSheet = dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
    val maxSheetHeightPx = (maxSheetHeightDp * displayMetrics.density).toInt().coerceAtLeast(1)
    val targetHeightPx = minOf(displayMetrics.heightPixels, maxSheetHeightPx)
    val params = bottomSheet.layoutParams
    if (params != null) {
        params.height = targetHeightPx
        bottomSheet.layoutParams = params
    }
    val behavior = BottomSheetBehavior.from(bottomSheet)
    behavior.peekHeight = targetHeightPx
    behavior.skipCollapsed = true
    behavior.state = BottomSheetBehavior.STATE_EXPANDED
}

private fun isSearchClearActive(searchView: EditText): Boolean =
    searchView.visibility == View.VISIBLE &&
        searchView.hasFocus() &&
        !searchView.text.isNullOrEmpty()

private fun hasFocusedGridItem(mediaGrid: RecyclerView): Boolean {
    val focused = mediaGrid.findFocus() ?: return false
    return mediaGrid.findContainingViewHolder(focused) != null
}

private fun backspaceSearchChar(
    searchView: EditText,
    searchInputEngine: KeypadInputEngine?,
    onSoftkeysUpdated: () -> Unit,
) {
    searchInputEngine?.commitCurrentChar()
    val delEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)
    val handled = searchInputEngine?.handleKeyEvent(KeyEvent.KEYCODE_DEL, delEvent) == true
    if (!handled) {
        val editable = searchView.text
        if (!editable.isNullOrEmpty()) {
            val start = searchView.selectionStart
            val end = searchView.selectionEnd
            if (start >= 0 && end >= 0 && start != end) {
                val minPos = minOf(start, end)
                val maxPos = maxOf(start, end)
                editable.delete(minPos, maxPos)
                searchView.setSelection(minPos.coerceIn(0, editable.length))
            } else if (start > 0 && start <= editable.length) {
                editable.delete(start - 1, start)
                searchView.setSelection((start - 1).coerceIn(0, editable.length))
            } else {
                val lastIndex = editable.length - 1
                editable.delete(lastIndex, editable.length)
                searchView.setSelection(editable.length)
            }
        }
    }
    onSoftkeysUpdated()
}

private fun applyMediaPickerSoftkeys(
    manager: SoftkeyManager,
    tabPosition: Int,
    isSearchClearActive: Boolean,
    callbacks: MediaPickerSoftkeyCallbacks,
) {
    val rightLabel = if (isSearchClearActive) "Clear" else "Back"
    val rightAction = if (isSearchClearActive) callbacks.onClearSearch else callbacks.onDismiss
    when (tabPosition) {
        MediaPickerBottomSheetDialog.TAB_EMOJIS ->
            manager.update(
                left = "Packs",
                center = "Insert",
                right = rightLabel,
                onLeft = callbacks.onCyclePacks,
                onCenter = callbacks.onTriggerItem,
                onRight = rightAction,
            )
        MediaPickerBottomSheetDialog.TAB_GIFS ->
            manager.update(
                left = "Search",
                center = "Send",
                right = rightLabel,
                onLeft = callbacks.onFocusSearch,
                onCenter = callbacks.onTriggerItem,
                onRight = rightAction,
            )
        else ->
            manager.update(
                left = "Packs",
                center = "Send",
                right = rightLabel,
                onLeft = callbacks.onCyclePacks,
                onCenter = callbacks.onTriggerItem,
                onRight = rightAction,
            )
    }
}

private fun dispatchMediaPickerKeyDown(
    keyCode: Int,
    event: KeyEvent,
    context: MediaPickerKeyDispatchContext,
): Boolean {
    val searchView = context.searchView
    if (searchView.visibility == View.VISIBLE && searchView.hasFocus()) {
        val isKeypad =
            (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                keyCode == KeyEvent.KEYCODE_STAR ||
                keyCode == KeyEvent.KEYCODE_POUND ||
                keyCode == KeyEvent.KEYCODE_DEL
        if (isKeypad && context.searchInputEngine?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (SoftkeyUtils.isCenterKey(keyCode)) {
            context.searchInputEngine?.commitCurrentChar()
            context.onFocusFirstGridTile()
            return true
        }
    }
    if (SoftkeyUtils.isBackOrSoftRightKey(keyCode)) {
        if (isSearchClearActive(searchView)) {
            backspaceSearchChar(searchView, context.searchInputEngine, context.onSoftkeysUpdated)
        } else {
            context.onDismiss()
        }
        return true
    }
    if (SoftkeyUtils.isCenterKey(keyCode) && !hasFocusedGridItem(context.mediaGrid)) {
        return false
    }
    return context.softkeyManager?.handleKeyEvent(keyCode, event) == true
}

private fun updateStickerSetAt(
    sets: List<StickerSetModel>,
    index: Int,
    fileId: Int,
    filePath: String,
): List<StickerSetModel> {
    if (index !in sets.indices) return sets
    val pack = sets[index]
    val updated = pack.stickers.map { if (it.fileId == fileId) it.copy(filePath = filePath) else it }
    return sets.toMutableList().apply { this[index] = pack.copy(stickers = updated) }
}

private fun updateAllStickerSetsFilePath(
    sets: List<StickerSetModel>,
    fileId: Int,
    filePath: String,
): List<StickerSetModel> =
    sets.map { set ->
        set.copy(stickers = set.stickers.map { if (it.fileId == fileId) it.copy(filePath = filePath) else it })
    }

private fun updateGifListFilePath(
    gifs: List<SavedGifItem>,
    fileId: Int,
    filePath: String,
): List<SavedGifItem> = gifs.map { if (it.fileId == fileId) it.copy(filePath = filePath) else it }
