// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import com.teleflip.app.storage.DownloadDirectory
import com.teleflip.app.storage.MediaSaveTarget
import com.teleflip.app.storage.SdPublicDownloads
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.update.UpdateDownloadResult
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Bounded SD-only temporary staging for the File-based HTTP downloader. No internal fallback. */
internal object SdBrowserStaging {
    internal const val MAX_BYTES = 64L * 1024L * 1024L
    private const val RESERVE_BYTES = 4L * 1024L * 1024L
    private val inUse = AtomicBoolean(false)

    internal fun availableBudget(freeBytes: Long): Long = ((freeBytes - RESERVE_BYTES).coerceAtLeast(0L) / 2L).coerceAtMost(MAX_BYTES)

    fun download(
        context: Context,
        fileName: String,
        contentLength: Long,
        isCancelled: () -> Boolean,
        runner: (File, Long) -> UpdateDownloadResult,
    ): Pair<String, UpdateDownloadResult> {
        if (!inUse.compareAndSet(false, true)) return fileName to UpdateDownloadResult.Failed("SD download busy")
        var pending: File? = null
        try {
            if (!SdPublicDownloads.hasGrant(context)) throw IOException(SdPublicDownloads.GRANT_HELP)
            val target = prepareTarget(context)
            pending = target
            val budget = availableBudget(target.parentFile?.usableSpace ?: 0L)
            if (budget <= 0 || contentLength > budget) {
                throw IOException("Free space on SD. Browser SD folder downloads need temporary space and are limited to 64 MB.")
            }
            val result = runner(target, budget)
            if (result !is UpdateDownloadResult.Success) return fileName to result
            if (isCancelled()) return fileName to UpdateDownloadResult.Cancelled
            if (target.length() != result.bytesDownloaded) throw IOException("Incomplete SD temporary download")
            val mime = MediaSaveTarget.mimeTypeFor(fileName.substringAfterLast('.', ""), "application/octet-stream")
            val stagedCard = target.parentFile?.parentFile ?: throw IOException("Invalid SD staging volume")
            val expectedVolumeId = DownloadDirectory.sdVolumeRootFrom(stagedCard)?.name ?: throw IOException("Invalid SD staging volume")
            val saved = SdPublicDownloads.saveFile(context, target, fileName, mime, expectedVolumeId)
            return saved.displayName to result
        } catch (error: Exception) {
            return fileName to UpdateDownloadResult.Failed(error.message ?: "SD download failed; check card space and folder access")
        } finally {
            pending?.delete()
            inUse.set(false)
        }
    }

    private fun prepareTarget(context: Context): File {
        val card =
            StorageManager.detectSdCardDirectory(context, forceRefresh = true)
                ?: throw IOException(SdPublicDownloads.GRANT_HELP)
        val root = DownloadDirectory.sdVolumeRootFrom(card) ?: throw IOException(SdPublicDownloads.GRANT_HELP)
        if (!card.isDirectory || !card.canWrite() || root.name.equals("primary", true)) throw IOException(SdPublicDownloads.GRANT_HELP)
        val staging = File(card, "teleflip_browser_pending_v1")
        val created = staging.mkdir()
        if (!created && !staging.isDirectory) throw IOException("Cannot create SD-only download staging")
        if (staging.canonicalFile.parentFile != card.canonicalFile) throw IOException("Invalid SD staging directory")
        requireOwnerMarker(staging, created)
        val target = File(staging, "pending")
        if (target.canonicalFile.parentFile != staging.canonicalFile) throw IOException("Invalid SD staging file")
        // A process death can leave at most this one bounded, private temporary file.
        // Never delete a public/user download, or any other file in the directory.
        if (target.exists() && (!target.isFile || !target.delete())) throw IOException("Cannot clear previous SD temporary download")
        if (!target.createNewFile()) throw IOException("Cannot create SD temporary download")

        return target
    }

    private fun requireOwnerMarker(
        staging: File,
        created: Boolean,
    ) {
        val marker = File(staging, "owner")
        if (created) marker.writeText("TeleFlip browser temporary v1")
        val recognized = marker.isFile && marker.length() <= 100 && marker.readText() == "TeleFlip browser temporary v1"
        if (!recognized) throw IOException("Unrecognized SD staging directory")
    }
}
