// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

/**
 * Round video notes pure layer (parity queue A3, step 1): the
 * recording constraints the camera recorder and the D-pad record
 * dialog will obey, with no Android and no TDLib types so it is
 * plain-JUnit testable off-device.
 *
 * Telegram video notes are square and capped at one minute; the
 * official clients record at 384x384. On Go-class hardware the
 * recorder should take the supported square size closest to that
 * target instead of forcing a size the camera may not offer.
 *
 * Send shape verified by javap against tdlib-android core 0.1.3
 * (Dec 10, 2026): `TdApi.InputVideoNote` carries videoNote
 * (InputFile), thumbnail (InputThumbnail, nullable), duration and
 * length (the square side); it rides in
 * `TdApi.InputMessageVideoNote`. Step 1 wires
 * `TelegramManager.sendVideoNote`; step 2 is the camera recorder;
 * step 3 is the D-pad record/send dialog.
 */
object VideoNoteSpec {
    /** Telegram rejects video notes longer than one minute. */
    const val MAX_DURATION_SECONDS = 60

    /** Square side the official clients record at. */
    const val TARGET_LENGTH = 384

    /** Below this a note is too blurry to be worth sending. */
    const val MIN_LENGTH = 240

    /** Above this the file is too heavy for Go hardware / slow links. */
    const val MAX_LENGTH = 640

    /** H.264 bit rate for the recorder: ~100 KB/s at 384x384. */
    const val VIDEO_BIT_RATE = 800_000

    /** Frame rate cap for the recorder. */
    const val VIDEO_FRAME_RATE = 30

    /** Whole seconds to report to TDLib, clamped to 1..60. */
    fun clampDurationSeconds(elapsedMs: Long): Int = (elapsedMs / 1000).toInt().coerceIn(1, MAX_DURATION_SECONDS)

    /** True once recording must stop itself at the one-minute cap. */
    fun shouldAutoStop(elapsedMs: Long): Boolean = elapsedMs >= MAX_DURATION_SECONDS * 1000L

    /** Seconds left before the cap, for the record dialog countdown. */
    fun remainingSeconds(elapsedMs: Long): Int = (MAX_DURATION_SECONDS - (elapsedMs / 1000).toInt()).coerceAtLeast(0)

    /** A finished recording is sendable only inside the cap, non-empty. */
    fun isSendable(
        durationSeconds: Int,
        fileSizeBytes: Long,
    ): Boolean = durationSeconds in 1..MAX_DURATION_SECONDS && fileSizeBytes > 0

    /**
     * Pick the square side to record at from the camera's supported
     * sizes: exact squares inside [MIN_LENGTH]..[MAX_LENGTH] only,
     * closest to [TARGET_LENGTH] (ties take the smaller side, the
     * cheaper file). Null when the camera offers no usable square —
     * the recorder then reports plainly instead of guessing a size.
     */
    fun chooseSquareLength(sizes: List<Pair<Int, Int>>): Int? =
        sizes
            .filter { (width, height) -> width == height && width in MIN_LENGTH..MAX_LENGTH }
            .map { it.first }
            .distinct()
            .minWithOrNull(compareBy({ kotlin.math.abs(it - TARGET_LENGTH) }, { it }))

    /** Elapsed label for the record dialog, e.g. "0:07", capped "1:00". */
    fun elapsedLabel(elapsedMs: Long): String {
        val seconds = (elapsedMs / 1000).toInt().coerceIn(0, MAX_DURATION_SECONDS)
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }
}
