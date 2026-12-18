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
    fun extractLinkPreview(content: TdApi.MessageContent?): LinkPreviewSummary? {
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
                        resolveFile(sizes.getOrNull(idx)?.photo, AutoDownloadMediaType.PHOTOS)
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

    private fun resolvePhotoSizes(sizes: Array<TdApi.PhotoSize>?): Pair<Int, String?> {
        if (sizes.isNullOrEmpty()) return Pair(0, null)
        val downloadedSize = sizes.lastOrNull { localFilePath(it.photo) != null }
        return if (downloadedSize != null) {
            Pair(downloadedSize.photo.id, localFilePath(downloadedSize.photo))
        } else {
            val targetSize =
                sizes.find { it.type == "m" || it.type == "x" }
                    ?: sizes.maxByOrNull { it.width.toLong() * it.height }
            resolveFile(targetSize?.photo, AutoDownloadMediaType.PHOTOS)
        }
    }

    fun extractPaidMediaItems(content: TdApi.MessageContent?): List<com.teleflip.app.model.PaidMediaItem> {
        val paidMedia = content as? TdApi.MessagePaidMedia ?: return emptyList()
        val items = mutableListOf<com.teleflip.app.model.PaidMediaItem>()
        for (m in paidMedia.media.orEmpty()) {
            when (m.constructor) {
                TdApi.PaidMediaPhoto.CONSTRUCTOR -> {
                    val photo = (m as TdApi.PaidMediaPhoto).photo
                    val (fileId, filePath) = resolvePhotoSizes(photo?.sizes)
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
                        val (fileId, filePath) = resolveFile(video.video, AutoDownloadMediaType.VIDEOS)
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

    fun extractMediaFileInfo(content: TdApi.MessageContent?): Pair<Int, String?> {
        if (content == null) return Pair(0, null)
        return when (content.constructor) {
            TdApi.MessagePhoto.CONSTRUCTOR -> {
                resolvePhotoSizes((content as TdApi.MessagePhoto).photo.sizes)
            }
            TdApi.MessageVoiceNote.CONSTRUCTOR -> {
                val voice = (content as TdApi.MessageVoiceNote).voiceNote.voice
                resolveFile(voice, AutoDownloadMediaType.VOICE_NOTES)
            }
            TdApi.MessageAudio.CONSTRUCTOR -> {
                val audio = (content as TdApi.MessageAudio).audio.audio
                resolveFile(audio, AutoDownloadMediaType.FILES_AND_AUDIO)
            }
            TdApi.MessageAnimation.CONSTRUCTOR -> {
                val anim = (content as TdApi.MessageAnimation).animation
                resolveFile(anim.animation, AutoDownloadMediaType.STICKERS_AND_ANIMATIONS)
            }
            TdApi.MessageSticker.CONSTRUCTOR -> {
                val sticker = (content as TdApi.MessageSticker).sticker
                resolveFile(sticker?.sticker, AutoDownloadMediaType.STICKERS_AND_ANIMATIONS)
            }
            TdApi.MessageVideo.CONSTRUCTOR -> {
                val video = (content as TdApi.MessageVideo).video
                resolveFile(video.video, AutoDownloadMediaType.VIDEOS)
            }
            TdApi.MessageVideoNote.CONSTRUCTOR -> {
                val videoNote = (content as TdApi.MessageVideoNote).videoNote
                resolveFile(videoNote.video, AutoDownloadMediaType.VIDEOS)
            }
            TdApi.MessageDocument.CONSTRUCTOR -> {
                val doc = (content as TdApi.MessageDocument).document
                resolveFile(doc.document, AutoDownloadMediaType.FILES_AND_AUDIO)
            }
            TdApi.MessagePaidMedia.CONSTRUCTOR -> {
                val paidMedia = content as TdApi.MessagePaidMedia
                for (m in paidMedia.media.orEmpty()) {
                    when (m.constructor) {
                        TdApi.PaidMediaPhoto.CONSTRUCTOR -> {
                            val photo = (m as TdApi.PaidMediaPhoto).photo
                            val info = resolvePhotoSizes(photo?.sizes)
                            if (info.first != 0) return info
                        }
                        TdApi.PaidMediaVideo.CONSTRUCTOR -> {
                            val video = (m as TdApi.PaidMediaVideo).video
                            if (video != null) return resolveFile(video.video, AutoDownloadMediaType.VIDEOS)
                        }
                    }
                }
                Pair(0, null)
            }
            TdApi.MessageInvoice.CONSTRUCTOR -> {
                resolvePhotoSizes((content as TdApi.MessageInvoice).productInfo?.photo?.sizes)
            }
            else -> Pair(0, null)
        }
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

    fun resolveFile(
        f: TdApi.File?,
        mediaType: AutoDownloadMediaType = AutoDownloadMediaType.FILES_AND_AUDIO,
    ): Pair<Int, String?> {
        if (f == null) return Pair(0, null)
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
        if (path != null) return Pair(f.id, path)
        val fileBytes = if (f.expectedSize > 0) f.expectedSize else f.size
        if (f.local?.canBeDownloaded == true &&
            !f.local.isDownloadingActive &&
            StorageManager.shouldAutoDownloadMedia(context, mediaType, fileBytes)
        ) {
            requestFileDownload(f.id)
        }
        return Pair(f.id, candidatePath)
    }
}
