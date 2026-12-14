package com.teleflip.app.ui

/**
 * Shared conversation audio-capture phase across hardware key dispatch,
 * Back handling, focus listeners, keypad routing, and overlay softkey sync.
 */
enum class AudioCaptureMode {
    NONE,
    VOICE_RECORDING,
    VOICE_REVIEW,
    DICTATION_RECORDING,
    ;

    companion object {
        fun resolve(
            isDictating: Boolean,
            isVoiceRecording: Boolean,
            hasPendingVoiceRecording: Boolean,
        ): AudioCaptureMode =
            when {
                isDictating -> DICTATION_RECORDING
                isVoiceRecording -> VOICE_RECORDING
                hasPendingVoiceRecording -> VOICE_REVIEW
                else -> NONE
            }
    }
}
