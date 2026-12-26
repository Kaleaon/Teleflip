// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Media viewer surface selection policy. Centralizes whether
 * MediaViewerDialog renders an item in ImageView (photo zoom/pan
 * controls) or VideoView (video playback controls), along with
 * looping mode, header title, and default badge.
 * Pure: no Android classes, plain-JUnit testable.
 */
object MediaViewerSurfacePolicy {
    enum class Surface {
        IMAGE_VIEW,
        VIDEO_VIEW,
    }

    data class SurfaceSpec(
        val surface: Surface,
        val isLooping: Boolean,
        val title: String,
        val defaultBadge: String?,
    ) {
        val isVideo: Boolean
            get() = surface == Surface.VIDEO_VIEW
    }

    private const val TITLE_VIDEO = "📹 Video Player"
    private const val TITLE_GIF = "🎞️ GIF Viewer"
    private const val TITLE_PHOTO = "📷 Photo Viewer"
    private const val TITLE_UNLOCKED_PAID = "🔓 Unlocked Paid Media"
    private const val BADGE_LOOP = "LOOP"
    private const val BADGE_GIF_FALLBACK = "GIF ▶"

    fun resolve(
        message: MessageModel,
        documentKind: DocumentMediaPolicy.Kind = DocumentMediaPolicy.Kind.OTHER,
        resolvedFilePath: String? = message.mediaFilePath,
        codecFallbackToImage: Boolean = false,
    ): SurfaceSpec =
        when (message.mediaType) {
            MediaType.VIDEO -> resolveVideo(codecFallbackToImage)
            MediaType.ANIMATION -> resolveLoopingGif(resolvedFilePath ?: message.mediaFilePath, codecFallbackToImage)
            MediaType.DOCUMENT -> resolveDocument(message, documentKind, resolvedFilePath, codecFallbackToImage)
            MediaType.STICKER -> resolveSticker(message, codecFallbackToImage)
            MediaType.PAID_MEDIA -> resolvePaidMedia(message, codecFallbackToImage)
            else -> photoSpec()
        }

    private fun resolveVideo(codecFallbackToImage: Boolean): SurfaceSpec =
        SurfaceSpec(
            surface = if (codecFallbackToImage) Surface.IMAGE_VIEW else Surface.VIDEO_VIEW,
            isLooping = false,
            title = TITLE_VIDEO,
            defaultBadge = null,
        )

    private fun resolveLoopingGif(
        pathHint: String?,
        codecFallbackToImage: Boolean,
    ): SurfaceSpec {
        val useImage = codecFallbackToImage || hasGifExtension(pathHint)
        return SurfaceSpec(
            surface = if (useImage) Surface.IMAGE_VIEW else Surface.VIDEO_VIEW,
            isLooping = true,
            title = TITLE_GIF,
            defaultBadge = if (codecFallbackToImage) BADGE_GIF_FALLBACK else BADGE_LOOP,
        )
    }

    private fun resolveDocument(
        message: MessageModel,
        documentKind: DocumentMediaPolicy.Kind,
        resolvedFilePath: String?,
        codecFallbackToImage: Boolean,
    ): SurfaceSpec =
        when (documentKind) {
            DocumentMediaPolicy.Kind.VIDEO -> resolveVideo(codecFallbackToImage)
            DocumentMediaPolicy.Kind.GIF -> {
                val pathHint =
                    resolvedFilePath?.takeIf { it.isNotBlank() }
                        ?: message.mediaFilePath?.takeIf { it.isNotBlank() }
                        ?: message.text
                resolveLoopingGif(pathHint, codecFallbackToImage)
            }
            else -> photoSpec()
        }

    private fun resolveSticker(
        message: MessageModel,
        codecFallbackToImage: Boolean,
    ): SurfaceSpec {
        val emoji = message.stickerEmoji.ifBlank { "Sticker" }
        val isWebm = message.stickerFormat == "webm"
        return SurfaceSpec(
            surface = if (isWebm && !codecFallbackToImage) Surface.VIDEO_VIEW else Surface.IMAGE_VIEW,
            isLooping = isWebm,
            title = "🎨 $emoji Viewer",
            defaultBadge = if (isWebm && codecFallbackToImage) BADGE_GIF_FALLBACK else null,
        )
    }

    private fun resolvePaidMedia(
        message: MessageModel,
        codecFallbackToImage: Boolean,
    ): SurfaceSpec {
        if (message.isPaidMediaLocked) {
            return SurfaceSpec(
                surface = Surface.IMAGE_VIEW,
                isLooping = false,
                title = "🔒 Locked Media (⭐ ${message.starCount} Stars)",
                defaultBadge = null,
            )
        }
        val isVideo = message.mediaMimeType.startsWith("video/")
        return SurfaceSpec(
            surface = if (isVideo && !codecFallbackToImage) Surface.VIDEO_VIEW else Surface.IMAGE_VIEW,
            isLooping = false,
            title = TITLE_UNLOCKED_PAID,
            defaultBadge = null,
        )
    }

    private fun photoSpec(): SurfaceSpec =
        SurfaceSpec(
            surface = Surface.IMAGE_VIEW,
            isLooping = false,
            title = TITLE_PHOTO,
            defaultBadge = null,
        )

    private fun hasGifExtension(fileNameOrPath: String?): Boolean {
        val name = fileNameOrPath?.trim().orEmpty()
        if (name.isEmpty()) return false
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.lastIndex) return false
        return base.substring(dot + 1).equals("gif", ignoreCase = true)
    }
}
