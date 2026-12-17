package com.teleflip.app.model

/**
 * Display label for media-timestamp entities (e.g. "1:23" in
 * a caption) that point at this message's own media. TDLib
 * carries it in `Message.hasTimestampedMedia`; it was
 * dropped everywhere, so nothing said whether a timestamp
 * link would seek this message's media or the replied-to
 * message's. Display only.
 */
object TimestampedMediaLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · timestamp links" — or null when the timestamp
     * entities do not refer to this message's media.
     */
    fun metaSuffix(hasTimestampedMedia: Boolean): String? = if (hasTimestampedMedia) " · timestamp links" else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(hasTimestampedMedia: Boolean): String? =
        if (hasTimestampedMedia) {
            "timestamp links point to this message's media"
        } else {
            null
        }
}
