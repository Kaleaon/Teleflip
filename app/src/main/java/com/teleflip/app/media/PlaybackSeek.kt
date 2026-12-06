// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

/**
 * Audio/video seek helpers (phase110 step 1): the ±5s step the video
 * player already uses, shared with voice/audio rows so one muscle
 * memory covers both.
 *
 * Pure Kotlin — no Android reference, so it unit-tests on the JVM.
 * The Android side ([VoicePlayer.seekBy] and the `4`/`6` hook in
 * MainActivity) owns the player and the keys; this file owns only
 * the clamping and the elapsed/total rendering.
 */
fun seekTarget(
    currentMs: Int,
    durationMs: Int,
    deltaMs: Int,
): Int {
    val current = currentMs.coerceAtLeast(0)
    return if (durationMs > 0) {
        (current + deltaMs).coerceIn(0, durationMs)
    } else {
        // Unknown duration: clamp only at the start, never at the end.
        (current + deltaMs).coerceAtLeast(0)
    }
}

/**
 * Renders "m:ss / m:ss" (durations, not clock times); hours fold into
 * minutes (`65:00`, never `1:05:00`) — voice notes and videos on this
 * device are minutes-long.
 */
fun formatElapsedTotal(
    currentMs: Int,
    totalMs: Int,
): String = "${formatSeekMmSs(currentMs)} / ${formatSeekMmSs(totalMs)}"

private fun formatSeekMmSs(ms: Int): String {
    val totalSeconds = ms.coerceAtLeast(0) / 1000
    return "${totalSeconds / 60}:${"%02d".format(totalSeconds % 60)}"
}
