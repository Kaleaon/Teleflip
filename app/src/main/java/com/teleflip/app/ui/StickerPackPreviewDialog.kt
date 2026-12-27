// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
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
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import com.teleflip.app.R
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerPackPolicy
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val PREVIEW_GRID_COLUMNS = 3
private const val PREVIEW_THUMB_SIZE_DP = 48

/**
 * D-pad-navigable 3-column preview dialog for a Telegram sticker or
 * custom emoji pack. Uses ephemeral thumbnail downloads and cancels
 * pending downloads on stop to respect feature-phone memory/storage limits.
 */
class StickerPackPreviewDialog(
    context: Context,
    initialSet: StickerSetModel,
    private val telegramManager: TelegramManager,
    private val activeChat: ChatModel? = null,
    private val onNotify: (String, Boolean) -> Unit = { _, _ -> },
    private val onSendSticker: ((StickerItem) -> Unit)? = null,
    private val onInsertCustomEmoji: ((StickerItem) -> Unit)? = null,
) : BaseDialog(context) {
    internal var stickerSet: StickerSetModel = initialSet
        private set

    private var isMutating = false
    private var lastFocusedPosition: Int = RecyclerView.NO_POSITION
    private var adapter: PackPreviewAdapter? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeDownloadIds = ConcurrentHashMap.newKeySet<Int>()
    private val packFileIds = ConcurrentHashMap.newKeySet<Int>()
    private var fileUpdateListenerRegistered = false

    private val fileUpdateListener: (TdApi.File) -> Unit = { file ->
        val path = file.local?.takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path
        if (path != null) {
            activeDownloadIds.remove(file.id)
            if (isShowing && file.id in packFileIds) {
                mainHandler.post {
                    if (!isShowing) return@post
                    onPreviewFileDownloaded(file.id, path)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_sticker_pack_preview)
        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        val rv = findViewById<RecyclerView>(R.id.rv_pack_preview_grid)
        rv?.itemAnimator = null
        rv?.layoutManager = GridLayoutManager(context, PREVIEW_GRID_COLUMNS)
        adapter =
            PackPreviewAdapter(
                onItemClick = { item -> handleCenterAction(item) },
                onItemFocused = { position -> lastFocusedPosition = position },
                onItemBound = { position -> requestVisibleThumbnails(position) },
            )
        rv?.adapter = adapter

        registerFileUpdateListener()
        bindPackState()
    }

    override fun onStart() {
        super.onStart()
        registerFileUpdateListener()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            restoreGridFocus()
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        return if (KeypadShortcutPolicy.isEnabled(context) && keyCode == KeyEvent.KEYCODE_STAR) {
            focusedSticker()?.let { saveFavorite(it) }
            true
        } else {
            super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        cancelDownloads()
        unregisterFileUpdateListener()
        packFileIds.clear()
        clearVisibleImages()
        super.onStop()
    }

    private fun bindPackState() {
        findViewById<TextView>(R.id.tv_pack_meta)?.text =
            StickerPackPolicy.headerMeta(
                isCustomEmoji = stickerSet.isCustomEmoji,
                isMask = stickerSet.isMask,
                count = stickerSet.stickers.size,
            )
        findViewById<TextView>(R.id.tv_pack_title)?.text = stickerSet.title.ifBlank { "Sticker Pack" }
        findViewById<TextView>(R.id.tv_pack_status)?.text =
            if (isMutating) "Updating…" else StickerPackPolicy.installStatusLabel(stickerSet.isInstalled)

        val emptyView = findViewById<TextView>(R.id.tv_pack_preview_empty)
        val rv = findViewById<RecyclerView>(R.id.rv_pack_preview_grid)
        packFileIds.clear()
        stickerSet.stickers.forEach { if (it.fileId > 0) packFileIds.add(it.fileId) }

        lastFocusedPosition = RecyclerView.NO_POSITION
        if (stickerSet.stickers.isEmpty()) {
            emptyView?.visibility = View.VISIBLE
            adapter?.submitItems(emptyList())
        } else {
            emptyView?.visibility = View.GONE
            adapter?.submitItems(stickerSet.stickers)
            rv?.post {
                rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }
        updateSoftkeys()
    }

    private fun updateSoftkeys() {
        val leftLabel =
            when {
                isMutating -> "Working…"
                stickerSet.isInstalled -> "Uninstall"
                else -> "Install"
            }
        val canInsertCustomEmoji = stickerSet.isCustomEmoji && onInsertCustomEmoji != null
        val canSend = !stickerSet.isCustomEmoji && (onSendSticker != null || activeChat != null)
        val centerLabel =
            when {
                stickerSet.stickers.isEmpty() -> ""
                canInsertCustomEmoji -> "Insert"
                canSend -> "Send"
                else -> "Save"
            }
        setupSoftkeys(
            left = leftLabel,
            center = centerLabel,
            right = "Back",
            onLeft = { if (!isMutating) toggleInstallState() },
            onCenter = { focusedSticker()?.let { handleCenterAction(it) } },
            onRight = { dismiss() },
        )
    }

    private fun toggleInstallState() {
        if (stickerSet.isInstalled) {
            confirmUninstall()
        } else {
            performInstallToggle(install = true)
        }
    }

    private fun confirmUninstall() {
        val savedPos = lastFocusedPosition
        val packName = stickerSet.title.ifBlank { "this sticker pack" }
        OptionsMenuDialog(
            context,
            "Uninstall $packName?\nYou can reinstall it anytime from a sticker or link.",
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_sticker_pack_preview_dialog_cancel)) {},
                MenuOption(2, UiText.resource(R.string.menu_sticker_pack_preview_dialog_uninstall)) { performInstallToggle(install = false) },
            ),
        ).apply {
            setOnDismissListener { restoreGridFocus(savedPos) }
            show()
        }
    }

    private fun performInstallToggle(install: Boolean) {
        isMutating = true
        findViewById<TextView>(R.id.tv_pack_status)?.setText(R.string.ui_stickerpackpreviewdialog_updating)
        updateSoftkeys()
        val callback: (Result<Unit>) -> Unit = { result ->
            mainHandler.post {
                if (!isShowing) return@post
                isMutating = false
                result.fold(
                    onSuccess = {
                        stickerSet = stickerSet.copy(isInstalled = install)
                        findViewById<TextView>(R.id.tv_pack_status)?.text =
                            StickerPackPolicy.installStatusLabel(install)
                        updateSoftkeys()
                        val action = if (install) "Installed" else "Uninstalled"
                        onNotify("$action ${stickerSet.title.ifBlank { "sticker pack" }}", false)
                    },
                    onFailure = { error ->
                        findViewById<TextView>(R.id.tv_pack_status)?.text =
                            StickerPackPolicy.installStatusLabel(stickerSet.isInstalled)
                        updateSoftkeys()
                        onNotify(error.message ?: "Could not update sticker pack", true)
                    },
                )
            }
        }
        if (install) {
            telegramManager.installStickerSet(stickerSet.id, callback)
        } else {
            telegramManager.uninstallStickerSet(stickerSet.id, callback)
        }
    }

    private fun handleCenterAction(item: StickerItem) {
        if (stickerSet.isCustomEmoji && onInsertCustomEmoji != null) {
            dismiss()
            onInsertCustomEmoji.invoke(item)
            return
        }
        val canSend = !stickerSet.isCustomEmoji && (onSendSticker != null || activeChat != null)
        if (!canSend) {
            saveFavorite(item)
            return
        }
        dismiss()
        if (onSendSticker != null) {
            onSendSticker.invoke(item)
        } else if (activeChat != null && item.fileId > 0) {
            telegramManager.sendSticker(activeChat.id, item.fileId, item.emoji)
        }
    }

    private fun saveFavorite(item: StickerItem) {
        if (item.fileId <= 0) return
        telegramManager.saveSticker(
            fileId = item.fileId,
            emoji = item.emoji,
            setName = stickerSet.title,
            filePath = item.filePath,
        ) { success ->
            mainHandler.post {
                onNotify(if (success) "Sticker saved to favorites" else "Could not save sticker", !success)
            }
        }
    }

    private fun focusedSticker(): StickerItem? {
        if (stickerSet.stickers.isEmpty()) return null
        val rv = findViewById<RecyclerView>(R.id.rv_pack_preview_grid)
        val focused = rv?.findFocus()
        val livePos =
            if (rv != null && focused != null) {
                rv.findContainingViewHolder(focused)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
            } else {
                RecyclerView.NO_POSITION
            }
        val resolvedPos =
            when {
                livePos in stickerSet.stickers.indices -> {
                    lastFocusedPosition = livePos
                    livePos
                }
                lastFocusedPosition in stickerSet.stickers.indices -> lastFocusedPosition
                else -> RecyclerView.NO_POSITION
            }
        return stickerSet.stickers.getOrNull(resolvedPos)
    }

    private fun restoreGridFocus(targetPos: Int = lastFocusedPosition) {
        if (!isShowing || stickerSet.stickers.isEmpty()) return
        if (targetPos !in stickerSet.stickers.indices) return
        val rv = findViewById<RecyclerView>(R.id.rv_pack_preview_grid) ?: return
        val livePos =
            rv.findFocus()?.let { rv.findContainingViewHolder(it)?.bindingAdapterPosition }
                ?: RecyclerView.NO_POSITION
        if (livePos == targetPos) return
        rv.post {
            if (!isShowing || targetPos !in stickerSet.stickers.indices) return@post
            rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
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

    private fun requestVisibleThumbnails(boundPosition: Int) {
        if (!isShowing) return
        val items = stickerSet.stickers
        if (boundPosition !in items.indices) return
        val endPosition = minOf(items.lastIndex, boundPosition + PREVIEW_GRID_COLUMNS)
        for (pos in boundPosition..endPosition) {
            requestThumbnailIfNeeded(items[pos])
        }
    }

    private fun requestThumbnailIfNeeded(item: StickerItem) {
        val fileId = item.fileId
        if (fileId <= 0 || !item.filePath.isNullOrBlank() || fileId in activeDownloadIds) return
        if (telegramManager.requestEphemeralFileDownload(fileId, priority = 1)) {
            activeDownloadIds.add(fileId)
        }
    }

    private fun cancelDownloads() {
        if (activeDownloadIds.isEmpty()) return
        val toCancel = activeDownloadIds.toList()
        activeDownloadIds.clear()
        toCancel.forEach { fileId -> telegramManager.cancelEphemeralFileDownload(fileId) }
    }

    private fun onPreviewFileDownloaded(
        fileId: Int,
        filePath: String,
    ) {
        var matched = false
        val updatedStickers =
            stickerSet.stickers.map { item ->
                if (item.fileId == fileId) {
                    matched = true
                    item.copy(filePath = filePath)
                } else {
                    item
                }
            }
        if (!matched) return
        stickerSet = stickerSet.copy(stickers = updatedStickers)
        adapter?.updateFilePath(fileId, filePath)
    }

    private fun clearVisibleImages() {
        val rv = findViewById<RecyclerView>(R.id.rv_pack_preview_grid) ?: return
        for (i in 0 until rv.childCount) {
            val holder = rv.getChildViewHolder(rv.getChildAt(i)) as? PackPreviewAdapter.PreviewViewHolder
            holder?.clearImage()
        }
    }
}

private class PackPreviewAdapter(
    private val onItemClick: (StickerItem) -> Unit,
    private val onItemFocused: (Int) -> Unit,
    private val onItemBound: (Int) -> Unit,
) : RecyclerView.Adapter<PackPreviewAdapter.PreviewViewHolder>() {
    private val items = mutableListOf<StickerItem>()

    companion object {
        const val PAYLOAD_THUMBNAIL = "PAYLOAD_THUMBNAIL"
    }

    fun submitItems(newItems: List<StickerItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun updateFilePath(
        fileId: Int,
        filePath: String,
    ) {
        for (i in items.indices) {
            if (items[i].fileId == fileId) {
                items[i] = items[i].copy(filePath = filePath)
                notifyItemChanged(i, PAYLOAD_THUMBNAIL)
            }
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): PreviewViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_gif_sticker_picker, parent, false)
        return PreviewViewHolder(view, onItemClick, onItemFocused)
    }

    override fun onBindViewHolder(
        holder: PreviewViewHolder,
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
        holder: PreviewViewHolder,
        position: Int,
    ) {
        holder.bind(items[position], position)
        onItemBound(position)
    }

    override fun onViewRecycled(holder: PreviewViewHolder) {
        super.onViewRecycled(holder)
        holder.clearImage()
    }

    override fun getItemCount(): Int = items.size

    class PreviewViewHolder(
        itemView: View,
        private val onItemClick: (StickerItem) -> Unit,
        private val onItemFocused: (Int) -> Unit,
    ) : RecyclerView.ViewHolder(itemView) {
        private val ivThumb: ImageView = itemView.findViewById(R.id.iv_picker_thumb)
        private val tvEmoji: TextView = itemView.findViewById(R.id.tv_picker_emoji)
        private val tvCaption: TextView = itemView.findViewById(R.id.tv_picker_caption)
        private var boundItem: StickerItem? = null

        init {
            itemView.setOnClickListener {
                boundItem?.let(onItemClick)
            }
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onItemFocused(pos)
                    }
                }
            }
        }

        fun bind(
            item: StickerItem,
            position: Int,
        ) {
            val label = item.emoji.ifBlank { "#${position + 1}" }
            tvCaption.text = label
            itemView.contentDescription = label
            bindThumbnail(item)
        }

        fun bindThumbnail(item: StickerItem) {
            boundItem = item
            val path = item.filePath
            if (!path.isNullOrBlank()) {
                val thumbPx = (PREVIEW_THUMB_SIZE_DP * itemView.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                ivThumb.visibility = View.VISIBLE
                tvEmoji.visibility = View.GONE
                ivThumb.load(File(path)) {
                    size(thumbPx, thumbPx)
                    setParameter(TgsDecoder.PARAM_STATIC_FRAME, true)
                    listener(
                        onError = { _, _ ->
                            ivThumb.setImageDrawable(null)
                            showFallback(item)
                        },
                    )
                }
            } else {
                clearImage()
                showFallback(item)
            }
        }

        fun clearImage() {
            ivThumb.dispose()
            ivThumb.setImageDrawable(null)
        }

        private fun showFallback(item: StickerItem) {
            ivThumb.visibility = View.GONE
            tvEmoji.visibility = View.VISIBLE
            tvEmoji.text = item.emoji.ifBlank { "🎨" }
        }
    }
}
