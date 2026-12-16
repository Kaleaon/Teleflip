// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Web-page camera/microphone requests, kept pure so
 * the ask/deny rule is unit-testable without a WebView.
 *
 * A page asking for the camera or microphone (a video
 * call, a voice recorder) gets no answer today: no
 * permission handler is installed, so it can never work
 * even though the app already holds CAMERA and
 * RECORD_AUDIO for Telegram calls and voice notes.
 * That grant must never silently extend to every web
 * page either, so each request is decided on its own,
 * the same way location requests are: only camera and
 * microphone are ever offered — protected-media IDs and
 * MIDI SysEx are refused outright — a device whose
 * phone-level permission is missing is refused at once
 * instead of hanging the page, and what remains is put
 * to Joe, naming the site and the device. If a page
 * asks for both but only one phone permission is
 * present, only that one is offered; a yes never
 * grants more than the question named.
 *
 * A request can also arrive while the browser is
 * finishing, and an answer can land after Joe has
 * left the browser altogether. Neither step was
 * guarded: the question was shown on a finishing
 * browser, and a late yes still handed the camera
 * or microphone to the page from a browser that no
 * longer existed. Now a gone browser is never
 * asked, its request is refused unasked, and a
 * late yes refuses too, whatever it said.
 * Private-mode and mini-app sessions follow the
 * same rule.
 */
object BrowserMediaPermission {
    // PermissionRequest resource names, spelled out so
    // this file stays free of android.webkit (values
    // verified against android-34 with javap -constants).
    const val RESOURCE_VIDEO_CAPTURE = "android.webkit.resource.VIDEO_CAPTURE"
    const val RESOURCE_AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"

    /** What the page is asking for that Joe could grant. */
    enum class Device {
        CAMERA,
        MICROPHONE,
        CAMERA_AND_MICROPHONE,
    }

    /** What happens to one camera/microphone request. */
    sealed interface Action {
        /** Ask Joe; a yes grants exactly [resources]. */
        data class Ask(
            val device: Device,
            val resources: List<String>,
        ) : Action

        /** Nothing grantable was asked for: refuse now. */
        data object DenyUnsupported : Action

        /** No phone-level permission for it: refuse now. */
        data object DenyNoPermission : Action
    }

    fun decide(
        resources: List<String>,
        hasCameraPermission: Boolean,
        hasMicrophonePermission: Boolean,
    ): Action {
        val wantsCamera = RESOURCE_VIDEO_CAPTURE in resources
        val wantsMicrophone = RESOURCE_AUDIO_CAPTURE in resources
        if (!wantsCamera && !wantsMicrophone) return Action.DenyUnsupported
        val grantable =
            buildList {
                if (wantsCamera && hasCameraPermission) add(RESOURCE_VIDEO_CAPTURE)
                if (wantsMicrophone && hasMicrophonePermission) add(RESOURCE_AUDIO_CAPTURE)
            }
        if (grantable.isEmpty()) return Action.DenyNoPermission
        val device =
            when {
                grantable.size == 2 -> Device.CAMERA_AND_MICROPHONE
                RESOURCE_VIDEO_CAPTURE in grantable -> Device.CAMERA
                else -> Device.MICROPHONE
            }
        return Action.Ask(device, grantable)
    }

    /** What Joe can choose when a page asks. */
    enum class Choice {
        DENY,
        ALLOW,
    }

    /** Only an explicit allow grants the device. */
    fun allows(choice: Choice): Boolean = choice == Choice.ALLOW

    /**
     * Whether the question may be shown at all: only
     * while the browser is still there to ask it.
     * A request that arrives as the browser is
     * finishing or after it is destroyed is refused
     * unasked instead of being shown on a dead
     * screen.
     */
    fun shouldAsk(activityGone: Boolean): Boolean = !activityGone

    /**
     * Whether the page may be granted the device:
     * only on an explicit allow while the browser
     * Joe answered in is still there. An answer
     * that lands after he left refuses, whatever
     * it said, so no camera or microphone grant
     * leaves a browser that is gone.
     */
    fun shouldGrant(
        activityGone: Boolean,
        choice: Choice,
    ): Boolean = !activityGone && allows(choice)
}
