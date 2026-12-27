package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(mediaAlbumId: Long): UiText? = if (mediaAlbumId == 0L) null else UiText.resource(R.string.label_media_album_album)

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(mediaAlbumId: Long): UiText? =
        if (mediaAlbumId == 0L) {
            null
        } else {
            UiText.resource(R.string.label_media_album_part_of_a_media_album)
        }
}
