package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.StorageManager
import org.drinkless.tdlib.TdApi
import java.io.File

/**
 * Media file resolution: link-preview summary extraction,
 * message-content media file id/path extraction, local path
 * validation, and the auto-download-gated file resolver.
 * Extracted verbatim from TelegramManager (CODE-01 slice 124);
 * TelegramManager keeps delegating stubs with the original
 * signatures. The bounded downloadedFilePaths field stays in
 * the manager (cache-bounds tests reflect on it) and arrives
 * by reference; requestFileDownload stays in the manager as a
 * seam into DownloadFlow.
 */
class MediaFileInfoFlow(
    private val context: Context,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val requestFileDownload: (Int) -> Unit,
) {
    private val autoDownloadSuppressionDepth = ThreadLocal.withInitial { 0 }

    private fun shouldDispatchAutoDownload(autoDownload: Boolean): Boolean = autoDownload && (autoDownloadSuppressionDepth.get() ?: 0) == 0

    fun <T> withoutAutoDownload(block: () -> T): T {
        val prev = autoDownloadSuppressionDepth.get() ?: 0
        autoDownloadSuppressionDepth.set(prev + 1)
        return try {
            block()
        } finally {
            if (prev == 0) {
                autoDownloadSuppressionDepth.remove()
            } else {
                autoDownloadSuppressionDepth.set(prev)
            }
        }
    }

    data class InspectedMediaFile(
        val fileId: Int,
        val localPath: String?,
        val mediaType: AutoDownloadMediaType,
        val fileBytes: Long,
        val canAutoDownload: Boolean,
    )

    fun extractLinkPreview(
        content: TdApi.MessageContent?,
        autoDownload: Boolean = true,
    ): LinkPreviewSummary? {
        val preview = (content as? TdApi.MessageText)?.linkPreview ?: return null
        // B2 step 3: a photo preview's image, sized for the flip
        // screen. An already-downloaded size wins (no re-fetch);
        // otherwise resolveFile applies the same auto-download gate
        // (mode + size cap) as message photos, and handleFileUpdate
        // fills photoFilePath in when the download lands. Other
        // preview types (video, animation, ...) keep the text card.
        val photoInfo =
            (preview.type as? TdApi.LinkPreviewTypePhoto)?.photo?.sizes
                ?.takeIf { it.isNotEmpty() }
                ?.let { sizes ->
                    val downloaded = sizes.lastOrNull { localFilePath(it.photo) != null }
                    if (downloaded != null) {
                        Pair(downloaded.photo.id, localFilePath(downloaded.photo))
                    } else {
                        val idx = LinkPreviewSummary.choosePhotoSizeIndex(sizes.map { it.width })
                        resolveFile(sizes.getOrNull(idx)?.photo, AutoDownloadMediaType.PHOTOS, autoDownload = autoDownload)
                    }
                } ?: Pair(0, null)
        val summary =
            LinkPreviewSummary(
                url = preview.url.orEmpty(),
                displayUrl = preview.displayUrl.orEmpty(),
                siteName = preview.siteName.orEmpty(),
                title = preview.title.orEmpty(),
                description = preview.description?.text.orEmpty(),
                author = preview.author.orEmpty(),
                showAboveText = preview.showAboveText,
                photoFileId = photoInfo.first,
                photoFilePath = photoInfo.second,
            )
        return summary.takeIf { it.hasContent }
    }

    private fun inspectPhotoSizes(sizes: Array<TdApi.PhotoSize>?): InspectedMediaFile? {
        if (sizes.isNullOrEmpty()) return null
        val downloadedSize = sizes.lastOrNull { localFilePath(it.photo) != null }
        return if (downloadedSize != null) {
            val file = downloadedSize.photo
            val fileBytes = if (file.expectedSize > 0) file.expectedSize else file.size
            InspectedMediaFile(
                fileId = file.id,
                localPath = localFilePath(file),
                mediaType = AutoDownloadMediaType.PHOTOS,
                fileBytes = fileBytes,
                canAutoDownload = false,
            )
        } else {
            val targetSize =
                sizes.find { it.type == "m" || it.type == "x" }
                    ?: sizes.maxByOrNull { it.width.toLong() * it.height }
            inspectFile(targetSize?.photo, AutoDownloadMediaType.PHOTOS)
        }
    }

    private fun resolvePhotoSizes(
        sizes: Array<TdApi.PhotoSize>?,
        autoDownload: Boolean = true,
    ): Pair<Int, String?> {
        val inspected = inspectPhotoSizes(sizes) ?: return Pair(0, null)
        if (shouldDispatchAutoDownload(autoDownload) && inspected.canAutoDownload) {
            requestFileDownload(inspected.fileId)
        }
        return Pair(inspected.fileId, inspected.localPath)
    }

    fun extractPaidMediaItems(
        content: TdApi.MessageContent?,
        autoDownload: Boolean = true,
    ): List<com.teleflip.app.model.PaidMediaItem> {
        val paidMedia = content as? TdApi.MessagePaidMedia ?: return emptyList()
        val items = mutableListOf<com.teleflip.app.model.PaidMediaItem>()
        for (m in paidMedia.media.orEmpty()) {
            when (m.constructor) {
                TdApi.PaidMediaPhoto.CONSTRUCTOR -> {
                    val photo = (m as TdApi.PaidMediaPhoto).photo
                    val (fileId, filePath) = resolvePhotoSizes(photo?.sizes, autoDownload = autoDownload)
                    if (fileId != 0) {
                        items.add(
                            com.teleflip.app.model.PaidMediaItem(
                                fileId = fileId,
                                filePath = filePath,
                                mimeType = "",
                                isVideo = false,
                                durationSeconds = 0,
                            ),
                        )
                    }
                }
                TdApi.PaidMediaVideo.CONSTRUCTOR -> {
                    val video = (m as TdApi.PaidMediaVideo).video
                    if (video != null) {
                        val (fileId, filePath) =
                            resolveFile(video.video, AutoDownloadMediaType.VIDEOS, autoDownload = autoDownload)
                        if (fileId != 0) {
                            items.add(
                                com.teleflip.app.model.PaidMediaItem(
                                    fileId = fileId,
                                    filePath = filePath,
                                    mimeType = video.mimeType.orEmpty().ifBlank { "video/mp4" },
                                    isVideo = true,
                                    durationSeconds = video.duration,
                                ),
                            )
                        }
                    }
                }
            }
        }
        return items
    }

    private fun inspectPaidMediaFirst(paidMedia: TdApi.MessagePaidMedia): InspectedMediaFile? {
        for (m in paidMedia.media.orEmpty()) {
            when (m.constructor) {
                TdApi.PaidMediaPhoto.CONSTRUCTOR -> {
                    val info = inspectPhotoSizes((m as TdApi.PaidMediaPhoto).photo?.sizes)
                    if (info != null && info.fileId != 0) return info
                }
                TdApi.PaidMediaVideo.CONSTRUCTOR -> {
                    val video = (m as TdApi.PaidMediaVideo).video
                    if (video != null) return inspectFile(video.video, AutoDownloadMediaType.VIDEOS)
                }
            }
        }
        return null
    }

    fun inspectMediaFile(content: TdApi.MessageContent?): InspectedMediaFile? {
        if (content == null) return null
        return when (content.constructor) {
            TdApi.MessagePhoto.CONSTRUCTOR ->
                inspectPhotoSizes((content as TdApi.MessagePhoto).photo.sizes)
            TdApi.MessageVoiceNote.CONSTRUCTOR ->
                inspectFile((content as TdApi.MessageVoiceNote).voiceNote.voice, AutoDownloadMediaType.VOICE_NOTES)
            TdApi.MessageAudio.CONSTRUCTOR ->
                inspectFile((content as TdApi.MessageAudio).audio.audio, AutoDownloadMediaType.FILES_AND_AUDIO)
            TdApi.MessageAnimation.CONSTRUCTOR ->
                inspectFile(
                    (content as TdApi.MessageAnimation).animation.animation,
                    AutoDownloadMediaType.STICKERS_AND_ANIMATIONS,
                )
            TdApi.MessageSticker.CONSTRUCTOR ->
                inspectFile(
                    (content as TdApi.MessageSticker).sticker?.sticker,
                    AutoDownloadMediaType.STICKERS_AND_ANIMATIONS,
                )
            TdApi.MessageVideo.CONSTRUCTOR ->
                inspectFile((content as TdApi.MessageVideo).video.video, AutoDownloadMediaType.VIDEOS)
            TdApi.MessageVideoNote.CONSTRUCTOR ->
                inspectFile((content as TdApi.MessageVideoNote).videoNote.video, AutoDownloadMediaType.VIDEOS)
            TdApi.MessageDocument.CONSTRUCTOR ->
                inspectFile((content as TdApi.MessageDocument).document.document, AutoDownloadMediaType.FILES_AND_AUDIO)
            TdApi.MessagePaidMedia.CONSTRUCTOR ->
                inspectPaidMediaFirst(content as TdApi.MessagePaidMedia)
            TdApi.MessageInvoice.CONSTRUCTOR ->
                inspectPhotoSizes((content as TdApi.MessageInvoice).productInfo?.photo?.sizes)
            else -> null
        }
    }

    fun extractMediaFileInfo(
        content: TdApi.MessageContent?,
        autoDownload: Boolean = true,
    ): Pair<Int, String?> {
        val inspected = inspectMediaFile(content) ?: return Pair(0, null)
        if (shouldDispatchAutoDownload(autoDownload) && inspected.canAutoDownload) {
            requestFileDownload(inspected.fileId)
        }
        return Pair(inspected.fileId, inspected.localPath)
    }

    fun localFilePath(file: TdApi.File): String? =
        file.local?.let { local ->
            val rawPath = local.path.takeIf { local.isDownloadingCompleted && it.isNotBlank() } ?: return@let null
            val resolved = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(context, rawPath)
            if (resolved != null && File(resolved).isFile) {
                resolved
            } else if (File(rawPath).isFile) {
                rawPath
            } else {
                null
            }
        }

    fun inspectFile(
        f: TdApi.File?,
        mediaType: AutoDownloadMediaType = AutoDownloadMediaType.FILES_AND_AUDIO,
    ): InspectedMediaFile? {
        if (f == null) return null
        val candidatePath =
            downloadedFilePaths[f.id]?.let {
                val resolved = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(context, it)
                if (resolved != null && File(resolved).isFile) {
                    resolved
                } else if (File(it).isFile) {
                    it
                } else {
                    null
                }
            }
        val path = localFilePath(f) ?: candidatePath
        val fileBytes = if (f.expectedSize > 0) f.expectedSize else f.size
        val canAutoDownload =
            path == null &&
                f.local?.canBeDownloaded == true &&
                !f.local.isDownloadingActive &&
                StorageManager.shouldAutoDownloadMedia(context, mediaType, fileBytes)
        return InspectedMediaFile(
            fileId = f.id,
            localPath = path,
            mediaType = mediaType,
            fileBytes = fileBytes,
            canAutoDownload = canAutoDownload,
        )
    }

    fun resolveFile(
        f: TdApi.File?,
        mediaType: AutoDownloadMediaType = AutoDownloadMediaType.FILES_AND_AUDIO,
        autoDownload: Boolean = true,
    ): Pair<Int, String?> {
        val inspected = inspectFile(f, mediaType) ?: return Pair(0, null)
        if (shouldDispatchAutoDownload(autoDownload) && inspected.canAutoDownload) {
            requestFileDownload(inspected.fileId)
        }
        return Pair(inspected.fileId, inspected.localPath)
    }
}
