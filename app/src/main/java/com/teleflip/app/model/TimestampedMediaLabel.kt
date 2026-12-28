package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasTimestampedMedia: Boolean): UiText? = if (hasTimestampedMedia) UiText.resource(R.string.label_timestamped_media_timestamp_links) else null

    /**
     * Video-row suffix for a sender-set start point
     * (TDLib `MessageVideo.startTimestamp`, slice 584),
     * e.g. "start 1:23" — or null when playback starts
     * at the beginning (0) or the value is unknown /
     * legacy. Display only; playback is not seeked.
     */
    fun videoStartSuffix(startTimestampSeconds: Int): UiText? {
        if (startTimestampSeconds <= 0) return null
        val hours = startTimestampSeconds / SECONDS_PER_HOUR
        val minutes = (startTimestampSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = startTimestampSeconds % SECONDS_PER_MINUTE
        val clock =
            if (hours > 0) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%d:%02d".format(minutes, seconds)
            }
        return UiText.resource(R.string.label_timestamped_media_start, clock)
    }

    /**
     * Whole video-row suffix: duration when known,
     * then the start point when set, then viewed
     * for a video note TDLib says was already
     * viewed (slice 586), then streamable for a
     * video TDLib says supports streaming
     * (slice 587), then stickers for a video
     * TDLib says carries stickers (slice 588),
     * e.g. " (12s) • streamable • stickers";
     * empty when none apply, so a legacy cache
     * never claims "unviewed" or download-first.
     * Display only; nothing is marked viewed
     * or read, and no playback is started.
     */
    fun videoRowSuffix(
        durationSeconds: Int,
        startTimestampSeconds: Int,
        videoNoteViewed: Boolean = false,
        videoSupportsStreaming: Boolean = false,
        videoHasStickers: Boolean = false,
    ): UiText {
        val parts = mutableListOf<UiText>()
        if (durationSeconds > 0) parts += UiText.resource(R.string.label_timestamped_media_s, durationSeconds)
        videoStartSuffix(startTimestampSeconds)?.let { parts += UiText.resource(R.string.label_timestamped_media_value, it) }
        if (videoNoteViewed) parts += UiText.resource(R.string.label_timestamped_media_viewed)
        if (videoSupportsStreaming) parts += UiText.resource(R.string.label_timestamped_media_streamable)
        if (videoHasStickers) parts += UiText.resource(R.string.label_timestamped_media_stickers)
        return if (parts.isEmpty()) UiText.of("") else UiText.joined(parts, UiText.of(""))
    }

    /**
     * Voice-row suffix for a voice note TDLib says
     * was already listened to (slice 585), e.g.
     * " · listened" — or empty when unlistened /
     * unknown / legacy, so a legacy cache never
     * claims "unlistened". Display only; nothing
     * is marked listened or read.
     */
    fun voiceListenedSuffix(listened: Boolean): UiText = if (listened) UiText.resource(R.string.label_timestamped_media_listened) else UiText.of("")

    private const val SECONDS_PER_MINUTE = 60
    private const val SECONDS_PER_HOUR = 3600

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(hasTimestampedMedia: Boolean): UiText? =
        if (hasTimestampedMedia) {
            UiText.resource(R.string.label_timestamped_media_timestamp_links_point_to_this)
        } else {
            null
        }
}
