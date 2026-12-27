// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.media.ImageBrowserHelper
import com.teleflip.app.media.ImageBrowserHelper.ImageEntry
import com.teleflip.app.media.MediaStoreMediaScanner
import com.teleflip.app.model.UiText
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.storage.DownloadDirectory
import com.teleflip.app.storage.LegacyPublicStorage
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Image browser dialog (phase108 spec §2a, step 3).
 *
 * Lists the pictures on the SD card — the TeleFlip download folder plus
 * the card's DCIM / Pictures / Download folders — 50 rows per page with
 * a "More…" row at the bottom. D-pad moves, Center opens the picture in
 * the media viewer, LSK opens the menu (source, sort, refresh), RSK
 * backs out. Rows announce file name + position through
 * contentDescription, like the options menu.
 *
 * v1 is the SD-card source only: the Gallery source needs
 * READ_MEDIA_IMAGES (spec §4), which Joe has not approved, so the menu
 * names it as unavailable instead of switching to it. The last sort
 * order is persisted in `teleflip_prefs`; the source is fixed to the
 * SD card until step 5 adds the Gallery half.
 *
 * The open callback receives the entry plus the current sorted list
 * and the entry's position in it, so the viewer can step through the
 * list with `7`/`9` (spec §2b, step 4).
 *
 * [scanEntries] is the seam the dialog scans through (production: the
 * SD scan below, on a background thread so a big card never blocks the
 * UI). [initialEntries] renders synchronously instead of scanning — the
 * Robolectric tests pass fake entries through it, so they never touch
 * the filesystem or a background thread; production always passes null.
 */
class ImageBrowserDialog(
    context: Context,
    private val onOpenImage: (ImageEntry, List<ImageEntry>, Int) -> Unit,
    private val scanEntries: () -> List<ImageEntry> = { scanSdCardImages(context) },
    initialEntries: List<ImageEntry>? = null,
    // Pick mode (Joe, Dec 12 2026: the send-photo list showed only
    // file names — "you really need to be able to see a picture to
    // decide which ones you're sending"). When set, Center/click
    // hands the entry to the caller and dismisses instead of
    // opening the viewer; rows, thumbnails, paging and the SD scan
    // are the browser's, so the picker can never drift from it.
    private val onPickImage: ((ImageEntry) -> Unit)? = null,
    // Pick-mode escape hatch for pictures outside the scanned SD
    // folders: LSK menu row that dismisses and lets the caller
    // launch the system picker.
    private val onBrowseSystem: (() -> Unit)? = null,
) : BaseDialog(context) {
    private val dialogJob = SupervisorJob()
    private val dialogScope =
        CoroutineScope(
            Dispatchers.Main + dialogJob +
                CoroutineFailureHandler.handler("ImageBrowserDialog"),
        )
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var newestFirst: Boolean = prefs.getBoolean(PREF_SORT_NEWEST, true)
    private var allEntries: List<ImageEntry> = initialEntries ?: emptyList()
    private var shownCount: Int = 0
    private var loaded: Boolean = initialEntries != null
    private var sdAvailable: Boolean = false

    private var rv: RecyclerView? = null
    private var tvTitle: TextView? = null
    private var tvHint: TextView? = null
    private var adapter: ImageAdapter? = null

    private sealed interface DisplayRow

    private data class ImageRow(val entry: ImageEntry, val totalCount: Int) : DisplayRow

    private data class MoreRow(val remaining: Int) : DisplayRow

    private data class MessageRow(val text: String) : DisplayRow

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_options_menu)
        setupDismissKeys()

        tvTitle = findViewById(R.id.tv_menu_title)
        tvHint = findViewById(R.id.tv_menu_hint)
        rv =
            findViewById<RecyclerView>(R.id.rv_menu_options)?.also {
                it.layoutManager = LinearLayoutManager(context)
                adapter = ImageAdapter()
                it.adapter = adapter
            }

        setupSoftkeys(
            left = "Menu",
            center = if (onPickImage != null) "Send" else "Open",
            right = "Back",
            onLeft = { showLskMenu() },
            onCenter = { openFocusedRow() },
            onRight = { dismiss() },
        )
        if (loaded) {
            shownCount = minOf(ImageBrowserHelper.PAGE_SIZE, allEntries.size)
            render()
        } else {
            reload()
        }
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onStop() {
        dialogJob.cancelChildren()
        rv.detachAdapter()
        super.onStop()
    }

    private fun reload() {
        loaded = false
        render()
        dialogScope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching { scanEntries() }.getOrDefault(emptyList()) to
                        StorageManager.isSdCardAvailable(context)
                }
            allEntries = ImageBrowserHelper.sortImages(result.first, newestFirst)
            sdAvailable = result.second
            shownCount = minOf(ImageBrowserHelper.PAGE_SIZE, allEntries.size)
            loaded = true
            render()
        }
    }

    private fun render(focusPosition: Int? = 0) {
        tvTitle?.text = if (onPickImage != null) PICK_TITLE else TITLE
        adapter?.submit(displayRows())
        tvHint?.text = hintText()
        if (loaded && focusPosition == 0) {
            AccessibilityAnnouncer.announce(tvTitle, "${allEntries.size} pictures")
        }
        if (focusPosition != null) {
            rv?.post {
                rv?.findViewHolderForAdapterPosition(focusPosition)?.itemView?.requestFocus()
            }
        }
    }

    private fun hintText(): String =
        if (!loaded) {
            "Loading pictures…"
        } else if (allEntries.isEmpty()) {
            "No pictures here"
        } else {
            "${allEntries.size} pictures • D-pad: Move • Center: ${if (onPickImage != null) "Send" else "Open"} • LSK: Menu • RSK: Back"
        }

    private fun displayRows(): List<DisplayRow> {
        if (!loaded) return listOf(MessageRow("Loading pictures…"))
        if (allEntries.isEmpty()) {
            return listOf(
                MessageRow(
                    when {
                        onPickImage != null -> "No pictures on this phone yet"
                        sdAvailable -> "No pictures here yet"
                        else -> "Can't read the SD card — check it is inserted"
                    },
                ),
            )
        }
        val totalCount = allEntries.size
        val rows = allEntries.take(shownCount).map { ImageRow(it, totalCount) }.toMutableList<DisplayRow>()
        if (shownCount < totalCount) rows += MoreRow(totalCount - shownCount)
        return rows
    }

    private fun openFocusedRow() {
        val focused = currentFocus ?: return
        val holder = rv?.findContainingViewHolder(focused) ?: return
        val position = holder.adapterPosition
        if (position == RecyclerView.NO_POSITION) return
        when (val row = adapter?.rowAt(position)) {
            is ImageRow -> activateRow(row.entry, position)
            is MoreRow -> showMore()
            else -> Unit
        }
    }

    private fun activateRow(
        entry: ImageEntry,
        position: Int,
    ) {
        val pick = onPickImage
        if (pick != null) {
            pick(entry)
            dismiss()
        } else {
            onOpenImage(entry, allEntries, position)
        }
    }

    private fun showMore() {
        val oldMoreIndex = shownCount
        shownCount = minOf(shownCount + ImageBrowserHelper.PAGE_SIZE, allEntries.size)
        render(focusPosition = oldMoreIndex)
    }

    private fun showLskMenu() {
        val sortLabel = if (newestFirst) "Sort: Newest first" else "Sort: Oldest first"
        val options =
            mutableListOf(
                MenuOption(1, UiText.resource(R.string.menu_image_browser_dialog_source_sd_card)) {
                    StatusMessageDispatcher.showStatus(context, "Already showing the SD card", isError = false)
                },
                MenuOption(2, UiText.resource(R.string.menu_image_browser_dialog_source_gallery_needs_permission)) {
                    StatusMessageDispatcher.showStatus(
                        context,
                        "Gallery needs the photos permission, which isn't approved yet",
                        isError = true,
                    )
                },
                MenuOption(3, sortLabel) {
                    newestFirst = !newestFirst
                    prefs.edit().putBoolean(PREF_SORT_NEWEST, newestFirst).apply()
                    allEntries = ImageBrowserHelper.sortImages(allEntries, newestFirst)
                    shownCount = minOf(ImageBrowserHelper.PAGE_SIZE, allEntries.size)
                    render()
                },
                MenuOption(4, UiText.resource(R.string.menu_image_browser_dialog_refresh)) {
                    reload()
                },
            )
        if (onBrowseSystem != null) {
            options +=
                MenuOption(5, UiText.resource(R.string.menu_image_browser_dialog_browse_system_gallery)) {
                    dismiss()
                    onBrowseSystem.invoke()
                }
        }
        OptionsMenuDialog(context, "Pictures Menu", options).show()
    }

    private inner class ImageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<DisplayRow> = emptyList()

        fun submit(newRows: List<DisplayRow>) {
            val oldRows = rows
            val diff =
                DiffUtil.calculateDiff(
                    object : DiffUtil.Callback() {
                        override fun getOldListSize(): Int = oldRows.size

                        override fun getNewListSize(): Int = newRows.size

                        override fun areItemsTheSame(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Boolean {
                            val oldRow = oldRows[oldItemPosition]
                            val newRow = newRows[newItemPosition]
                            return when {
                                oldRow is ImageRow && newRow is ImageRow -> oldRow.entry.path == newRow.entry.path
                                oldRow is MoreRow && newRow is MoreRow -> true
                                oldRow is MessageRow && newRow is MessageRow -> true
                                else -> false
                            }
                        }

                        override fun areContentsTheSame(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Boolean = oldItemPosition == newItemPosition && oldRows[oldItemPosition] == newRows[newItemPosition]
                    },
                )
            rows = newRows
            diff.dispatchUpdatesTo(this)
        }

        fun rowAt(position: Int): DisplayRow? = rows.getOrNull(position)

        override fun getItemCount(): Int = rows.size

        override fun getItemViewType(position: Int): Int =
            when (rows[position]) {
                is ImageRow -> VIEW_IMAGE
                is MoreRow -> VIEW_MORE
                is MessageRow -> VIEW_MESSAGE
            }

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                VIEW_IMAGE -> ImageViewHolder(inflater.inflate(R.layout.item_image_browser_row, parent, false))
                else -> TextViewHolder(inflater.inflate(R.layout.dialog_option_item, parent, false))
            }
        }

        override fun onBindViewHolder(
            holder: RecyclerView.ViewHolder,
            position: Int,
        ) {
            when (val row = rows[position]) {
                is ImageRow -> (holder as ImageViewHolder).bind(row.entry, position)
                is MoreRow -> (holder as TextViewHolder).bind("More… (${row.remaining} more)", "More pictures, ${row.remaining} remaining")
                is MessageRow -> (holder as TextViewHolder).bind(row.text, row.text)
            }
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            super.onViewRecycled(holder)
            if (holder is ImageViewHolder) {
                holder.clearImage()
            }
        }

        inner class ImageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val thumb: ImageView = view.findViewById(R.id.iv_image_thumb)
            private val name: TextView = view.findViewById(R.id.tv_image_name)
            private val meta: TextView = view.findViewById(R.id.tv_image_meta)

            fun bind(
                entry: ImageEntry,
                position: Int,
            ) {
                val imageSource: Any = entry.contentUri?.let(Uri::parse) ?: File(entry.path)
                thumb.load(imageSource) {
                    size(THUMB_SIZE_PX, THUMB_SIZE_PX)
                    crossfade(false)
                    placeholder(android.R.drawable.ic_menu_gallery)
                    error(android.R.drawable.ic_menu_gallery)
                }
                name.text = entry.name
                meta.text = ImageBrowserHelper.formatMeta(entry.dateAdded, entry.sizeBytes)
                itemView.contentDescription = "${entry.name}, ${position + 1} of ${allEntries.size}"
                itemView.setOnClickListener { activateRow(entry, position) }
            }

            fun clearImage() {
                thumb.clearCoilImage()
            }
        }

        inner class TextViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val shortcut: TextView = view.findViewById(R.id.tv_option_shortcut)
            private val label: TextView = view.findViewById(R.id.tv_option_label)

            fun bind(
                text: String,
                description: String,
            ) {
                shortcut.text = ""
                label.text = text
                itemView.contentDescription = description
                itemView.setOnClickListener { if (rows.getOrNull(adapterPosition) is MoreRow) showMore() }
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "teleflip_prefs"
        private const val PREF_SORT_NEWEST = "image_browser_sort_newest"
        private const val TITLE = "🖼 Pictures — SD card"
        private const val PICK_TITLE = "📷 Send Photo"
        private const val THUMB_SIZE_PX = 96
        private const val VIEW_IMAGE = 0
        private const val VIEW_MORE = 1
        private const val VIEW_MESSAGE = 2

        /**
         * The SD-card scan (production default for [scanEntries]): the
         * TeleFlip download folder plus the card's DCIM / Pictures /
         * Download folders — where pictures actually live. A whole-card
         * walk would spend the visit budget on music and app data on
         * Go-class hardware, so v1 scans the image folders only.
         */
        fun scanSdCardImages(context: Context): List<ImageEntry> = ImageBrowserHelper.scanImageFiles(sdCardRoots(context))

        /**
         * The pick-mode scan: every picture the phone itself holds —
         * internal DCIM / Pictures / Downloads plus the SD roots.
         * Pick mode shipped scanning the SD card only, so a picture
         * saved to internal storage (camera default without a card,
         * a browser download) never showed a preview to pick by.
         * Overlapping roots dedupe by path in the helper, and the
         * helper's visit/entry caps bound the walk.
         */
        fun scanDeviceImages(context: Context): List<ImageEntry> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val mediaStoreEntries = MediaStoreMediaScanner.scanDeviceImages(context)
                val sdEntries = ImageBrowserHelper.scanImageFiles(sdCardRoots(context))
                return ImageBrowserHelper.mergeAndDeduplicate(
                    primary = mediaStoreEntries,
                    secondary = sdEntries,
                    maxEntries = ImageBrowserHelper.MAX_ENTRIES,
                )
            }
            val roots = mutableListOf<File>()
            val legacyDirs =
                LegacyPublicStorage.publicDirectories(
                    Environment.DIRECTORY_DCIM,
                    Environment.DIRECTORY_PICTURES,
                    Environment.DIRECTORY_DOWNLOADS,
                )
            for (dir in legacyDirs) {
                dir?.takeIf { it.isDirectory }?.let { roots += it }
            }
            roots += sdCardRoots(context)
            return ImageBrowserHelper.scanImageFiles(roots)
        }

        private fun sdCardRoots(context: Context): List<File> {
            val roots = mutableListOf<File>()
            runCatching { StorageManager.getDownloadDirectory(context) }.getOrNull()?.takeIf { it.exists() }?.let { roots += it }
            val sdRoot =
                StorageManager.detectSdCardDirectory(context)?.let { DownloadDirectory.sdVolumeRootFrom(it) }
            if (sdRoot != null) {
                for (dirName in listOf("DCIM", "Pictures", "Download")) {
                    File(sdRoot, dirName).takeIf { it.isDirectory }?.let { roots += it }
                }
            }
            return roots
        }
    }
}
