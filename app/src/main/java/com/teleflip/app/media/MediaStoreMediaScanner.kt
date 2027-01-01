// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.media.ImageBrowserHelper.ImageEntry
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.storage.StagedUploadCachePruner
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * One selectable attachment item surfaced by recent-media pickers.
 *
 * API 26–28 scans populate [filePath] (with [contentUri] null); API 29+
 * MediaStore queries populate [contentUri] (with [filePath] null) and
 * stage the stream into app cache on [Dispatchers.IO] before sending.
 */
data class PickedMediaItem(
    val name: String,
    val filePath: String? = null,
    val contentUri: Uri? = null,
    val dateModifiedMillis: Long = 0L,
    val sizeBytes: Long = 0L,
) {
    val extension: String
        get() = name.substringAfterLast('.', "")

    companion object {
        fun fromFile(file: File): PickedMediaItem =
            PickedMediaItem(
                name = file.name,
                filePath = file.absolutePath,
                contentUri = null,
                dateModifiedMillis = file.lastModified(),
                sizeBytes = file.length(),
            )

        fun fromImageEntry(entry: ImageEntry): PickedMediaItem =
            PickedMediaItem(
                name = entry.name,
                filePath = if (entry.contentUri == null) entry.path else null,
                contentUri = entry.contentUri?.let(Uri::parse),
                dateModifiedMillis = entry.dateAdded,
                sizeBytes = entry.sizeBytes,
            )
    }
}

/**
 * API 29+ MediaStore reader and cache stager for in-app D-pad pickers.
 *
 * Mirrors the safety bounds of [RecentAttachmentScanner] and
 * [ImageBrowserHelper]: newest-first ordering, extension filtering,
 * coroutine cancellation checks, deduplication, and bounded entry /
 * visited-row caps.
 */
object MediaStoreMediaScanner {
    private val stageCounter = AtomicLong(0L)

    @RequiresApi(Build.VERSION_CODES.Q)
    fun scanDeviceImages(
        context: Context,
        limit: Int = ImageBrowserHelper.MAX_ENTRIES,
        maxVisited: Int = ImageBrowserHelper.MAX_SCAN_FILES,
    ): List<ImageEntry> {
        val items =
            queryCollections(
                context = context,
                specs = listOf(QuerySpec(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ImageBrowserHelper.IMAGE_EXTENSIONS)),
                limit = limit,
                maxVisited = maxVisited,
                checkActive = {},
            )
        return items.mapNotNull { item ->
            val uriString = item.contentUri?.toString() ?: return@mapNotNull null
            ImageEntry(
                name = item.name,
                path = uriString,
                dateAdded = item.dateModifiedMillis,
                sizeBytes = item.sizeBytes,
                contentUri = uriString,
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun scanRecentImages(
        context: Context,
        allowedExtensions: Set<String>?,
        limit: Int = RecentAttachmentScanner.DEFAULT_LIMIT,
        maxVisited: Int = RecentAttachmentScanner.MAX_SCAN_ENTRIES,
    ): List<PickedMediaItem> {
        val job = currentCoroutineContext()[Job]
        currentCoroutineContext().ensureActive()
        return queryCollections(
            context = context,
            specs = listOf(QuerySpec(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, allowedExtensions)),
            limit = limit,
            maxVisited = maxVisited,
            checkActive = { job?.ensureActive() },
        )
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun scanRecentVideosOrGifs(
        context: Context,
        allowedExtensions: Set<String>,
        limit: Int = RecentAttachmentScanner.DEFAULT_LIMIT,
        maxVisited: Int = RecentAttachmentScanner.MAX_SCAN_ENTRIES,
    ): List<PickedMediaItem> {
        val job = currentCoroutineContext()[Job]
        currentCoroutineContext().ensureActive()
        val normalized = normalizeExtensions(allowedExtensions).orEmpty()
        val specs = mutableListOf(QuerySpec(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, normalized))
        if ("gif" in normalized) {
            specs += QuerySpec(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, setOf("gif"))
        }
        specs += QuerySpec(MediaStore.Downloads.EXTERNAL_CONTENT_URI, normalized)
        return queryCollections(
            context = context,
            specs = specs,
            limit = limit,
            maxVisited = maxVisited,
            checkActive = { job?.ensureActive() },
        )
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun scanRecentDocuments(
        context: Context,
        allowedExtensions: Set<String>? = null,
        limit: Int = RecentAttachmentScanner.DEFAULT_LIMIT,
        maxVisited: Int = RecentAttachmentScanner.MAX_SCAN_ENTRIES,
    ): List<PickedMediaItem> {
        val job = currentCoroutineContext()[Job]
        currentCoroutineContext().ensureActive()
        val specs =
            listOf(
                QuerySpec(MediaStore.Downloads.EXTERNAL_CONTENT_URI, allowedExtensions),
                QuerySpec(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), allowedExtensions),
            )
        return queryCollections(
            context = context,
            specs = specs,
            limit = limit,
            maxVisited = maxVisited,
            checkActive = { job?.ensureActive() },
        )
    }

    /**
     * Copies a `content://` URI into `cache/staged_uploads` on [ioDispatcher]
     * so TDLib receives a readable local file path without blocking the main thread.
     */
    suspend fun stageUriToCache(
        context: Context,
        uri: Uri,
        displayName: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): File? =
        withContext(ioDispatcher) {
            val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val sanitizedExt = ext.filter { it.isLetterOrDigit() }.take(10)
            val suffix = if (sanitizedExt.isNotEmpty()) ".$sanitizedExt" else ""
            val fileName = "upload_${System.currentTimeMillis()}_${stageCounter.incrementAndGet()}$suffix"
            val target = File(StorageManager.getCacheSubdirectory(context, StagedUploadCachePruner.SUBDIR_NAME), fileName)
            try {
                val opened =
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                        true
                    } ?: false
                if (!opened) return@withContext null
                target.takeIf { it.exists() && it.length() > 0L }
            } catch (e: CancellationException) {
                target.delete()
                throw e
            } catch (_: Exception) {
                target.delete()
                null
            }
        }
}

private data class QuerySpec(
    val collection: Uri,
    val allowedExtensions: Set<String>?,
)

private val MEDIA_STORE_PROJECTION =
    arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.IS_PENDING,
    )

private const val MEDIA_STORE_SORT_ORDER =
    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, ${MediaStore.MediaColumns._ID} DESC"

private const val MILLIS_THRESHOLD = 10_000_000_000L

private fun normalizeExtensions(allowedExtensions: Set<String>?): Set<String>? = allowedExtensions?.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }

private fun normalizeTimestampMillis(rawValue: Long): Long =
    when {
        rawValue <= 0L -> 0L
        rawValue < MILLIS_THRESHOLD -> rawValue * 1000L
        else -> rawValue
    }

@RequiresApi(Build.VERSION_CODES.Q)
private fun queryCollections(
    context: Context,
    specs: List<QuerySpec>,
    limit: Int,
    maxVisited: Int,
    checkActive: () -> Unit,
): List<PickedMediaItem> {
    if (limit <= 0 || maxVisited <= 0) return emptyList()
    val state = MediaStoreQueryState(limit = limit, maxVisited = maxVisited)
    for (spec in specs) {
        checkActive()
        if (state.isLimitReached) break
        querySingleCollection(context, spec, state, checkActive)
    }
    return state.sortedItems()
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun querySingleCollection(
    context: Context,
    spec: QuerySpec,
    state: MediaStoreQueryState,
    checkActive: () -> Unit,
) {
    val allowed = normalizeExtensions(spec.allowedExtensions)
    val cursor =
        try {
            context.contentResolver.query(
                spec.collection,
                MEDIA_STORE_PROJECTION,
                null,
                null,
                MEDIA_STORE_SORT_ORDER,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return

    cursor.use { c ->
        val columns = CursorColumns.from(c)
        while (c.moveToNext()) {
            checkActive()
            if (state.isLimitReached) break
            state.markVisited()
            val item = parseRow(c, columns, spec.collection, allowed) ?: continue
            state.record(item)
        }
    }
}

private data class CursorColumns(
    val idIndex: Int,
    val nameIndex: Int,
    val dateModifiedIndex: Int,
    val dateAddedIndex: Int,
    val sizeIndex: Int,
    val pendingIndex: Int,
) {
    companion object {
        fun from(cursor: Cursor): CursorColumns =
            CursorColumns(
                idIndex = cursor.getColumnIndex(MediaStore.MediaColumns._ID),
                nameIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME),
                dateModifiedIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED),
                dateAddedIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED),
                sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE),
                pendingIndex = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING),
            )
    }
}

private fun Cursor.longOrDefault(
    index: Int,
    default: Long = 0L,
): Long = if (index >= 0 && !isNull(index)) getLong(index) else default

private fun Cursor.stringOrEmpty(index: Int): String = if (index >= 0 && !isNull(index)) getString(index).orEmpty().trim() else ""

private fun Cursor.isPendingRow(index: Int): Boolean = index >= 0 && !isNull(index) && getInt(index) != 0

private fun parseRow(
    cursor: Cursor,
    columns: CursorColumns,
    collection: Uri,
    allowedExtensions: Set<String>?,
): PickedMediaItem? {
    val id = cursor.longOrDefault(columns.idIndex, -1L)
    val name = cursor.stringOrEmpty(columns.nameIndex)
    val size = cursor.longOrDefault(columns.sizeIndex, 0L).coerceAtLeast(0L)
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val invalidRow =
        cursor.isPendingRow(columns.pendingIndex) ||
            id < 0L ||
            name.isEmpty() ||
            (size == 0L && ext.isEmpty())
    if (invalidRow || (allowedExtensions != null && ext !in allowedExtensions)) return null

    val rawModified = cursor.longOrDefault(columns.dateModifiedIndex, 0L)
    val rawAdded = cursor.longOrDefault(columns.dateAddedIndex, 0L)
    val dateMillis = normalizeTimestampMillis(if (rawModified > 0L) rawModified else rawAdded)
    return PickedMediaItem(
        name = name,
        filePath = null,
        contentUri = ContentUris.withAppendedId(collection, id),
        dateModifiedMillis = dateMillis,
        sizeBytes = size,
    )
}

internal fun stagePickedMediaPath(
    activity: AppCompatActivity,
    logTag: String,
    item: PickedMediaItem,
    notify: (String, Boolean) -> Unit,
    onReady: (String) -> Unit,
) {
    val directPath = item.filePath
    if (directPath != null) {
        onReady(directPath)
        return
    }
    val uri = item.contentUri ?: return
    activity.lifecycleScope.launch(CoroutineFailureHandler.handler(logTag)) {
        val staged = MediaStoreMediaScanner.stageUriToCache(activity, uri, item.name)
        if (activity.isFinishing || activity.isDestroyed) return@launch
        if (staged != null) {
            onReady(staged.absolutePath)
        } else {
            notify("Could not attach file. Pick another file and try again.", true)
        }
    }
}

private class MediaStoreQueryState(
    private val limit: Int,
    private val maxVisited: Int,
) {
    private val seenUris = HashSet<String>()
    private val seenFingerprints = HashSet<String>()
    private val oldestFirstComparator =
        compareBy<PickedMediaItem> { it.dateModifiedMillis }
            .thenByDescending { it.name.lowercase(Locale.ROOT) }
            .thenByDescending { it.contentUri?.toString().orEmpty() }
    private val topItems = PriorityQueue(limit + 1, oldestFirstComparator)
    private var visited = 0

    val isLimitReached: Boolean
        get() = visited >= maxVisited

    fun markVisited() {
        visited++
    }

    fun record(item: PickedMediaItem) {
        val uriKey = item.contentUri?.toString().orEmpty()
        val fingerprint = "${item.name.lowercase(Locale.ROOT)}|${item.dateModifiedMillis}|${item.sizeBytes}"
        if ((uriKey.isNotEmpty() && !seenUris.add(uriKey)) || !seenFingerprints.add(fingerprint)) return
        if (topItems.size < limit) {
            topItems.add(item)
            return
        }
        val oldest = topItems.peek()
        if (oldest != null && oldestFirstComparator.compare(item, oldest) > 0) {
            topItems.poll()
            topItems.add(item)
        }
    }

    fun sortedItems(): List<PickedMediaItem> =
        topItems.sortedWith(
            compareByDescending<PickedMediaItem> { it.dateModifiedMillis }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.contentUri?.toString().orEmpty() },
        )
}
