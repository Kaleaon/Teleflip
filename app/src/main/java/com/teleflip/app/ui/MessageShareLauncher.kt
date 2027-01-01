// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSharePolicy
import java.io.File

/**
 * Unified Android share-sheet launcher for single messages, full-screen media
 * viewer items, and multi-select message batches.
 *
 * Uses the existing [FileProvider] (`${applicationId}.files`) with
 * [Intent.FLAG_GRANT_READ_URI_PERMISSION] so no storage permissions are needed.
 */
class MessageShareLauncher(
    private val activity: AppCompatActivity,
    private val notify: (String, Boolean) -> Unit,
    private val withDownloadedMedia: (MessageModel, (MessageModel) -> Unit, () -> Unit) -> Unit,
    private val uriForFile: (File) -> Uri = { file ->
        FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
    },
    private val startChooser: (Intent) -> Unit = { intent ->
        activity.startActivity(intent)
    },
) {
    fun shareMessage(msg: MessageModel) {
        if (MessageSharePolicy.isProtected(msg)) {
            notify(PROTECTED_MESSAGE_ERROR, true)
            return
        }
        if (!MessageSharePolicy.canShare(msg)) {
            notify(UNSHAREABLE_MESSAGE_ERROR, true)
            return
        }
        if (MessageSharePolicy.hasShareableMediaFile(msg)) {
            withDownloadedMedia(
                msg,
                { ready -> launchSingleMediaShare(ready) },
                {},
            )
            return
        }
        val text = MessageSharePolicy.formatShareText(msg)
        if (text.isBlank()) {
            notify(UNSHAREABLE_MESSAGE_ERROR, true)
            return
        }
        launchTextShare(text)
    }

    fun shareMessages(
        messages: List<MessageModel>,
        onLaunched: () -> Unit = {},
    ) {
        val filtered = MessageSharePolicy.filterBatchForShare(messages)
        if (filtered.eligible.isEmpty()) {
            val error =
                if (filtered.protectedCount > 0) {
                    PROTECTED_BATCH_ERROR
                } else {
                    UNSHAREABLE_BATCH_ERROR
                }
            notify(error, true)
            return
        }
        if (filtered.protectedCount > 0) {
            val noun = if (filtered.protectedCount == 1) "message" else "messages"
            notify("Skipped ${filtered.protectedCount} protected $noun", false)
        }
        val chronological = filtered.eligible.sortedBy { it.id }
        val mediaMessages = chronological.filter { MessageSharePolicy.hasShareableMediaFile(it) }
        if (mediaMessages.isEmpty()) {
            val text = MessageSharePolicy.formatBatchText(chronological)
            if (text.isBlank()) {
                notify(UNSHAREABLE_BATCH_ERROR, true)
                return
            }
            if (launchTextShare(text)) {
                onLaunched()
            }
            return
        }
        resolveBatchMedia(
            queue = mediaMessages,
            index = 0,
            resolved = mutableListOf(),
            allEligible = chronological,
            onLaunched = onLaunched,
        )
    }

    private fun resolveBatchMedia(
        queue: List<MessageModel>,
        index: Int,
        resolved: MutableList<MessageModel>,
        allEligible: List<MessageModel>,
        onLaunched: () -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (index >= queue.size) {
            val launched = launchBatchShare(resolved, allEligible)
            if (launched) {
                onLaunched()
            }
            return
        }
        val current = queue[index]
        withDownloadedMedia(
            current,
            { ready ->
                resolved.add(ready)
                resolveBatchMedia(queue, index + 1, resolved, allEligible, onLaunched)
            },
            {
                resolveBatchMedia(queue, index + 1, resolved, allEligible, onLaunched)
            },
        )
    }

    private fun launchSingleMediaShare(msg: MessageModel): Boolean {
        val file = msg.mediaFilePath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }
        if (file == null) {
            val fallbackText = MessageSharePolicy.formatShareText(msg)
            if (fallbackText.isNotBlank()) {
                return launchTextShare(fallbackText)
            }
            notify(FILE_PREPARE_ERROR, true)
            return false
        }
        val uri =
            try {
                uriForFile(file)
            } catch (_: IllegalArgumentException) {
                notify(FILE_PREPARE_ERROR, true)
                return false
            }
        val mimeType = MessageSharePolicy.resolveMimeType(msg.mediaType, msg.mediaMimeType, file.absolutePath)
        val caption = MessageSharePolicy.formatShareText(msg)
        val sendIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                if (caption.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, caption)
                }
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return startShareChooser(sendIntent, grantReadUriPermission = true)
    }

    private fun collectShareableUris(resolvedMedia: List<MessageModel>): Pair<ArrayList<Uri>, List<String>> {
        val uris = ArrayList<Uri>()
        val mimeTypes = mutableListOf<String>()
        for (item in resolvedMedia) {
            val file = item.mediaFilePath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile } ?: continue
            val uri = runCatching { uriForFile(file) }.getOrNull() ?: continue
            uris.add(uri)
            mimeTypes.add(MessageSharePolicy.resolveMimeType(item.mediaType, item.mediaMimeType, file.absolutePath))
        }
        return uris to mimeTypes
    }

    private fun launchBatchShare(
        resolvedMedia: List<MessageModel>,
        allEligible: List<MessageModel>,
    ): Boolean {
        val (uris, mimeTypes) = collectShareableUris(resolvedMedia)
        val combinedText = MessageSharePolicy.formatBatchText(allEligible)
        if (uris.isEmpty()) {
            if (combinedText.isNotBlank()) return launchTextShare(combinedText)
            notify(FILE_PREPARE_ERROR, true)
            return false
        }
        if (uris.size == 1) {
            return launchUriShare(uris.first(), mimeTypes.first(), combinedText)
        }
        val clip = ClipData.newRawUri(null, uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        val sendIntent =
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = MessageSharePolicy.resolveBatchMimeType(mimeTypes)
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                if (combinedText.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, combinedText)
                }
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return startShareChooser(sendIntent, grantReadUriPermission = true)
    }

    private fun launchUriShare(
        uri: Uri,
        mimeType: String,
        text: String,
    ): Boolean {
        val sendIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                if (text.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return startShareChooser(sendIntent, grantReadUriPermission = true)
    }

    private fun launchTextShare(text: String): Boolean {
        val sendIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
        return startShareChooser(sendIntent, grantReadUriPermission = false)
    }

    private fun startShareChooser(
        sendIntent: Intent,
        grantReadUriPermission: Boolean,
    ): Boolean {
        val chooser =
            Intent.createChooser(sendIntent, CHOOSER_TITLE).apply {
                if (grantReadUriPermission) {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        return try {
            startChooser(chooser)
            true
        } catch (_: ActivityNotFoundException) {
            notify(NO_HANDLER_ERROR, true)
            false
        } catch (_: SecurityException) {
            notify(NO_HANDLER_ERROR, true)
            false
        }
    }

    private companion object {
        const val CHOOSER_TITLE = "Share via"
        const val PROTECTED_MESSAGE_ERROR = "Protected media cannot be shared"
        const val UNSHAREABLE_MESSAGE_ERROR = "This message cannot be shared"
        const val PROTECTED_BATCH_ERROR = "Selected messages cannot be shared"
        const val UNSHAREABLE_BATCH_ERROR = "Nothing to share in selected messages"
        const val FILE_PREPARE_ERROR = "Could not prepare file for sharing"
        const val NO_HANDLER_ERROR = "No app available to share this content"
    }
}
