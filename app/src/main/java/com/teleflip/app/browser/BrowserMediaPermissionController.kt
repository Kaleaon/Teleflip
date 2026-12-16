// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.webkit.PermissionRequest
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * Page camera/microphone requests, owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * No permission handler was installed, so a video-call
 * or voice-recorder page could never get the camera or
 * microphone — even though the app already holds both
 * phone-level permissions for Telegram. Those grants
 * are only a gate here, never the answer: a request
 * for anything else (protected-media ID, MIDI SysEx)
 * is refused outright, a device whose phone permission
 * is missing is refused at once with a plain-language
 * status, and what remains goes to a keypad dialog
 * naming the site and the device. "Don't allow" is
 * first and focused, Back/RSK also refuses, and a yes
 * grants exactly what the question named, this time
 * only — the next request asks again. Mini-app
 * sessions prompt the same way: a mini app is someone
 * else's page, and its camera ask needs Joe's yes like
 * any site's.
 *
 * One prompt at a time: a second request while the
 * dialog is up is refused rather than stacking dialogs
 * or swapping the site named in the question. A
 * request that arrives while the browser is finishing
 * or destroyed is refused without asking, and an
 * answer that lands after Joe has left the browser
 * refuses instead of granting (see
 * [BrowserMediaPermission]).
 */
class BrowserMediaPermissionController(
    private val activity: Activity,
    private val announce: (String) -> Unit,
) {
    private var dialog: OptionsMenuDialog? = null
    private var pending: PendingRequest? = null

    /** A page asked for the camera and/or microphone. */
    fun onPermissionRequest(request: PermissionRequest) {
        if (!BrowserMediaPermission.shouldAsk(activityGone())) {
            request.deny()
            return
        }
        if (pending != null) {
            request.deny()
            return
        }
        val action =
            BrowserMediaPermission.decide(
                request.resources.toList(),
                hasPermission(Manifest.permission.CAMERA),
                hasPermission(Manifest.permission.RECORD_AUDIO),
            )
        when (action) {
            is BrowserMediaPermission.Action.Ask -> ask(request, action)
            BrowserMediaPermission.Action.DenyUnsupported -> request.deny()
            BrowserMediaPermission.Action.DenyNoPermission -> {
                request.deny()
                StatusMessageDispatcher.showStatus(
                    activity,
                    activity.getString(R.string.browser_media_no_permission),
                    isError = true,
                )
            }
        }
    }

    /** The page withdrew its request: close the dialog, grant nothing. */
    fun onPermissionRequestCanceled(request: PermissionRequest) {
        if (pending?.request !== request) return
        dialog?.dismiss()
        dialog = null
        // Already canceled by the page: nothing to answer.
        answer(BrowserMediaPermission.Choice.DENY, announceResult = false, respond = false)
    }

    /** WebView teardown/rebuild: dismiss any open prompt and deny the pending request silently. */
    fun destroy() {
        val activeDialog = dialog
        dialog = null
        answer(BrowserMediaPermission.Choice.DENY, announceResult = false, respond = true)
        activeDialog?.dismiss()
    }

    private fun ask(
        request: PermissionRequest,
        action: BrowserMediaPermission.Action.Ask,
    ) {
        pending = PendingRequest(request, action)
        val label = BrowserGeolocation.originLabel(request.origin?.toString())
        val device = deviceLabel(action.device)
        val options =
            listOf(
                MenuOption(1, activity.getString(R.string.browser_media_deny)) {
                    answer(BrowserMediaPermission.Choice.DENY)
                },
                MenuOption(2, activity.getString(R.string.browser_media_allow_once, device)) {
                    answer(BrowserMediaPermission.Choice.ALLOW)
                },
            )
        dialog =
            OptionsMenuDialog(
                activity,
                activity.getString(R.string.browser_media_prompt, label, device),
                options,
                onCancel = { answer(BrowserMediaPermission.Choice.DENY) },
            ).also { it.show() }
    }

    private fun answer(
        choice: BrowserMediaPermission.Choice,
        announceResult: Boolean = true,
        respond: Boolean = true,
    ) {
        val request = pending ?: return
        pending = null
        dialog = null
        val allow = BrowserMediaPermission.shouldGrant(activityGone(), choice)
        if (respond && allow) {
            request.request.grant(request.action.resources.toTypedArray())
        } else if (respond) {
            request.request.deny()
        }
        if (!announceResult) return
        val label = BrowserGeolocation.originLabel(request.request.origin?.toString())
        val device = deviceLabel(request.action.device)
        announce(
            if (allow) {
                activity.getString(R.string.browser_media_allowed, device, label)
            } else {
                activity.getString(R.string.browser_media_not_allowed, device, label)
            },
        )
    }

    /** Whether the browser Joe would answer in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    private fun deviceLabel(device: BrowserMediaPermission.Device): String =
        activity.getString(
            when (device) {
                BrowserMediaPermission.Device.CAMERA -> R.string.browser_media_device_camera
                BrowserMediaPermission.Device.MICROPHONE -> R.string.browser_media_device_microphone
                BrowserMediaPermission.Device.CAMERA_AND_MICROPHONE -> R.string.browser_media_device_both
            },
        )

    private fun hasPermission(permission: String): Boolean = ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED

    private class PendingRequest(
        val request: PermissionRequest,
        val action: BrowserMediaPermission.Action.Ask,
    )
}
