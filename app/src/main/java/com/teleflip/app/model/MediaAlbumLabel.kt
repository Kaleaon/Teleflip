package com.teleflip.app.model

/**
 * Display label for messages grouped in a media album.
 * TDLib carries this in `Message.mediaAlbumId` (non-zero =
 * part of an album of grouped photos, videos, audio or
 * documents); the id was dropped everywhere, so album
 * members looked like unrelated single messages.
 * Display only.
 */
object MediaAlbumLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " \u00b7 album" \u2014 or null when not in an album.
     */
    fun metaSuffix(mediaAlbumId: Long): String? = if (mediaAlbumId == 0L) null else " \u00b7 album"

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(mediaAlbumId: Long): String? =
        if (mediaAlbumId == 0L) {
            null
        } else {
            "part of a media album"
        }
}
