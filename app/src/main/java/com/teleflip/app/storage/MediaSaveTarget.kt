// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

/**
 * MAN-02 (standards gap list §277 item 12): saves/exports move off
 * the deprecated `Environment.getExternalStoragePublicDirectory`
 * File path and onto MediaStore on Android 10+ (API 29), where raw
 * File writes to public folders are scoped-storage blocked.
 *
 * This file is the pure decision table — no Android classes, so it
 * runs in the plain-JUnit suite: which MediaStore collection and
 * relative path a save goes to, and which MIME type, from the media
 * kind and the file extension. The Android half is [MediaStoreSaver],
 * which only ever runs on API 29+ (see [MIN_SDK]).
 *
 * On API 28 and below (Joe's Android 8.1 Go phone) every resolver
 * here returns null and the caller keeps the existing File-based
 * public-folder path exactly as before — the legacy path is the only
 * write route there, so nothing about Joe's phone changes. The
 * SD-card branch is likewise untouched: the card's public folder is
 * not MediaStore-addressable, so it keeps its File path on every
 * API level.
 *
 * The relative paths mirror the legacy layout, so a file saved on a
 * new handset lands where the old path put it: `Pictures/TeleFlip`,
 * `Music/TeleFlip`, `Movies/TeleFlip`, `Download/TeleFlip`, and
 * chat exports under `Download/TeleFlip_Exports`.
 */
enum class SaveKind {
    PHOTO,
    STICKER,
    ANIMATION,
    VOICE,
    AUDIO,
    VIDEO,
    OTHER,
}

data class MediaSaveDestination(
    val collectionUri: String,
    val relativePath: String,
    val mimeType: String,
)

object MediaSaveTarget {
    /** MediaStore writes need API 29+ (RELATIVE_PATH + the Downloads collection). */
    const val MIN_SDK = 29

    const val COLLECTION_IMAGES = "content://media/external/images/media"
    const val COLLECTION_AUDIO = "content://media/external/audio/media"
    const val COLLECTION_VIDEO = "content://media/external/video/media"
    const val COLLECTION_DOWNLOADS = "content://media/external/downloads"

    /**
     * The save kind for a message media type, by its enum name so this
     * file never imports the model layer. Unknown names land in
     * [SaveKind.OTHER] (the Downloads collection), matching the legacy
     * `else -> DIRECTORY_DOWNLOADS` branch.
     */
    fun kindFor(mediaTypeName: String): SaveKind =
        when (mediaTypeName) {
            "PHOTO" -> SaveKind.PHOTO
            "STICKER" -> SaveKind.STICKER
            "ANIMATION" -> SaveKind.ANIMATION
            "VOICE" -> SaveKind.VOICE
            "AUDIO" -> SaveKind.AUDIO
            "VIDEO" -> SaveKind.VIDEO
            else -> SaveKind.OTHER
        }

    /**
     * Where a saved message file goes on API 29+, or null on older
     * Android (caller keeps the legacy File path).
     */
    fun forMedia(
        kind: SaveKind,
        extension: String,
        sdkInt: Int,
    ): MediaSaveDestination? {
        if (sdkInt < MIN_SDK) return null
        return when (kind) {
            SaveKind.PHOTO, SaveKind.STICKER, SaveKind.ANIMATION ->
                MediaSaveDestination(COLLECTION_IMAGES, "Pictures/TeleFlip", mimeTypeFor(extension, "image/jpeg"))
            SaveKind.VOICE, SaveKind.AUDIO ->
                MediaSaveDestination(COLLECTION_AUDIO, "Music/TeleFlip", mimeTypeFor(extension, "audio/mp4"))
            SaveKind.VIDEO ->
                MediaSaveDestination(COLLECTION_VIDEO, "Movies/TeleFlip", mimeTypeFor(extension, "video/mp4"))
            SaveKind.OTHER ->
                MediaSaveDestination(COLLECTION_DOWNLOADS, "Download/TeleFlip", mimeTypeFor(extension, "application/octet-stream"))
        }
    }

    /**
     * Where a chat export file (JSON or HTML) goes on API 29+, or null
     * on older Android (caller keeps the legacy File path).
     */
    fun forChatExport(
        extension: String,
        sdkInt: Int,
    ): MediaSaveDestination? {
        if (sdkInt < MIN_SDK) return null
        val mimeType = if (extension.equals("html", ignoreCase = true)) "text/html" else "application/json"
        return MediaSaveDestination(COLLECTION_DOWNLOADS, "Download/TeleFlip_Exports", mimeType)
    }

    /**
     * Where a saved text note goes on API 29+, or null on older
     * Android (caller keeps the legacy File path). The relative path
     * is the Downloads root itself, matching the legacy note location.
     */
    fun forTextNote(sdkInt: Int): MediaSaveDestination? {
        if (sdkInt < MIN_SDK) return null
        return MediaSaveDestination(COLLECTION_DOWNLOADS, "Download", "text/plain")
    }

    /** Extension → MIME type. A lookup, not a `when`, so the table stays under the complexity gate. */
    private val EXTENSION_MIME_TYPES =
        mapOf(
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "m4a" to "audio/mp4",
            "mp3" to "audio/mpeg",
            "ogg" to "audio/ogg",
            "mp4" to "video/mp4",
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "3gp" to "video/3gpp",
            "pdf" to "application/pdf",
            "txt" to "text/plain",
            "json" to "application/json",
            "html" to "text/html",
            "htm" to "text/html",
            "csv" to "text/csv",
            "zip" to "application/zip",
        )

    /**
     * MIME type from the file extension, falling back to the caller's
     * default for the kind when the extension is unknown or blank.
     */
    fun mimeTypeFor(
        extension: String,
        defaultMime: String,
    ): String = EXTENSION_MIME_TYPES[extension.lowercase()] ?: defaultMime
}
