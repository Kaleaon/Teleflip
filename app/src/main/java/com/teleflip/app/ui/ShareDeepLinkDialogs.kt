package com.teleflip.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.browser.DeepLinkDestination
import com.teleflip.app.browser.DeepLinkRouter
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.share.ShareIntentParser
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.storage.StagedUploadCachePruner
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.QrLoginLinkValidator
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val shareFileCleanupScope =
    CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineFailureHandler.handler("ShareFileCleanup"),
    )

internal fun deleteShareFilesAsync(files: List<File>) {
    if (files.isEmpty()) return
    val snapshot = files.toList()
    shareFileCleanupScope.launch {
        snapshot.forEach {
            StagedUploadCachePruner.unmarkActive(it)
            it.delete()
        }
    }
}

private data class CopiedShareFiles(
    val files: List<File>,
    val totalBytes: Long,
    val label: String?,
)

/** Host seams for [ShareDeepLinkDialogs]. */
interface ShareDeepLinkHost {
    fun holdProxyItem(item: ProxyItem)

    fun isOnLoginScreen(): Boolean

    fun refreshLoginConnection()

    fun openTelegramLink(link: String)

    fun openConversation(chat: ChatModel)
}

/**
 * Share-menu entry and deep-link routing: proxy links, t.me
 * channel/user links, and shared text/files picked into a chat.
 *
 * CODE-01 slice 17 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], the held
 * proxy item / login refresh / link open / conversation open
 * through [host]. Behaviour unchanged: held share/link state
 * lives here now, D-pad picker with RSK/Back cancel.
 */
class ShareDeepLinkDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val host: ShareDeepLinkHost,
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)? = null,
) {
    // Share-menu entry (1.1.0 scope, bug (g)): a share held while the
    // user is not signed in, opened once Ready fires. In-memory only —
    // if the process dies before login the share is lost and the user
    // simply shares again (spec §2b).
    private var pendingShare: ShareIntentParser.ParsedShare? = null

    // t.me deep link (Joe-reported bug, Dec 2): a channel/user link
    // held while locked or signed out, opened once the user is in —
    // same pattern as pendingProxyItem / pendingShare.
    private var pendingTelegramLink: String? = null

    // tg://login?token=... deep link held while locked or signed out,
    // prompted for confirmation once unlocked and AuthState.Ready.
    private var pendingQrLoginLink: String? = null

    private var shareParseJob: Job? = null
    private var shareCopyJob: Job? = null

    fun handleDeepLinkIntent(intent: Intent?) {
        val data = intent?.data ?: return
        val proxyItem = telegramManager.parseProxyUri(data) ?: return
        if (PasscodeManager.isLocked(activity)) {
            host.holdProxyItem(proxyItem)
        } else {
            ProxySettingsDialog(
                context = activity,
                telegramManager = telegramManager,
                timeoutMs = telegramManager.keypadTimeoutMs,
                initialProxyItem = proxyItem,
                onProxyChanged = {
                    if (host.isOnLoginScreen()) {
                        host.refreshLoginConnection()
                    }
                },
            ).show()
        }
    }

    // t.me deep links (Joe-reported bug, Dec 2 2026: "Flip cant open
    // that link"): a channel/user link arriving via ACTION_VIEW used to
    // be sent to handleDeepLinkProxy, which errored "Invalid proxy
    // link: missing server" and never opened the chat. Route by kind
    // now — proxy links keep the proxy path, Telegram links open
    // in-app, anything else is left alone. Called from onCreate and
    // onNewIntent, next to handleDeepLinkIntent / handleShareIntent.
    fun handleTelegramDeepLink(uri: Uri) {
        when (DeepLinkRouter.classify(uri.toString())) {
            DeepLinkDestination.Proxy -> telegramManager.handleDeepLinkProxy(uri)
            DeepLinkDestination.TelegramInternal -> {
                if (PasscodeManager.isLocked(activity)) {
                    pendingTelegramLink = uri.toString()
                } else if (telegramManager.authState.value !is AuthState.Ready) {
                    pendingTelegramLink = uri.toString()
                    PromptDialog(
                        activity,
                        PromptSpec(
                            title = "Telegram link",
                            message = "Sign in to TeleFlip first — the link will open after login.",
                        ),
                    ).show()
                } else {
                    host.openTelegramLink(uri.toString())
                }
            }
            DeepLinkDestination.QrLogin -> handleQrLoginDeepLink(uri.toString())
            DeepLinkDestination.Other -> Unit
        }
    }

    private fun handleQrLoginDeepLink(rawLink: String) {
        val normalized = QrLoginLinkValidator.normalize(rawLink)
        if (normalized == null) {
            notify("Invalid login link. Expected a tg://login?token=... link.", true)
            return
        }
        when {
            PasscodeManager.isLocked(activity) -> {
                pendingQrLoginLink = normalized
            }
            telegramManager.authState.value !is AuthState.Ready -> {
                pendingQrLoginLink = normalized
                PromptDialog(
                    activity,
                    PromptSpec(
                        title = "Link Desktop Device",
                        message = "Sign in to TeleFlip first — you can confirm the device login after signing in.",
                    ),
                ).show()
            }
            else -> {
                promptQrLoginConfirmation(normalized)
            }
        }
    }

    private fun promptQrLoginConfirmation(link: String) {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Link Desktop Device?",
                message = "Allow another device to log in to your Telegram account using this login link?",
                positive =
                    PromptAction("Log In") {
                        telegramManager.confirmQrCodeAuthentication(link) { session, err ->
                            if (session != null) {
                                val summary = QrLoginLinkValidator.formatLinkedDeviceSummary(session)
                                notify("Linked $summary", false)
                            } else {
                                notify(UserErrorFormatter.formatCallbackError(err, "Failed to link device"), true)
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    // Opens a held Telegram deep link once the user is signed in and
    // past the lock screen. Called from the Ready observer and the
    // passcode-unlock path, next to maybeOpenPendingShare().
    fun maybeOpenPendingTelegramLink() {
        if (PasscodeManager.isLocked(activity)) return
        if (telegramManager.authState.value !is AuthState.Ready) return
        pendingTelegramLink?.let { pending ->
            pendingTelegramLink = null
            host.openTelegramLink(pending)
        }
        pendingQrLoginLink?.let { pending ->
            pendingQrLoginLink = null
            promptQrLoginConfirmation(pending)
        }
    }

    // Share-menu entry (1.1.0 scope, bug (g), spec §2b). Called from
    // onCreate (cold start via the share sheet) and onNewIntent (app
    // already running — singleTask delivers the new intent there).
    // Shares and deep links never overlap; the handlers stay separate
    // so a share can never be mistaken for a proxy link.
    fun handleShareIntent(intent: Intent?) {
        if (intent == null || !ShareIntentParser.isShareAction(intent.action)) return
        shareParseJob?.cancel()
        shareParseJob = null
        val action = intent.action
        val type = intent.type
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val singleStreamUri =
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.toString()
        val streamUris =
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (streamUris.isNullOrEmpty()) {
            val parsed =
                ShareIntentParser.parse(
                    ShareIntentParser.ShareIntentInput(
                        action = action,
                        type = type,
                        text = text,
                        subject = subject,
                        streamUri = singleStreamUri,
                        streamUris = streamUris?.map { it.toString() },
                        streamMimeTypes = streamUris?.let { emptyList() },
                    ),
                )
            handleParsedShare(parsed)
        } else {
            shareParseJob =
                activity.lifecycleScope.launch {
                    val streamMimeTypes =
                        withContext(Dispatchers.IO) {
                            streamUris.map { activity.contentResolver.getType(it) }
                        }
                    shareParseJob = null
                    if (activity.isFinishing || activity.isDestroyed) return@launch
                    val parsed =
                        ShareIntentParser.parse(
                            ShareIntentParser.ShareIntentInput(
                                action = action,
                                type = type,
                                text = text,
                                subject = subject,
                                streamUri = singleStreamUri,
                                streamUris = streamUris.map { it.toString() },
                                streamMimeTypes = streamMimeTypes,
                            ),
                        )
                    handleParsedShare(parsed)
                }
        }
    }

    private fun handleParsedShare(parsed: ShareIntentParser.ParsedShare) {
        when (parsed) {
            is ShareIntentParser.ParsedShare.NothingToShare -> {
                PromptDialog(
                    activity,
                    PromptSpec(
                        title = "Share",
                        message = parsed.reason,
                    ),
                ).show()
            }
            else -> {
                pendingShare = parsed
                when {
                    PasscodeManager.isLocked(activity) -> {
                        // Held in pendingShare; attemptPasscodeUnlock
                        // re-issues it once the user is in. No dialog
                        // over the lock screen.
                    }
                    telegramManager.authState.value is AuthState.Ready -> {
                        maybeOpenPendingShare()
                    }
                    else -> {
                        PromptDialog(
                            activity,
                            PromptSpec(
                                title = "Share",
                                message = "Sign in to TeleFlip first — your shared item will be sent after login.",
                            ),
                        ).show()
                    }
                }
            }
        }
    }

    // Opens a held share once the user is signed in and past the
    // lock screen. Called from handleShareIntent (already Ready),
    // the Ready observer (share arrived before login), and the
    // passcode-unlock path (share arrived while locked).
    fun maybeOpenPendingShare() {
        val pending = pendingShare ?: return
        if (PasscodeManager.isLocked(activity)) return
        if (telegramManager.authState.value !is AuthState.Ready) return
        pendingShare = null
        showSharePicker(pending)
    }

    // Share-menu entry (1.1.0 scope, bug (g), spec §2d/§2e): the real
    // chat picker + send wiring. File shares are copied into the cache
    // BEFORE the picker shows, so the temp grant can expire while Joe
    // chooses a chat and the send still works. RSK / Back deletes the
    // copies (onCancel hook); a sent album's copies are deleted once
    // its send completes. Single sends are fire-and-forget like the
    // photo attach flow, so their copies stay in the cache dir the
    // same way attached photos do today.
    private fun showSharePicker(parsed: ShareIntentParser.ParsedShare) {
        when (parsed) {
            is ShareIntentParser.ParsedShare.TextShare -> {
                val firstLine = parsed.text.substringBefore("\n").trim()
                openShareChatPicker(parsed, emptyList(), firstLine.take(60))
                if (parsed.wasTrimmed) {
                    AccessibilityAnnouncer.announce(activity.window?.decorView, activity.getString(R.string.share_text_trimmed))
                }
            }
            is ShareIntentParser.ParsedShare.SingleFileShare -> {
                copyShareFiles(
                    uriAndMimeTypes = listOf(parsed.uri to parsed.mimeType),
                    labelSpec = parsed.uri to parsed.kind,
                ) { copied ->
                    if (copied == null) {
                        notify(activity.getString(R.string.share_cannot_read_file), true)
                        return@copyShareFiles
                    }
                    val preview =
                        "${copied.label} · ${ChatCacheSizeOptions.formatBytes(copied.totalBytes)}"
                    openShareChatPicker(parsed, copied.files, preview)
                }
            }
            is ShareIntentParser.ParsedShare.MultiFileShare -> {
                copyShareFiles(parsed.uris.map { it to parsed.mimeType }) { copied ->
                    if (copied == null) {
                        notify(activity.getString(R.string.share_cannot_read_file), true)
                        return@copyShareFiles
                    }
                    val countLabel = if (parsed.kind == ShareIntentParser.ShareFileKind.Image) "photos" else "files"
                    val preview =
                        "${copied.files.size} $countLabel · ${ChatCacheSizeOptions.formatBytes(copied.totalBytes)}"
                    openShareChatPicker(parsed, copied.files, preview)
                }
            }
            is ShareIntentParser.ParsedShare.NothingToShare -> {
                PromptDialog(
                    activity,
                    PromptSpec(
                        title = "Share",
                        message = parsed.reason,
                    ),
                ).show()
            }
        }
    }

    // Copies shared content URIs into the cache dir (spec §2c), one
    // temp file per URI — createTempFile names are unique, so two
    // shares in the same millisecond cannot collide (spec §6.5).
    // Calls [onCopied] with the files, or null when a copy failed
    // (any partial copies are already deleted in that case).
    private fun copyShareFiles(
        uriAndMimeTypes: List<Pair<String, String>>,
        labelSpec: Pair<String, ShareIntentParser.ShareFileKind>? = null,
        onCopied: (CopiedShareFiles?) -> Unit,
    ) {
        shareCopyJob?.cancel()
        shareCopyJob =
            activity.lifecycleScope.launch {
                val files = mutableListOf<File>()
                try {
                    val copied =
                        withContext(Dispatchers.IO) {
                            var totalBytes = 0L
                            uriAndMimeTypes.forEach { (uriString, mimeType) ->
                                val uri = Uri.parse(uriString)
                                val ext =
                                    MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
                                val file =
                                    File.createTempFile(
                                        "share_",
                                        ".$ext",
                                        StorageManager.getCacheSubdirectory(activity, StagedUploadCachePruner.SUBDIR_NAME),
                                    )
                                files.add(file)
                                val stream =
                                    activity.contentResolver.openInputStream(uri) ?: error("Cannot read shared file")
                                stream.use { source ->
                                    file.outputStream().use { target ->
                                        source.copyTo(target)
                                    }
                                }
                                val fileLength = file.length()
                                require(fileLength > 0) { "Shared file is empty" }
                                totalBytes += fileLength
                            }
                            val label = labelSpec?.let { (uri, kind) -> shareFileLabel(uri, kind) }
                            CopiedShareFiles(files = files, totalBytes = totalBytes, label = label)
                        }
                    shareCopyJob = null
                    if (activity.isFinishing || activity.isDestroyed) {
                        deleteShareFilesAsync(copied.files)
                        return@launch
                    }
                    onCopied(copied)
                } catch (error: Exception) {
                    shareCopyJob = null
                    deleteShareFilesAsync(files)
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    Log.e("TeleFlip", "Failed to copy shared file: ${error.message}", error)
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        onCopied(null)
                    }
                }
            }
    }

    // Display name for a shared file's preview line (spec §2d): the
    // sender's name when the provider gives one, otherwise the kind
    // ("Image", "Video", …).
    private fun shareFileLabel(
        uriString: String,
        kind: ShareIntentParser.ShareFileKind,
    ): String {
        try {
            val cursor =
                activity.contentResolver.query(
                    Uri.parse(uriString),
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )
            cursor?.use {
                if (it.moveToFirst()) {
                    val name = it.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        } catch (_: Exception) {
            // Fall through to the kind label below.
        }
        return when (kind) {
            ShareIntentParser.ShareFileKind.Image -> "Image"
            ShareIntentParser.ShareFileKind.Video -> "Video"
            ShareIntentParser.ShareFileKind.Audio -> "Audio"
            ShareIntentParser.ShareFileKind.Document -> "File"
        }
    }

    private val shareContentSender by lazy {
        ShareContentSender(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
            openConversation = { chat -> host.openConversation(chat) },
            paidMessageSendCoordinator = paidMessageSendCoordinator,
        )
    }

    // Shows the searchable, uncapped multi-select chat picker for a share.
    // Cancelling deletes all temporary cache copies; confirming fans out to
    // every selected chat and deletes album copies after the last target finishes.
    private fun openShareChatPicker(
        parsed: ShareIntentParser.ParsedShare,
        files: List<File>,
        preview: String,
    ) {
        val chats = telegramManager.chats.value
        if (chats.isEmpty()) {
            deleteShareFilesAsync(files)
            notify(activity.getString(R.string.share_no_chats), true)
            return
        }
        files.forEach(StagedUploadCachePruner::markActive)
        try {
            showChatPickerDialog(
                ChatPickerConfig(
                    title = activity.getString(R.string.share_picker_title),
                    subtitle = preview,
                    chats = chats,
                    confirmLabel = "Send",
                    onChatsChosen = { selected -> sendSharedContent(parsed, files, selected) },
                    onCancel = { deleteShareFilesAsync(files) },
                ),
            )
        } catch (e: Exception) {
            files.forEach(StagedUploadCachePruner::unmarkActive)
            throw e
        }
        AccessibilityAnnouncer.announce(activity.window?.decorView, activity.getString(R.string.share_choose_chat))
    }

    fun showChatPickerDialog(config: ChatPickerConfig) {
        ChatPickerDialog(activity, telegramManager, config).show()
    }

    internal fun sendSharedContent(
        parsed: ShareIntentParser.ParsedShare,
        files: List<File>,
        targetChats: List<ChatModel>,
    ) {
        shareContentSender.send(parsed, files, targetChats)
    }
}
