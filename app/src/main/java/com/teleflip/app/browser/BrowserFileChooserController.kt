// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import com.teleflip.app.R
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * Page file uploads, owned outside [BrowserActivity]
 * behind [BrowserModeControllers].
 *
 * No file-chooser handler was installed, so a page's
 * upload button did nothing at all. Now the system
 * document picker opens with the page's accept types
 * translated by [BrowserFileChooser] (extensions
 * become MIME types; an unrestricted page may pick
 * any file), multiple selection only when the page
 * asked for it, and the picked files go back to the
 * page. Backing out of the picker, a phone with no
 * picker app, and a second upload request while one
 * is already open all deliver a cancellation to the
 * page instead of leaving it waiting forever — an
 * unanswered callback wedges that upload control
 * until the page reloads. Mini-app sessions get the
 * same picker: a mini app's upload button is Joe
 * choosing a file, like any site's.
 *
 * A request that arrives while the browser is
 * finishing or destroyed is cancelled without
 * opening the picker, and a picker result that
 * lands after Joe has left the browser delivers
 * nothing instead of handing files to a gone page
 * (see [BrowserFileChooser]).
 */
class BrowserFileChooserController(
    private val activity: Activity,
    private val announce: (String) -> Unit,
) {
    private var pending: ValueCallback<Array<Uri>>? = null
    private var pendingAllowMultiple = false

    /** A page asked Joe to choose a file. True: handled here. */
    fun onShowFileChooser(
        callback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams,
    ): Boolean {
        // One picker at a time: the earlier page gets a
        // cancellation, never a silent hang.
        pending?.onReceiveValue(null)
        pending = null
        if (!BrowserFileChooser.shouldAsk(activityGone())) {
            callback.onReceiveValue(null)
            return true
        }
        pending = callback
        pendingAllowMultiple = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val spec = BrowserFileChooser.pickerSpec(params.acceptTypes.toList(), pendingAllowMultiple)
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = spec.intentType
                if (spec.mimeTypes.size > 1) {
                    putExtra(Intent.EXTRA_MIME_TYPES, spec.mimeTypes.toTypedArray())
                }
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, spec.allowMultiple)
                putExtra(Intent.EXTRA_TITLE, params.title?.toString() ?: activity.getString(R.string.browser_file_chooser_title))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return try {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, REQUEST_CODE)
            true
        } catch (_: ActivityNotFoundException) {
            finish(emptyList())
            StatusMessageDispatcher.showStatus(
                activity,
                activity.getString(R.string.browser_file_chooser_unavailable),
                isError = true,
            )
            true
        }
    }

    /** The picker returned. True when the result was ours. */
    fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ): Boolean {
        if (requestCode != REQUEST_CODE || pending == null) return false
        if (resultCode != Activity.RESULT_OK || data == null) {
            finish(emptyList())
            return true
        }
        val picked = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index).uri?.let(picked::add)
            }
        }
        data.data?.let(picked::add)
        val chosen = BrowserFileChooser.resultFiles(picked.map { it.toString() }, pendingAllowMultiple)
        val uris = picked.filter { it.toString() in chosen }
        val choice =
            if (uris.isEmpty()) {
                BrowserFileChooser.Choice.CANCEL
            } else {
                BrowserFileChooser.Choice.DELIVER
            }
        val delivered =
            if (BrowserFileChooser.shouldDeliver(activityGone(), choice)) {
                uris
            } else {
                emptyList()
            }
        delivered.forEach { takeReadPermission(it, data.flags) }
        finish(delivered)
        if (delivered.isNotEmpty()) announce(activity.getString(R.string.browser_file_chooser_chosen))
        return true
    }

    /** WebView teardown/rebuild: cancel any pending file-picker callback silently. */
    fun destroy() {
        finish(emptyList())
    }

    /** Whether the browser Joe would pick in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    private fun takeReadPermission(
        uri: Uri,
        flags: Int,
    ) {
        val persistable = flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        if (persistable == 0) return
        try {
            activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // The temporary grant still covers this upload.
        }
    }

    private fun finish(uris: List<Uri>) {
        val callback = pending
        pending = null
        pendingAllowMultiple = false
        callback?.onReceiveValue(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
    }

    companion object {
        private const val REQUEST_CODE = 7101
    }
}
