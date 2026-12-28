package com.teleflip.app.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * The media viewer's audio surface (phase110 steps 3–4): system
 * volume steps, transient audio focus, and the mute toggle.
 * Extracted from `MediaViewerDialog` the way `BrowserZoomController`
 * was extracted from `BrowserActivity` — the dialog sits at the
 * detekt `TooManyFunctions` edge and the audio seams are one
 * coherent unit. Everything here is `STREAM_MUSIC`; call audio
 * (`CallTonePlayer`, `STREAM_VOICE_CALL`) is untouched.
 *
 * @param onTransientLoss what the viewer does when focus is lost
 * transiently (pause); @param onFullLoss what it does on full loss
 * (stop); @param onAnnounce where "Volume N%" / "Muted" /
 * "Sound on" is announced.
 */
internal class VideoAudioController(
    private val context: Context,
    private val onTransientLoss: () -> Unit,
    private val onFullLoss: () -> Unit,
    private val onAnnounce: (String) -> Unit,
) {
    /**
     * Injectable audio seam (phase110 step 3, mirrors
     * `VoicePlayer.audioManager`): tests set this to a mock;
     * production reads the system service lazily.
     */
    internal var audioManager: AudioManager? = null
    private val activeAudioManager: AudioManager?
        get() = audioManager ?: (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)

    internal var audioFocusRequest: AudioFocusRequest? = null

    /**
     * Focus listener (phase110 step 4, mirrors `VoicePlayer`):
     * transient loss pauses the video, full loss stops it.
     * Focus gain does nothing — Joe resumes with Center.
     */
    internal val audioFocusChangeListener =
        AudioManager.OnAudioFocusChangeListener { focusChange ->
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> onFullLoss()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                -> onTransientLoss()
            }
        }

    // Mute is a convenience on top of the volume keys (phase110
    // step 4): the flag is per controller, so if the system is
    // still muted from an earlier dialog the first `5` re-sends
    // mute and announces "Muted" truthfully, and the next press
    // un-mutes.
    internal var isVideoMuted = false
        private set

    /**
     * Raises (`delta` > 0) or lowers the `STREAM_MUSIC` volume one
     * system step and announces the new level as a percent
     * (phase110 step 3). System volume, not an app pref — it
     * follows the phone everywhere else, and `FLAG_SHOW_UI` shows
     * the volume panel Joe already knows. No-op without an
     * `AudioManager` (a dialog shown before the service exists).
     */
    internal fun adjustVideoVolume(delta: Int) {
        val am = activeAudioManager ?: return
        val direction = if (delta > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val percent = if (max > 0) current * 100 / max else 0
        onAnnounce("Volume $percent%")
    }

    /**
     * Requests transient focus for video audio (phase110 step 4),
     * with the movie content type — speech is wrong for video.
     * Mirrors `VoicePlayer.requestAudioFocus` (same O+ / legacy
     * split, same `sdkVersion` seam). A denied request does not
     * stop playback; the spec only asks that focus be requested.
     */
    internal fun requestVideoAudioFocus(): Boolean {
        val am = activeAudioManager ?: return true
        return try {
            if (sdkVersion >= android.os.Build.VERSION_CODES.O) {
                val focusRequest =
                    AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .build(),
                        )
                        .setOnAudioFocusChangeListener(audioFocusChangeListener)
                        .build()
                audioFocusRequest = focusRequest
                am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                val res =
                    am.requestAudioFocus(
                        audioFocusChangeListener,
                        AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                    )
                res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Gives video audio focus back (phase110 step 4). Called on
     * stop / completion / error and on full focus loss; mirrors
     * `VoicePlayer.abandonAudioFocus`.
     */
    internal fun abandonVideoAudioFocus() {
        val am = activeAudioManager ?: return
        try {
            if (sdkVersion >= android.os.Build.VERSION_CODES.O) {
                val req = audioFocusRequest
                if (req != null) {
                    am.abandonAudioFocusRequest(req)
                    audioFocusRequest = null
                }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (ignored: Exception) {
        }
    }

    /**
     * Toggles the `STREAM_MUSIC` mute in video mode only
     * (phase110 step 4, key `5`). Photo mode keeps `5` as zoom
     * reset — the branch order in the dialog's `onKeyDown`
     * makes that safe.
     */
    internal fun toggleVideoMute() {
        val am = activeAudioManager ?: return
        val muting = !isVideoMuted
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (muting) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
            0,
        )
        isVideoMuted = muting
        onAnnounce(if (muting) "Muted" else "Sound on")
    }

    // Mirrors `VoicePlayer.sdkVersion` (defaults to the real SDK,
    // not the M floor): production is API 26+, so the
    // AudioFocusRequest path is the live one and the legacy call
    // below is the seam.
    internal var sdkVersion: Int = android.os.Build.VERSION.SDK_INT
}
