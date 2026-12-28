package com.teleflip.app.telegram

import android.content.SharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.CopyOnWriteArrayList

/**
 * File downloads (priority request, pause/resume/cancel, the
 * pending-download record that survives process death, and
 * resume-on-ready), extracted verbatim from TelegramManager
 * (CODE-01 slice 89). TelegramManager keeps delegating stubs;
 * the TDLib client lookup, prefs, the shared download-progress
 * flow, paused/waiter/size/avatar state, query sender, local
 * path lookup, file-update handler, progress remover, and
 * operation-error reporter arrive as seams so behaviour is
 * unchanged.
 */
@Suppress("LongParameterList")
class DownloadFlow(
    private val tdClient: () -> Client?,
    private val prefs: SharedPreferences,
    private val downloadProgress: MutableStateFlow<Map<Int, DownloadProgress>>,
    private val pausedDownloadIds: MutableSet<Int>,
    private val fileDownloadWaiters: MutableMap<Int, CopyOnWriteArrayList<CompletableDeferred<String?>>>,
    private val downloadProgressSizes: MutableMap<Int, Long>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val localFilePath: (TdApi.File) -> String?,
    private val handleFileUpdate: (TdApi.File) -> Unit,
    private val removeDownloadProgress: (Int) -> Unit,
    private val clearDownloadTracking: (Int) -> Unit,
    private val reportOperationError: (String) -> Unit,
    private val canDownloadMedia: () -> Boolean = { true },
) {
    private val prefPendingDownloadsKey = "pending_download_file_ids"
    private val maxPendingDownloads = 200
    private val pendingDownloadsLock = Any()

    companion object {
        const val MAX_FAILED_DOWNLOADS: Int = 50
    }

    suspend fun downloadFileSuspending(
        fileId: Int,
        noProgressTimeoutMs: Long = 30_000L,
        totalTimeoutMs: Long = 10 * 60_000L,
    ): String? {
        if (fileId <= 0 || tdClient() == null) return null
        return withTimeoutOrNull(totalTimeoutMs) {
            val current = sendQuery(TdApi.GetFile(fileId)) as? TdApi.File
            current?.let { localFilePath(it) }?.let { return@withTimeoutOrNull it }
            if (!canDownloadMedia()) return@withTimeoutOrNull null
            val deferred = CompletableDeferred<String?>()
            val waiters = fileDownloadWaiters.computeIfAbsent(fileId) { CopyOnWriteArrayList() }
            waiters.add(deferred)
            try {
                requestFileDownload(fileId)
                var lastSize = current?.local?.downloadedSize ?: 0L
                while (!deferred.isCompleted) {
                    withTimeoutOrNull(noProgressTimeoutMs) { deferred.await() }
                    if (deferred.isCompleted) break
                    val size = downloadProgressSizes[fileId] ?: lastSize
                    if (size > lastSize) {
                        lastSize = size
                    } else {
                        recordDownloadTimeout(fileId, current, lastSize)
                        return@withTimeoutOrNull null
                    }
                }
                deferred.await()
            } finally {
                waiters.remove(deferred)
                if (waiters.isEmpty()) fileDownloadWaiters.remove(fileId, waiters)
            }
        }
    }

    private fun recordDownloadTimeout(
        fileId: Int,
        current: TdApi.File?,
        lastSize: Long,
    ) {
        clearPendingDownload(fileId)
        val total = current?.expectedSize?.takeIf { it > 0L } ?: current?.size ?: 0L
        recordFailedDownload(
            fileId = fileId,
            errorMessage = "Download timed out",
            fallbackDownloadedBytes = lastSize,
            fallbackTotalBytes = total,
        )
        clearDownloadTracking(fileId)
    }

    fun downloadFilePriority(fileId: Int) {
        if (fileId <= 0) return
        requestFileDownload(fileId)
    }

    /**
     * Pause or resume one download (B8 download manager). Pausing
     * keeps the partial file and the pending-download record, so
     * resume continues where it stopped; the progress row stays
     * visible, marked paused. No-op without a TDLib client.
     */
    fun setDownloadPaused(
        fileId: Int,
        paused: Boolean,
    ) {
        if (fileId <= 0) return
        val client = tdClient() ?: return
        if (!paused) {
            if (!canDownloadMedia()) return
            // Resume re-issues the download as well as unpausing:
            // requestFileDownload clears the paused mark, sends
            // ToggleDownloadIsPaused(false), then DownloadFile, so
            // the transfer restarts even if TDLib wants a fresh
            // request after a pause.
            downloadProgress.update { current ->
                val entry = current[fileId] ?: return@update current
                current + (fileId to entry.copy(isPaused = false))
            }
            requestFileDownload(fileId)
            return
        }
        pausedDownloadIds.add(fileId)
        downloadProgress.update { current ->
            val entry = current[fileId] ?: return@update current
            current + (fileId to entry.copy(isPaused = true))
        }
        try {
            client.send(TdApi.ToggleDownloadIsPaused(fileId, true)) { result ->
                if (result is TdApi.Error) {
                    pausedDownloadIds.remove(fileId)
                    downloadProgress.update { current ->
                        val entry = current[fileId] ?: return@update current
                        current + (fileId to entry.copy(isPaused = false))
                    }
                    reportOperationError("Could not pause download: ${result.message}")
                }
            }
        } catch (e: Exception) {
            reportOperationError(e.message ?: "Could not pause download")
        }
    }

    /**
     * Cancel one download (B8 download manager): TDLib stops it,
     * the pending record is cleared so it is not resumed on the
     * next start, and anyone waiting on the file is released.
     */
    fun cancelDownload(fileId: Int) {
        if (fileId <= 0) return
        clearPendingDownload(fileId)
        clearDownloadTracking(fileId)
        removeDownloadProgress(fileId)
        fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
        val client = tdClient() ?: return
        try {
            client.send(TdApi.CancelDownloadFile(fileId, false)) { result ->
                if (result is TdApi.Error) {
                    reportOperationError("Could not cancel download: ${result.message}")
                }
            }
        } catch (e: Exception) {
            reportOperationError(e.message ?: "Could not cancel download")
        }
    }

    /** Cancel every active or paused download the manager is tracking (B8). */
    fun cancelAllDownloads() {
        val activeIds =
            downloadProgress.value.values
                .filter { it.isActive }
                .map { it.fileId }
                .toSet()
        val ids = activeIds + pausedDownloadIds
        ids.forEach { cancelDownload(it) }
    }

    /** Retry a retained failed download by clearing its failed state and re-issuing the transfer. */
    fun retryDownload(fileId: Int) {
        if (fileId <= 0 || tdClient() == null || !canDownloadMedia()) return
        downloadProgress.update { current ->
            val entry = current[fileId] ?: return@update current
            current + (
                fileId to
                    entry.copy(
                        isActive = true,
                        isPaused = false,
                        isFailed = false,
                        errorMessage = null,
                    )
            )
        }
        requestFileDownload(fileId)
    }

    /** Dismiss a retained failed download so it is removed from the manager. */
    fun dismissFailedDownload(fileId: Int) {
        if (fileId <= 0) return
        if (downloadProgress.value[fileId]?.isFailed != true) return
        clearPendingDownload(fileId)
        clearDownloadTracking(fileId)
        removeDownloadProgress(fileId)
    }

    /** Retry every retained failed download currently tracked in memory. */
    fun retryAllFailedDownloads() {
        val failedIds =
            downloadProgress.value.values
                .filter { it.isFailed }
                .map { it.fileId }
        failedIds.forEach { retryDownload(it) }
    }

    /** Dismiss every retained failed download currently tracked in memory. */
    fun clearFailedDownloads() {
        val failedIds =
            downloadProgress.value.values
                .filter { it.isFailed }
                .map { it.fileId }
        failedIds.forEach { dismissFailedDownload(it) }
    }

    private fun recordFailedDownload(
        fileId: Int,
        errorMessage: String?,
        fallbackDownloadedBytes: Long = 0L,
        fallbackTotalBytes: Long = 0L,
    ) {
        if (fileId <= 0) return
        val reason = errorMessage?.trim().orEmpty().ifBlank { "Download failed" }
        val trackedSize = downloadProgressSizes[fileId] ?: fallbackDownloadedBytes
        var evictedIds: Set<Int> = emptySet()
        downloadProgress.update { current ->
            val existing = current[fileId]
            val downloaded = (existing?.downloadedBytes ?: trackedSize).coerceAtLeast(0L)
            val total = (existing?.totalBytes ?: fallbackTotalBytes).coerceAtLeast(0L)
            val failedEntry =
                DownloadProgress(
                    fileId = fileId,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    isActive = false,
                    isPaused = false,
                    isFailed = true,
                    errorMessage = reason,
                )
            val updated = (current - fileId) + (fileId to failedEntry)
            val failedIds = updated.values.filter { it.isFailed }.map { it.fileId }
            if (failedIds.size <= MAX_FAILED_DOWNLOADS) {
                evictedIds = emptySet()
                updated
            } else {
                val toEvict = failedIds.take(failedIds.size - MAX_FAILED_DOWNLOADS).toSet()
                evictedIds = toEvict
                updated.filterKeys { it !in toEvict }
            }
        }
        evictedIds.forEach { evictedId -> clearDownloadTracking(evictedId) }
    }

    @androidx.annotation.VisibleForTesting
    internal fun readPendingDownloadIds(): Set<Int> =
        synchronized(pendingDownloadsLock) {
            prefs
                .getStringSet(prefPendingDownloadsKey, emptySet())
                .orEmpty()
                .mapNotNull { it.toIntOrNull() }
                .toSet()
        }

    @androidx.annotation.VisibleForTesting
    internal fun recordPendingDownload(fileId: Int) {
        if (fileId <= 0) return
        synchronized(pendingDownloadsLock) {
            val current = prefs.getStringSet(prefPendingDownloadsKey, emptySet())?.toMutableSet() ?: mutableSetOf()
            current.add(fileId.toString())
            val trimmed =
                if (current.size > maxPendingDownloads) {
                    val live = fileDownloadWaiters.keys.map { it.toString() }.toSet()
                    (live + fileId.toString()).take(maxPendingDownloads).toSet()
                } else {
                    current
                }
            prefs.edit().putStringSet(prefPendingDownloadsKey, trimmed).apply()
        }
    }

    fun clearPendingDownload(fileId: Int) {
        synchronized(pendingDownloadsLock) {
            val current = prefs.getStringSet(prefPendingDownloadsKey, emptySet()) ?: return
            if (!current.contains(fileId.toString())) return
            val updated = current.toMutableSet().apply { remove(fileId.toString()) }
            prefs.edit().putStringSet(prefPendingDownloadsKey, updated).apply()
        }
    }

    /**
     * Re-issues downloads that were in flight when the process died or TDLib closed.
     * TDLib keeps the partial file under its filesDirectory and resumes from it on a
     * re-issued DownloadFile, so this needs re-issue, not offset math. Runs once per
     * AuthorizationStateReady — never on reconnect — and skips ids that are already
     * complete or gone server-side.
     */
    @androidx.annotation.VisibleForTesting
    internal suspend fun resumePendingDownloads() {
        val pending = readPendingDownloadIds()
        if (pending.isEmpty() || !canDownloadMedia()) return
        for (fileId in pending) {
            if (fileId <= 0) {
                clearPendingDownload(fileId)
                continue
            }
            val current =
                try {
                    sendQuery(TdApi.GetFile(fileId)) as? TdApi.File
                } catch (e: Exception) {
                    null
                }
            if (current == null) {
                clearPendingDownload(fileId)
                continue
            }
            if (localFilePath(current) != null) {
                clearPendingDownload(fileId)
                continue
            }
            requestFileDownload(fileId, 1)
        }
    }

    private fun isExternallyTrackedDownload(fileId: Int): Boolean =
        fileId in readPendingDownloadIds() ||
            fileId in pausedDownloadIds ||
            fileId in fileDownloadWaiters

    fun requestEphemeralDownload(
        fileId: Int,
        priority: Int = 1,
    ): Boolean {
        val unavailable = fileId <= 0 || tdClient() == null || !canDownloadMedia()
        val alreadyTracked =
            !unavailable &&
                (downloadProgress.value[fileId]?.isActive == true || isExternallyTrackedDownload(fileId))
        if (unavailable || alreadyTracked) return false
        requestFileDownload(fileId, priority = priority, recordPending = false)
        return true
    }

    fun cancelEphemeralDownload(fileId: Int): Boolean {
        if (fileId <= 0 || isExternallyTrackedDownload(fileId)) return false
        cancelDownload(fileId)
        return true
    }

    fun requestFileDownload(
        fileId: Int,
        priority: Int = 32,
        recordPending: Boolean = true,
    ) {
        if (!canDownloadMedia()) {
            fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
            return
        }
        val client = tdClient()
        if (client == null) {
            clearDownloadTracking(fileId)
            reportOperationError("Cannot download media: TDLib is not initialized")
            fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
            return
        }
        if (recordPending) recordPendingDownload(fileId)
        if (pausedDownloadIds.remove(fileId)) {
            try {
                client.send(TdApi.ToggleDownloadIsPaused(fileId, false)) { }
            } catch (_: Exception) {
                // The DownloadFile below still re-issues the request.
            }
        }
        try {
            client.send(TdApi.DownloadFile(fileId, priority, 0, 0, false)) { result ->
                when (result) {
                    is TdApi.File -> handleFileUpdate(result)
                    is TdApi.Error -> {
                        clearPendingDownload(fileId)
                        val reason = result.message?.trim().orEmpty().ifBlank { "Download failed" }
                        recordFailedDownload(fileId, reason)
                        clearDownloadTracking(fileId)
                        fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
                        reportOperationError("Media download failed: $reason")
                    }
                }
            }
        } catch (e: Exception) {
            clearPendingDownload(fileId)
            val reason = e.message?.trim().orEmpty().ifBlank { "Media download failed" }
            recordFailedDownload(fileId, reason)
            clearDownloadTracking(fileId)
            fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
            reportOperationError(reason)
        }
    }
}
