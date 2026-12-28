package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import com.teleflip.app.R
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.MediaSearchPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val PICKER_THUMB_SIZE_DP = 48
private const val PICKER_GRID_COLUMNS = 3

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

enum class PickerPackKind {
    SAVED_GIFS,
    SAVED_STICKERS,
    INSTALLED_STICKER_SET,
    SEARCH,
    BUILTIN,
}

data class PickerPack(
    val title: String,
    val isGif: Boolean,
    val items: List<PickerItem>,
    val searchQuery: String? = null,
    val isSearching: Boolean = false,
    val isLoading: Boolean = false,
    val setId: Long = 0L,
    val kind: PickerPackKind = PickerPackKind.BUILTIN,
    val error: ListLoadErrorReason? = null,
)

class GifStickerPickerDialog(
    context: Context,
    private val chat: ChatModel,
    private val telegramManager: TelegramManager,
    private val initialIsGif: Boolean = true,
    private val onSendSticker: ((StickerItem) -> Unit)? = null,
    private val onSendGif: ((SavedGifItem) -> Unit)? = null,
    private val replyToMessageId: Long = 0L,
    private val onReplyConsumed: () -> Unit = {},
    private val paidMessageSendCoordinator: PaidMessageSendCoordinator? = null,
) : BaseDialog(context) {
    internal val packs = mutableListOf<PickerPack>()
    internal var currentPackIndex: Int = 0
        private set

    internal val packCount: Int
        get() = packs.size

    internal val currentPack: PickerPack?
        get() = packs.getOrNull(currentPackIndex)

    private var adapter: PickerGridAdapter? = null
    private var lastFocusedPosition: Int = RecyclerView.NO_POSITION
    private var activeSearchDialog: KeypadTextDialog? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activePickerDownloadIds = ConcurrentHashMap.newKeySet<Int>()
    private val currentPackFileIds = ConcurrentHashMap.newKeySet<Int>()
    private var gifsRemoteLoaded = false
    private var stickersRemoteLoaded = false
    private var installedStickersError: ListLoadErrorReason? = null
    private var fileUpdateListenerRegistered = false
    private var isStopped = false
    private var searchGeneration = 0

    private val fileUpdateListener: (TdApi.File) -> Unit = { file ->
        val path = file.local?.takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path
        if (path != null) {
            activePickerDownloadIds.remove(file.id)
            if (isShowing && file.id in currentPackFileIds) {
                mainHandler.post {
                    if (!isShowing) return@post
                    onPickerFileDownloaded(file.id, path)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isStopped = false
        setContentView(R.layout.dialog_gif_sticker_picker)

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        buildInitialPacks()

        updateSoftkeys(currentPack?.items?.firstOrNull())

        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)
        rv?.itemAnimator = null
        rv?.layoutManager = GridLayoutManager(context, PICKER_GRID_COLUMNS)
        adapter =
            PickerGridAdapter(
                onItemClick = { item -> activateItem(item) },
                onItemFocused = { position, item ->
                    lastFocusedPosition = position
                    updateSoftkeys(item)
                },
                onItemBound = { position -> requestVisibleThumbnails(position) },
            )
        rv?.adapter = adapter
        findViewById<View>(R.id.btn_picker_retry)?.setOnClickListener { retryCurrentError() }

        registerFileUpdateListener()
        ensureRemotePacksLoaded(initialIsGif)
        updatePackDisplay()
    }

    override fun onStart() {
        super.onStart()
        isStopped = false
        registerFileUpdateListener()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            restoreGridFocus()
        }
    }

    private fun buildInitialPacks() {
        packs.clear()
        packs.addAll(
            buildInitialPickerPacks(
                telegramManager = telegramManager,
                gifsRemoteLoaded = gifsRemoteLoaded,
                stickersRemoteLoaded = stickersRemoteLoaded,
            ),
        )
        currentPackIndex =
            if (initialIsGif) {
                0
            } else {
                packs.indexOfFirst { !it.isGif }.takeIf { it >= 0 } ?: 0
            }
    }

    private fun registerFileUpdateListener() {
        if (!fileUpdateListenerRegistered) {
            telegramManager.addFileUpdateListener(fileUpdateListener)
            fileUpdateListenerRegistered = true
        }
    }

    private fun unregisterFileUpdateListener() {
        if (fileUpdateListenerRegistered) {
            telegramManager.removeFileUpdateListener(fileUpdateListener)
            fileUpdateListenerRegistered = false
        }
    }

    private fun ensureRemotePacksLoaded(isGif: Boolean) {
        if (isGif) {
            if (!gifsRemoteLoaded) {
                gifsRemoteLoaded = true
                telegramManager.loadSavedGifs { gifs -> onSavedGifsLoaded(gifs) }
            }
        } else {
            if (!stickersRemoteLoaded) {
                stickersRemoteLoaded = true
                installedStickersError = null
                telegramManager.loadSavedStickers { stickers -> onSavedStickersLoaded(stickers) }
                telegramManager.loadInstalledStickersOutcome { outcome -> onInstalledStickersOutcome(outcome) }
            }
        }
    }

    internal fun onInstalledStickersOutcome(outcome: ListLoadOutcome<List<StickerSetModel>>) {
        if (adapter == null) return
        when (outcome) {
            is ListLoadOutcome.Success -> {
                installedStickersError = null
                onInstalledStickersLoaded(outcome.data)
            }
            is ListLoadOutcome.StaleWithError -> {
                installedStickersError = outcome.error
                onInstalledStickersLoaded(outcome.data)
            }
            is ListLoadOutcome.Failure -> {
                stickersRemoteLoaded = false
                installedStickersError = outcome.error
                updatePackDisplay()
            }
        }
    }

    internal fun onSavedGifsLoaded(gifs: List<SavedGifItem>) {
        if (isStopped || packs.isEmpty()) return
        val items = gifs.mapIndexed { idx, gif -> gif.toSavedGifPickerItem(idx) }
        refreshSavedPack(title = "Saved GIFs", isGif = true, items = items)
    }

    internal fun onSavedStickersLoaded(stickers: List<StickerItem>) {
        if (isStopped || packs.isEmpty()) return
        val items = stickers.mapIndexed { idx, st -> st.toSavedStickerPickerItem(idx) }
        refreshSavedPack(title = "Saved Stickers", isGif = false, items = items)
    }

    internal fun onInstalledStickersLoaded(sets: List<StickerSetModel>) {
        if (isStopped || packs.isEmpty() || sets.isEmpty()) return
        val installedPacks = sets.map { it.toInstalledPickerPack() }
        // Insert installed packs before Popular Stickers
        val popularIdx = packs.indexOfLast { it.title == "Popular Stickers" }
        val insertAt = if (popularIdx >= 0) popularIdx else packs.size
        packs.addAll(insertAt, installedPacks)
        if (currentPackIndex >= insertAt) {
            currentPackIndex += installedPacks.size
        }
        updatePackTitle()
    }

    private fun refreshSavedPack(
        title: String,
        isGif: Boolean,
        items: List<PickerItem>,
    ) {
        val packIdx = packs.indexOfFirst { it.title == title }
        if (packIdx < 0) return
        val oldPack = packs[packIdx]
        if (oldPack.items == items && !oldPack.isLoading) return

        val isActive = currentPackIndex == packIdx
        val previousPosition = if (isActive) focusedAdapterPosition(oldPack) else RecyclerView.NO_POSITION
        val previousItem = oldPack.items.getOrNull(previousPosition)
        packs[packIdx] = oldPack.copy(title = title, isGif = isGif, items = items, isLoading = false)
        if (isActive) {
            if (items.isEmpty()) {
                updatePackDisplay()
            } else {
                val targetPos = resolveRestoredFocusIndex(previousItem, previousPosition, items)
                applyActivePackItems(items, targetPos)
            }
        }
    }

    internal fun nextPack() {
        if (packs.isEmpty()) return
        if (packs.size > 1) cancelPickerDownloads()
        currentPackIndex = (currentPackIndex + 1) % packs.size
        currentPack?.let { ensureRemotePacksLoaded(it.isGif) }
        updatePackDisplay()
    }

    internal fun prevPack() {
        if (packs.isEmpty()) return
        if (packs.size > 1) cancelPickerDownloads()
        currentPackIndex = (currentPackIndex - 1 + packs.size) % packs.size
        currentPack?.let { ensureRemotePacksLoaded(it.isGif) }
        updatePackDisplay()
    }

    /** '*' opens keyword search for whichever kind of pack is showing. */
    private fun openSearch() {
        if (activeSearchDialog?.isShowing == true) return
        val isGif = currentPack?.isGif ?: initialIsGif
        val dialog =
            KeypadTextDialog(
                context = context,
                title = if (isGif) "Search GIFs" else "Search stickers",
                submitLabel = "Search",
            ) { raw -> performSearch(raw, isGif) }
        activeSearchDialog = dialog
        dialog.setOnDismissListener {
            if (activeSearchDialog == dialog) {
                activeSearchDialog = null
            }
            restoreGridFocus()
        }
        dialog.show()
    }

    internal fun performSearch(
        rawQuery: String,
        isGif: Boolean,
    ) {
        val query = MediaSearchPolicy.normalizeQuery(rawQuery)
        if (query.isEmpty()) return
        val generation = ++searchGeneration
        cancelPickerDownloads()
        showSearchPack(
            PickerPack(
                title = MediaSearchPolicy.packTitle(isGif, query),
                isGif = isGif,
                items = emptyList(),
                searchQuery = query,
                isSearching = true,
                kind = PickerPackKind.SEARCH,
            ),
        )
        if (isGif) {
            telegramManager.searchInlineGifsOutcome(query, chat.id) { outcome ->
                if (!isShowing || generation != searchGeneration) return@searchInlineGifsOutcome
                showSearchPack(outcomeToSearchPack(isGif = true, query = query, outcome = outcome, mapItems = ::mapGifSearchItems))
            }
        } else {
            telegramManager.searchStickersOutcome(query) { outcome ->
                if (!isShowing || generation != searchGeneration) return@searchStickersOutcome
                showSearchPack(outcomeToSearchPack(isGif = false, query = query, outcome = outcome, mapItems = ::mapStickerSearchItems))
            }
        }
    }

    /** One search pack at a time: a new search replaces the old one. */
    private fun showSearchPack(pack: PickerPack) {
        cancelPickerDownloads()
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

    private fun updatePackTitle() {
        val titleView = findViewById<TextView>(R.id.tv_picker_title)
        titleView?.let { it.text = it.context.getString(R.string.ui_gifstickerpickerdialog_pack, currentPackIndex + 1, packs.size) }
    }

    private fun retryCurrentError() {
        val pack = currentPack ?: return
        val query = pack.searchQuery
        if (pack.kind == PickerPackKind.SEARCH && !query.isNullOrBlank()) {
            performSearch(query, pack.isGif)
        } else if (!pack.isGif) {
            stickersRemoteLoaded = false
            installedStickersError = null
            updatePackDisplay()
            ensureRemotePacksLoaded(isGif = false)
        }
    }

    private fun updatePackDisplay() {
        val pack = currentPack ?: return
        updatePackTitle()
        findViewById<TextView>(R.id.tv_picker_pack_name)?.text = pack.title
        if (pack.items.isEmpty()) {
            lastFocusedPosition = RecyclerView.NO_POSITION
            currentPackFileIds.clear()
            adapter?.submitItems(emptyList())
            val errorReason = if (pack.isSearching) null else resolveActivePackError(pack, installedStickersError)
            renderPickerEmptyOrErrorState(this, pack, errorReason)
            updateSoftkeys(null)
        } else {
            findViewById<View>(R.id.layout_picker_error)?.visibility = View.GONE
            applyActivePackItems(pack.items, targetPosition = 0)
        }
    }

    private fun applyActivePackItems(
        items: List<PickerItem>,
        targetPosition: Int,
    ) {
        val loadingView = findViewById<ProgressBar>(R.id.pb_picker_loading)
        val emptyView = findViewById<TextView>(R.id.tv_picker_empty)
        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)

        currentPackFileIds.clear()
        items.forEach { item ->
            if (item.fileId > 0) currentPackFileIds.add(item.fileId)
        }
        loadingView?.visibility = View.GONE
        emptyView?.visibility = View.GONE
        findViewById<View>(R.id.layout_picker_error)?.visibility = View.GONE
        adapter?.submitItems(items)
        lastFocusedPosition = if (targetPosition in items.indices) targetPosition else RecyclerView.NO_POSITION
        updateSoftkeys(items.getOrNull(targetPosition))
        rv?.scrollToPosition(targetPosition)
        rv?.post {
            val activeItems = currentPack?.items
            if (isShowing && activeItems != null && targetPosition in activeItems.indices) {
                rv.findViewHolderForAdapterPosition(targetPosition)?.itemView?.requestFocus()
            }
        }
    }

    private fun requestVisibleThumbnails(boundPosition: Int) {
        if (!isShowing) return
        val items = currentPack?.items ?: return
        if (boundPosition !in items.indices) return
        val endPosition = minOf(items.lastIndex, boundPosition + PICKER_GRID_COLUMNS)
        for (pos in boundPosition..endPosition) {
            requestThumbnailIfNeeded(items[pos])
        }
    }

    private fun requestThumbnailIfNeeded(item: PickerItem) {
        val fileId = item.fileId
        if (fileId <= 0 || !item.filePath.isNullOrBlank()) return
        if (fileId in activePickerDownloadIds) return
        if (telegramManager.requestEphemeralFileDownload(fileId, priority = 1)) {
            activePickerDownloadIds.add(fileId)
        }
    }

    private fun cancelPickerDownloads() {
        if (activePickerDownloadIds.isEmpty()) return
        val toCancel = activePickerDownloadIds.toList()
        activePickerDownloadIds.clear()
        toCancel.forEach { fileId ->
            telegramManager.cancelEphemeralFileDownload(fileId)
        }
    }

    private fun onPickerFileDownloaded(
        fileId: Int,
        filePath: String,
    ) {
        val pack = currentPack ?: return
        var matched = false
        val updatedItems =
            pack.items.map { item ->
                if (item.fileId == fileId) {
                    matched = true
                    item.withFilePath(filePath)
                } else {
                    item
                }
            }
        if (!matched) return
        packs[currentPackIndex] = pack.copy(items = updatedItems)
        val updatedItem = adapter?.updateItemFilePath(fileId, filePath)
        if (updatedItem != null && focusedItem()?.fileId == fileId) {
            updateSoftkeys(updatedItem)
        }
    }

    private fun updateSoftkeys(activeItem: PickerItem? = focusedItem()) {
        val pack = currentPack
        val hasRetryableError =
            pack != null &&
                pack.items.isEmpty() &&
                !pack.isSearching &&
                resolveActivePackError(pack, installedStickersError) != null
        val centerLabel =
            when {
                hasRetryableError -> "Retry"
                shouldPreviewGif(activeItem) -> "Preview"
                else -> "Send"
            }
        val onCenterAction: () -> Unit =
            if (hasRetryableError) {
                { retryCurrentError() }
            } else {
                { activateFocusedItem() }
            }
        setupSoftkeys(
            left = "Options",
            center = centerLabel,
            right = "Back",
            onLeft = { showOptionsMenu() },
            onCenter = onCenterAction,
            onRight = { dismiss() },
        )
    }

    internal fun showOptionsMenu() {
        val pack = currentPack ?: return
        val focused = focusedItem()
        val options =
            buildPickerOptions(
                pack = pack,
                focusedItem = focused,
                onNextPack = { nextPack() },
                onSearch = { openSearch() },
                onUninstallPack = {
                    showUninstallPackConfirm(context, pack, telegramManager, mainHandler, onDismiss = { restoreGridFocus() }) { success, message ->
                        if (!isShowing) return@showUninstallPackConfirm
                        if (success) {
                            val idx = packs.indexOfFirst { it.kind == PickerPackKind.INSTALLED_STICKER_SET && it.setId == pack.setId }
                            if (idx >= 0) {
                                cancelPickerDownloads()
                                packs.removeAt(idx)
                                currentPackIndex = currentPackIndex.coerceIn(0, (packs.size - 1).coerceAtLeast(0))
                                updatePackDisplay()
                            }
                        }
                        showDialogStatus(this, message, isError = !success)
                    }
                },
                onRemoveSavedItem = { item ->
                    showRemoveSavedItemConfirm(context, pack, item, telegramManager, mainHandler, onDismiss = { restoreGridFocus() }) { message ->
                        if (!isShowing) return@showRemoveSavedItemConfirm
                        val packIdx = packs.indexOfFirst { it.kind == pack.kind }
                        if (packIdx >= 0) {
                            val oldPack = packs[packIdx]
                            val prevPos = if (currentPackIndex == packIdx) focusedAdapterPosition(oldPack) else 0
                            val updatedItems = oldPack.items.filterNot { it.fileId == item.fileId }
                            packs[packIdx] = oldPack.copy(items = updatedItems)
                            if (currentPackIndex == packIdx) {
                                if (updatedItems.isEmpty()) {
                                    updatePackDisplay()
                                } else {
                                    applyActivePackItems(updatedItems, prevPos.coerceIn(0, updatedItems.lastIndex))
                                }
                            }
                        }
                        showDialogStatus(this, message, isError = false)
                    }
                },
            )
        OptionsMenuDialog(context, pack.title, options).apply {
            setOnDismissListener { restoreGridFocus() }
            show()
        }
    }

    private fun focusedAdapterPosition(pack: PickerPack): Int {
        if (pack.items.isEmpty()) return RecyclerView.NO_POSITION
        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)
        val focused = rv?.findFocus()
        val livePos =
            if (rv != null && focused != null) {
                rv.findContainingViewHolder(focused)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
            } else {
                RecyclerView.NO_POSITION
            }
        return when {
            livePos in pack.items.indices -> {
                lastFocusedPosition = livePos
                livePos
            }
            lastFocusedPosition in pack.items.indices -> lastFocusedPosition
            else -> 0
        }
    }

    private fun restoreGridFocus(targetPos: Int = lastFocusedPosition) {
        val items = currentPack?.items ?: return
        if (!isShowing || activeSearchDialog?.isShowing == true || targetPos !in items.indices) return
        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)
        val livePos =
            rv?.findFocus()?.let { rv.findContainingViewHolder(it)?.bindingAdapterPosition }
                ?: RecyclerView.NO_POSITION
        if (rv != null && livePos != targetPos) {
            rv.scrollToPosition(targetPos)
            rv.post {
                val activeItems = currentPack?.items
                if (isShowing && activeItems != null && targetPos in activeItems.indices) {
                    rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                }
            }
        }
    }

    private fun focusedItem(): PickerItem? {
        val pack = currentPack ?: return null
        return pack.items.getOrNull(focusedAdapterPosition(pack))
    }

    internal fun activateFocusedItem() {
        focusedItem()?.let { activateItem(it) }
    }

    private fun activateItem(item: PickerItem) {
        if (shouldPreviewGif(item)) {
            showGifPreview(item)
        } else {
            sendItem(item)
        }
    }

    /**
     * Local GIFs open a full-screen preview before sending; Center in the
     * preview sends it, Back/RSK closes the preview without sending.
     */
    private fun showGifPreview(item: PickerItem) {
        val path = item.filePath?.takeIf { it.isNotBlank() } ?: return
        GifPreviewDialog(
            context = context,
            title = item.title,
            filePath = path,
            onSend = { sendItem(item) },
        ).apply {
            setOnDismissListener { restoreGridFocus() }
            show()
        }
    }

    private fun sendItem(item: PickerItem) {
        dismiss()
        if (item.isGif) sendGifItem(item) else sendStickerItem(item)
        if (replyToMessageId != 0L) onReplyConsumed()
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
        val manager = telegramManager
        val targetChat = chat
        val chatId = targetChat.id
        val replyId = replyToMessageId
        val pickedItem = item
        confirmPaidPickerSend(
            coordinator = paidMessageSendCoordinator,
            chat = targetChat,
            onConfirm = buildGifSendAction(manager, chatId, replyId, route, pickedItem),
        )
    }

    private fun sendStickerItem(item: PickerItem) {
        if (onSendSticker != null) {
            onSendSticker.invoke(item.rawSticker ?: StickerItem(item.fileId, item.emoji, item.filePath, item.title))
            return
        }
        val manager = telegramManager
        val targetChat = chat
        val chatId = targetChat.id
        val replyId = replyToMessageId
        val pickedItem = item
        confirmPaidPickerSend(
            coordinator = paidMessageSendCoordinator,
            chat = targetChat,
            onConfirm = buildStickerSendAction(manager, chatId, replyId, pickedItem),
        )
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        return when {
            shortcutsEnabled && keyCode == KeyEvent.KEYCODE_0 -> {
                if (event.repeatCount == 0) nextPack()
                true
            }
            shortcutsEnabled && keyCode == KeyEvent.KEYCODE_POUND -> {
                if (event.repeatCount == 0) prevPack()
                true
            }
            keyCode == KeyEvent.KEYCODE_SEARCH || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_STAR) -> {
                if (event.repeatCount == 0) openSearch()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        isStopped = true
        activeSearchDialog = null
        lastFocusedPosition = RecyclerView.NO_POSITION
        cancelPickerDownloads()
        unregisterFileUpdateListener()
        currentPackFileIds.clear()
        val rv = findViewById<RecyclerView>(R.id.rv_picker_grid)
        if (rv != null) {
            for (i in 0 until rv.childCount) {
                val holder = rv.getChildViewHolder(rv.getChildAt(i)) as? PickerGridAdapter.PickerViewHolder
                holder?.clearImage()
            }
            rv.adapter = null
        }
        adapter = null
        packs.clear()
        super.onStop()
    }
}

private fun buildInitialPickerPacks(
    telegramManager: TelegramManager,
    gifsRemoteLoaded: Boolean,
    stickersRemoteLoaded: Boolean,
): List<PickerPack> {
    val savedGifItems = telegramManager.getLocalSavedGifs().mapIndexed { idx, gif -> gif.toSavedGifPickerItem(idx) }
    val savedStickerItems = telegramManager.getLocalSavedStickers().mapIndexed { idx, st -> st.toSavedStickerPickerItem(idx) }
    return listOf(
        PickerPack(
            title = "Saved GIFs",
            isGif = true,
            items = savedGifItems,
            isLoading = savedGifItems.isEmpty() && !gifsRemoteLoaded,
            kind = PickerPackKind.SAVED_GIFS,
        ),
        PickerPack("Reaction GIFs", isGif = true, items = buildReactionGifItems(), kind = PickerPackKind.BUILTIN),
        PickerPack(
            title = "Saved Stickers",
            isGif = false,
            items = savedStickerItems,
            isLoading = savedStickerItems.isEmpty() && !stickersRemoteLoaded,
            kind = PickerPackKind.SAVED_STICKERS,
        ),
        PickerPack("Popular Stickers", isGif = false, items = buildPopularStickerItems(), kind = PickerPackKind.BUILTIN),
    )
}

private fun <T> outcomeToSearchPack(
    isGif: Boolean,
    query: String,
    outcome: ListLoadOutcome<List<T>>,
    mapItems: (List<T>) -> List<PickerItem>,
): PickerPack =
    when (outcome) {
        is ListLoadOutcome.Success -> searchPack(isGif = isGif, query = query, items = mapItems(outcome.data))
        is ListLoadOutcome.StaleWithError ->
            searchPack(isGif = isGif, query = query, items = mapItems(outcome.data), error = outcome.error)
        is ListLoadOutcome.Failure ->
            searchPack(isGif = isGif, query = query, items = emptyList(), error = outcome.error)
    }

private fun PickerItem.withFilePath(newFilePath: String): PickerItem =
    copy(
        filePath = newFilePath,
        rawSticker = rawSticker?.copy(filePath = newFilePath),
        rawGif = rawGif?.copy(filePath = newFilePath),
    )

private fun mapGifSearchItems(gifs: List<SavedGifItem>): List<PickerItem> =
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

private fun mapStickerSearchItems(stickers: List<StickerItem>): List<PickerItem> =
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

private fun searchPack(
    isGif: Boolean,
    query: String,
    items: List<PickerItem>,
    error: ListLoadErrorReason? = null,
): PickerPack =
    PickerPack(
        title = MediaSearchPolicy.packTitle(isGif, query),
        isGif = isGif,
        items = items,
        searchQuery = query,
        kind = PickerPackKind.SEARCH,
        error = error,
    )

private fun resolveActivePackError(
    pack: PickerPack,
    installedStickersError: ListLoadErrorReason?,
): ListLoadErrorReason? =
    when {
        pack.error != null -> pack.error
        pack.kind == PickerPackKind.SAVED_STICKERS && installedStickersError != null -> installedStickersError
        else -> null
    }

private fun renderPickerEmptyOrErrorState(
    dialog: BaseDialog,
    pack: PickerPack,
    errorReason: ListLoadErrorReason?,
) {
    val loadingView = dialog.findViewById<ProgressBar>(R.id.pb_picker_loading)
    val emptyView = dialog.findViewById<TextView>(R.id.tv_picker_empty)
    val errorLayout = dialog.findViewById<View>(R.id.layout_picker_error)
    if (errorReason != null) {
        loadingView?.visibility = View.GONE
        emptyView?.visibility = View.GONE
        errorLayout?.visibility = View.VISIBLE
        dialog.findViewById<TextView>(R.id.tv_picker_error_title)?.text = errorReason.title
        dialog.findViewById<TextView>(R.id.tv_picker_error_detail)?.text = errorReason.detail
        dialog.findViewById<View>(R.id.btn_picker_retry)?.let { it.requestFocus() || it.requestFocusFromTouch() }
    } else {
        errorLayout?.visibility = View.GONE
        loadingView?.visibility = if (pack.isLoading || pack.isSearching) View.VISIBLE else View.GONE
        emptyView?.visibility = View.VISIBLE
        emptyView?.text =
            when {
                pack.isSearching -> "Searching…"
                pack.isLoading -> "Loading saved ${if (pack.isGif) "GIFs" else "stickers"}…"
                pack.searchQuery != null -> MediaSearchPolicy.emptyText(pack.isGif, pack.searchQuery)
                else -> "No ${if (pack.isGif) "GIFs" else "stickers"} saved yet"
            }
    }
}

private class PickerGridAdapter(
    private val onItemClick: (PickerItem) -> Unit,
    private val onItemFocused: (Int, PickerItem) -> Unit,
    private val onItemBound: (Int) -> Unit,
) : RecyclerView.Adapter<PickerGridAdapter.PickerViewHolder>() {
    private val items = mutableListOf<PickerItem>()

    companion object {
        const val PAYLOAD_THUMBNAIL = "PAYLOAD_THUMBNAIL"
    }

    fun submitItems(newItems: List<PickerItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun updateItemFilePath(
        fileId: Int,
        filePath: String,
    ): PickerItem? {
        var updatedItem: PickerItem? = null
        for (i in items.indices) {
            if (items[i].fileId == fileId) {
                val updated = items[i].withFilePath(filePath)
                items[i] = updated
                updatedItem = updated
                notifyItemChanged(i, PAYLOAD_THUMBNAIL)
            }
        }
        return updatedItem
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): PickerViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_gif_sticker_picker, parent, false)
        return PickerViewHolder(view, onItemClick, onItemFocused)
    }

    override fun onBindViewHolder(
        holder: PickerViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.any { it == PAYLOAD_THUMBNAIL }) {
            holder.bindThumbnail(items[position])
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun onBindViewHolder(
        holder: PickerViewHolder,
        position: Int,
    ) {
        holder.bind(items[position])
        onItemBound(position)
    }

    override fun onViewRecycled(holder: PickerViewHolder) {
        super.onViewRecycled(holder)
        holder.clearImage()
    }

    override fun getItemCount(): Int = items.size

    class PickerViewHolder(
        itemView: View,
        private val onItemClick: (PickerItem) -> Unit,
        private val onItemFocused: (Int, PickerItem) -> Unit,
    ) : RecyclerView.ViewHolder(itemView) {
        private val ivThumb: ImageView = itemView.findViewById(R.id.iv_picker_thumb)
        private val tvEmoji: TextView = itemView.findViewById(R.id.tv_picker_emoji)
        private val tvCaption: TextView = itemView.findViewById(R.id.tv_picker_caption)
        private var boundItem: PickerItem? = null

        init {
            itemView.setOnClickListener {
                boundItem?.let(onItemClick)
            }
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val pos = bindingAdapterPosition
                    val item = boundItem
                    if (pos != RecyclerView.NO_POSITION && item != null) {
                        onItemFocused(pos, item)
                    }
                }
            }
        }

        fun bind(item: PickerItem) {
            tvCaption.text = item.title
            itemView.contentDescription = item.title
            bindThumbnail(item)
        }

        fun bindThumbnail(item: PickerItem) {
            boundItem = item
            val path = item.filePath
            if (!path.isNullOrBlank()) {
                val thumbPx = (PICKER_THUMB_SIZE_DP * itemView.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                ivThumb.visibility = View.VISIBLE
                tvEmoji.visibility = View.GONE
                ivThumb.load(File(path)) {
                    size(thumbPx, thumbPx)
                    setParameter(TgsDecoder.PARAM_STATIC_FRAME, true)
                    listener(
                        onError = { _, _ ->
                            ivThumb.setImageDrawable(null)
                            showFallbackText(item)
                        },
                    )
                }
            } else {
                clearImage()
                showFallbackText(item)
            }
        }

        fun clearImage() {
            ivThumb.dispose()
            ivThumb.setImageDrawable(null)
        }

        private fun showFallbackText(item: PickerItem) {
            ivThumb.visibility = View.GONE
            tvEmoji.visibility = View.VISIBLE
            tvEmoji.text =
                when {
                    item.emoji.isNotBlank() -> item.emoji
                    item.isGif -> "🎞️"
                    else -> "🎨"
                }
        }
    }
}

private fun shouldPreviewGif(item: PickerItem?): Boolean = item != null && item.isGif && !item.filePath.isNullOrBlank()

private fun buildReactionGifItems(): List<PickerItem> =
    REACTION_GIFS.mapIndexed { idx, title ->
        PickerItem(
            id = "reaction_gif_$idx",
            title = title,
            isGif = true,
        )
    }

private fun buildPopularStickerItems(): List<PickerItem> =
    POPULAR_STICKERS.mapIndexed { idx, (emoji, name) ->
        PickerItem(
            id = "popular_sticker_$idx",
            title = "$emoji $name",
            emoji = emoji,
            isGif = false,
        )
    }

private fun SavedGifItem.toSavedGifPickerItem(idx: Int): PickerItem =
    PickerItem(
        id = "saved_gif_${fileId}_$idx",
        title = caption.ifBlank { "GIF #${idx + 1}" },
        filePath = filePath,
        fileId = fileId,
        isGif = true,
        rawGif = this,
    )

private fun StickerItem.toSavedStickerPickerItem(idx: Int): PickerItem =
    PickerItem(
        id = "saved_sticker_${fileId}_$idx",
        title = if (emoji.isNotBlank()) "$emoji Sticker" else "Sticker #${idx + 1}",
        emoji = emoji,
        filePath = filePath,
        fileId = fileId,
        isGif = false,
        rawSticker = this,
    )

private fun StickerSetModel.toInstalledPickerPack(): PickerPack {
    val items =
        stickers.mapIndexed { idx, st ->
            PickerItem(
                id = "set_${id}_${st.fileId}_$idx",
                title = if (st.emoji.isNotBlank()) "${st.emoji} ${st.setName}" else "Sticker #${idx + 1}",
                emoji = st.emoji,
                filePath = st.filePath,
                fileId = st.fileId,
                isGif = false,
                rawSticker = st,
            )
        }
    return PickerPack(
        title = "📦 $title",
        isGif = false,
        items = items,
        setId = id,
        kind = PickerPackKind.INSTALLED_STICKER_SET,
    )
}

private fun buildPickerOptions(
    pack: PickerPack,
    focusedItem: PickerItem?,
    onNextPack: () -> Unit,
    onSearch: () -> Unit,
    onUninstallPack: () -> Unit,
    onRemoveSavedItem: (PickerItem) -> Unit,
): List<MenuOption> {
    val options = mutableListOf<MenuOption>()
    options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_gif_sticker_picker_dialog_next_pack), onNextPack))
    options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_gif_sticker_picker_dialog_search), onSearch))
    if (pack.kind == PickerPackKind.INSTALLED_STICKER_SET && pack.setId != 0L) {
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_gif_sticker_picker_dialog_uninstall_pack), onUninstallPack))
    }
    if (pack.kind == PickerPackKind.SAVED_STICKERS && focusedItem != null && focusedItem.fileId > 0) {
        options.add(
            MenuOption(
                options.size + 1,
                UiText.resource(R.string.menu_gif_sticker_picker_dialog_remove_saved_sticker),
            ) { onRemoveSavedItem(focusedItem) },
        )
    }
    if (pack.kind == PickerPackKind.SAVED_GIFS && focusedItem != null && focusedItem.fileId > 0) {
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_gif_sticker_picker_dialog_remove_saved_gif)) { onRemoveSavedItem(focusedItem) })
    }
    return options
}

private fun showUninstallPackConfirm(
    context: Context,
    pack: PickerPack,
    telegramManager: TelegramManager,
    mainHandler: Handler,
    onDismiss: () -> Unit = {},
    onDone: (Boolean, String) -> Unit,
) {
    val label = pack.title.removePrefix("📦 ").trim().ifBlank { "this pack" }
    OptionsMenuDialog(
        context,
        "Uninstall $label?\nYou can reinstall it anytime from a sticker or link.",
        listOf(
            MenuOption(1, UiText.resource(R.string.menu_gif_sticker_picker_dialog_cancel)) {},
            MenuOption(2, UiText.resource(R.string.menu_gif_sticker_picker_dialog_uninstall)) {
                telegramManager.uninstallStickerSet(pack.setId) { result ->
                    mainHandler.post {
                        result.fold(
                            onSuccess = { onDone(true, "Uninstalled $label") },
                            onFailure = { onDone(false, it.message ?: "Could not uninstall pack") },
                        )
                    }
                }
            },
        ),
    ).apply {
        setOnDismissListener { onDismiss() }
        show()
    }
}

private fun showRemoveSavedItemConfirm(
    context: Context,
    pack: PickerPack,
    item: PickerItem,
    telegramManager: TelegramManager,
    mainHandler: Handler,
    onDismiss: () -> Unit = {},
    onDone: (String) -> Unit,
) {
    val isGif = pack.kind == PickerPackKind.SAVED_GIFS
    val noun = if (isGif) "saved GIF" else "saved sticker"
    OptionsMenuDialog(
        context,
        "Remove $noun?\n${item.title}",
        listOf(
            MenuOption(1, UiText.resource(R.string.menu_gif_sticker_picker_dialog_cancel)) {},
            MenuOption(2, UiText.resource(R.string.menu_gif_sticker_picker_dialog_remove)) {
                val callback: (Boolean) -> Unit = { success ->
                    val msg = if (success) "Removed $noun" else "Removed $noun locally"
                    mainHandler.post { onDone(msg) }
                }
                if (isGif) {
                    telegramManager.removeSavedGif(item.fileId, callback)
                } else {
                    telegramManager.removeFavoriteSticker(item.fileId, callback)
                }
            },
        ),
    ).apply {
        setOnDismissListener { onDismiss() }
        show()
    }
}

private fun showDialogStatus(
    dialog: BaseDialog,
    message: String,
    isError: Boolean,
) {
    val root = dialog.window?.decorView ?: dialog.context.findActivity()?.window?.decorView ?: return
    StatusMessageDispatcher.showStatus(root, message, isError = isError)
}

private fun resolveRestoredFocusIndex(
    previousItem: PickerItem?,
    previousPosition: Int,
    newItems: List<PickerItem>,
): Int {
    val matchedIndex =
        if (previousItem != null && previousItem.fileId != 0) {
            newItems.indexOfFirst { it.fileId == previousItem.fileId }
        } else {
            -1
        }
    return when {
        matchedIndex >= 0 -> matchedIndex
        previousPosition >= 0 -> previousPosition.coerceIn(0, newItems.lastIndex)
        else -> 0
    }
}

private fun confirmPaidPickerSend(
    coordinator: PaidMessageSendCoordinator?,
    chat: ChatModel,
    onConfirm: (Long) -> Unit,
) {
    if (coordinator != null) {
        coordinator.confirmAndSend(chat = chat, messageCount = 1, onConfirm = onConfirm)
    } else {
        onConfirm(0L)
    }
}

private fun buildGifSendAction(
    telegramManager: TelegramManager,
    chatId: Long,
    replyToMessageId: Long,
    route: MediaSearchPolicy.GifSendRoute,
    item: PickerItem,
): (Long) -> Unit =
    { paidStarCount ->
        when (route) {
            MediaSearchPolicy.GifSendRoute.INLINE_RESULT ->
                telegramManager.sendInlineQueryResult(
                    chatId,
                    item.rawGif?.queryId ?: 0L,
                    item.rawGif?.resultId.orEmpty(),
                    replyToMessageId = replyToMessageId,
                    paidMessageStarCount = paidStarCount,
                )
            MediaSearchPolicy.GifSendRoute.SAVED_ANIMATION ->
                telegramManager.sendSavedAnimation(
                    chatId,
                    item.fileId,
                    item.rawGif?.durationSeconds ?: 0,
                    item.title,
                    replyToMessageId = replyToMessageId,
                    paidMessageStarCount = paidStarCount,
                )
            MediaSearchPolicy.GifSendRoute.DOCUMENT ->
                telegramManager.sendDocument(
                    chatId,
                    item.filePath.orEmpty(),
                    item.title,
                    replyToMessageId = replyToMessageId,
                    paidMessageStarCount = paidStarCount,
                )
            MediaSearchPolicy.GifSendRoute.TEXT ->
                telegramManager.sendMessage(
                    chatId,
                    "🎞️ [${item.title}]",
                    replyToMessageId = replyToMessageId,
                    paidMessageStarCount = paidStarCount,
                )
        }
    }

private fun buildStickerSendAction(
    telegramManager: TelegramManager,
    chatId: Long,
    replyToMessageId: Long,
    item: PickerItem,
): (Long) -> Unit =
    { paidStarCount ->
        if (item.fileId > 0) {
            telegramManager.sendSticker(
                chatId,
                item.fileId,
                item.emoji,
                replyToMessageId = replyToMessageId,
                paidMessageStarCount = paidStarCount,
            )
        } else if (item.emoji.isNotBlank()) {
            telegramManager.sendStickerEmoji(
                chatId,
                item.emoji,
                replyToMessageId = replyToMessageId,
                paidMessageStarCount = paidStarCount,
            )
        } else if (!item.filePath.isNullOrBlank()) {
            telegramManager.sendLocalSticker(
                chatId,
                item.filePath,
                replyToMessageId,
                paidMessageStarCount = paidStarCount,
            )
        } else {
            telegramManager.sendMessage(
                chatId,
                item.title,
                replyToMessageId = replyToMessageId,
                paidMessageStarCount = paidStarCount,
            )
        }
    }
