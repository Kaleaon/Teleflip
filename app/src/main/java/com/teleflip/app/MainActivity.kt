package com.teleflip.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.text.InputType
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.webkit.MimeTypeMap
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.browser.BrowserActivity
import com.teleflip.app.browser.DeepLinkDestination
import com.teleflip.app.browser.DeepLinkRouter
import com.teleflip.app.calls.CallLabels
import com.teleflip.app.export.ExportFormat
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.LoginPasteSanitizer
import com.teleflip.app.location.LocationHelper
import com.teleflip.app.mcp.HttpUrlConnectionTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpSummarizeHelper
import com.teleflip.app.mcp.McpTranslateHelper
import com.teleflip.app.mcp.McpTtsHelper
import com.teleflip.app.mcp.McpVoiceInputHelper
import com.teleflip.app.mcp.SummarizeOutcome
import com.teleflip.app.mcp.SummaryResult
import com.teleflip.app.mcp.TranscribeOutcome
import com.teleflip.app.mcp.TranslationOutcome
import com.teleflip.app.mcp.TranslationResult
import com.teleflip.app.mcp.TtsOutcome
import com.teleflip.app.mcp.TtsResult
import com.teleflip.app.mcp.TtsSource
import com.teleflip.app.mcp.TtsSourceSelector
import com.teleflip.app.mcp.VisionOutcome
import com.teleflip.app.mcp.tools.describeImageFile
import com.teleflip.app.mcp.tools.speakText
import com.teleflip.app.mcp.tools.summarizeMessageText
import com.teleflip.app.mcp.tools.translateMessageText
import com.teleflip.app.media.DeviceStt
import com.teleflip.app.media.DeviceTts
import com.teleflip.app.media.ImageBrowserHelper
import com.teleflip.app.media.PcmRecorder
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.media.formatElapsedTotal
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChangePhonePolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ChatWallpaperPolicy
import com.teleflip.app.model.DiceGamePolicy
import com.teleflip.app.model.DictationEnginePolicy
import com.teleflip.app.model.ForumTopicCreatePolicy
import com.teleflip.app.model.ForumTopicGatePolicy
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.ForumTopicRecallPolicy
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.GiveawayLaunchPolicy
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.InviteLinkPolicy
import com.teleflip.app.model.JoinRequestPolicy
import com.teleflip.app.model.JumpToDatePolicy
import com.teleflip.app.model.LinkPreviewSendPolicy
import com.teleflip.app.model.LiveLocationSharePolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MemberBanPolicy
import com.teleflip.app.model.MessageEffectPickerPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.ProfilePhotoPolicy
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.NotificationPermission
import com.teleflip.app.notifications.TeleFlipNotificationService
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.report.CleanShutdownMarker
import com.teleflip.app.report.ReportMailSender
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.share.ShareIntentParser
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.storage.ChatExportProgress
import com.teleflip.app.storage.ExportStage
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.storage.ForumTopicMemory
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.DownloadManagerPolicy
import com.teleflip.app.telegram.PhoneNumberFormat
import com.teleflip.app.telegram.StorySummary
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.formatLastSeenMillis
import com.teleflip.app.telegram.userStatusText
import com.teleflip.app.ui.AccountSwitchDialogs
import com.teleflip.app.ui.AddContactDialog
import com.teleflip.app.ui.ChatExportDialog
import com.teleflip.app.ui.ChatExportProgressDialog
import com.teleflip.app.ui.ChatListAdapter
import com.teleflip.app.ui.ChatMuteBlockedUsersDialogs
import com.teleflip.app.ui.ChatReadGate
import com.teleflip.app.ui.DownloadManagerDialogs
import com.teleflip.app.ui.EdgeToEdge
import com.teleflip.app.ui.EditProfileDialog
import com.teleflip.app.ui.FontSizeApplier
import com.teleflip.app.ui.FontSizePolicy
import com.teleflip.app.ui.GifStickerPickerDialog
import com.teleflip.app.ui.ImageBrowserDialog
import com.teleflip.app.ui.KeypadReferenceDialog
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.McpImageDescriptionDialog
import com.teleflip.app.ui.McpSettingsDialog
import com.teleflip.app.ui.McpSummaryDialog
import com.teleflip.app.ui.McpTestDialog
import com.teleflip.app.ui.McpTranslationDialog
import com.teleflip.app.ui.MediaPickerBottomSheetDialog
import com.teleflip.app.ui.MediaViewerDialog
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.MessageAdapter
import com.teleflip.app.ui.NewChatDialog
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.PasscodeLockDialogs
import com.teleflip.app.ui.PasscodeLockHost
import com.teleflip.app.ui.PollDialog
import com.teleflip.app.ui.ProxySettingsDialog
import com.teleflip.app.ui.SearchInChatDialog
import com.teleflip.app.ui.SessionBackupDialogs
import com.teleflip.app.ui.SharedMediaDialogs
import com.teleflip.app.ui.SoftkeyManager
import com.teleflip.app.ui.SoftkeyUtils
import com.teleflip.app.ui.StorageSettingsDialogs
import com.teleflip.app.ui.SymbolsDialog
import com.teleflip.app.ui.TabCycle
import com.teleflip.app.ui.TelegramFeatureMenus
import com.teleflip.app.ui.ThemeApplier
import com.teleflip.app.ui.ThemePalettes
import com.teleflip.app.ui.UpdateDialog
import com.teleflip.app.ui.VideoNoteRecordDialog
import com.teleflip.app.ui.VoiceModelSettings
import com.teleflip.app.ui.loadCircularAvatarOrFallback
import com.teleflip.app.update.PackageManagerSignerChecker
import com.teleflip.app.update.SystemUpdateInstaller
import com.teleflip.app.update.UpdateCheck
import com.teleflip.app.update.UpdateManager
import com.teleflip.app.update.UpdateState
import com.teleflip.app.update.UpdateStore
import com.teleflip.app.update.unknownAppSourcesIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class Screen {
    LOGIN,
    CHAT_LIST,
    CONVERSATION,
    SETTINGS,
    PROFILE,
    IN_CALL,
    PASSCODE_LOCK,
}

class MainActivity : AppCompatActivity() {
    private lateinit var mainContainer: FrameLayout
    private lateinit var softkeyManager: SoftkeyManager
    internal lateinit var telegramManager: TelegramManager
    private lateinit var voiceRecorder: VoiceRecorder
    private lateinit var voicePlayer: VoicePlayer
    private lateinit var locationHelper: LocationHelper
    private val featureMenus by lazy {
        TelegramFeatureMenus(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }, { chat -> openConversation(chat) }, { chat, messageId -> openConversation(chat, messageId) }, { chatId ->
            activeChat?.takeIf {
                it.id == chatId
            }?.let { sendLocationFlow(it) }
        }, { url -> openBrowser(url) }, { url -> openBrowser(url, miniApp = true) })
    }

    // CODE-01 slice 1: storage / media settings dialogs, extracted from
    // this class into ui/StorageSettingsDialogs (same lazy-holder pattern
    // as featureMenus above).
    private val storageSettingsDialogs by lazy {
        StorageSettingsDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }, REQ_STORAGE_PERM)
    }

    // Parity B8: download manager (active downloads, pause/cancel),
    // reached from Settings (same lazy-holder pattern as above).
    private val downloadManagerDialogs by lazy {
        DownloadManagerDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        })
    }

    // Parity B10 slice 2: on-device voice model download, reached
    // from Settings beside the speech server (same lazy-holder pattern).
    private val voiceModelSettings by lazy {
        VoiceModelSettings(this) { text, error -> showToast(text, error) }
    }

    // Parity B9: shared-media browser (photos/videos/files/links/
    // voice/audio per chat), reached from Attach & Actions beside
    // Search and Jump to Date. Selecting a row jumps the
    // conversation to that message.
    private val sharedMediaDialogs by lazy {
        SharedMediaDialogs(
            this,
            telegramManager,
            { text, error -> showToast(text, error) },
            { chatId, messageId -> jumpConversationToMessage(chatId, messageId) },
        )
    }

    // Parity B12 slice 2: Settings account list (switch / add up
    // to 3 accounts). On a switch the host leaves Settings for the
    // login/connecting screen — the auth collector does not
    // navigate away from Settings, and the new slot may need the
    // login flow (free slot) or go straight to Ready (occupied).
    private val accountSwitchDialogs by lazy {
        AccountSwitchDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }) {
            showLoginScreen(AuthState.Initial)
        }
    }

    // Parity A1: SD-card session backup / restore Settings entries
    // (same lazy-holder pattern as storageSettingsDialogs above).
    private val sessionBackupDialogs by lazy {
        SessionBackupDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }, REQ_STORAGE_PERM)
    }

    // CODE-01 slice 2: chat mute + blocked-users dialogs, extracted
    // into ui/ChatMuteBlockedUsersDialogs (same lazy-holder pattern).
    private val chatMuteBlockedUsersDialogs by lazy {
        ChatMuteBlockedUsersDialogs(this, telegramManager, { text, error ->
            showToast(
                text,
                error,
            )
        }, { commitActiveInputEngines() }, { currentScreen == Screen.SETTINGS })
    }

    // CODE-01 slice 3: passcode lock dialogs + unlock screen,
    // extracted into ui/PasscodeLockDialogs (same lazy-holder pattern).
    // The entry field and the unlock method stay here: the
    // NavigationInterceptorTest suite reaches both by reflection.
    private val passcodeLockDialogs by lazy {
        PasscodeLockDialogs(
            activity = this,
            notify = { text, error ->
                showToast(
                    text,
                    error,
                )
            },
            commitInputEngines = { commitActiveInputEngines() },
            host =
                object : PasscodeLockHost {
                    override fun navigateToPasscode(render: () -> Unit) {
                        navigateTo(Screen.PASSCODE_LOCK, render)
                    }

                    override fun setCurrentScreen(screen: Screen) {
                        currentScreen = screen
                    }

                    override fun showMainOrLogin() {
                        this@MainActivity.showMainOrLogin()
                    }

                    override fun onPasscodeReset() {
                        handlePasscodeReset()
                    }

                    override fun onUnlocked() {
                        handlePasscodeUnlocked()
                    }
                },
            mainContainer = mainContainer,
            softkeyManager = softkeyManager,
            getPasscodeEntry = { passcodeEntry },
            setPasscodeEntry = { passcodeEntry = it },
            passcodePinLength = PASSCODE_PIN_LENGTH,
        )
    }

    private val photoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handlePickerResult(result, "jpg", "Sending photo…") { id, path, caption ->
                telegramManager.sendPhoto(id, path, caption)
            }
        }

    private val videoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handlePickerResult(result, "mp4", "Sending video…") { id, path, caption ->
                telegramManager.sendVideo(id, path, 0, caption)
            }
        }

    private val documentPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handlePickerResult(result, "bin", "Sending file…") { id, path, caption ->
                telegramManager.sendDocument(id, path, caption)
            }
        }

    private val stickerPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handlePickerResult(result, "webp", "") { id, path, _ ->
                telegramManager.sendLocalSticker(id, path)
            }
        }

    // Story posting (parity A2 step 6): one picker for photo or
    // video stories; the kind is resolved from the returned URI's
    // MIME type, so no pending-kind state is needed. Unlike the
    // attach pickers this needs no active chat.
    private val storyPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleStoryPickerResult(result)
        }

    // C1 slice 2: group/channel photo picker. The target chat is
    // held here because the edit menu is not the active chat flow.
    private var pendingGroupPhotoChatId: Long = 0L

    private val groupPhotoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleGroupPhotoPickerResult(result)
        }

    // C12: own profile photo picker, same SAF route as the
    // group photo above; no target state needed, it is always
    // the signed-in account.
    private val profilePhotoPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            handleProfilePhotoPickerResult(result)
        }

    private val albumPickerLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            receivePhotoAlbum(result.resultCode, result.data)
        }

    /**
     * System picker intent (Joe-reported Dec 9 2026: attaching a photo
     * failed with "Permission Denial ... requires READ_EXTERNAL_STORAGE,
     * or grantUriPermission()" on a raw media:// URI). ACTION_GET_CONTENT
     * hands back a URI with only a temporary grant, and some pickers
     * (notably the stock gallery on Joe's Schok) return a bare MediaStore
     * URI with no grant at all — reading it then needs the storage
     * permission the app deliberately does not request. ACTION_OPEN_DOCUMENT
     * (Storage Access Framework, API 19+) returns a URI the app can keep
     * via [takePickerUriPermission], so the attach works with no storage
     * permission at all.
     */
    internal fun pickerIntent(
        type: String,
        allowMultiple: Boolean = false,
    ): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            this.type = type
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
        }

    /**
     * Take the persistable read grant for a URI returned by the system
     * picker. Returns true when the grant stuck; false when the URI
     * came from a picker that only gives a temporary grant (or none) —
     * the copy in the attach path still runs while that grant is live,
     * so a false here is not fatal, it just means no lasting access.
     * Never throws.
     */
    internal fun takePickerUriPermission(uri: Uri): Boolean {
        return try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    internal var currentScreen: Screen = Screen.CHAT_LIST
    internal var activeChat: ChatModel? = null

    // Read-mark watermark for the open conversation (Dec 9 OOM):
    // ids at or below it were already sent to ViewMessages, so the
    // collector does not rebuild/re-send the whole history's ids on
    // every emission. Reset when a different chat is marked.
    private var readMarkChatId: Long = 0L
    private var readMarkWatermark: Long = 0L
    internal var pendingTargetChatId: Long = 0L
    internal var pendingProxyItem: ProxyItem? = null

    // Share-menu entry (1.1.0 scope, bug (g)): a share held while the
    // user is not signed in, opened once Ready fires. In-memory only —
    // if the process dies before login the share is lost and the user
    // simply shares again (spec §2b).
    private var pendingShare: ShareIntentParser.ParsedShare? = null

    // t.me deep link (Joe-reported bug, Dec 2): a channel/user link
    // held while locked or signed out, opened once the user is in —
    // same pattern as pendingProxyItem / pendingShare.
    internal var pendingTelegramLink: String? = null

    private data class PendingPaidMediaRecovery(
        val quote: TelegramManager.PaidMediaQuote,
        val message: MessageModel,
        val sourceChat: ChatModel?,
        val botChatId: Long? = null,
    )

    private var pendingPaidMediaRecovery: PendingPaidMediaRecovery? = null

    private fun handleDeepLinkIntent(intent: Intent?) {
        val data = intent?.data ?: return
        val proxyItem = telegramManager.parseProxyUri(data) ?: return
        if (PasscodeManager.isLocked(this)) {
            pendingProxyItem = proxyItem
        } else {
            ProxySettingsDialog(
                context = this,
                telegramManager = telegramManager,
                initialProxyItem = proxyItem,
                onProxyChanged = {
                    if (currentScreen == Screen.LOGIN) {
                        updateLoginConnectionState(telegramManager.connectionState.value)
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
    private fun handleTelegramDeepLink(uri: Uri) {
        when (DeepLinkRouter.classify(uri.toString())) {
            DeepLinkDestination.Proxy -> telegramManager.handleDeepLinkProxy(uri)
            DeepLinkDestination.TelegramInternal -> {
                if (PasscodeManager.isLocked(this)) {
                    pendingTelegramLink = uri.toString()
                } else if (telegramManager.authState.value !is AuthState.Ready) {
                    pendingTelegramLink = uri.toString()
                    val dialog = AlertDialog.Builder(this)
                    dialog.setTitle("Telegram link")
                    dialog.setMessage("Sign in to TeleFlip first — the link will open after login.")
                    dialog.setPositiveButton("OK", null)
                    dialog.show()
                } else {
                    featureMenus.openTelegramLink(uri.toString())
                }
            }
            DeepLinkDestination.Other -> Unit
        }
    }

    // Opens a held Telegram deep link once the user is signed in and
    // past the lock screen. Called from the Ready observer and the
    // passcode-unlock path, next to maybeOpenPendingShare().
    private fun maybeOpenPendingTelegramLink() {
        val pending = pendingTelegramLink ?: return
        if (PasscodeManager.isLocked(this)) return
        if (telegramManager.authState.value !is AuthState.Ready) return
        pendingTelegramLink = null
        featureMenus.openTelegramLink(pending)
    }

    // Share-menu entry (1.1.0 scope, bug (g), spec §2b). Called from
    // onCreate (cold start via the share sheet) and onNewIntent (app
    // already running — singleTask delivers the new intent there).
    // Shares and deep links never overlap; the handlers stay separate
    // so a share can never be mistaken for a proxy link.
    @Suppress("DEPRECATION")
    private fun handleShareIntent(intent: Intent?) {
        if (!ShareIntentParser.isShareAction(intent?.action)) return
        intent ?: return
        val streamUris =
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        val parsed =
            ShareIntentParser.parse(
                ShareIntentParser.ShareIntentInput(
                    action = intent.action,
                    type = intent.type,
                    text = intent.getStringExtra(Intent.EXTRA_TEXT),
                    subject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
                    streamUri =
                        intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.toString(),
                    streamUris = streamUris?.map { it.toString() },
                    streamMimeTypes = streamUris?.map { contentResolver.getType(it) },
                ),
            )
        when (parsed) {
            is ShareIntentParser.ParsedShare.NothingToShare -> {
                val dialog = AlertDialog.Builder(this)
                dialog.setTitle("Share")
                dialog.setMessage(parsed.reason)
                dialog.setPositiveButton("OK", null)
                dialog.show()
            }
            else -> {
                pendingShare = parsed
                when {
                    PasscodeManager.isLocked(this) -> {
                        // Held in pendingShare; attemptPasscodeUnlock
                        // re-issues it once the user is in. No dialog
                        // over the lock screen.
                    }
                    telegramManager.authState.value is AuthState.Ready -> {
                        maybeOpenPendingShare()
                    }
                    else -> {
                        val dialog = AlertDialog.Builder(this)
                        dialog.setTitle("Share")
                        dialog.setMessage(
                            "Sign in to TeleFlip first — your shared item will be sent after login.",
                        )
                        dialog.setPositiveButton("OK", null)
                        dialog.show()
                    }
                }
            }
        }
    }

    // Opens a held share once the user is signed in and past the
    // lock screen. Called from handleShareIntent (already Ready),
    // the Ready observer (share arrived before login), and the
    // passcode-unlock path (share arrived while locked).
    private fun maybeOpenPendingShare() {
        val pending = pendingShare ?: return
        if (PasscodeManager.isLocked(this)) return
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
                    window?.decorView?.announceForAccessibility(getString(R.string.share_text_trimmed))
                }
            }
            is ShareIntentParser.ParsedShare.SingleFileShare -> {
                copyShareFiles(listOf(parsed.uri to parsed.mimeType)) { files ->
                    if (files == null) {
                        showToast(getString(R.string.share_cannot_read_file), true)
                        return@copyShareFiles
                    }
                    val file = files.single()
                    val preview =
                        "${shareFileLabel(parsed.uri, parsed.kind)} · ${ChatCacheSizeOptions.formatBytes(file.length())}"
                    openShareChatPicker(parsed, files, preview)
                }
            }
            is ShareIntentParser.ParsedShare.MultiFileShare -> {
                copyShareFiles(parsed.uris.map { it to parsed.mimeType }) { files ->
                    if (files == null) {
                        showToast(getString(R.string.share_cannot_read_file), true)
                        return@copyShareFiles
                    }
                    val totalBytes = files.sumOf { it.length() }
                    val countLabel = if (parsed.kind == ShareIntentParser.ShareFileKind.Image) "photos" else "files"
                    val preview =
                        "${files.size} $countLabel · ${ChatCacheSizeOptions.formatBytes(totalBytes)}"
                    openShareChatPicker(parsed, files, preview)
                }
            }
            is ShareIntentParser.ParsedShare.NothingToShare -> {
                val dialog = AlertDialog.Builder(this)
                dialog.setTitle("Share")
                dialog.setMessage(parsed.reason)
                dialog.setPositiveButton("OK", null)
                dialog.show()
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
        onCopied: (List<File>?) -> Unit,
    ) {
        lifecycleScope.launch {
            val files = mutableListOf<File>()
            try {
                withContext(Dispatchers.IO) {
                    uriAndMimeTypes.forEach { (uriString, mimeType) ->
                        val uri = Uri.parse(uriString)
                        val ext =
                            MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
                        val file =
                            File.createTempFile(
                                "share_",
                                ".$ext",
                                StorageManager.getCacheDirectory(this@MainActivity),
                            )
                        files.add(file)
                        val stream = contentResolver.openInputStream(uri) ?: error("Cannot read shared file")
                        stream.use { source ->
                            file.outputStream().use { target ->
                                source.copyTo(target)
                            }
                        }
                        require(file.length() > 0) { "Shared file is empty" }
                    }
                }
                onCopied(files)
            } catch (error: Exception) {
                files.forEach { it.delete() }
                if (error is kotlinx.coroutines.CancellationException) throw error
                Log.e("TeleFlip", "Failed to copy shared file: ${error.message}", error)
                onCopied(null)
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
                contentResolver.query(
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

    // Shows the factored chat picker for a share (spec §2d). The
    // preview line rides in the title — the picker has no header row —
    // and the open is announced. Cancelling deletes the cache copies;
    // choosing a chat sends (§2e).
    private fun openShareChatPicker(
        parsed: ShareIntentParser.ParsedShare,
        files: List<File>,
        preview: String,
    ) {
        val chats = telegramManager.chats.value
        if (chats.isEmpty()) {
            files.forEach { it.delete() }
            showToast(getString(R.string.share_no_chats), true)
            return
        }
        showChatPickerDialog(
            title = "${getString(R.string.share_picker_title)}\n$preview",
            chats = chats,
            onChatChosen = { chat -> sendSharedContent(parsed, files, chat) },
            onCancel = { files.forEach { it.delete() } },
        )
        window?.decorView?.announceForAccessibility(getString(R.string.share_choose_chat))
    }

    // Chat picker factored out of showForwardDialog (spec §2d): the
    // forward dialog calls it unchanged, the share flow calls it with
    // its own title and send action. D-pad moves, Center chooses,
    // RSK / Back cancels ([onCancel], when given).
    private fun showChatPickerDialog(
        title: String,
        chats: List<ChatModel>,
        onChatChosen: (ChatModel) -> Unit,
        onCancel: (() -> Unit)? = null,
        rowLabel: (ChatModel) -> String = { chat -> "${chat.title} (${chat.chatType})" },
    ) {
        val options =
            chats.take(20).mapIndexed { idx, chat ->
                MenuOption(idx + 1, rowLabel(chat)) {
                    onChatChosen(chat)
                }
            }
        OptionsMenuDialog(this, title, options, onCancel = onCancel).show()
    }

    // Send wiring (spec §2e): reuses the existing send paths, no new
    // TDLib calls. Text → sendMessage; single image → photo send,
    // anything else → document send; multiple images → album (caption
    // on the first item, a lone image goes as a photo); multiple
    // videos → one document send per file, caption on the first.
    // After the send is dispatched the chat opens so Joe sees the
    // message land.
    private fun sendSharedContent(
        parsed: ShareIntentParser.ParsedShare,
        files: List<File>,
        targetChat: ChatModel,
    ) {
        when (parsed) {
            is ShareIntentParser.ParsedShare.TextShare -> {
                telegramManager.sendMessage(targetChat.id, parsed.text)
                shareSendSucceeded(targetChat)
            }
            is ShareIntentParser.ParsedShare.SingleFileShare -> {
                val path = files.singleOrNull()?.absolutePath ?: return
                when (parsed.kind) {
                    ShareIntentParser.ShareFileKind.Image ->
                        telegramManager.sendPhoto(targetChat.id, path, parsed.caption)
                    else ->
                        telegramManager.sendDocument(targetChat.id, path, parsed.caption)
                }
                shareSendSucceeded(targetChat)
            }
            is ShareIntentParser.ParsedShare.MultiFileShare -> {
                when (parsed.kind) {
                    ShareIntentParser.ShareFileKind.Image -> sendSharedImages(parsed, files, targetChat)
                    else -> sendSharedDocuments(parsed, files, targetChat)
                }
            }
            is ShareIntentParser.ParsedShare.NothingToShare -> {
                // Nothing to send — the picker never opens for this.
            }
        }
    }

    // Multiple images: album (caption on the first item, a lone
    // image goes as a photo).
    private fun sendSharedImages(
        parsed: ShareIntentParser.ParsedShare.MultiFileShare,
        files: List<File>,
        targetChat: ChatModel,
    ) {
        val paths = files.map { it.absolutePath }
        if (paths.size == 1) {
            telegramManager.sendPhoto(targetChat.id, paths.single(), parsed.caption)
            shareSendSucceeded(targetChat)
        } else {
            telegramManager.features.sendAlbum(targetChat.id, paths, parsed.caption, 0L) { result ->
                files.forEach { it.delete() }
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    if (result.isSuccess) {
                        shareSendSucceeded(targetChat)
                    } else {
                        showToast(result.exceptionOrNull()?.message ?: "Album could not be sent", true)
                    }
                }
            }
        }
    }

    // Multiple videos / other files: one document send per file,
    // caption on the first.
    private fun sendSharedDocuments(
        parsed: ShareIntentParser.ParsedShare.MultiFileShare,
        files: List<File>,
        targetChat: ChatModel,
    ) {
        val paths = files.map { it.absolutePath }
        paths.forEachIndexed { index, path ->
            telegramManager.sendDocument(targetChat.id, path, if (index == 0) parsed.caption else "")
        }
        shareSendSucceeded(targetChat)
    }

    private fun shareSendSucceeded(targetChat: ChatModel) {
        showToast(getString(R.string.share_sent_to, targetChat.title))
        openConversation(targetChat)
    }

    private var pendingTargetMessageId: Long? = null
    private var callTimerJob: Job? = null
    private var callDurationSec: Int = 0
    private var pendingAlbumChatId: Long? = null
    private var pendingAlbumReplyId: Long = 0
    private var pendingAlbumCaption: String = ""
    private var pendingNavigationAction: (() -> Unit)? = null
    private var lastHandledCallId: Int? = null

    private fun navigateTo(
        targetScreen: Screen,
        action: () -> Unit,
    ) {
        if (currentScreen == Screen.IN_CALL && targetScreen != Screen.IN_CALL) {
            cleanupInCallAudio()
        }
        if (PasscodeManager.isLocked(this) && targetScreen != Screen.PASSCODE_LOCK) {
            pendingNavigationAction = action
            passcodeLockDialogs.renderPasscodeUnlockScreen()
            return
        }
        if (targetScreen != Screen.PASSCODE_LOCK) {
            pendingNavigationAction = null
        }
        action()
    }

    // Chat List State
    private var currentChatTypeFilter: ChatType? = null
    private var isArchivedTabSelected: Boolean = false
    private var isFoldersTabSelected: Boolean = false
    private var activeFolderFilter: String? = null
    private var chatListAdapter: ChatListAdapter? = null
    private var rvChats: RecyclerView? = null
    private var tabDebounceJob: kotlinx.coroutines.Job? = null
    private var focusedChatId: Long? = null

    // Conversation State
    private var messageAdapter: MessageAdapter? = null
    private var rvMessages: RecyclerView? = null
    private var etComposeInput: EditText? = null
    private var composeInputEngine: KeypadInputEngine? = null
    private var draftSyncJob: Job? = null
    private var conversationStatusJob: Job? = null
    private var tvConvSubtitle: TextView? = null
    private var dictationJob: Job? = null
    private var dictationConfig: McpConfig? = null
    private var dictationEngine: DictationEnginePolicy.Engine? = null
    private var pcmRecorder: PcmRecorder? = null
    private var deviceStt: DeviceStt? = null
    private var ttsJob: Job? = null
    private var ttsFile: File? = null
    private var ttsPlaying: Pair<Long, Long>? = null
    private var visionJob: Job? = null
    private var translateJob: Job? = null
    private var summarizeJob: Job? = null
    private var deviceTts: DeviceTts? = null
    private var deviceTtsReady: Boolean? = null
    private var activeReplyMessage: MessageModel? = null
    private var activeEditMessage: MessageModel? = null
    private var layoutReplyEditBar: View? = null
    private var focusedMessageId: Long? = null
    private var initialConversationScrollDone: Boolean = false
    private var lastAutoLoadedOldestMsgId: Long = 0L
    private var tvReplyEditPreview: TextView? = null
    private var layoutPinnedBanner: View? = null
    private var tvPinnedBannerText: TextView? = null
    private val activePinnedIndexMap: MutableMap<Long, Int> = mutableMapOf()
    private var layoutSlowModeBanner: View? = null
    private var tvSlowModeBannerText: TextView? = null
    private var slowModeTickerJob: Job? = null

    // Voice Recording State
    private var layoutVoiceRecording: LinearLayout? = null
    private var layoutCompose: LinearLayout? = null
    private var tvRecordTimer: TextView? = null

    // Login State
    private var etLoginInput: EditText? = null
    private var loginInputEngine: KeypadInputEngine? = null
    private var selectedLoginCountry: com.teleflip.app.ui.CountryEntry? = null
    private var loginCountryCatalog: List<com.teleflip.app.ui.CountryEntry> = emptyList()
    private var etRegisterFirstName: EditText? = null
    private var etRegisterLastName: EditText? = null
    private var registerFirstNameEngine: KeypadInputEngine? = null
    private var registerLastNameEngine: KeypadInputEngine? = null
    private var pendingRegisterFirstName: String = ""
    private var pendingRegisterLastName: String = ""
    private var qrGenerationJob: Job? = null

    // Settings State
    private val settingsInputEngines = mutableMapOf<Int, KeypadInputEngine>()

    // Self-update State (1.0.7): the daily worker's pending-update prompt
    // shows once per launch, never on every return to the chat list.
    private var pendingUpdatePromptShown = false

    // Bug-report auto-send (queue item 6, spec step 3): queued
    // reports flush silently at launch and when connectivity returns
    // — the launch mail offer is retired. The callback below fires
    // the flush on reconnect; unregistered in onDestroy.
    private var reportFlushConnectivityManager: ConnectivityManager? = null
    private var reportFlushNetworkCallback: ConnectivityManager.NetworkCallback? = null

    // Self-update download (1.0.7 bug (c)): one download at a time on
    // the one update file. `updateDownloadJob` is the in-flight
    // download, `updateDownloadCancelled` its per-attempt flag (a fresh
    // flag per attempt, so cancelling one attempt can never stop the
    // next), and `updateDownloadStarting` serialises the restart
    // queue — a second Download tap while a restart is already queued
    // is ignored instead of starting a second writer on the file.
    private var updateDownloadJob: Job? = null
    private var updateDownloadCancelled: AtomicBoolean? = null
    private var updateDownloadStarting = false

    // Passcode Lock State — the entry stays here (not in
    // ui/PasscodeLockDialogs): NavigationInterceptorTest reaches it
    // by reflection, and the keypad router below reads it directly.
    internal var passcodeEntry: String = ""

    companion object {
        private const val REQ_CALL_AUDIO_PERM = 1015
        private const val REQ_VIDEO_NOTE_PERM = 1016
        private const val REQ_AUDIO_PERM = 1001
        private const val REQ_LOC_PERM = 1002
        private const val REQ_PHONE_PERM = 1003
        private const val REQ_STORAGE_PERM = 1004
        private const val REQ_NOTIFICATION_PERM = 1005
        private const val BYTES_PER_MB = 1024 * 1024L
        private const val MUTE_1_HOUR_SEC = 3600
        private const val MUTE_8_HOURS_SEC = 28800
        private const val MUTE_2_DAYS_SEC = 172800
        private const val MUTE_FOREVER_SEC = Int.MAX_VALUE
        private const val PASSCODE_PIN_LENGTH = 4
        private const val PINNED_MESSAGE_LOAD_TIMEOUT_MS = 5000L

        /**
         * Intent extra the theme cycle button sets before recreate():
         * onCreate re-opens Settings after the restart so Joe stays
         * where he was instead of dropping to the chat list.
         */
        internal const val EXTRA_REOPEN_SETTINGS: String = "com.teleflip.app.extra.REOPEN_SETTINGS"

        internal val SETTINGS_CENTER_LABELS: Map<Int, String> =
            mapOf(
                R.id.layout_settings_profile_card to "Edit",
                R.id.sp_keypad_timeout to "Select",
                R.id.btn_toggle_bg_notifications to "Toggle",
                R.id.btn_sync_contacts to "Toggle",
                R.id.btn_edit_profile to "Edit",
                R.id.btn_profile_photo to "Edit",
                R.id.btn_change_phone to "Change",
                R.id.btn_accounts to "Open",
                R.id.btn_telegram_privacy to "Open",
                R.id.btn_two_step to "Open",
                R.id.btn_active_sessions to "Open",
                R.id.btn_blocked_users to "Open",
                R.id.btn_passcode_lock to "Open",
                R.id.btn_proxy_settings to "Open",
                R.id.btn_mcp_settings to "Open",
                R.id.btn_voice_model to "Open",
                R.id.btn_storage_location to "Select",
                R.id.btn_theme to "Switch",
                R.id.btn_font_size to "Switch",
                R.id.btn_keypad to "Open",
                R.id.btn_auto_download to "Select",
                R.id.btn_downloads to "Open",
                R.id.btn_keep_media to "Select",
                R.id.btn_chat_cache_size to "Select",
                R.id.btn_save_to_gallery to "Toggle",
                R.id.btn_clear_cache to "Clear",
                R.id.btn_backup_session to "Back Up",
                R.id.btn_restore_session to "Restore",
                R.id.btn_check_updates to "Check",
                R.id.btn_send_bug_reports to "Send",
                R.id.btn_save_config to "Save",
                R.id.btn_logout to "Log Out",
                R.id.btn_back_to_chats to "Back",
            )

        internal fun cleanAndFormatPhoneNumber(raw: String?): String? = PhoneNumberFormat.cleanAndFormat(raw)
    }

    override fun attachBaseContext(newBase: Context) {
        // Font-size setting (parity B6): scale every sp in the app
        // by wrapping the base context before inflation.
        super.attachBaseContext(FontSizeApplier.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Stored theme BEFORE super.onCreate(), or the window keeps
        // the manifest theme (1.1.0 scope, Joe-reported 1.0.7 bug (f)).
        ThemeApplier.applyTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        EdgeToEdge.apply(this)

        // Crash-report port (P-01): the handler already installed
        // in TeleFlipApp.onCreate; this second init re-attaches
        // the log file / queue and does not re-wrap the handler.
        initCrashReporter()
        registerReportFlushNetworkCallback()

        val phonePerms = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_PHONE_STATE)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            phonePerms.add(Manifest.permission.READ_CONTACTS)
        }
        if (phonePerms.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, phonePerms.toTypedArray(), REQ_PHONE_PERM)
        }
        // MAN-01: POST_NOTIFICATIONS is a runtime permission from API 33;
        // without asking, message alerts stay silently off on newer phones.
        // Below API 33 it is auto-granted, so the gate skips the request.
        if (NotificationPermission.shouldRequest(
                Build.VERSION.SDK_INT,
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            )
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION_PERM)
        }

        mainContainer = findViewById(R.id.main_container)

        val softkeyBar = findViewById<View>(R.id.softkey_bar)
        val tvLsk = findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = findViewById<TextView>(R.id.tv_softkey_center)
        val tvRsk = findViewById<TextView>(R.id.tv_softkey_right)
        softkeyManager = SoftkeyManager(softkeyBar, tvLsk, tvCenter, tvRsk)

        onBackPressedDispatcher.addCallback(
            this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (voiceRecorder.isRecording()) {
                        activeChat?.let { cancelVoiceRecordingUI(it) }
                        return
                    }
                    if (currentScreen == Screen.CONVERSATION && (activeReplyMessage != null || activeEditMessage != null)) {
                        clearReplyOrEditMode()
                        return
                    }
                    when (currentScreen) {
                        Screen.PASSCODE_LOCK -> finish()
                        Screen.CONVERSATION -> {
                            val chat = activeChat
                            if (returnFromPaidMediaTopUpIfActive(chat)) {
                                return
                            }
                            // Back from a forum topic returns to the
                            // topic list (slice 4); the chat list goes
                            // underneath first so dismissing the list
                            // cannot trap Back in the conversation.
                            if (chat != null &&
                                ForumTopicRecallPolicy.backTarget(chat.isForum) ==
                                ForumTopicRecallPolicy.BackTarget.TOPIC_LIST
                            ) {
                                showChatListScreen()
                                showForumTopicsMenu(chat)
                            } else {
                                showChatListScreen()
                            }
                        }
                        Screen.PROFILE -> {
                            if (activeChat != null) {
                                openConversation(activeChat!!)
                            } else {
                                showChatListScreen()
                            }
                        }
                        Screen.IN_CALL -> {
                            minimizeCall()
                        }
                        Screen.SETTINGS -> {
                            if (telegramManager.authState.value is AuthState.Ready) {
                                showChatListScreen()
                            } else {
                                showLoginScreen(telegramManager.authState.value)
                            }
                        }
                        Screen.LOGIN, Screen.CHAT_LIST -> finish()
                    }
                }
            },
        )

        telegramManager = TelegramManager.getInstance(this)
        voiceRecorder = VoiceRecorder(this)
        voicePlayer = VoicePlayer(this)
        locationHelper = LocationHelper(this)

        NotificationHelper.ensureChannels(this)
        if (telegramManager.backgroundPushEnabled) {
            TeleFlipNotificationService.startOrStop(this, true)
        }

        observeTelegramState()

        telegramManager.start()

        handleDeepLinkIntent(intent)
        handleShareIntent(intent)

        pendingTargetChatId = intent?.getLongExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, 0L) ?: 0L

        intent?.data?.let { uri -> handleTelegramDeepLink(uri) }

        val hadPendingChatTarget = pendingTargetChatId != 0L
        if (PasscodeManager.isLocked(this)) {
            passcodeLockDialogs.showPasscodeUnlockScreen()
        } else if (pendingTargetChatId != 0L) {
            val targetId = pendingTargetChatId
            pendingTargetChatId = 0L
            val targetChat =
                telegramManager.chats.value.find { it.id == targetId }
                    ?: ChatModel(
                        id = targetId,
                        title = "Chat #$targetId",
                        lastMessage = "",
                        time = "",
                        unreadCount = 0,
                        chatType = ChatType.DIRECT,
                        avatarLetters = "TG",
                    )
            openConversation(targetChat)
        }

        // Theme change (1.1.0 scope, bug (f)): recreate() drops the
        // activity back to its default screen, so re-open Settings
        // when the cycle button asked for it — unless a notification
        // deep-link target was pending, which wins and opens its chat.
        // When locked, showSettingsScreen() defers via
        // pendingNavigationAction and Settings returns after unlock.
        if (intent?.getBooleanExtra(EXTRA_REOPEN_SETTINGS, false) == true) {
            intent.removeExtra(EXTRA_REOPEN_SETTINGS)
            if (!hadPendingChatTarget) {
                showSettingsScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
        handleShareIntent(intent)
        intent?.data?.let { uri -> handleTelegramDeepLink(uri) }
        val targetOpenChatId = intent?.getLongExtra(NotificationHelper.EXTRA_OPEN_CHAT_ID, 0L) ?: 0L
        if (targetOpenChatId != 0L) {
            pendingTargetChatId = targetOpenChatId
            if (!PasscodeManager.isLocked(this) && telegramManager.authState.value is AuthState.Ready) {
                val targetChat =
                    telegramManager.chats.value.find { it.id == targetOpenChatId }
                        ?: ChatModel(
                            id = targetOpenChatId,
                            title = "Chat #$targetOpenChatId",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.DIRECT,
                            avatarLetters = "TG",
                        )
                pendingTargetChatId = 0L
                openConversation(targetChat)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        PasscodeManager.onAppForegrounded(this)
        if (PasscodeManager.isLocked(this) && currentScreen != Screen.PASSCODE_LOCK) {
            val targetScreen = currentScreen
            val restorationAction: () -> Unit =
                when (targetScreen) {
                    Screen.CONVERSATION -> {
                        activeChat?.let { chat -> { renderConversation(chat, pendingTargetMessageId) } }
                            ?: { renderChatListScreen() }
                    }
                    Screen.PROFILE -> {
                        activeChat?.let { chat -> { renderProfileScreen(chat) } }
                            ?: { renderChatListScreen() }
                    }
                    Screen.SETTINGS -> {
                        { renderSettingsScreen() }
                    }
                    Screen.LOGIN -> {
                        { renderLoginScreen(telegramManager.authState.value) }
                    }
                    else -> {
                        { renderChatListScreen() }
                    }
                }
            navigateTo(targetScreen, restorationAction)
        }
        reopenActiveChatIfReturning()
    }

    /**
     * Returning to the foreground with a conversation open: the chat was
     * closed in onStop, so re-open it. (When locked, the
     * passcode-restoration path above re-renders the conversation, which
     * re-opens it.)
     */
    private fun reopenActiveChatIfReturning() {
        if (PasscodeManager.isLocked(this) || currentScreen != Screen.CONVERSATION) return
        activeChat?.let { telegramManager.openChat(it.id) }
    }

    override fun onResume() {
        super.onResume()
        // Messages that arrived while backgrounded produce no fresh
        // collector emission on return, so re-mark what is now visibly
        // open. markVisibleConversationRead re-checks the gate: nothing
        // is marked unless the conversation is current and resumed.
        markVisibleConversationRead()
        // B3 step 2: a share started before an app restart still
        // needs its refresh loop once we are back in the foreground.
        if (telegramManager.activeLiveShares.value.isNotEmpty()) {
            ensureLiveLocationRefreshLoop()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        if (currentScreen == Screen.CHAT_LIST && !isTabViewFocused()) {
            val rv = rvChats ?: return
            val hasItemFocus = currentFocus?.let { rv.findContainingViewHolder(it) } != null
            if (!hasItemFocus) {
                val count = chatListAdapter?.itemCount ?: 0
                if (count > 0) {
                    val targetPos =
                        focusedChatId?.let { id ->
                            chatListAdapter?.getPositionForChatId(id)?.takeIf { it in 0 until count }
                        } ?: 0
                    focusChatAt(targetPos)
                }
            }
        } else if (currentScreen == Screen.CONVERSATION) {
            val rv = rvMessages
            val hasMsgFocus = currentFocus?.let { rv?.findContainingViewHolder(it) } != null
            if (!hasMsgFocus && etComposeInput?.hasFocus() != true) {
                val msgId = focusedMessageId
                val pos = msgId?.let { messageAdapter?.getPositionForMessageId(it) } ?: -1
                if (pos >= 0) {
                    focusMessageAt(pos)
                } else {
                    etComposeInput?.requestFocus()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        cancelActiveVoiceOperations()
        PasscodeManager.onAppBackgrounded()
        // The conversation is no longer on screen: close the TDLib chat
        // so its open state — and the read marking that rides on it —
        // does not linger while the app is backgrounded (Joe-reported
        // 1.0.7 bug (d): phantom read receipts). Re-opened in onStart
        // when the user returns to the conversation.
        activeChat?.let { telegramManager.closeChat(it.id) }
    }

    override fun onDestroy() {
        super.onDestroy()
        liveLocationRefreshJob?.cancel()
        liveLocationRefreshJob = null
        unregisterReportFlushNetworkCallback()
        visionJob?.cancel()
        visionJob = null
        translateJob?.cancel()
        translateJob = null
        summarizeJob?.cancel()
        summarizeJob = null
        cancelActiveVoiceOperations()
        voiceRecorder.cancelRecording()
        pcmRecorder?.cancelRecording()
        voicePlayer.stop()
        deviceTts?.shutdown()
        deviceStt?.shutdown()
        deviceStt = null
        cleanupInCallAudio()
        if (isFinishing && !telegramManager.backgroundPushEnabled && !telegramManager.hasOngoingCall) {
            // Crash-report port (P-06, spec §5.4): this is a clean
            // exit — the activity is finishing and nothing (no
            // background service, no ongoing call) keeps the
            // process alive — so the clean-shutdown marker comes
            // off and the next launch files no "previous run ended
            // uncleanly" report. When the service keeps running,
            // the run is NOT over: the marker stays, so a later
            // native crash in the background service is still
            // caught. (The spec's shorthand "when isFinishing"
            // would blind exactly that case on Joe's phone, where
            // the service runs TelegramManager.) The service's own
            // onDestroy owns no shutdown: it also fires on a
            // mid-session push toggle, where the app is still
            // alive and the marker must stay — so it removes
            // nothing.
            // 1.1.4: the removal itself is guarded — a reporter
            // failure during teardown must never crash the exit.
            try {
                CleanShutdownMarker.remove(filesDir)
            } catch (ignored: Throwable) {
                // Diagnostics only; teardown continues regardless.
            }
        }
        if (!telegramManager.backgroundPushEnabled && !telegramManager.hasOngoingCall) {
            telegramManager.stop()
        }
    }

    private fun observeTelegramState() {
        lifecycleScope.launch {
            telegramManager.authState.collectLatest { state ->
                when (state) {
                    is AuthState.Initial, is AuthState.WaitParameters -> {}
                    is AuthState.WaitPhoneNumber -> {
                        if (currentScreen != Screen.SETTINGS) {
                            showLoginScreen(state)
                            // Parity A1 step 5: fresh install / no
                            // session — offer a found session backup
                            // once per process before sign-in.
                            sessionBackupDialogs.maybeOfferFirstRunRestore()
                        }
                    }
                    is AuthState.WaitOtherDeviceConfirmation,
                    is AuthState.WaitCode,
                    is AuthState.WaitPassword,
                    is AuthState.WaitPasswordRecoveryCode,
                    is AuthState.WaitRegistration,
                    is AuthState.Error,
                    -> {
                        if (currentScreen != Screen.SETTINGS) {
                            showLoginScreen(state)
                        }
                    }
                    is AuthState.Ready -> {
                        pendingRegisterFirstName = ""
                        pendingRegisterLastName = ""
                        if (PasscodeManager.isLocked(this@MainActivity)) {
                            // Locked behind passcode screen
                        } else if (currentScreen == Screen.LOGIN || mainContainer.childCount == 0) {
                            if (pendingTargetChatId != 0L) {
                                val targetId = pendingTargetChatId
                                pendingTargetChatId = 0L
                                val targetChat =
                                    telegramManager.chats.value.find { it.id == targetId }
                                        ?: ChatModel(
                                            id = targetId,
                                            title = "Chat #$targetId",
                                            lastMessage = "",
                                            time = "",
                                            unreadCount = 0,
                                            chatType = ChatType.DIRECT,
                                            avatarLetters = "TG",
                                        )
                                openConversation(targetChat)
                            } else {
                                showChatListScreen()
                            }
                            maybeShowPendingUpdatePrompt()
                        }
                        maybeOpenPendingShare()
                        maybeOpenPendingTelegramLink()
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.operationError.collectLatest { error ->
                if (error != null) {
                    showToast(error, isError = true)
                    telegramManager.clearOperationError()
                }
            }
        }
        lifecycleScope.launch {
            telegramManager.connectionState.collectLatest { status ->
                val tvConnectionStatus = findViewById<TextView>(R.id.tv_connection_status)
                tvConnectionStatus?.text = status
                tvConnectionStatus?.announceForAccessibility("Connection status: $status")
                if (currentScreen == Screen.LOGIN) {
                    updateLoginConnectionState(status)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.isAuthQueryInProgressFlow.collectLatest { inProgress ->
                if (currentScreen == Screen.LOGIN) {
                    updateLoginProgressState(inProgress)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.failoverStatus.collectLatest { failoverMsg ->
                if (!failoverMsg.isNullOrBlank() && currentScreen == Screen.LOGIN) {
                    val tvStatus = findViewById<TextView>(R.id.tv_login_status)
                    tvStatus?.text = failoverMsg
                    if (failoverMsg.startsWith("🟢")) {
                        tvStatus?.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.focus_highlight_gold))
                    } else if (failoverMsg.startsWith("🔴") || failoverMsg.startsWith("⚠️")) {
                        tvStatus?.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_error))
                    }
                    tvStatus?.announceForAccessibility(failoverMsg)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.chatFolders.collectLatest { folders ->
                if (currentScreen == Screen.CHAT_LIST) {
                    val view = mainContainer.getChildAt(0)
                    if (view != null) {
                        renderChatFolderTabs(view, folders)
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.slowModeStates.collectLatest {
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    startSlowModeTicker(activeChat!!.id)
                }
            }
        }

        lifecycleScope.launch {
            // B5: repaint the open conversation when its wallpaper
            // changes (picked here, or set on another client).
            telegramManager.chatWallpapers.collectLatest {
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    applyChatWallpaper(activeChat!!.id)
                }
            }
        }

        lifecycleScope.launch {
            // D2: repaint when the open chat's emoji theme changes
            // (picked here, or set on another client).
            telegramManager.chatThemes.collectLatest {
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    applyChatWallpaper(activeChat!!.id)
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.chats.collectLatest { chats ->
                if (currentScreen == Screen.CONVERSATION && activeChat != null) {
                    val updatedActive = chats.find { it.id == activeChat?.id }
                    if (updatedActive != null) {
                        activeChat = updatedActive
                        findViewById<TextView>(R.id.tv_conv_star_badge)?.visibility = if (updatedActive.isPremium) View.VISIBLE else View.GONE
                    }
                }
                if (currentScreen == Screen.CHAT_LIST) {
                    val filtered = filterChatsForCurrentTab(chats)
                    val wasEmpty = (chatListAdapter?.itemCount ?: 0) == 0
                    val rv = rvChats
                    val currentFocusedVh = currentFocus?.let { rv?.findContainingViewHolder(it) }
                    val isListFocused = wasEmpty || currentFocusedVh != null || !isTabViewFocused()
                    val anchorChatId = focusedChatId
                    val anchorTop = currentFocusedVh?.itemView?.top
                    // If the user is sitting at the top of the list, stay at the top so
                    // chats bumped by new messages are immediately visible.
                    val wasAtTop =
                        wasEmpty ||
                            currentFocusedVh?.bindingAdapterPosition == 0 ||
                            (anchorChatId != null && chatListAdapter?.getPositionForChatId(anchorChatId) == 0)
                    chatListAdapter?.submitList(filtered) {
                        if (currentScreen == Screen.CHAT_LIST && filtered.isNotEmpty() && isListFocused && !isTabViewFocused()) {
                            val targetPos =
                                if (wasAtTop) {
                                    0
                                } else {
                                    anchorChatId?.let { id ->
                                        chatListAdapter?.getPositionForChatId(id)?.takeIf { it >= 0 }
                                    } ?: 0
                                }
                            val lm = rv?.layoutManager as? LinearLayoutManager
                            if (wasAtTop) {
                                lm?.scrollToPositionWithOffset(0, 0)
                                focusedChatId = filtered.firstOrNull()?.id
                            } else if (anchorTop != null && targetPos > 0) {
                                lm?.scrollToPositionWithOffset(targetPos, anchorTop)
                            }
                            rv?.post {
                                if (currentScreen == Screen.CHAT_LIST && !isTabViewFocused()) {
                                    rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.let { itemView ->
                                        if (!itemView.hasFocus()) {
                                            itemView.requestFocus()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val emptyView = findViewById<View>(R.id.layout_empty_state)
                    val progressView = findViewById<View>(R.id.progress_chats)

                    if (filtered.isNotEmpty()) {
                        tabDebounceJob?.cancel()
                        progressView?.visibility = View.GONE
                        emptyView?.visibility = View.GONE
                        if (wasEmpty && !isTabViewFocused()) {
                            rvChats?.post {
                                val targetPos =
                                    focusedChatId?.let { id ->
                                        chatListAdapter?.getPositionForChatId(id)?.takeIf { it >= 0 }
                                    } ?: 0
                                rvChats?.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                            }
                        }
                    } else {
                        if (tabDebounceJob?.isActive != true) {
                            if (chats.isEmpty() && telegramManager.connectionState.value != "Offline") {
                                progressView?.visibility = View.VISIBLE
                                emptyView?.visibility = View.GONE
                            } else {
                                progressView?.visibility = View.GONE
                                emptyView?.visibility = View.VISIBLE
                            }
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.messages.collectLatest { map ->
                activeChat?.let { chat ->
                    if (currentScreen == Screen.CONVERSATION) {
                        val rawList = map[chat.id] ?: emptyList()
                        val list =
                            if (chat.isForum && chat.activeTopicId != 0L) {
                                rawList.filter { ForumTopicNavPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
                            } else {
                                rawList
                            }
                        val rv = rvMessages
                        val lm = rv?.layoutManager as? LinearLayoutManager
                        val previousCount = messageAdapter?.itemCount ?: 0
                        val previousLastId = if (previousCount > 0) messageAdapter?.getItemAt(previousCount - 1)?.id else null
                        val currentFocusedVh = currentFocus?.let { rv?.findContainingViewHolder(it) }
                        val isBrowsingMessages = currentFocusedVh != null || (etComposeInput?.hasFocus() != true && focusedMessageId != null)
                        val anchorMsgId =
                            focusedMessageId ?: currentFocusedVh?.adapterPosition?.takeIf { it != RecyclerView.NO_POSITION }?.let {
                                messageAdapter?.getItemAt(it)?.id
                            }
                        val anchorOldPos = anchorMsgId?.let { messageAdapter?.getPositionForMessageId(it) } ?: -1
                        val anchorTopOffset = currentFocusedVh?.itemView?.top

                        messageAdapter?.submitList(list) {
                            if (currentScreen != Screen.CONVERSATION || activeChat?.id != chat.id) return@submitList
                            val liveFocusedVh = currentFocus?.let { rv?.findContainingViewHolder(it) }
                            val liveBrowsing =
                                isBrowsingMessages ||
                                    liveFocusedVh != null ||
                                    (etComposeInput?.hasFocus() != true && focusedMessageId != null)
                            val liveAnchorId = focusedMessageId ?: anchorMsgId
                            val targetId = pendingTargetMessageId
                            if (targetId != null) {
                                val pos = messageAdapter?.getPositionForMessageId(targetId) ?: -1
                                if (pos != -1) {
                                    rv?.scrollToPosition(pos)
                                    rv?.post {
                                        rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                                    }
                                    pendingTargetMessageId = null
                                    initialConversationScrollDone = true
                                } else if (!initialConversationScrollDone && list.isNotEmpty()) {
                                    rv?.scrollToPosition(list.size - 1)
                                    initialConversationScrollDone = true
                                }
                            } else if (liveBrowsing && liveAnchorId != null) {
                                val newPos = messageAdapter?.getPositionForMessageId(liveAnchorId) ?: -1
                                if (newPos != -1) {
                                    val targetTop = liveFocusedVh?.itemView?.top ?: anchorTopOffset
                                    if (targetTop != null && newPos != anchorOldPos) {
                                        lm?.scrollToPositionWithOffset(newPos, targetTop)
                                    }
                                    rv?.post {
                                        val vh = rv.findViewHolderForAdapterPosition(newPos)
                                        if (vh != null && !vh.itemView.hasFocus() && etComposeInput?.hasFocus() != true) {
                                            vh.itemView.requestFocus()
                                        }
                                    }
                                }
                            } else if (!initialConversationScrollDone && list.isNotEmpty()) {
                                rv?.scrollToPosition(list.size - 1)
                                initialConversationScrollDone = true
                            } else if (!liveBrowsing && list.size > previousCount && list.isNotEmpty()) {
                                val newLastId = list.last().id
                                val lastVisible = lm?.findLastVisibleItemPosition() ?: -1
                                if (previousCount <= 1 || (newLastId != previousLastId && lastVisible >= previousCount - 3)) {
                                    rv?.scrollToPosition(list.size - 1)
                                }
                            }
                        }
                        updatePinnedMessageBanner(chat, list)
                        markVisibleConversationRead()
                        if (list.size in 1..9) {
                            val oldestId = list.first().id
                            if (oldestId != 0L && oldestId != lastAutoLoadedOldestMsgId) {
                                lastAutoLoadedOldestMsgId = oldestId
                                telegramManager.loadMessages(chat.id, fromMessageId = oldestId)
                            }
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.downloadProgress.collect { progressMap ->
                val adapter = messageAdapter ?: return@collect
                val old = adapter.progressByFileId
                adapter.progressByFileId = progressMap
                if (currentScreen != Screen.CONVERSATION) return@collect
                // A file id can appear in several messages (forwarded copies) —
                // poke every matching row, and only rows whose entry changed.
                val changedIds = (old.keys + progressMap.keys).filter { old[it] != progressMap[it] }
                val list = adapter.currentList
                for (fileId in changedIds) {
                    list.forEachIndexed { index, message ->
                        if (message.mediaFileId == fileId) {
                            adapter.notifyItemChanged(index, MessageAdapter.PAYLOAD_DOWNLOAD_PROGRESS)
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            telegramManager.activeCall.collectLatest { call ->
                if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
                    if (currentScreen == Screen.IN_CALL) {
                        updateInCallUI(call)
                    } else if (lastHandledCallId != call.callId) {
                        lastHandledCallId = call.callId
                        showInCallScreen(call)
                    } else {
                        updateActiveCallOverlay()
                    }
                } else {
                    lastHandledCallId = null
                    cleanupInCallAudio()
                    updateActiveCallOverlay()
                    if (currentScreen == Screen.IN_CALL) {
                        if (activeChat != null) {
                            openConversation(activeChat!!)
                        } else {
                            showChatListScreen()
                        }
                    } else {
                        restoreCurrentScreenSoftkeys()
                    }
                }
            }
        }
    }

    private fun commitActiveInputEngines() {
        composeInputEngine?.commitCurrentChar()
        loginInputEngine?.commitCurrentChar()
        registerFirstNameEngine?.commitCurrentChar()
        registerLastNameEngine?.commitCurrentChar()
        settingsInputEngines.values.forEach { it.commitCurrentChar() }
    }

    // =========================================================================
    // SCREEN 1: CHAT LIST
    // =========================================================================
    private fun showChatListScreen() {
        navigateTo(Screen.CHAT_LIST) {
            renderChatListScreen()
        }
    }

    private fun renderChatListScreen() {
        commitActiveInputEngines()
        draftSyncJob?.cancel()
        draftSyncJob = null
        conversationStatusJob?.cancel()
        conversationStatusJob = null
        tvConvSubtitle = null
        if (currentScreen == Screen.CONVERSATION && activeEditMessage == null) {
            activeChat?.let { chat ->
                val currentDraft = etComposeInput?.text?.toString()?.trim().orEmpty()
                telegramManager.saveChatDraft(chat.id, currentDraft)
            }
        }
        activeReplyMessage = null
        activeEditMessage = null
        currentScreen = Screen.CHAT_LIST
        activeChat?.let { telegramManager.closeChat(it.id) }
        activeChat = null
        voicePlayer.stop()
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_chat_list, mainContainer, true)
        findViewById<TextView>(R.id.tv_connection_status)?.text = telegramManager.connectionState.value

        rvChats = view.findViewById(R.id.rv_chats)
        rvChats?.layoutManager = LinearLayoutManager(this)
        rvChats?.itemAnimator = null
        chatListAdapter =
            ChatListAdapter(
                onChatFocused = { chat ->
                    focusedChatId = chat.id
                },
                onChatSelected = { chat ->
                    focusedChatId = chat.id
                    openConversation(chat)
                },
                onChatAction = { actionId, chat ->
                    handleChatAccessibilityAction(actionId, chat)
                },
            )
        rvChats?.adapter = chatListAdapter

        // Lazy loading / pagination on scroll
        rvChats?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    if (dy > 0) {
                        val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                        val visibleItemCount = lm.childCount
                        val totalItemCount = lm.itemCount
                        val firstVisibleItem = lm.findFirstVisibleItemPosition()
                        if ((visibleItemCount + firstVisibleItem) >= totalItemCount - 2 && totalItemCount >= 10) {
                            telegramManager.loadMoreChats()
                        }
                    }
                }
            },
        )

        setupTabs(view)
        renderChatFolderTabs(view, telegramManager.chatFolders.value)

        softkeyManager.update(
            left = "Options",
            center = "Open",
            right = "Exit",
            onLeft = { showChatListOptionsMenu() },
            onCenter = {
                val focusedView = currentFocus
                val rv = rvChats
                if (focusedView != null && rv != null) {
                    val itemView = rv.findContainingItemView(focusedView)
                    if (itemView != null) {
                        val pos = rv.getChildAdapterPosition(itemView)
                        if (pos != RecyclerView.NO_POSITION) {
                            val item = chatListAdapter?.getItemAt(pos)
                            if (item != null) openConversation(item)
                        }
                    } else if ((chatListAdapter?.itemCount ?: 0) > 0) {
                        val item = chatListAdapter?.getItemAt(0)
                        if (item != null) openConversation(item)
                    }
                }
            },
            onRight = { finish() },
        )

        applyChatFilterAndDebounce(
            currentChatTypeFilter,
            archivedMode = isArchivedTabSelected,
            foldersMode = isFoldersTabSelected,
        )

        rvChats?.post {
            val count = chatListAdapter?.itemCount ?: 0
            if (count > 0) {
                val targetPos =
                    focusedChatId?.let { id ->
                        chatListAdapter?.getPositionForChatId(id)?.takeIf { it in 0 until count }
                    } ?: 0
                focusChatAt(targetPos)
            } else {
                view.findViewById<View>(R.id.tab_all)?.requestFocus()
            }
        }
        updateActiveCallOverlay()
    }

    private fun isTabViewFocused(): Boolean {
        val focusId = currentFocus?.id ?: return false
        if (focusId == R.id.tab_all || focusId == R.id.tab_direct ||
            focusId == R.id.tab_groups || focusId == R.id.tab_channels ||
            focusId == R.id.tab_bots || focusId == R.id.tab_folders ||
            focusId == R.id.tab_archived
        ) {
            return true
        }

        return currentFocus?.tag == "dynamic_folder_tab"
    }

    private fun filterChatsForCurrentTab(allChats: List<ChatModel>): List<ChatModel> {
        return when {
            isArchivedTabSelected -> allChats.filter { it.isArchived }
            isFoldersTabSelected -> {
                val targetFolder = activeFolderFilter
                if (!targetFolder.isNullOrBlank()) {
                    val folderModel = telegramManager.chatFolders.value.find { it.title.equals(targetFolder, ignoreCase = true) }
                    if (folderModel != null && folderModel.includedChatIds.isNotEmpty()) {
                        allChats.filter {
                            !it.isArchived &&
                                (folderModel.includedChatIds.contains(it.id) || it.folderName.equals(targetFolder, ignoreCase = true))
                        }
                    } else {
                        allChats.filter { !it.isArchived && it.folderName.equals(targetFolder, ignoreCase = true) }
                    }
                } else {
                    allChats.filter { !it.isArchived && it.folderName.isNotBlank() }
                }
            }
            currentChatTypeFilter != null -> allChats.filter { !it.isArchived && it.chatType == currentChatTypeFilter }
            else -> allChats.filter { !it.isArchived }
        }
    }

    private fun applyChatFilterAndDebounce(
        filter: ChatType?,
        archivedMode: Boolean = false,
        foldersMode: Boolean = false,
    ) {
        tabDebounceJob?.cancel()
        currentChatTypeFilter = filter
        isArchivedTabSelected = archivedMode
        isFoldersTabSelected = foldersMode

        val tabAll = findViewById<TextView>(R.id.tab_all)
        val tabDirect = findViewById<TextView>(R.id.tab_direct)
        val tabGroups = findViewById<TextView>(R.id.tab_groups)
        val tabChannels = findViewById<TextView>(R.id.tab_channels)
        val tabBots = findViewById<TextView>(R.id.tab_bots)
        val tabFolders = findViewById<TextView>(R.id.tab_folders)
        val tabArchived = findViewById<TextView>(R.id.tab_archived)

        tabAll?.isSelected = (filter == null && !archivedMode && !foldersMode)
        tabDirect?.isSelected = (filter == ChatType.DIRECT && !archivedMode && !foldersMode)
        tabGroups?.isSelected = (filter == ChatType.GROUP && !archivedMode && !foldersMode)
        tabChannels?.isSelected = (filter == ChatType.CHANNEL && !archivedMode && !foldersMode)
        tabBots?.isSelected = (filter == ChatType.BOT && !archivedMode && !foldersMode)
        tabFolders?.isSelected = (foldersMode && activeFolderFilter.isNullOrBlank())
        tabArchived?.isSelected = archivedMode

        val layoutTabs = findViewById<LinearLayout>(R.id.layout_tabs)
        if (layoutTabs != null) {
            for (i in 0 until layoutTabs.childCount) {
                val child = layoutTabs.getChildAt(i)
                if (child.tag == "dynamic_folder_tab" && child is TextView) {
                    val folderTitle = child.text.toString().removePrefix("📁 ").trim()
                    child.isSelected = (foldersMode && activeFolderFilter.equals(folderTitle, ignoreCase = true))
                }
            }
        }

        tabFolders?.text = if (!activeFolderFilter.isNullOrBlank()) "📁 $activeFolderFilter" else "📁 Folders"

        val activeTabView: View? =
            when {
                archivedMode -> tabArchived
                foldersMode && !activeFolderFilter.isNullOrBlank() ->
                    layoutTabs?.let { layout ->
                        (0 until layout.childCount)
                            .map { layout.getChildAt(it) }
                            .firstOrNull { it.isSelected }
                    } ?: tabFolders
                foldersMode -> tabFolders
                filter == ChatType.BOT -> tabBots
                filter == ChatType.CHANNEL -> tabChannels
                filter == ChatType.GROUP -> tabGroups
                filter == ChatType.DIRECT -> tabDirect
                else -> tabAll
            }
        val scrollTabs = findViewById<android.widget.HorizontalScrollView>(R.id.scroll_tabs)
        if (scrollTabs != null && activeTabView != null) {
            scrollTabs.post {
                val targetScrollX = (activeTabView.left + activeTabView.right - scrollTabs.width) / 2
                scrollTabs.smoothScrollTo(targetScrollX.coerceAtLeast(0), 0)
            }
        }

        val allChats = telegramManager.chats.value
        val filtered = filterChatsForCurrentTab(allChats)
        chatListAdapter?.submitList(filtered)

        val emptyView = findViewById<View>(R.id.layout_empty_state)
        val progressView = findViewById<View>(R.id.progress_chats)

        if (filtered.isNotEmpty()) {
            progressView?.visibility = View.GONE
            emptyView?.visibility = View.GONE
        } else {
            progressView?.visibility = View.VISIBLE
            emptyView?.visibility = View.GONE

            tabDebounceJob =
                lifecycleScope.launch {
                    kotlinx.coroutines.delay(200)
                    val reCheckedChats = telegramManager.chats.value
                    val reCheckedFiltered = filterChatsForCurrentTab(reCheckedChats)
                    if (reCheckedFiltered.isEmpty()) {
                        findViewById<View>(R.id.progress_chats)?.visibility = View.GONE
                        findViewById<View>(R.id.layout_empty_state)?.visibility = View.VISIBLE
                    } else {
                        findViewById<View>(R.id.progress_chats)?.visibility = View.GONE
                        findViewById<View>(R.id.layout_empty_state)?.visibility = View.GONE
                    }
                }
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    private fun renderChatFolderTabs(
        rootView: View,
        folders: List<com.teleflip.app.model.ChatFolderModel>,
    ) {
        val layoutTabs = rootView.findViewById<LinearLayout>(R.id.layout_tabs) ?: return
        val tabArchived = rootView.findViewById<View>(R.id.tab_archived) ?: return
        val tabFolders = rootView.findViewById<View>(R.id.tab_folders)

        for (i in layoutTabs.childCount - 1 downTo 0) {
            val child = layoutTabs.getChildAt(i)
            if (child.tag == "dynamic_folder_tab") {
                layoutTabs.removeViewAt(i)
            }
        }

        var insertIdx = layoutTabs.indexOfChild(tabArchived)
        if (insertIdx < 0) insertIdx = layoutTabs.childCount

        if (folders.isNotEmpty()) {
            tabFolders?.visibility = View.GONE
        } else {
            tabFolders?.visibility = View.VISIBLE
        }

        folders.forEach { folder ->
            val tabView =
                TextView(this).apply {
                    id = View.generateViewId()
                    tag = "dynamic_folder_tab"
                    text = "📁 ${folder.title}"
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 13f
                    gravity = android.view.Gravity.CENTER
                    minWidth = dpToPx(48)
                    minHeight = dpToPx(48)
                    setPadding(dpToPx(12), dpToPx(4), dpToPx(12), dpToPx(4))
                    background = ContextCompat.getDrawable(context, R.drawable.bg_tab_indicator)
                    isFocusable = true
                    isFocusableInTouchMode = true

                    setOnClickListener {
                        activeFolderFilter = folder.title
                        applyChatFilterAndDebounce(null, foldersMode = true)
                    }

                    // No OnFocusChangeListener here either (1.0.8 bug (i)):
                    // focus gain must not change the filter — see setupTabs.
                }

            val lp =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginEnd = dpToPx(6)
                }

            layoutTabs.addView(tabView, insertIdx, lp)
            insertIdx++
        }

        relinkTabFocusChain(layoutTabs)
    }

    private fun relinkTabFocusChain(layoutTabs: LinearLayout) {
        val visibleTabs = mutableListOf<View>()
        for (i in 0 until layoutTabs.childCount) {
            val child = layoutTabs.getChildAt(i)
            if (child.visibility == View.VISIBLE) {
                visibleTabs.add(child)
            }
        }
        if (visibleTabs.isEmpty()) return

        for (i in visibleTabs.indices) {
            val current = visibleTabs[i]
            val prev = visibleTabs[(i - 1 + visibleTabs.size) % visibleTabs.size]
            val next = visibleTabs[(i + 1) % visibleTabs.size]

            current.nextFocusLeftId = prev.id
            current.nextFocusRightId = next.id
            current.nextFocusDownId = R.id.rv_chats
        }
    }

    private fun setupTabs(rootView: View) {
        val tabAll = rootView.findViewById<TextView>(R.id.tab_all)
        val tabDirect = rootView.findViewById<TextView>(R.id.tab_direct)
        val tabGroups = rootView.findViewById<TextView>(R.id.tab_groups)
        val tabChannels = rootView.findViewById<TextView>(R.id.tab_channels)
        val tabBots = rootView.findViewById<TextView>(R.id.tab_bots)
        val tabFolders = rootView.findViewById<TextView>(R.id.tab_folders)
        val tabArchived = rootView.findViewById<TextView>(R.id.tab_archived)

        tabAll?.setOnClickListener {
            activeFolderFilter = null
            applyChatFilterAndDebounce(null)
        }
        tabDirect?.setOnClickListener {
            activeFolderFilter = null
            applyChatFilterAndDebounce(ChatType.DIRECT)
        }
        tabGroups?.setOnClickListener {
            activeFolderFilter = null
            applyChatFilterAndDebounce(ChatType.GROUP)
        }
        tabChannels?.setOnClickListener {
            activeFolderFilter = null
            applyChatFilterAndDebounce(ChatType.CHANNEL)
        }
        tabBots?.setOnClickListener {
            activeFolderFilter = null
            applyChatFilterAndDebounce(ChatType.BOT)
        }
        tabFolders?.setOnClickListener { showFolderFilterMenu() }
        tabArchived?.setOnClickListener {
            activeFolderFilter = null
            applyChatFilterAndDebounce(null, archivedMode = true)
        }

        // Deliberately NO OnFocusChangeListener on any tab (Joe-reported
        // 1.0.8 bug (i)): a tab gaining focus must not change the filter.
        // Cycling the filter from the list swaps the list contents, the
        // focused chat item is detached by the DiffUtil swap, and the
        // framework restores focus onto a tab — the old listeners then
        // re-applied that tab's filter (in practice All) and the view
        // snapped straight back. Only explicit actions change the filter:
        // click above, Center, and cycleTabs in dispatchKeyEvent.
    }

    private fun showFolderFilterMenu() {
        val presetFolders = listOf("Work", "Personal", "Family", "News")
        val dynamicFolders = telegramManager.chatFolders.value.map { it.title }
        val allFolderNames = (dynamicFolders + presetFolders).distinct()

        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, "📁 All Folder Chats") {
                activeFolderFilter = null
                applyChatFilterAndDebounce(null, foldersMode = true)
            },
        )
        allFolderNames.forEach { folderName ->
            options.add(
                MenuOption(options.size + 1, "📁 Folder: $folderName") {
                    activeFolderFilter = folderName
                    applyChatFilterAndDebounce(null, foldersMode = true)
                },
            )
        }
        OptionsMenuDialog(this, "Select Chat Folder", options).show()
    }

    private fun showAssignChatFolderMenu(chat: ChatModel) {
        val folders = listOf("Work", "Personal", "Family", "News", "VIP")
        val options = mutableListOf<MenuOption>()
        folders.forEachIndexed { idx, name ->
            val prefix = if (chat.folderName.equals(name, ignoreCase = true)) "✓ " else ""
            options.add(
                MenuOption(idx + 1, "$prefix📁 Move to $name") {
                    telegramManager.assignChatToFolder(chat.id, name)
                    showToast("Moved ${chat.title} to folder '$name'")
                },
            )
        }
        if (chat.folderName.isNotBlank()) {
            options.add(
                MenuOption(options.size + 1, "✕ Remove from '${chat.folderName}'") {
                    telegramManager.assignChatToFolder(chat.id, "")
                    showToast("Removed ${chat.title} from folder")
                },
            )
        }
        OptionsMenuDialog(this, "Chat Folder for ${chat.title}", options).show()
    }

    private fun showToast(
        msg: String,
        isError: Boolean = false,
    ) {
        com.teleflip.app.report.AdbReporter.reportPopup("UI_Popup", msg, isError)
        android.widget.Toast.makeText(this, msg, if (isError) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()
        com.teleflip.app.ui.StatusMessageDispatcher.showStatus(this, msg, isError)
    }

    @VisibleForTesting
    internal var activeDialogCount = 0

    @VisibleForTesting
    internal var savedFocusView: View? = null

    fun captureFocusForDialog() {
        if (activeDialogCount == 0 && savedFocusView == null) {
            savedFocusView = currentFocus ?: window?.decorView?.findFocus()
        }
    }

    fun onDialogShown() {
        if (activeDialogCount == 0 && savedFocusView == null) {
            savedFocusView = currentFocus ?: window?.decorView?.findFocus()
        }
        activeDialogCount++
        softkeyManager.setSoftkeyBarVisible(false)
        updateActiveCallOverlay()
    }

    fun onDialogDismissed() {
        activeDialogCount--
        if (activeDialogCount <= 0) {
            activeDialogCount = 0
            softkeyManager.setSoftkeyBarVisible(true)
            val targetView = savedFocusView
            savedFocusView = null
            val postContainer = targetView?.takeIf { it.isAttachedToWindow } ?: mainContainer
            postContainer.post {
                if (targetView != null && targetView.isAttachedToWindow) {
                    targetView.requestFocus()
                    targetView.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
                } else {
                    val fallbackView =
                        rvChats?.takeIf { it.isAttachedToWindow && it.visibility == View.VISIBLE }
                            ?: mainContainer.takeIf { it.isAttachedToWindow }
                    fallbackView?.isFocusable = true
                    fallbackView?.isFocusableInTouchMode = true
                    fallbackView?.requestFocus()
                    fallbackView?.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
                }
            }
        }
        updateActiveCallOverlay()
    }

    private fun getFocusedOrTopChat(): ChatModel? {
        val focusedView = currentFocus
        val rv = rvChats
        if (focusedView != null && rv != null) {
            val itemView = rv.findContainingItemView(focusedView)
            if (itemView != null) {
                val pos = rv.getChildAdapterPosition(itemView)
                if (pos != RecyclerView.NO_POSITION) {
                    return chatListAdapter?.getItemAt(pos)
                }
            }
        }
        return chatListAdapter?.getItemAt(0)
    }

    private fun requireNonBlankNewChatInput(
        raw: String,
        errorMessage: String,
        onValid: (String) -> Unit,
    ) {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) {
            showToast(errorMessage, isError = true)
        } else {
            onValid(trimmed)
        }
    }

    private fun showNewChatDialog() {
        commitActiveInputEngines()
        NewChatDialog(
            context = this,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onStartChatByQuery = { query ->
                requireNonBlankNewChatInput(query, "Please enter a @username or +phone") { trimmed ->
                    telegramManager.resolveAndCreateChat(trimmed) { chat, err ->
                        if (chat != null) {
                            openConversation(chat)
                        } else {
                            showToast(err ?: "Could not open chat", isError = true)
                        }
                    }
                }
            },
            onOpenSavedMessages = {
                telegramManager.openSavedMessages { savedChat, error ->
                    if (savedChat != null) openConversation(savedChat) else showToast(error ?: "Could not open Saved Messages", isError = true)
                }
            },
            onCreateGroup = { title ->
                requireNonBlankNewChatInput(title, "Please enter a group title") { trimmed ->
                    telegramManager.createGroupOrChannel(trimmed, isChannel = false) { groupChat, err ->
                        if (groupChat != null) {
                            showToast("Created group: ${groupChat.title}")
                            openConversation(groupChat)
                        } else {
                            showToast(err ?: "Could not create group", isError = true)
                        }
                    }
                }
            },
            onCreateChannel = { title ->
                requireNonBlankNewChatInput(title, "Please enter a channel title") { trimmed ->
                    telegramManager.createGroupOrChannel(trimmed, isChannel = true) { channelChat, err ->
                        if (channelChat != null) {
                            showToast("Created channel: ${channelChat.title}")
                            openConversation(channelChat)
                        } else {
                            showToast(err ?: "Could not create channel", isError = true)
                        }
                    }
                }
            },
            onStartSecretChat = { query ->
                requireNonBlankNewChatInput(query, "Please enter a @username or +phone") { trimmed ->
                    telegramManager.startSecretChat(trimmed) { secretChat, err ->
                        if (secretChat != null) {
                            showToast("🔒 Secret Chat started with ${secretChat.title}")
                            openConversation(secretChat)
                        } else {
                            showToast(err ?: "Could not start Secret Chat", isError = true)
                        }
                    }
                }
            },
        ).show()
    }

    private fun showChatListOptionsMenu() {
        commitActiveInputEngines()
        val focusedChat = getFocusedOrTopChat()
        val options = mutableListOf<MenuOption>()

        addGeneralChatListOptions(options)
        if (focusedChat != null) {
            addFocusedChatOptions(options, focusedChat)
        }

        options.add(MenuOption(options.size + 1, "Open Telegram link / Join chat") { featureMenus.invite() })
        if (focusedChat != null) options.add(MenuOption(options.size + 1, if (focusedChat.isMarkedUnread) "Clear unread mark" else "Mark as unread") { featureMenus.unread(focusedChat) })
        options.add(
            MenuOption(options.size + 1, "🔄 Refresh Chats") {
                telegramManager.loadChats()
                showToast("Refreshing chats...")
            },
        )
        options.add(
            MenuOption(options.size + 1, "🩺 Diagnostics & Error Log") {
                com.teleflip.app.ui.DiagnosticsDialog(this).show()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🚪 Log Out") {
                telegramManager.logOut()
            },
        )
        OptionsMenuDialog(this, "Chat Options", options).show()
    }

    private fun addGeneralChatListOptions(options: MutableList<MenuOption>) {
        options.add(
            MenuOption(options.size + 1, "⚙️ Settings (shortcut: 0)") {
                showSettingsScreen()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🌐 Browser") {
                openBrowser()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🖼 Pictures") {
                showImageBrowser()
            },
        )
        val unseenStories = telegramManager.storyPosters.value.sumOf { it.unseenCount }
        options.add(
            MenuOption(
                options.size + 1,
                if (unseenStories > 0) "📖 Stories ($unseenStories new)" else "📖 Stories",
            ) {
                showStoriesList()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🎤 MCP Speech Test") {
                showMcpTestDialog()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🔍 Search (Chats, Contacts, Messages)") {
                showSearchDialog()
            },
        )
        options.add(
            MenuOption(options.size + 1, "➕ New Chat / Group / Channel") {
                showNewChatDialog()
            },
        )
        options.add(
            MenuOption(options.size + 1, "⭐ Saved Messages") {
                telegramManager.openSavedMessages { savedChat, error ->
                    if (savedChat != null) openConversation(savedChat) else showToast(error ?: "Could not open Saved Messages", isError = true)
                }
            },
        )
        options.add(
            MenuOption(options.size + 1, "💎 Premium, Stars & Gifts") {
                showPremiumStarsMenu()
            },
        )
        options.add(
            MenuOption(options.size + 1, "👥 Telegram Contacts") {
                showContactsMenu()
            },
        )
    }

    /**
     * Stories list (parity A2 step 3): D-pad rows from the
     * manager's storyPosters flow (unseen-first), titles from the
     * loaded chat list. Center on a poster opens their story
     * list; Center on a story fetches its detail (kind + caption,
     * view receipt via Open/CloseStory). Photo/video rendering
     * is the next chunk. RSK backs out at every level.
     */
    private fun showStoriesList() {
        telegramManager.loadActiveStories()
        val posters = telegramManager.storyPosters.value
        val titles = telegramManager.chats.value.associate { it.id to it.title }
        val now = (System.currentTimeMillis() / 1000).toInt()
        val options = mutableListOf<MenuOption>()
        // A2 step 6: posting lives at the top, and the menu shows
        // even with no active stories so posting is always reachable.
        options.add(
            MenuOption(1, "➕ Post a story") { showPostStoryMenu() },
        )
        posters.forEach { poster ->
            val title = titles[poster.chatId] ?: "Chat #${poster.chatId}"
            options.add(
                MenuOption(options.size + 1, StorySummary.rowLabel(poster, title, now)) {
                    showPosterStories(poster, title)
                },
            )
        }
        OptionsMenuDialog(this, "📖 Stories", options).show()
    }

    /** Post-a-story entry (A2 step 6): pick a photo or a video. */
    private fun showPostStoryMenu() {
        val options =
            listOf(
                MenuOption(1, "🖼 Photo story") {
                    storyPickerLauncher.launch(pickerIntent("image/*"))
                },
                MenuOption(2, "🎬 Video story") {
                    storyPickerLauncher.launch(pickerIntent("video/*"))
                },
            )
        OptionsMenuDialog(this, "➕ Post a story", options, onCancel = { showStoriesList() }).show()
    }

    /**
     * Copy the picked story file into the cache (same SAF route as
     * attach, no storage permission), then caption → privacy →
     * post. Runs without an active chat, unlike handlePickerResult.
     */
    private fun handleStoryPickerResult(result: ActivityResult) {
        if (result.resultCode != RESULT_OK || result.data?.data == null) return
        val uri = result.data?.data ?: return
        try {
            takePickerUriPermission(uri)
            val mime = contentResolver.getType(uri)
            val kind = StorySummary.postKind(mime, uri.lastPathSegment)
            if (kind == null) {
                showToast("Only photos and videos can be stories", isError = true)
                return
            }
            val ext = if (kind == StorySummary.StoryKind.VIDEO) "mp4" else "jpg"
            val tempFile = File(StorageManager.getCacheDirectory(this), "story_${System.currentTimeMillis()}.$ext")
            contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (tempFile.exists() && tempFile.length() > 0L) {
                showStoryCaptionDialog(tempFile.absolutePath, kind)
            } else {
                showToast("Could not read that file", isError = true)
            }
        } catch (e: Exception) {
            showToast("Failed to load story file: ${e.message}", isError = true)
        }
    }

    /**
     * Copy the picked group/channel photo into the cache (same SAF
     * route as attach/story, no storage permission), then hand the
     * local file to SetChatPhoto via TelegramManager.
     */
    private fun handleGroupPhotoPickerResult(result: ActivityResult) {
        val chatId = pendingGroupPhotoChatId
        pendingGroupPhotoChatId = 0L
        if (result.resultCode != RESULT_OK || result.data?.data == null || chatId == 0L) return
        val uri = result.data?.data ?: return
        try {
            takePickerUriPermission(uri)
            val tempFile =
                File(
                    StorageManager.getCacheDirectory(this),
                    "group_photo_${System.currentTimeMillis()}.jpg",
                )
            contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (tempFile.exists() && tempFile.length() > 0L) {
                showToast("Changing photo…")
                telegramManager.updateGroupPhoto(chatId, tempFile.absolutePath) { ok, err ->
                    if (ok) {
                        showToast("Photo updated")
                    } else {
                        showToast(err ?: "Could not change the photo", true)
                    }
                }
            } else {
                showToast("Could not read that file", true)
            }
        } catch (e: Exception) {
            showToast("Failed to load photo: ${e.message}", true)
        }
    }

    /**
     * C12: copy the picked profile photo into the cache (same
     * SAF route as the group photo), then hand the local file
     * to SetProfilePhoto via TelegramManager.
     */
    private fun handleProfilePhotoPickerResult(result: ActivityResult) {
        if (result.resultCode != RESULT_OK || result.data?.data == null) return
        val uri = result.data?.data ?: return
        try {
            takePickerUriPermission(uri)
            val tempFile =
                File(
                    StorageManager.getCacheDirectory(this),
                    "profile_photo_${System.currentTimeMillis()}.jpg",
                )
            contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (tempFile.exists() && tempFile.length() > 0L) {
                showToast("Setting profile photo…")
                telegramManager.setProfilePhoto(tempFile.absolutePath) { ok, err ->
                    if (ok) {
                        showToast("Profile photo updated")
                    } else {
                        showToast(err ?: "Could not set the profile photo", true)
                    }
                }
            } else {
                showToast("Could not read that file", true)
            }
        } catch (e: Exception) {
            showToast("Failed to load photo: ${e.message}", true)
        }
    }

    /** Caption entry for a story being posted (A2 step 6); empty is fine. */
    private fun showStoryCaptionDialog(
        filePath: String,
        kind: StorySummary.StoryKind,
    ) {
        commitActiveInputEngines()
        val container =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(40, 20, 40, 20)
            }
        val etCaption =
            EditText(this).apply {
                hint = "Caption (optional)"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_hint))
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_edittext_selector)
                setPadding(24, 20, 24, 20)
            }
        container.addView(etCaption)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("📖 Story caption")
            .setView(container)
            .setPositiveButton("Next") { dialog, _ ->
                dialog.dismiss()
                showStoryPrivacyMenu(filePath, kind, etCaption.text.toString().trim())
            }
            .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
            .show()
        etCaption.post { etCaption.requestFocus() }
    }

    /** Who may see the story (A2 step 6), then post it. */
    private fun showStoryPrivacyMenu(
        filePath: String,
        kind: StorySummary.StoryKind,
        caption: String,
    ) {
        val options =
            StorySummary.PostPrivacy.values().mapIndexed { idx, privacy ->
                MenuOption(idx + 1, privacy.label) {
                    showToast("Posting story…")
                    telegramManager.postStory(filePath, kind, caption, privacy) { posted, error ->
                        if (posted) {
                            showToast("Story posted")
                        } else {
                            showToast(error ?: "Could not post story", isError = true)
                        }
                    }
                }
            }
        OptionsMenuDialog(this, "Who can see this story?", options).show()
    }

    private fun showPosterStories(
        poster: StorySummary.PosterSummary,
        title: String,
    ) {
        val now = (System.currentTimeMillis() / 1000).toInt()
        val options = mutableListOf<MenuOption>()
        // A2 step 5: one entry that opens at the first unseen
        // story; Left/Right then steps across the poster's stories.
        options.add(
            MenuOption(1, "▶ View stories") {
                showStoryDetail(poster, title, StorySummary.openIndex(poster))
            },
        )
        poster.stories.forEachIndexed { idx, entry ->
            options.add(
                MenuOption(options.size + 1, StorySummary.storyLabel(entry, idx, poster.stories.size, now)) {
                    showStoryDetail(poster, title, idx)
                },
            )
        }
        OptionsMenuDialog(this, "📖 $title", options, onCancel = { showStoriesList() }).show()
    }

    /**
     * Step to the neighbouring story (A2 step 5). Returns false at
     * either end after announcing it, so the current viewer/dialog
     * stays up; on a real step the caller dismisses its dialog
     * first, then this opens the neighbour.
     */
    private fun stepStory(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
        delta: Int,
    ): Boolean {
        val next = StorySummary.neighborIndex(index, poster.stories.size, delta)
        if (next == null) {
            showToast(if (delta < 0) "First story" else "Last story")
            return false
        }
        showStoryDetail(poster, title, next)
        return true
    }

    private fun showStoryDetail(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
    ) {
        val chatId = poster.chatId
        val storyId = poster.stories[index].storyId
        showToast("Loading story ${index + 1}/${poster.stories.size}...")
        telegramManager.fetchStoryDetail(chatId, storyId) { detail, error ->
            runOnUiThread {
                if (detail == null) {
                    showToast(error ?: "Could not load story", isError = true)
                } else if (
                    detail.localPath != null &&
                    (detail.kind == StorySummary.StoryKind.PHOTO || detail.kind == StorySummary.StoryKind.VIDEO)
                ) {
                    // A2 step 4: the file is already downloaded, so
                    // the media viewer opens on the local path. The
                    // synthetic message id is negative — real message
                    // ids are positive, so no message update can
                    // ever match and swap this story out.
                    var viewer: MediaViewerDialog? = null
                    viewer =
                        openMediaViewer(
                            MessageModel(
                                id = -storyId.toLong(),
                                chatId = chatId,
                                senderName = title,
                                text = detail.caption ?: "",
                                time = "",
                                isOutbound = false,
                                mediaType =
                                    if (detail.kind == StorySummary.StoryKind.PHOTO) {
                                        MediaType.PHOTO
                                    } else {
                                        MediaType.VIDEO
                                    },
                                mediaCaption = detail.caption ?: "",
                                mediaFilePath = detail.localPath,
                                mediaFileId = detail.fileId,
                                durationSeconds = detail.durationSeconds,
                            ),
                            onStepAdjacent = { delta ->
                                // A2 step 5: Left/Right across this
                                // poster's stories. At an end the
                                // viewer stays; on a step it closes
                                // and the neighbour loads.
                                val stepped = StorySummary.neighborIndex(index, poster.stories.size, delta) != null
                                if (stepped) viewer?.dismiss()
                                stepStory(poster, title, index, delta)
                                true
                            },
                        )
                } else {
                    showStoryTextDialog(poster, title, index, detail)
                }
            }
        }
    }

    /** Text fallback for a story with no local media file (A2 steps 3–5). */
    private fun showStoryTextDialog(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
        detail: StorySummary.StoryDetail,
    ) {
        val kindText =
            when (detail.kind) {
                StorySummary.StoryKind.PHOTO -> "🖼 Photo story"
                StorySummary.StoryKind.VIDEO -> "🎬 Video story"
                StorySummary.StoryKind.LIVE -> "🔴 Live story"
                else -> "Story"
            }
        val body =
            if (detail.caption.isNullOrBlank()) {
                kindText
            } else {
                "$kindText\n\n${detail.caption}"
            }
        // A2 step 5: live/unsupported/failed-download
        // stories step with Previous/Next buttons too.
        val builder =
            AlertDialog.Builder(this)
                .setTitle("📖 $title (${index + 1}/${poster.stories.size})")
                .setMessage(body)
                .setNeutralButton("Back") { dialog, _ -> dialog.dismiss() }
        if (index > 0) {
            builder.setNegativeButton("◀ Previous") { dialog, _ ->
                dialog.dismiss()
                stepStory(poster, title, index, -1)
            }
        }
        if (index < poster.stories.size - 1) {
            builder.setPositiveButton("Next ▶") { dialog, _ ->
                dialog.dismiss()
                stepStory(poster, title, index, 1)
            }
        }
        builder.show()
    }

    private fun addFocusedChatOptions(
        options: MutableList<MenuOption>,
        focusedChat: ChatModel,
    ) {
        val pinLabel = if (focusedChat.isPinned) "📌 Unpin ${focusedChat.title}" else "📌 Pin ${focusedChat.title}"
        options.add(
            MenuOption(options.size + 1, pinLabel) {
                telegramManager.toggleChatPin(focusedChat.id, focusedChat.isPinned) { isNowPinned ->
                    showToast(if (isNowPinned) "Pinned ${focusedChat.title}" else "Unpinned ${focusedChat.title}")
                }
            },
        )
        val muteLabel = if (focusedChat.isMuted) "🔔 Unmute ${focusedChat.title}" else "🔇 Mute Notifications..."
        options.add(
            MenuOption(options.size + 1, muteLabel) {
                chatMuteBlockedUsersDialogs.showChatMuteDialog(focusedChat.id, focusedChat.isMuted, focusedChat.title)
            },
        )
        val archiveLabel = if (focusedChat.isArchived) "📤 Unarchive ${focusedChat.title}" else "📦 Archive ${focusedChat.title}"
        options.add(
            MenuOption(options.size + 1, archiveLabel) {
                telegramManager.toggleChatArchived(focusedChat.id, focusedChat.isArchived) { isNowArchived ->
                    showToast(if (isNowArchived) "Archived ${focusedChat.title}" else "Unarchived ${focusedChat.title}")
                }
            },
        )
        options.add(
            MenuOption(options.size + 1, "📁 Assign ${focusedChat.title} to Folder...") {
                showAssignChatFolderMenu(focusedChat)
            },
        )
        if (focusedChat.unreadCount > 0) {
            options.add(
                MenuOption(options.size + 1, "✓✓ Mark ${focusedChat.title} Read") {
                    telegramManager.markChatAsRead(focusedChat.id)
                    showToast("Marked ${focusedChat.title} as read")
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "🖼 Chat Wallpaper...") {
                showWallpaperPicker(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "💬 Chat Theme...") {
                showChatThemePicker(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📥 Export Chat History") {
                showChatExportFormatDialog(focusedChat.id, focusedChat.title)
            },
        )
    }

    /**
     * B5 wallpaper picker: installed backgrounds as a D-pad menu,
     * current pick checked, plus clearing back to the palette.
     * Setting applies to Joe only (onlyForSelf in the manager), so
     * picking one never changes the other person's chat.
     */
    private fun showWallpaperPicker(chat: ChatModel) {
        commitActiveInputEngines()
        val forDark = ThemePalettes.byId(ThemeApplier.currentPaletteId(this)).isDark
        showToast("Loading wallpapers...")
        telegramManager.loadInstalledWallpapers(forDark) { installed ->
            if (installed.isEmpty()) {
                showToast("No wallpapers available", isError = true)
                return@loadInstalledWallpapers
            }
            val currentId = telegramManager.chatWallpapers.value[chat.id]?.id ?: 0L
            val options = mutableListOf<MenuOption>()
            for (option in installed) {
                options.add(
                    MenuOption(options.size + 1, ChatWallpaperPolicy.menuLabel(option, currentId)) {
                        telegramManager.setChatWallpaper(chat.id, option) { ok ->
                            showToast(
                                if (ok) "Wallpaper set for ${chat.title}" else "Could not set wallpaper",
                                isError = !ok,
                            )
                        }
                    },
                )
            }
            if (currentId != 0L) {
                options.add(
                    MenuOption(options.size + 1, "🚫 No wallpaper (palette colour)") {
                        telegramManager.clearChatWallpaper(chat.id) { ok ->
                            showToast(
                                if (ok) "Wallpaper removed" else "Could not remove wallpaper",
                                isError = !ok,
                            )
                        }
                    },
                )
            }
            OptionsMenuDialog(this, "🖼 Wallpaper — ${chat.title}", options).show()
        }
    }

    /**
     * D2 emoji-theme picker: the themes TDLib offered, current pick
     * checked, plus clearing back to no theme. A gift theme set on
     * another client shows as current and can be cleared, but is
     * not itself a choice here.
     */
    private fun showChatThemePicker(chat: ChatModel) {
        commitActiveInputEngines()
        val themes = telegramManager.emojiChatThemes.value
        val current = telegramManager.chatThemes.value[chat.id]
        if (themes.isEmpty() && current == null) {
            showToast("No chat themes loaded yet — try again in a moment", isError = true)
            return
        }
        val options = mutableListOf<MenuOption>()
        for (theme in themes) {
            options.add(
                MenuOption(options.size + 1, ChatThemePolicy.menuLabel(theme, current)) {
                    telegramManager.setChatTheme(chat.id, theme.name) { ok ->
                        showToast(
                            if (ok) {
                                "${ChatThemePolicy.currentLabel(theme.name)} set for ${chat.title}"
                            } else {
                                "Could not set chat theme"
                            },
                            isError = !ok,
                        )
                    }
                },
            )
        }
        if (current != null) {
            options.add(
                MenuOption(options.size + 1, "🚫 No theme (${ChatThemePolicy.currentLabel(current)})") {
                    telegramManager.setChatTheme(chat.id, null) { ok ->
                        showToast(
                            if (ok) "Chat theme removed" else "Could not remove chat theme",
                            isError = !ok,
                        )
                    }
                },
            )
        }
        OptionsMenuDialog(this, "💬 Theme — ${chat.title}", options).show()
    }

    /**
     * Paint the open conversation's message list with the chat's
     * wallpaper: the downloaded image when there is one, else the
     * fill/gradient colours, else nothing (the palette background
     * of the layout shows through).
     */
    private fun applyChatWallpaper(chatId: Long) {
        val rv = rvMessages ?: return
        val option = telegramManager.chatWallpapers.value[chatId]
        if (option == null) {
            // D2: no explicit wallpaper, but an emoji theme still
            // tints the conversation with its washed accent.
            val themeName = telegramManager.chatThemes.value[chatId]
            val theme = telegramManager.emojiChatThemes.value.firstOrNull { it.name == themeName }
            val forDarkTheme = ThemePalettes.byId(ThemeApplier.currentPaletteId(this)).isDark
            val themeColors = theme?.let { ChatThemePolicy.paintFallbackColors(it, forDarkTheme) }.orEmpty()
            rv.background =
                if (themeColors.isEmpty()) {
                    null
                } else {
                    android.graphics.drawable.ColorDrawable(themeColors[0])
                }
            return
        }
        val path = option.documentPath
        val bitmap =
            if (!path.isNullOrBlank()) {
                runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull()
            } else {
                null
            }
        if (bitmap != null) {
            rv.background = android.graphics.drawable.BitmapDrawable(resources, bitmap)
            return
        }
        val forDark = ThemePalettes.byId(ThemeApplier.currentPaletteId(this)).isDark
        val colors = ChatWallpaperPolicy.paintColors(option, forDark)
        rv.background =
            when {
                colors.isEmpty() -> null
                colors.size == 1 -> android.graphics.drawable.ColorDrawable(colors[0])
                else ->
                    android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        colors.toIntArray(),
                    )
            }
    }

    private fun showChatExportFormatDialog(
        chatId: Long,
        chatTitle: String,
    ) {
        commitActiveInputEngines()
        val options =
            listOf(
                MenuOption(1, "📄 JSON Format (.json)") {
                    startChatExport(chatId, chatTitle, ExportFormat.JSON)
                },
                MenuOption(2, "🌐 HTML Format (.html)") {
                    startChatExport(chatId, chatTitle, ExportFormat.HTML)
                },
                MenuOption(3, "📦 Both Formats (JSON & HTML)") {
                    startChatExport(chatId, chatTitle, ExportFormat.BOTH)
                },
            )
        OptionsMenuDialog(this, "Select Export Format", options).show()
    }

    private fun startChatExport(
        chatId: Long,
        chatTitle: String,
        format: ExportFormat,
    ) {
        ChatExportProgressDialog(
            context = this,
            scope = lifecycleScope,
            telegramManager = telegramManager,
            chatId = chatId,
            chatTitle = chatTitle,
            format = format,
            onCompleteCallback = { result ->
                result.onSuccess { files ->
                    val names = files.joinToString(", ") { it.name }
                    val dirPath = files.firstOrNull()?.parentDisplayPath ?: ""
                    showToast("Export completed! Saved $names to $dirPath")
                }.onFailure { err ->
                    if (err is java.util.concurrent.CancellationException) {
                        showToast("Chat export cancelled")
                    } else {
                        showToast(err.message ?: "Chat export failed", isError = true)
                    }
                }
            },
        ).show()
    }

    private fun showSearchDialog() {
        com.teleflip.app.ui.SearchDialog(
            context = this,
            telegramManager = telegramManager,
            onChatSelected = { chat ->
                openConversation(chat)
            },
            onMessageSelected = { chatId, messageId ->
                val chat =
                    telegramManager.chats.value.find { it.id == chatId }
                        ?: ChatModel(
                            id = chatId,
                            title = "Chat #$chatId",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.DIRECT,
                            avatarLetters = "TG",
                        )
                openConversation(chat, targetMessageId = messageId)
            },
        ).show()
    }

    // =========================================================================
    // SCREEN 2: CONVERSATION / CHAT
    // =========================================================================
    @androidx.annotation.VisibleForTesting
    @JvmName("openConversation")
    internal fun openConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
        forceConversation: Boolean = false,
    ) {
        // Joe-reported 1.0.7 bug (e): tapping a notification didn't
        // clear it. The notification's own auto-cancel is defeated
        // whenever a TDLib replay re-posts it after the tap, so opening
        // the chat cancels its notification outright — this is the one
        // funnel every open path runs through (chat list, notification
        // tap, deep link, passcode restore), so it also covers the
        // cold-start race where the replay lands before the open.
        NotificationHelper.cancelMessageNotification(this, chat.id)
        // Forum supergroups open on their topic list until a topic
        // is chosen (Joe, Dec 10 2026) instead of one flattened
        // chat; target messages and the explicit all-topics row
        // (forceConversation) go straight to the conversation.
        // Slice 4: a remembered last topic reopens directly, so
        // returning to the group lands where Joe left off; Back
        // from there returns to the topic list.
        if (!forceConversation &&
            ForumTopicNavPolicy.entryFor(
                isForum = chat.isForum,
                activeTopicId = chat.activeTopicId,
                hasTargetMessage = targetMessageId != null,
            ) == ForumTopicNavPolicy.Entry.TOPIC_LIST
        ) {
            val remembered =
                ForumTopicRecallPolicy.reopenTopic(
                    isForum = chat.isForum,
                    activeTopicId = chat.activeTopicId,
                    hasTargetMessage = targetMessageId != null,
                    remembered = ForumTopicMemory.remembered(this, chat.id),
                )
            if (remembered == null) {
                showForumTopicsMenu(chat)
                return
            }
            telegramManager.selectForumTopic(chat.id, remembered.topicId, remembered.name)
            navigateTo(Screen.CONVERSATION) {
                renderConversation(
                    chat.copy(
                        isForum = true,
                        activeTopicId = remembered.topicId,
                        activeTopicName = remembered.name,
                    ),
                    targetMessageId,
                )
            }
            return
        }
        navigateTo(Screen.CONVERSATION) {
            renderConversation(chat, targetMessageId)
        }
    }

    /**
     * Presence line for the conversation header. A direct chat shows the
     * peer's real status ("Online", "Last seen yesterday at 21:30"); blank
     * while the status is still unknown, filled in by
     * [startConversationStatusUpdates] once TDLib answers.
     */
    private fun conversationStatusText(chat: ChatModel): String {
        if (chat.chatType != ChatType.DIRECT) return ""
        val userId = telegramManager.getDirectChatUserId(chat.id) ?: return ""
        return telegramManager.getUserStatus(userId)?.let { userStatusText(it, is24Hour = DateFormat.is24HourFormat(this)) } ?: ""
    }

    /**
     * Keep the conversation header's presence line live while the chat is
     * open: TDLib reports status changes via updateUserStatus, and a fresh
     * fetch covers the first open when the peer is not cached yet.
     */
    private fun startConversationStatusUpdates(chat: ChatModel) {
        conversationStatusJob?.cancel()
        conversationStatusJob = null
        if (chat.chatType != ChatType.DIRECT) return
        val userId = telegramManager.getDirectChatUserId(chat.id) ?: return
        conversationStatusJob =
            lifecycleScope.launch {
                telegramManager.userStatuses.collect { statuses ->
                    val status = statuses[userId] ?: return@collect
                    if (currentScreen == Screen.CONVERSATION && activeChat?.id == chat.id) {
                        tvConvSubtitle?.text = userStatusText(status, is24Hour = DateFormat.is24HourFormat(this@MainActivity))
                    }
                }
            }
        telegramManager.refreshUserStatus(userId)
    }

    /** Messages visible in [chat]'s active topic (all of them outside a chosen topic). */
    private fun visibleTopicMessages(
        chat: ChatModel,
        rawList: List<com.teleflip.app.model.MessageModel>,
    ): List<com.teleflip.app.model.MessageModel> =
        if (chat.isForum && chat.activeTopicId != 0L) {
            rawList.filter { ForumTopicNavPolicy.belongsToTopic(it.messageThreadId, chat.activeTopicId) }
        } else {
            rawList
        }

    /**
     * Mark the open conversation's unread messages as read — but only
     * when the conversation is actually on screen in a resumed
     * activity (ChatReadGate). Called from the messages collector on
     * every emission and from onResume for messages that arrived while
     * backgrounded. Joe-reported 1.0.7 bug (d): without the resumed
     * check, the collector marked messages read while the app was
     * backgrounded with a conversation open.
     */
    private fun markVisibleConversationRead() {
        val chat = activeChat ?: return
        val mayMarkRead =
            ChatReadGate.shouldMarkAsRead(
                isConversationScreen = currentScreen == Screen.CONVERSATION,
                isActivityResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            )
        if (!mayMarkRead) return
        val rawList = telegramManager.messages.value[chat.id] ?: return
        markReadBounded(chat.id, visibleTopicMessages(chat, rawList), chat.activeTopicId)
    }

    /**
     * Send one bounded ViewMessages for the fresh inbound ids in
     * [list] (see ChatReadGate.idsToMarkRead) and advance the
     * watermark past them. Replaces building a LongArray of every
     * inbound id in the loaded history on every emission — the
     * allocation that OOM-crashed on the Schok's 48 MiB heap.
     */
    private fun markReadBounded(
        chatId: Long,
        list: List<com.teleflip.app.model.MessageModel>,
        forumTopicId: Long = 0L,
    ) {
        if (chatId != readMarkChatId) {
            readMarkChatId = chatId
            readMarkWatermark = 0L
        }
        val ids =
            ChatReadGate.idsToMarkRead(
                count = list.size,
                idAt = { list[it].id },
                isOutboundAt = { list[it].isOutbound },
                alreadyMarkedUpTo = readMarkWatermark,
            )
        if (ids.isEmpty()) return
        telegramManager.markMessagesAsRead(chatId, ids, forumTopicId = forumTopicId)
        val newest = ids.max()
        if (newest > readMarkWatermark) readMarkWatermark = newest
    }

    private fun renderConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    ) {
        commitActiveInputEngines()
        activeChat = chat
        pendingTargetMessageId = targetMessageId
        currentScreen = Screen.CONVERSATION
        telegramManager.openChat(chat.id)
        if (chat.chatType == ChatType.CHANNEL) {
            telegramManager.loadSponsoredMessages(chat.id)
        }
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_chat_conversation, mainContainer, true)

        val tvConvTitle = view.findViewById<TextView>(R.id.tv_conv_title)
        tvConvTitle.text = chat.title
        val tvConvStarBadge = view.findViewById<TextView>(R.id.tv_conv_star_badge)
        tvConvStarBadge?.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
        val subtitle = view.findViewById<TextView>(R.id.tv_conv_subtitle)
        tvConvSubtitle = subtitle
        subtitle.text =
            when {
                chat.isSecretChat -> {
                    val ttl = if (chat.selfDestructTimerSec > 0) " • ⏱️ ${chat.selfDestructTimerSec}s TTL" else ""
                    "🔒 Secret Chat (E2E)$ttl"
                }
                chat.isForum && chat.activeTopicName.isNotBlank() -> "🧵 Topic: ${chat.activeTopicName}"
                chat.chatType == ChatType.CHANNEL -> "Channel"
                chat.chatType == ChatType.GROUP -> "Group"
                chat.chatType == ChatType.BOT -> "Bot"
                else -> conversationStatusText(chat)
            }
        startConversationStatusUpdates(chat)

        val ivConvAvatar = view.findViewById<ImageView>(R.id.iv_conv_avatar)
        val tvConvAvatar = view.findViewById<TextView>(R.id.tv_conv_avatar)
        ivConvAvatar?.contentDescription = com.teleflip.app.ui.ContentDescriptionFormatter.getAvatarDescription(this, chat.title)
        ivConvAvatar?.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvConvAvatar)

        val openProfileListener = View.OnClickListener { showProfileScreen(chat) }
        tvConvTitle.setOnClickListener(openProfileListener)
        tvConvTitle.isFocusable = false
        ivConvAvatar?.setOnClickListener(openProfileListener)
        ivConvAvatar?.isFocusable = false
        tvConvAvatar?.setOnClickListener(openProfileListener)
        tvConvAvatar?.isFocusable = false

        focusedMessageId = null
        initialConversationScrollDone = false
        lastAutoLoadedOldestMsgId = 0L

        rvMessages = view.findViewById(R.id.rv_messages)
        val layoutManager =
            object : LinearLayoutManager(this) {
                init {
                    stackFromEnd = true
                }

                override fun onRequestChildFocus(
                    parent: RecyclerView,
                    state: RecyclerView.State,
                    child: View,
                    focused: View?,
                ): Boolean {
                    // Prevent RecyclerView from performing unexpected jump-scrolls on tall messages
                    // when focus is managed deterministically via D-Pad in dispatchKeyEvent.
                    return true
                }
            }
        rvMessages?.layoutManager = layoutManager
        rvMessages?.itemAnimator = null
        applyChatWallpaper(chat.id)

        layoutVoiceRecording = view.findViewById(R.id.layout_voice_recording)
        layoutCompose = view.findViewById(R.id.layout_compose)
        tvRecordTimer = view.findViewById(R.id.tv_record_timer)
        layoutReplyEditBar = view.findViewById(R.id.layout_reply_edit_bar)
        layoutReplyEditBar?.isFocusable = true
        layoutReplyEditBar?.isClickable = true
        layoutReplyEditBar?.setOnClickListener {
            val targetId = activeReplyMessage?.id ?: activeEditMessage?.id
            if (targetId != null) {
                val pos = messageAdapter?.getPositionForMessageId(targetId) ?: -1
                if (pos >= 0) {
                    focusMessageAt(pos)
                } else {
                    showToast("Quoted message not found")
                }
            }
        }
        tvReplyEditPreview = view.findViewById(R.id.tv_reply_edit_preview)
        layoutPinnedBanner = view.findViewById(R.id.layout_pinned_banner)
        layoutPinnedBanner?.isFocusable = true
        layoutPinnedBanner?.isClickable = true
        tvPinnedBannerText = view.findViewById(R.id.tv_pinned_banner_text)
        layoutSlowModeBanner = view.findViewById(R.id.layout_slow_mode_banner)
        tvSlowModeBannerText = view.findViewById(R.id.tv_slow_mode_banner_text)
        startSlowModeTicker(chat.id)
        view.findViewById<View>(R.id.btn_cancel_reply_edit)?.setOnClickListener {
            clearReplyOrEditMode()
        }
        val btnJumpToBottom = view.findViewById<Button>(R.id.btn_jump_to_bottom)
        btnJumpToBottom?.setOnClickListener {
            val count = messageAdapter?.itemCount ?: 0
            if (count > 0) {
                rvMessages?.smoothScrollToPosition(count - 1)
                focusMessageAt(count - 1)
            }
        }
        activeReplyMessage = null
        activeEditMessage = null

        messageAdapter =
            MessageAdapter(
                onMessageFocused = { focusedMsg ->
                    focusedMessageId = focusedMsg.id
                    updateSoftkeysForFocusedMessage(chat, focusedMsg)
                },
                onMessageAction = { clickedMsg ->
                    handleMessageActionClick(clickedMsg)
                },
                onTranscribeClick = { msg ->
                    handleTranscribeVoiceMessage(msg)
                },
                customEmojiResolver = { key ->
                    telegramManager.getCustomEmojiFilePath(key)
                },
                onMessageAccessibilityAction = { actionId, msg ->
                    handleMessageAccessibilityAction(actionId, msg)
                },
                onQuoteClick = { quotedMessageId ->
                    val pos = messageAdapter?.getPositionForMessageId(quotedMessageId) ?: -1
                    if (pos >= 0) {
                        rvMessages?.smoothScrollToPosition(pos)
                        focusMessageAt(pos)
                    } else {
                        showToast("Quoted message not found")
                    }
                },
                onReplyQuoteClick = { quoteMsg ->
                    val targetId = quoteMsg.replyToMessageId
                    if (targetId != 0L) {
                        val pos = messageAdapter?.getPositionForMessageId(targetId) ?: -1
                        if (pos >= 0) {
                            rvMessages?.smoothScrollToPosition(pos)
                            focusMessageAt(pos)
                        } else {
                            showToast("Quoted message not found")
                        }
                    }
                },
                onReactionsClick = { rxnMsg ->
                    showReactionPickerDialog(rxnMsg)
                },
            )
        rvMessages?.adapter = messageAdapter

        val currentMsgs =
            visibleTopicMessages(chat, telegramManager.messages.value[chat.id] ?: emptyList())
        messageAdapter?.submitList(currentMsgs)
        updatePinnedMessageBanner(chat, currentMsgs)
        // Fresh open: forget the watermark so a chat Joe marked
        // unread by hand is marked read again on opening.
        readMarkChatId = 0L
        readMarkWatermark = 0L
        markReadBounded(chat.id, currentMsgs, chat.activeTopicId)
        if (targetMessageId != null) {
            val pos = messageAdapter?.getPositionForMessageId(targetMessageId) ?: -1
            if (pos != -1) {
                rvMessages?.scrollToPosition(pos)
                rvMessages?.post {
                    rvMessages?.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                }
                pendingTargetMessageId = null
                initialConversationScrollDone = true
            } else if (currentMsgs.isNotEmpty()) {
                rvMessages?.scrollToPosition(currentMsgs.size - 1)
                initialConversationScrollDone = true
            }
        } else if (currentMsgs.isNotEmpty()) {
            rvMessages?.scrollToPosition(currentMsgs.size - 1)
            initialConversationScrollDone = true
        }

        // Fetch live chat history from TDLib
        telegramManager.loadMessages(chat.id)

        // Lazy load older messages when scrolling up to the top
        rvMessages?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    val lastVisible = lm.findLastVisibleItemPosition()
                    val totalCount = lm.itemCount
                    if (totalCount > 0 && lastVisible < totalCount - 2) {
                        btnJumpToBottom?.visibility = View.VISIBLE
                    } else {
                        btnJumpToBottom?.visibility = View.GONE
                    }

                    if (dy < 0) {
                        val firstVisible = lm.findFirstVisibleItemPosition()
                        if (firstVisible <= 1) {
                            val msgs =
                                visibleTopicMessages(
                                    chat,
                                    telegramManager.messages.value[chat.id] ?: emptyList(),
                                )
                            if (msgs.isNotEmpty()) {
                                telegramManager.loadMessages(chat.id, fromMessageId = msgs.first().id)
                            }
                        }
                    }
                }
            },
        )

        etComposeInput = view.findViewById(R.id.et_message_input)
        val tvMode = view.findViewById<TextView>(R.id.tv_input_mode)
        val btnSend = view.findViewById<Button>(R.id.btn_send)

        composeInputEngine =
            KeypadInputEngine(
                editText = etComposeInput!!,
                modeIndicator = tvMode,
                timeoutMs = telegramManager.keypadTimeoutMs,
                onSymbolRequested = { showSymbolsDialog { symbol -> composeInputEngine?.insertSymbol(symbol) } },
            )

        val savedDraft = telegramManager.getChatDraft(chat.id)
        if (savedDraft.isNotBlank()) {
            etComposeInput?.setText(savedDraft)
            etComposeInput?.setSelection(savedDraft.length)
        }

        val doSend = {
            dispatchOutboundMessageWithOptions(chat)
        }

        btnSend.setOnClickListener { doSend() }

        etComposeInput?.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    if (!s.isNullOrEmpty()) {
                        telegramManager.sendTypingAction(chat.id)
                    }
                }

                override fun afterTextChanged(s: android.text.Editable?) {
                    draftSyncJob?.cancel()
                    draftSyncJob =
                        lifecycleScope.launch {
                            delay(500L)
                            val text = s?.toString()?.trim().orEmpty()
                            telegramManager.saveChatDraft(chat.id, text)
                        }
                }
            },
        )

        etComposeInput?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                focusedMessageId = null
            }
            if (hasFocus && !voiceRecorder.isRecording()) {
                softkeyManager.update(
                    left = "Attach",
                    center = "Send",
                    right = "Back",
                    onLeft = { showAttachMenu(chat) },
                    onCenter = { doSend() },
                    onRight = { showChatListScreen() },
                )
            } else if (!hasFocus) {
                composeInputEngine?.commitCurrentChar()
            }
        }

        // Default softkeys
        softkeyManager.update(
            left = "Attach",
            center = "Send",
            right = "Back",
            onLeft = { showAttachMenu(chat) },
            onCenter = {
                if (etComposeInput?.hasFocus() == true) {
                    doSend()
                } else {
                    etComposeInput?.requestFocus()
                }
            },
            onRight = {
                if (!returnFromPaidMediaTopUpIfActive(chat)) {
                    showChatListScreen()
                }
            },
        )

        etComposeInput?.requestFocus()
        updateActiveCallOverlay()
        maybePromptPaidMediaRetry(chat)
    }

    private fun startSlowModeTicker(chatId: Long) {
        slowModeTickerJob?.cancel()
        slowModeTickerJob =
            lifecycleScope.launch {
                var wasVisible = false
                var keepRunning = true
                while (isActive && keepRunning) {
                    if (currentScreen != Screen.CONVERSATION || activeChat?.id != chatId) {
                        layoutSlowModeBanner?.visibility = View.GONE
                        keepRunning = false
                    } else {
                        val remainingSec = telegramManager.getSlowModeRemainingSeconds(chatId)
                        if (remainingSec > 0) {
                            val minutes = remainingSec / 60
                            val secs = remainingSec % 60
                            val formattedTime = String.format(java.util.Locale.US, "%02d:%02d", minutes, secs)
                            val bannerText = "Slow mode active: wait $formattedTime to send next message"

                            tvSlowModeBannerText?.text = bannerText
                            if (layoutSlowModeBanner?.visibility != View.VISIBLE) {
                                layoutSlowModeBanner?.visibility = View.VISIBLE
                                tvSlowModeBannerText?.contentDescription = bannerText
                                layoutSlowModeBanner?.announceForAccessibility(bannerText)
                            }
                            wasVisible = true
                            delay(1000L)
                        } else {
                            if (wasVisible || layoutSlowModeBanner?.visibility == View.VISIBLE) {
                                layoutSlowModeBanner?.visibility = View.GONE
                            }
                            keepRunning = false
                        }
                    }
                }
            }
    }

    private var lastResendTimestamp = 0L

    private fun handleResendMessage(msg: MessageModel) {
        val now = System.currentTimeMillis()
        if (now - lastResendTimestamp < 1000L) {
            return
        }
        lastResendTimestamp = now

        val isOffline =
            telegramManager.connectionState.value == "Offline" || telegramManager.connectionState.value == "Waiting for network"

        if (isOffline) {
            telegramManager.updateMessageStatus(msg.chatId, msg.id, MessageStatus.FAILED)
            showToast("Offline: Unable to resend message", isError = true)
            return
        }

        showToast("Retrying message delivery...")
        telegramManager.resendMessage(msg.chatId, msg.id)
    }

    private fun updateSoftkeysForFocusedMessage(
        chat: ChatModel,
        msg: MessageModel,
    ) {
        if (msg.isOutbound && msg.status == MessageStatus.FAILED) {
            softkeyManager.update(
                left = "Options",
                center = "Retry",
                right = "Back",
                onLeft = { showMessageOptionsMenu(msg) },
                onCenter = { handleResendMessage(msg) },
                onRight = { showChatListScreen() },
            )
            return
        }

        when (msg.mediaType) {
            MediaType.CONTACT -> {
                softkeyManager.update(
                    left = "Options",
                    center = "Contact",
                    right = "Back",
                    onLeft = { showMessageOptionsMenu(msg) },
                    onCenter = { featureMenus.contact(msg) },
                    onRight = { showChatListScreen() },
                )
            }
            MediaType.VOICE, MediaType.AUDIO -> {
                val isPlaying = msg.mediaFilePath != null && voicePlayer.isPlayingPath(msg.mediaFilePath)
                val isPaused = msg.mediaFilePath != null && voicePlayer.isPausedPath(msg.mediaFilePath)
                if (isPlaying || isPaused) {
                    val speedText = String.format(Locale.US, "Speed %.1fx", voicePlayer.currentSpeed)
                    softkeyManager.update(
                        left = speedText,
                        center = if (isPlaying) "Pause" else "Resume",
                        right = "Back",
                        onLeft = {
                            voicePlayer.cyclePlaybackSpeed()
                            messageAdapter?.setPlaybackSpeed(voicePlayer.currentSpeed)
                            updateSoftkeysForFocusedMessage(chat, msg)
                        },
                        onCenter = { handlePlayVoiceMessage(msg) },
                        onRight = { showChatListScreen() },
                    )
                } else {
                    softkeyManager.update(
                        left = "Options",
                        center = "Play",
                        right = "Back",
                        onLeft = { showMessageOptionsMenu(msg) },
                        onCenter = { handlePlayVoiceMessage(msg) },
                        onRight = { showChatListScreen() },
                    )
                }
            }
            MediaType.LOCATION -> {
                softkeyManager.update(
                    left = "Copy Link",
                    center = "Organic Maps",
                    right = "Back",
                    onLeft = { LocationHelper.copyGoogleMapsLink(this, msg.latitude, msg.longitude) },
                    onCenter = { LocationHelper.openInOrganicMaps(this, msg.latitude, msg.longitude) },
                    onRight = { showChatListScreen() },
                )
            }
            MediaType.PHOTO, MediaType.STICKER -> {
                val isReadingAloud = ttsPlaying == msg.chatId to msg.id
                softkeyManager.update(
                    left = "Options",
                    center = if (isReadingAloud) getString(R.string.mcp_tts_stop) else "Zoom/View",
                    right = "Back",
                    onLeft = { showMessageOptionsMenu(msg) },
                    onCenter = { if (isReadingAloud) stopTts(msg) else openMediaViewer(msg) },
                    onRight = { showChatListScreen() },
                )
            }
            MediaType.VIDEO, MediaType.ANIMATION -> {
                val isReadingAloud = ttsPlaying == msg.chatId to msg.id
                softkeyManager.update(
                    left = "Options",
                    center = if (isReadingAloud) getString(R.string.mcp_tts_stop) else "Play",
                    right = "Back",
                    onLeft = { showMessageOptionsMenu(msg) },
                    onCenter = { if (isReadingAloud) stopTts(msg) else openMediaViewer(msg) },
                    onRight = { showChatListScreen() },
                )
            }
            MediaType.DOCUMENT -> {
                softkeyManager.update(
                    left = "Options",
                    center = "Open",
                    right = "Back",
                    onLeft = { showMessageOptionsMenu(msg) },
                    onCenter = { openDocument(msg) },
                    onRight = { showChatListScreen() },
                )
            }
            MediaType.POLL -> {
                softkeyManager.update(
                    left = "Options",
                    center = "Vote",
                    right = "Back",
                    onLeft = { showMessageOptionsMenu(msg) },
                    onCenter = { showPollVoteMenu(msg) },
                    onRight = { showChatListScreen() },
                )
            }
            MediaType.PAID_MEDIA -> {
                if (msg.isPaidMediaLocked) {
                    softkeyManager.update(
                        left = "Options",
                        center = "Refresh",
                        right = "Back",
                        onLeft = { showMessageOptionsMenu(msg) },
                        onCenter = { handlePaidMediaAction(msg) },
                        onRight = { showChatListScreen() },
                    )
                } else {
                    softkeyManager.update(
                        left = "Options",
                        center = "View",
                        right = "Back",
                        onLeft = { showMessageOptionsMenu(msg) },
                        onCenter = { openMediaViewer(msg) },
                        onRight = { showChatListScreen() },
                    )
                }
            }
            else -> {
                val isReadingAloud = ttsPlaying == msg.chatId to msg.id
                softkeyManager.update(
                    left = "Options",
                    center = if (isReadingAloud) getString(R.string.mcp_tts_stop) else "Compose",
                    right = "Back",
                    onLeft = { showMessageOptionsMenu(msg) },
                    onCenter = { if (isReadingAloud) stopTts(msg) else etComposeInput?.requestFocus() },
                    onRight = { showChatListScreen() },
                )
            }
        }
        updateActiveCallOverlay()
    }

    private fun handleMessageActionClick(msg: MessageModel) {
        when (msg.mediaType) {
            MediaType.VOICE, MediaType.AUDIO -> handlePlayVoiceMessage(msg)
            MediaType.DOCUMENT -> openDocument(msg)
            MediaType.CONTACT -> featureMenus.contact(msg)
            MediaType.LOCATION -> LocationHelper.openInOrganicMaps(this, msg.latitude, msg.longitude)
            MediaType.PHOTO, MediaType.VIDEO, MediaType.ANIMATION, MediaType.STICKER -> openMediaViewer(msg)
            MediaType.POLL -> showPollVoteMenu(msg)
            MediaType.PAID_MEDIA -> handlePaidMediaAction(msg)
            else -> showMessageOptionsMenu(msg)
        }
    }

    private fun handlePaidMediaAction(msg: MessageModel) {
        if (msg.isPaidMediaLocked) {
            showPaidMediaUnlockConfirmation(msg)
        } else {
            openMediaViewer(msg)
        }
    }

    private fun showPaidMediaUnlockConfirmation(msg: MessageModel) {
        commitActiveInputEngines()
        showToast("Checking Stars price…")
        telegramManager.quotePaidMedia(msg.chatId, msg.id) { quote, error ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (quote == null) {
                    showToast(error ?: "Unable to load payment", isError = true)
                } else {
                    val dialog =
                        AlertDialog.Builder(this)
                            .setTitle("Unlock paid media")
                            .setMessage("Pay ${quote.stars} Telegram Stars to unlock this media?")
                            .setPositiveButton("Pay ${quote.stars} Stars") { _, _ ->
                                attemptPaidMediaPurchase(msg, quote, isRecoveryRetry = false)
                            }
                            .setNegativeButton("Cancel", null)
                            .create()
                    configureDpadAlertDialog(dialog)
                    dialog.show()
                }
            }
        }
    }

    private fun attemptPaidMediaPurchase(
        msg: MessageModel,
        quote: TelegramManager.PaidMediaQuote,
        isRecoveryRetry: Boolean,
    ) {
        showToast("Processing payment…")
        telegramManager.purchasePaidMediaWithResult(quote) { result ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (result) {
                    is TelegramManager.PaidMediaPurchaseResult.Success -> {
                        clearPendingPaidMediaRecovery()
                        showToast("Payment completed. Refreshing media…")
                    }
                    is TelegramManager.PaidMediaPurchaseResult.Failure -> {
                        when (result.kind) {
                            TelegramManager.PaidMediaPaymentErrorKind.INSUFFICIENT_STARS -> {
                                pendingPaidMediaRecovery =
                                    PendingPaidMediaRecovery(
                                        quote = quote,
                                        message = msg,
                                        sourceChat = activeChat,
                                    )
                                showInsufficientStarsDialog(msg, quote)
                            }
                            TelegramManager.PaidMediaPaymentErrorKind.QUOTE_EXPIRED -> {
                                clearPendingPaidMediaRecovery()
                                if (isRecoveryRetry) {
                                    showPaidMediaUnlockConfirmation(msg)
                                } else {
                                    showToast(result.message, isError = true)
                                }
                            }
                            else -> {
                                showToast(result.message, isError = true)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun showInsufficientStarsDialog(
        msg: MessageModel,
        quote: TelegramManager.PaidMediaQuote,
    ) {
        val starUnit = if (quote.stars == 1L) "Star" else "Stars"
        val dialog =
            AlertDialog.Builder(this)
                .setTitle("Insufficient Stars Balance")
                .setMessage(
                    "Your Telegram Stars balance is too low to unlock this media.\n\n" +
                        "Required: ${quote.stars} $starUnit.\n" +
                        "Top up Stars with @${TelegramManager.PREMIUM_BOT_USERNAME}, then return here to complete the unlock.",
                )
                .setPositiveButton("Top Up Stars") { _, _ ->
                    pendingPaidMediaRecovery =
                        PendingPaidMediaRecovery(
                            quote = quote,
                            message = msg,
                            sourceChat = activeChat,
                        )
                    openPremiumBotForStarsTopUp()
                }
                .setNegativeButton("Cancel") { _, _ ->
                    clearPendingPaidMediaRecovery()
                }
                .setOnCancelListener {
                    clearPendingPaidMediaRecovery()
                }
                .create()
        configureDpadAlertDialog(dialog)
        dialog.show()
    }

    private fun openPremiumBotForStarsTopUp() {
        showToast("Opening @${TelegramManager.PREMIUM_BOT_USERNAME}…")
        telegramManager.openPremiumBotChat { botChat, error ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (botChat != null) {
                    pendingPaidMediaRecovery = pendingPaidMediaRecovery?.copy(botChatId = botChat.id)
                    openConversation(botChat)
                } else {
                    showToast(error ?: "Could not open @${TelegramManager.PREMIUM_BOT_USERNAME}", isError = true)
                }
            }
        }
    }

    private fun returnFromPaidMediaTopUpIfActive(currentChat: ChatModel?): Boolean {
        val recovery = pendingPaidMediaRecovery ?: return false
        val sourceChat = recovery.sourceChat ?: return false
        if (currentChat == null || recovery.botChatId == null || currentChat.id != recovery.botChatId) {
            return false
        }
        openConversation(sourceChat, targetMessageId = recovery.quote.messageId)
        return true
    }

    private fun maybePromptPaidMediaRetry(chat: ChatModel) {
        val recovery = pendingPaidMediaRecovery ?: return
        val botId = recovery.botChatId ?: return
        if (chat.id != recovery.quote.chatId || chat.id == botId) return
        pendingPaidMediaRecovery = recovery.copy(botChatId = null)
        showPaidMediaRetryDialog(recovery.message, recovery.quote)
    }

    private fun showPaidMediaRetryDialog(
        msg: MessageModel,
        quote: TelegramManager.PaidMediaQuote,
    ) {
        val starUnit = if (quote.stars == 1L) "Star" else "Stars"
        val dialog =
            AlertDialog.Builder(this)
                .setTitle("Retry Paid Media Unlock")
                .setMessage("Pay ${quote.stars} Telegram $starUnit to unlock this media?")
                .setPositiveButton("Pay ${quote.stars} $starUnit") { _, _ ->
                    attemptPaidMediaPurchase(msg, quote, isRecoveryRetry = true)
                }
                .setNegativeButton("Cancel") { _, _ ->
                    clearPendingPaidMediaRecovery()
                }
                .setOnCancelListener {
                    clearPendingPaidMediaRecovery()
                }
                .create()
        configureDpadAlertDialog(dialog)
        dialog.show()
    }

    private fun clearPendingPaidMediaRecovery() {
        pendingPaidMediaRecovery = null
    }

    private fun configureDpadAlertDialog(dialog: AlertDialog) {
        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val negativeBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            positiveBtn?.isFocusable = true
            positiveBtn?.isFocusableInTouchMode = true
            negativeBtn?.isFocusable = true
            negativeBtn?.isFocusableInTouchMode = true
            if (positiveBtn != null && negativeBtn != null) {
                positiveBtn.nextFocusLeftId = negativeBtn.id
                positiveBtn.nextFocusUpId = negativeBtn.id
                negativeBtn.nextFocusRightId = positiveBtn.id
                negativeBtn.nextFocusDownId = positiveBtn.id
            }
            positiveBtn?.requestFocus()
        }
    }

    private fun openMediaViewer(
        msg: MessageModel,
        playlist: List<MessageModel> = emptyList(),
        playlistPosition: Int = 0,
        onStepAdjacent: ((Int) -> Boolean)? = null,
    ): MediaViewerDialog {
        commitActiveInputEngines()
        val dialog =
            MediaViewerDialog(
                context = this,
                message = msg,
                messageUpdates = telegramManager.messages,
                playlist = playlist,
                playlistPosition = playlistPosition,
                onStepAdjacent = onStepAdjacent,
                onSaveMedia = { targetMsg ->
                    if (targetMsg.mediaType == MediaType.STICKER) {
                        telegramManager.saveSticker(
                            fileId = targetMsg.mediaFileId,
                            emoji = targetMsg.stickerEmoji,
                            filePath = targetMsg.mediaFilePath,
                        )
                    } else if (targetMsg.mediaType == MediaType.ANIMATION) {
                        telegramManager.saveGif(
                            fileId = targetMsg.mediaFileId,
                            duration = targetMsg.durationSeconds,
                            caption = targetMsg.mediaCaption.ifBlank { targetMsg.text },
                            filePath = targetMsg.mediaFilePath,
                        )
                    }
                    saveMessageToDevice(targetMsg)
                },
                onRequestDownload = { fileId ->
                    telegramManager.downloadFilePriority(fileId)
                    showToast("Prioritizing media download...")
                },
            )
        dialog.show()
        return dialog
    }

    private fun showPollVoteMenu(msg: MessageModel) {
        commitActiveInputEngines()
        if (msg.pollIsClosed) {
            showToast("This poll is closed")
            return
        }
        val options = mutableListOf<MenuOption>()
        msg.pollOptions.forEachIndexed { idx, opt ->
            val mark = if (opt.isChosen) "✓ " else ""
            options.add(
                MenuOption(idx + 1, "${mark}Vote: ${opt.text} (${opt.votePercentage}%)") {
                    telegramManager.votePoll(msg.chatId, msg.id, idx)
                    showToast("Voted for '${opt.text}'")
                },
            )
        }
        if (msg.isOutbound) {
            options.add(
                MenuOption(options.size + 1, "🛑 Close / Stop Poll") {
                    telegramManager.stopPoll(msg.chatId, msg.id)
                    showToast("Poll closed")
                },
            )
        }
        OptionsMenuDialog(this, msg.pollQuestion.ifBlank { "Poll Options" }, options).show()
    }

    private fun handleTranscribeVoiceMessage(msg: MessageModel) {
        showToast("Transcribing voice note...")
        telegramManager.recognizeSpeech(msg.chatId, msg.id) { success, errorMsg ->
            if (!success) {
                showToast(errorMsg ?: "Speech recognition failed", true)
            }
        }
    }

    private val pendingMediaActions = mutableSetOf<Pair<Long, Long>>()

    private fun withDownloadedMedia(
        msg: MessageModel,
        onReady: (MessageModel) -> Unit,
    ) {
        val existing = msg.mediaFilePath
        if (!existing.isNullOrBlank() && File(existing).isFile) {
            onReady(msg)
            return
        }
        if (msg.mediaFileId <= 0) {
            showToast("This attachment has no downloadable file", isError = true)
            return
        }
        val key = msg.chatId to msg.id
        if (!pendingMediaActions.add(key)) return
        showToast("Downloading attachment…")
        lifecycleScope.launch {
            try {
                val path = telegramManager.downloadFileSuspending(msg.mediaFileId)
                if (path != null) onReady(msg.copy(mediaFilePath = path)) else showToast("Download did not complete. Try again.", isError = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "Media download failed", isError = true)
            } finally {
                pendingMediaActions.remove(key)
            }
        }
    }

    private fun openDocument(msg: MessageModel) {
        withDownloadedMedia(msg) { ready ->
            // A GIF sent as a document gets the in-app popup viewer like every
            // other GIF, not a hand-off to an external app that may not exist.
            val readyPath = ready.mediaFilePath
            if (ready.mediaMimeType.equals("image/gif", ignoreCase = true) ||
                (readyPath != null && File(readyPath).extension.equals("gif", ignoreCase = true))
            ) {
                openMediaViewer(ready)
                return@withDownloadedMedia
            }
            try {
                val file = File(requireNotNull(ready.mediaFilePath))
                val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", file)
                val mimeType =
                    ready.mediaMimeType.ifBlank {
                        android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
                    }
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: Exception) {
                showToast("No app can open this attachment. Use Save to Device.", isError = true)
            }
        }
    }

    private fun handlePlayVoiceMessage(msg: MessageModel) {
        stopTts()
        val path = msg.mediaFilePath
        if (path.isNullOrBlank() || !File(path).isFile) {
            withDownloadedMedia(msg) { ready ->
                if (activeChat?.id == ready.chatId) handlePlayVoiceMessage(ready)
            }
            return
        }

        if (voicePlayer.isPlayingPath(path)) {
            // Pause keeps the position: the next tap resumes where it left
            // off instead of restarting the note from zero.
            voicePlayer.pause()
            messageAdapter?.setPausedMessageId(msg.id)
            activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
        } else if (voicePlayer.isPausedPath(path)) {
            resumePausedVoiceMessage(msg)
        } else {
            startVoiceMessagePlayback(msg, path)
        }
    }

    /**
     * The focused voice/audio row for a `4`/`6` seek (phase110 step 1),
     * or null when no seek applies: not the conversation screen, the
     * compose box has focus (digits are T9 input while typing), focus
     * is not on a message row, the row is not voice/audio, or TTS is
     * reading the row aloud.
     */
    private fun focusedVoiceMessage(): MessageModel? {
        if (currentScreen != Screen.CONVERSATION) return null
        if (etComposeInput?.hasFocus() == true) return null
        val focused = currentFocus ?: return null
        val vh = rvMessages?.findContainingViewHolder(focused) ?: return null
        val msg = messageAdapter?.getItemAt(vh.adapterPosition) ?: return null
        if (msg.mediaType != MediaType.VOICE && msg.mediaType != MediaType.AUDIO) return null
        if (ttsPlaying == msg.chatId to msg.id) return null
        return msg
    }

    /**
     * Seek the focused voice/audio row by [deltaMs] (phase110 step 1).
     * Returns true when a seek ran; false leaves the key for the
     * compose engine, exactly as before. A held key repeats DOWN
     * events and scrubs, like the video player's `4`/`6`.
     */
    private fun seekFocusedVoiceMessage(deltaMs: Int): Boolean {
        val msg = focusedVoiceMessage() ?: return false
        val path = msg.mediaFilePath ?: return false
        if (!voicePlayer.isPlayingPath(path) && !voicePlayer.isPausedPath(path)) return false
        val newPosition = voicePlayer.seekBy(deltaMs)
        if (newPosition < 0) return false
        val totalMs = msg.durationSeconds.coerceAtLeast(0) * 1000
        val positionText = formatElapsedTotal(newPosition, totalMs)
        val spoken = if (totalMs > 0) positionText.replace(" / ", " of ") else positionText.substringBefore(" / ")
        val direction = if (deltaMs < 0) "Back" else "Forward"
        window?.decorView?.announceForAccessibility("$direction 5 seconds, $spoken")
        return true
    }

    /** Resume a paused note from its kept position; on failure clear the row. */
    private fun resumePausedVoiceMessage(msg: MessageModel) {
        val resumed = voicePlayer.resume()
        if (!resumed) {
            messageAdapter?.setPlayingMessageId(null)
            messageAdapter?.setPausedMessageId(null)
            activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
            showToast("Unable to play audio recording", true)
        } else {
            messageAdapter?.setPlayingMessageId(msg.id, voicePlayer.currentSpeed)
            activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
        }
    }

    /** Play a voice note from the start (nothing paused for this path). */
    private fun startVoiceMessagePlayback(
        msg: MessageModel,
        path: String,
    ) {
        messageAdapter?.setPlayingMessageId(msg.id, voicePlayer.currentSpeed)
        val success =
            voicePlayer.play(
                path = path,
                onProgress = { current, total ->
                    messageAdapter?.setPlaybackProgress(msg.id, current, total)
                },
                onError = {
                    messageAdapter?.setPlayingMessageId(null)
                    activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                    showToast("Unable to play audio recording", true)
                },
                onCompletion = {
                    messageAdapter?.setPlayingMessageId(null)
                    activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                },
            )
        if (!success) {
            messageAdapter?.setPlayingMessageId(null)
            activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
            showToast("Unable to play audio recording", true)
        } else {
            activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
        }
    }

    // =========================================================================
    // VOICE RECORDING ON FLIP PHONE (Push-to-Talk / Toggle mode)
    // =========================================================================
    private fun startVoiceRecordingFlow(chat: ChatModel) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_PERM)
            return
        }

        layoutCompose?.visibility = View.GONE
        layoutVoiceRecording?.visibility = View.VISIBLE
        tvRecordTimer?.text = "00:00"

        var errorHandled = false
        val started =
            voiceRecorder.startRecording(
                onTick = { elapsedSec ->
                    val min = elapsedSec / 60
                    val sec = elapsedSec % 60
                    tvRecordTimer?.text = String.format("%02d:%02d", min, sec)
                },
                onError = { error, _ ->
                    errorHandled = true
                    handleVoiceRecordingError(chat, error)
                },
            )

        if (!started) {
            if (!errorHandled) {
                handleVoiceRecordingError(chat, VoiceRecorderError.UNKNOWN)
            }
            return
        }

        layoutVoiceRecording?.announceForAccessibility("Voice recording started")

        // Accessible Flip Phone Softkeys: One press of Center/OK to Stop & Send!
        softkeyManager.update(
            left = "Cancel",
            center = "Stop & Send",
            right = "Discard",
            onLeft = { cancelVoiceRecordingUI(chat) },
            onCenter = { stopAndSendVoiceRecording(chat) },
            onRight = { cancelVoiceRecordingUI(chat) },
        )
    }

    private fun stopAndSendVoiceRecording(chat: ChatModel) {
        val recording = voiceRecorder.stopRecording()
        layoutVoiceRecording?.visibility = View.GONE
        layoutCompose?.visibility = View.VISIBLE

        if (recording != null && recording.file.exists()) {
            telegramManager.sendVoiceNote(chat.id, recording.file.absolutePath, recording.durationSeconds)
            showToast("Sending voice note (${recording.durationSeconds}s)…")
        } else {
            showToast("Recording was too short or empty", true)
        }

        restoreConversationSoftkeys(chat)
    }

    internal fun cancelActiveVoiceOperations(targetChat: ChatModel? = activeChat) {
        dictationJob?.cancel()
        dictationJob = null
        dictationConfig = null
        dictationEngine = null
        stopTts()
        if (pcmRecorder?.isRecording() == true) {
            pcmRecorder?.cancelRecording()
            layoutVoiceRecording?.visibility = View.GONE
            layoutCompose?.visibility = View.VISIBLE
            (targetChat ?: activeChat)?.let { restoreConversationSoftkeys(it) }
        }
        if (voiceRecorder.isRecording()) {
            voiceRecorder.cancelRecording()
            layoutVoiceRecording?.visibility = View.GONE
            layoutCompose?.visibility = View.VISIBLE
            (targetChat ?: activeChat)?.let { restoreConversationSoftkeys(it) }
        }
        voicePlayer.stop()
    }

    private fun cancelVoiceRecordingUI(chat: ChatModel) {
        cancelActiveVoiceOperations(chat)
        showToast("Recording discarded")
    }

    private fun handleVoiceRecordingError(
        chat: ChatModel,
        error: VoiceRecorderError,
    ) {
        val wasRecordingUiVisible = layoutVoiceRecording?.visibility == View.VISIBLE
        cancelActiveVoiceOperations(chat)
        if (wasRecordingUiVisible && layoutVoiceRecording?.visibility == View.VISIBLE) {
            layoutVoiceRecording?.visibility = View.GONE
            layoutCompose?.visibility = View.VISIBLE
            restoreConversationSoftkeys(chat)
        }
        showToast(voiceRecorderErrorMessage(error), true)
    }

    internal fun voiceRecorderErrorMessage(error: VoiceRecorderError): String =
        when (error) {
            VoiceRecorderError.PERMISSION_DENIED ->
                "Microphone permission denied. Enable it in Settings."
            VoiceRecorderError.HARDWARE_UNAVAILABLE ->
                "Microphone is unavailable or in use by another app."
            VoiceRecorderError.ENCODER_FAILURE ->
                "Audio encoder failed. Please try again."
            VoiceRecorderError.STORAGE_ERROR ->
                "Unable to save recording. Check available storage."
            VoiceRecorderError.RUNTIME_ERROR ->
                "Recording interrupted by an audio error. Please try again."
            VoiceRecorderError.UNKNOWN ->
                "Failed to record audio. Please try again."
        }

    // Round video notes (parity A3 step 3): permission first, then the
    // D-pad record dialog; stop (or the 60 s auto-stop) sends.
    private fun startVideoNoteFlow(chat: ChatModel) {
        if (!VideoNoteRecorder.hasPermissions(this)) {
            ActivityCompat.requestPermissions(this, VideoNoteRecorder.requiredPermissions, REQ_VIDEO_NOTE_PERM)
            return
        }
        VideoNoteRecordDialog(
            context = this,
            chatTitle = chat.title,
            onSend = { recording ->
                telegramManager.sendVideoNote(chat.id, recording.file.absolutePath, recording.durationSeconds, recording.length)
                showToast("Sending video note (${recording.durationSeconds}s)…")
            },
            onStatus = { message, isError -> showToast(message, isError) },
        ).show()
    }

    // =========================================================================
    // DICTATION (Phase 4a — MCP speech-to-text into the compose box)
    // =========================================================================
    // Same recording screen as a voice note, new stop action: the clip is
    // transcribed on the configured MCP server and the transcript is inserted
    // at the compose-box cursor. Never auto-sends; the user reviews + Sends.
    // The Call and Center keys route here while dictating via stopRecordingFlow
    // because their key dispatch intercepts recording before the softkeys run.
    private fun startDictationFlow(chat: ChatModel) {
        if (dictationJob?.isActive == true) {
            showToast("Already transcribing…")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_PERM)
            return
        }
        val config = McpStorage.getConfig(this)
        // B10: engine choice lives in DictationEnginePolicy — MCP server
        // when configured, on-device Vosk when its model is downloaded,
        // otherwise explain and open settings as before. The engine is
        // decided at record start because the clip format differs:
        // server clips are AAC, on-device clips are raw PCM.
        val modelDir =
            java.io.File(
                filesDir,
                "${DictationEnginePolicy.MODEL_DIR}/${DictationEnginePolicy.MODEL_NAME}",
            )
        val modelReady =
            DictationEnginePolicy.modelReady(
                DictationEnginePolicy.MODEL_MARKERS
                    .filter { java.io.File(modelDir, it).isFile }
                    .toSet(),
            )
        val unavailable =
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = McpConfig.isConfigured(config),
                onDeviceModelReady = modelReady,
            )
        if (unavailable != null) {
            showToast(unavailable, true)
            McpSettingsDialog(this, telegramManager.keypadTimeoutMs).show()
            return
        }
        val engine =
            DictationEnginePolicy.decide(
                mcpConfigured = McpConfig.isConfigured(config),
                onDeviceModelReady = modelReady,
            )

        layoutCompose?.visibility = View.GONE
        layoutVoiceRecording?.visibility = View.VISIBLE
        tvRecordTimer?.text = "00:00"

        val onTick: (Int) -> Unit = { elapsedSec ->
            val min = elapsedSec / 60
            val sec = elapsedSec % 60
            tvRecordTimer?.text = String.format("%02d:%02d", min, sec)
        }
        var errorHandled = false
        val started =
            if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
                val recorder = pcmRecorder ?: PcmRecorder(this).also { pcmRecorder = it }
                recorder.startRecording(onTick)
            } else {
                voiceRecorder.startRecording(
                    onTick = onTick,
                    onError = { error, _ ->
                        errorHandled = true
                        handleVoiceRecordingError(chat, error)
                    },
                )
            }

        if (!started) {
            if (!errorHandled) {
                handleVoiceRecordingError(chat, VoiceRecorderError.UNKNOWN)
            }
            return
        }
        dictationEngine = engine
        dictationConfig = if (engine == DictationEnginePolicy.Engine.MCP_SERVER) config else null

        layoutVoiceRecording?.announceForAccessibility("Recording for dictation started")

        softkeyManager.update(
            left = "Cancel",
            center = "Stop & Transcribe",
            right = "Discard",
            onLeft = { cancelDictationUI(chat) },
            onCenter = { stopAndTranscribe(chat) },
            onRight = { cancelDictationUI(chat) },
        )
    }

    private fun stopAndTranscribe(chat: ChatModel) {
        val engine = dictationEngine ?: return
        val config = dictationConfig
        dictationEngine = null
        dictationConfig = null
        val recording =
            if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
                pcmRecorder?.stopRecording()
            } else {
                voiceRecorder.stopRecording()
            }
        layoutVoiceRecording?.visibility = View.GONE
        layoutCompose?.visibility = View.VISIBLE
        restoreConversationSoftkeys(chat)
        if (recording == null || !recording.file.exists()) {
            showToast("Recording was too short or empty", true)
            return
        }
        showToast("Transcribing…")
        dictationJob?.cancel()
        dictationJob =
            lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        if (engine == DictationEnginePolicy.Engine.ON_DEVICE) {
                            val modelDir =
                                java.io.File(
                                    filesDir,
                                    "${DictationEnginePolicy.MODEL_DIR}/${DictationEnginePolicy.MODEL_NAME}",
                                )
                            val stt = deviceStt ?: DeviceStt(modelDir).also { deviceStt = it }
                            McpVoiceInputHelper.transcribeClipOffline(stt, recording.file)
                        } else {
                            McpVoiceInputHelper.transcribeClip(
                                McpClient(HttpUrlConnectionTransport(), config!!),
                                recording.file,
                            )
                        }
                    }
                insertDictationOutcome(outcome)
            }
    }

    private fun insertDictationOutcome(outcome: TranscribeOutcome) {
        when (outcome) {
            is TranscribeOutcome.Success -> {
                val transcript = outcome.result.transcript
                if (transcript.isBlank()) {
                    showToast("Nothing heard — try again", true)
                    return
                }
                val engine = composeInputEngine
                if (engine == null) {
                    showToast("Could not insert dictation", true)
                    return
                }
                val existing = etComposeInput?.text?.toString().orEmpty()
                val start = etComposeInput?.selectionStart ?: existing.length
                val end = etComposeInput?.selectionEnd ?: existing.length
                val plan = McpVoiceInputHelper.planInsert(existing, start, end, transcript)
                engine.insertText(plan.text)
                etComposeInput?.setSelection(plan.cursorOffset.coerceIn(0, etComposeInput?.text?.length ?: plan.cursorOffset))
                etComposeInput?.announceForAccessibility(transcript)
                showToast("Dictation inserted")
            }
            is TranscribeOutcome.Failure -> {
                showToast(mcpFailureLine(outcome.failure), true)
            }
        }
    }

    private fun cancelDictationUI(chat: ChatModel) {
        cancelActiveVoiceOperations(chat)
        showToast("Recording discarded")
    }

    /** Stop the live recording: transcribe it when dictating, send it as a voice note otherwise. */
    private fun stopRecordingFlow(chat: ChatModel) {
        if (dictationEngine != null) {
            stopAndTranscribe(chat)
        } else {
            stopAndSendVoiceRecording(chat)
        }
    }

    // =========================================================================
    // READ ALOUD (Phase 5a — MCP text-to-speech via the `speak_text` tool)
    // =========================================================================
    // One action: the message text (or its media caption) is sent to the
    // configured MCP server, the returned WAV is written to a temp file and
    // played through the shared VoicePlayer. Text on screen stays the
    // source of truth; audio is a reading of it. The mic is never involved.

    /** Plain-language line for an MCP failure, shared by dictation and read-aloud. */
    private fun mcpFailureLine(failure: McpFailure): String =
        when (failure) {
            McpFailure.NotConfigured -> getString(R.string.mcp_not_configured)
            McpFailure.Unreachable -> getString(R.string.mcp_server_unreachable)
            is McpFailure.ServerError -> "Server error (${failure.status})"
            is McpFailure.Protocol -> failure.message
            is McpFailure.ToolError -> failure.text
        }

    private fun readMessageAloud(msg: MessageModel) {
        val text = McpTtsHelper.selectSpeakableText(msg.text, msg.mediaCaption)
        if (text == null) {
            showToast(getString(R.string.mcp_tts_nothing), true)
            return
        }
        speakTextAloud(
            text,
            msg,
            onError = { line -> showToast(line, true) },
        )
    }

    /**
     * Speak [text] through the configured read-aloud source (Phase 5c
     * extraction). [msg] is the message being read, or null for
     * free-standing text (an image description): with a message, playback
     * is tracked in `ttsPlaying` and the message softkeys refresh;
     * without one, only [onDone]/[onError] report back. The length guard
     * and the source selection live here, so every read-aloud — message
     * or description — behaves the same.
     */
    private fun speakTextAloud(
        text: String,
        msg: MessageModel? = null,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        if (McpTtsHelper.isTooLong(text)) {
            onError(getString(R.string.mcp_tts_too_long))
            return
        }
        val source = McpStorage.getTtsSource(this)
        val configured = McpConfig.isConfigured(McpStorage.getConfig(this))
        when (TtsSourceSelector.choose(source, configured, deviceTtsReady == true)) {
            TtsSourceSelector.Choice.SERVER -> startServerSpeakAloud(text, msg, onDone, onError)
            TtsSourceSelector.Choice.DEVICE -> speakTextViaDevice(text, msg, onDone, onError)
            TtsSourceSelector.Choice.NONE -> {
                // Readiness unknown or a stale false, and the source could
                // use the device: probe once before giving up.
                if (source != TtsSource.SERVER && deviceTtsReady != true) {
                    getDeviceTts().ensureReady { available ->
                        deviceTtsReady = available
                        when (TtsSourceSelector.choose(source, configured, available)) {
                            TtsSourceSelector.Choice.DEVICE -> speakTextViaDevice(text, msg, onDone, onError)
                            else -> onTtsUnavailable(source, msg, onError)
                        }
                    }
                } else {
                    onTtsUnavailable(source, msg, onError)
                }
            }
        }
    }

    /**
     * No engine is usable for this source. A message read keeps the 5a
     * behaviour (toast + settings dialog); free-standing text only
     * reports the line to its caller.
     */
    private fun onTtsUnavailable(
        source: TtsSource,
        msg: MessageModel?,
        onError: (String) -> Unit,
    ) {
        if (msg != null) {
            showTtsUnavailable(source)
        } else {
            onError(ttsUnavailableLine(source))
        }
    }

    private fun ttsUnavailableLine(source: TtsSource): String =
        if (source == TtsSource.DEVICE) {
            getString(R.string.mcp_tts_device_unavailable)
        } else {
            getString(R.string.mcp_not_configured)
        }

    /** The 5a server path, unchanged apart from the failure routing. */
    private fun startServerSpeakAloud(
        text: String,
        msg: MessageModel? = null,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        val config = McpStorage.getConfig(this)
        stopTts()
        messageAdapter?.setPlayingMessageId(null)
        showToast(getString(R.string.mcp_tts_reading))
        ttsJob =
            lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        speakText(McpClient(HttpUrlConnectionTransport(), config), text)
                    }
                renderSpeakAloudOutcome(msg, text, outcome, onDone, onError)
            }
    }

    private fun renderSpeakAloudOutcome(
        msg: MessageModel?,
        text: String,
        outcome: TtsOutcome,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        ttsJob = null
        when (outcome) {
            is TtsOutcome.Success -> playSpokenAudio(msg, outcome.result, onDone, onError)
            is TtsOutcome.Failure -> handleSpeakAloudFailure(msg, text, outcome.failure, onDone, onError)
        }
    }

    /**
     * In AUTO, a transport/protocol server failure falls back to the
     * device engine when one is available; anything else reports the
     * failure line exactly as 5a did.
     */
    private fun handleSpeakAloudFailure(
        msg: MessageModel?,
        text: String,
        failure: McpFailure,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val source = McpStorage.getTtsSource(this)
        if (source != TtsSource.AUTO || !isTtsFallbackTrigger(failure)) {
            onError(mcpFailureLine(failure))
            return
        }
        getDeviceTts().ensureReady { available ->
            deviceTtsReady = available
            val choice = TtsSourceSelector.choose(TtsSource.AUTO, true, available, serverFailed = true)
            if (choice == TtsSourceSelector.Choice.DEVICE) {
                speakTextViaDevice(text, msg, onDone, onError)
            } else {
                onError(mcpFailureLine(failure))
            }
        }
    }

    /** Transport/protocol failures may fall back; input errors may not. */
    private fun isTtsFallbackTrigger(failure: McpFailure): Boolean =
        when (failure) {
            McpFailure.NotConfigured -> true
            McpFailure.Unreachable -> true
            is McpFailure.ServerError -> true
            is McpFailure.Protocol -> true
            is McpFailure.ToolError -> false
        }

    /** Speak [text] live through the phone's own TTS engine. */
    private fun speakTextViaDevice(
        text: String,
        msg: MessageModel? = null,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        getDeviceTts().ensureReady { available ->
            deviceTtsReady = available
            if (!available) {
                onError(getString(R.string.mcp_tts_device_unavailable))
                return@ensureReady
            }
            stopTts()
            if (msg != null) {
                ttsPlaying = msg.chatId to msg.id
            }
            showToast(getString(R.string.mcp_tts_reading_device))
            getDeviceTts().speak(
                text,
                onDone = {
                    stopTts(msg)
                    onDone()
                },
                onError = {
                    stopTts(msg)
                    onError("Unable to play speech")
                },
            )
            if (msg != null) {
                activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
            }
        }
    }

    private fun getDeviceTts(): DeviceTts {
        var engine = deviceTts
        if (engine == null) {
            engine = DeviceTts(this)
            deviceTts = engine
        }
        return engine
    }

    /**
     * No engine is usable for this source. DEVICE-only toasts the
     * device line; anything else keeps the 5a behaviour (toast +
     * settings dialog), which is only reachable when no device engine
     * is available either.
     */
    private fun showTtsUnavailable(source: TtsSource) {
        if (source == TtsSource.DEVICE) {
            showToast(getString(R.string.mcp_tts_device_unavailable), true)
        } else {
            showToast(getString(R.string.mcp_not_configured), true)
            McpSettingsDialog(this, telegramManager.keypadTimeoutMs).show()
        }
    }

    /** Write the returned WAV to a temp file and play it through the shared player. */
    private fun playSpokenAudio(
        msg: MessageModel?,
        result: TtsResult,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val dir = StorageManager.getCacheSubdirectory(this, "tts")
        val file = File(dir, "tts-${System.currentTimeMillis()}.wav")
        try {
            file.writeBytes(result.audioBytes)
        } catch (ignored: IOException) {
            onError("Unable to play speech")
            return
        }
        val staleFiles =
            dir.listFiles { candidate -> candidate.isFile && candidate.name != file.name && candidate.name.startsWith("tts-") }
        staleFiles?.forEach { stale -> stale.delete() }
        ttsFile = file
        if (msg != null) {
            ttsPlaying = msg.chatId to msg.id
        }
        val success =
            voicePlayer.play(
                path = file.absolutePath,
                onError = {
                    stopTts(msg)
                    onError("Unable to play speech")
                },
                onCompletion = {
                    stopTts(msg)
                    onDone()
                },
            )
        if (!success) {
            stopTts(msg)
            onError("Unable to play speech")
        } else if (msg != null) {
            activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
        }
    }

    /**
     * Stop a read-aloud in progress: cancel the synthesis job, stop the
     * player only when it is playing the TTS file (never a voice note the
     * user started after the read), delete the temp file. [msg] refreshes
     * that message's softkeys when the caller has it in scope.
     */
    private fun stopTts(msg: MessageModel? = null) {
        ttsJob?.cancel()
        ttsJob = null
        val file = ttsFile
        if (file != null && voicePlayer.isActivePath(file.absolutePath)) {
            voicePlayer.stop()
        }
        deviceTts?.stop()
        file?.delete()
        ttsFile = null
        ttsPlaying = null
        if (msg != null) {
            activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
        }
    }

    // =========================================================================
    // IMAGE DESCRIPTION (Phase 5c — MCP vision via the `describe_image` tool)
    // =========================================================================
    // A received photo is downscaled on the phone and sent to the
    // configured MCP server; the description comes back in a dialog that
    // can read it aloud through the same source as message read-aloud.
    // PHOTO only in v1; the file must already be downloaded — a vision
    // call never silently pulls megabytes on a flip-phone connection.

    /** True when the photo file is already on the device. */
    private fun hasLocalPhotoFile(msg: MessageModel): Boolean {
        val path = FallbackMediaResolver.resolvePath(this, msg.mediaFilePath) ?: return false
        return File(path).exists()
    }

    private fun describeMessageImage(msg: MessageModel) {
        val config = McpStorage.getConfig(this)
        val path = FallbackMediaResolver.resolvePath(this, msg.mediaFilePath)
        val file = path?.let { File(it) }?.takeIf { it.exists() }
        if (file == null) {
            showToast(getString(R.string.mcp_image_not_downloaded), true)
            return
        }
        showToast(getString(R.string.mcp_describing))
        visionJob?.cancel()
        visionJob =
            lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        describeImageFile(McpClient(HttpUrlConnectionTransport(), config), file)
                    }
                visionJob = null
                when (outcome) {
                    is VisionOutcome.Success -> showImageDescription(outcome.result.description)
                    is VisionOutcome.Failure -> {
                        showToast(mcpFailureLine(outcome.failure), true)
                        if (outcome.failure is McpFailure.NotConfigured) {
                            McpSettingsDialog(this@MainActivity, telegramManager.keypadTimeoutMs).show()
                        }
                    }
                }
            }
    }

    private fun showImageDescription(description: String) {
        McpImageDescriptionDialog(
            this,
            description,
            onReadAloud = { text, onDone, onError -> readTextAloud(text, onDone, onError) },
            onStopReading = { stopTts() },
        ).show()
    }

    /**
     * Translate a selected message to English (Phase 5d). One in-flight
     * translation: starting a second cancels the first. A failure shows
     * the shared plain-language line; an unconfigured server also opens
     * the settings dialog, mirroring the read-aloud / describe paths.
     */
    private fun translateMessage(msg: MessageModel) {
        val text = McpTranslateHelper.selectTranslatableText(msg.text, msg.mediaCaption)
        if (text == null) {
            showToast(getString(R.string.mcp_translate_nothing), true)
            return
        }
        if (McpTranslateHelper.isTooLong(text)) {
            showToast(getString(R.string.mcp_translate_too_long), true)
            return
        }
        val config = McpStorage.getConfig(this)
        showToast(getString(R.string.mcp_translating))
        translateJob?.cancel()
        translateJob =
            lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        translateMessageText(McpClient(HttpUrlConnectionTransport(), config), text)
                    }
                translateJob = null
                when (outcome) {
                    is TranslationOutcome.Success -> showTranslation(outcome.result)
                    is TranslationOutcome.Failure -> {
                        showToast(mcpFailureLine(outcome.failure), true)
                        if (outcome.failure is McpFailure.NotConfigured) {
                            McpSettingsDialog(this@MainActivity, telegramManager.keypadTimeoutMs).show()
                        }
                    }
                }
            }
    }

    private fun showTranslation(result: TranslationResult) {
        McpTranslationDialog(
            this,
            result,
            onReadAloud = { text, onDone, onError -> readTextAloud(text, onDone, onError) },
            onStopReading = { stopTts() },
        ).show()
    }

    /**
     * Summarise a selected message to one short summary (Phase 5e). One
     * in-flight summary: starting a second cancels the first. A failure
     * shows the shared plain-language line; an unconfigured server also
     * opens the settings dialog, mirroring the read-aloud / describe /
     * translate paths.
     */
    private fun summarizeMessage(msg: MessageModel) {
        val text = McpSummarizeHelper.selectSummarizableText(msg.text, msg.mediaCaption)
        if (text == null) {
            showToast(getString(R.string.mcp_summarize_nothing), true)
            return
        }
        if (McpSummarizeHelper.isTooLong(text)) {
            showToast(getString(R.string.mcp_summarize_too_long), true)
            return
        }
        val config = McpStorage.getConfig(this)
        showToast(getString(R.string.mcp_summarizing))
        summarizeJob?.cancel()
        summarizeJob =
            lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        summarizeMessageText(McpClient(HttpUrlConnectionTransport(), config), text)
                    }
                summarizeJob = null
                when (outcome) {
                    is SummarizeOutcome.Success -> showSummary(outcome.result)
                    is SummarizeOutcome.Failure -> {
                        showToast(mcpFailureLine(outcome.failure), true)
                        if (outcome.failure is McpFailure.NotConfigured) {
                            McpSettingsDialog(this@MainActivity, telegramManager.keypadTimeoutMs).show()
                        }
                    }
                }
            }
    }

    private fun showSummary(result: SummaryResult) {
        McpSummaryDialog(
            this,
            result,
            onReadAloud = { text, onDone, onError -> readTextAloud(text, onDone, onError) },
            onStopReading = { stopTts() },
        ).show()
    }

    /** Read free-standing text aloud (image descriptions and translations) — no message attached. */
    private fun readTextAloud(
        text: String,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        speakTextAloud(
            text,
            onDone = onDone,
            onError = { line ->
                showToast(line, true)
                onError(line)
            },
        )
    }

    private fun restoreConversationSoftkeys(chat: ChatModel) {
        softkeyManager.update(
            left = "Attach",
            center = "Send",
            right = "Back",
            onLeft = { showAttachMenu(chat) },
            onCenter = { dispatchOutboundMessageWithOptions(chat) },
            onRight = { showChatListScreen() },
        )
        etComposeInput?.requestFocus()
    }

    // =========================================================================
    // LOCATION (GPS on Non-Google Flip Phone + Organic Maps / Google Maps bridge)
    // =========================================================================
    // B3 step 2: refresh loop for Joe's own live shares. Runs only
    // while TDLib reports an active share; cancelled in onDestroy.
    private var liveLocationRefreshJob: Job? = null
    private var liveLocationLastSentAtMillis: Long = 0L

    private fun sendLocationFlow(chat: ChatModel) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQ_LOC_PERM,
            )
            return
        }

        // B3 step 2: one menu for the pin, the live durations, and
        // stopping a share already running in this chat. D-pad list,
        // no touch needed; Back cancels.
        val options = mutableListOf<MenuOption>()
        var nextId = 1
        telegramManager.activeLiveShares.value
            .filter { it.chatId == chat.id }
            .forEach { share ->
                options.add(
                    MenuOption(nextId++, "Stop sharing live location") {
                        telegramManager.stopLiveLocation(share.chatId, share.messageId)
                        showToast("Live location sharing stopped")
                    },
                )
            }
        options.add(
            MenuOption(nextId++, "Send current location") {
                fetchAndSendLocation(chat, livePeriodSeconds = 0)
            },
        )
        options.add(
            MenuOption(nextId++, "Send a venue here...") {
                sendVenueFlow(chat)
            },
        )
        LiveLocationSharePolicy.DURATIONS_SECONDS.forEach { duration ->
            options.add(
                MenuOption(nextId++, LiveLocationSharePolicy.menuLabel(duration)) {
                    fetchAndSendLocation(chat, livePeriodSeconds = duration)
                },
            )
        }
        OptionsMenuDialog(this, "Send location", options).show()
    }

    /**
     * C9: name the place, optionally give its address, then send
     * it as a venue pinned at the phone's current position. Both
     * entries are T9 KeypadTextDialogs; Back at either step sends
     * nothing.
     */
    private fun sendVenueFlow(chat: ChatModel) {
        com.teleflip.app.ui.KeypadTextDialog(this, "Place name") { title ->
            if (title.isBlank()) {
                showToast("Give the place a name first", true)
            } else {
                com.teleflip.app.ui.KeypadTextDialog(
                    this,
                    "Address (empty is OK)",
                ) { address ->
                    showToast("Acquiring GPS position from hardware...")
                    locationHelper.fetchCurrentLocation(
                        onSuccess = { locInfo ->
                            telegramManager.sendVenue(
                                chat.id,
                                locInfo.latitude,
                                locInfo.longitude,
                                locInfo.accuracyMeters,
                                title,
                                address,
                            )
                            showToast("Sending venue…")
                        },
                        onError = { errMsg ->
                            showToast(errMsg, true)
                        },
                    )
                }.show()
            }
        }.show()
    }

    private fun fetchAndSendLocation(
        chat: ChatModel,
        livePeriodSeconds: Int,
    ) {
        showToast("Acquiring GPS position from hardware...")
        locationHelper.fetchCurrentLocation(
            onSuccess = { locInfo ->
                if (livePeriodSeconds > 0) {
                    telegramManager.sendLiveLocation(
                        chat.id,
                        locInfo.latitude,
                        locInfo.longitude,
                        locInfo.accuracyMeters,
                        livePeriodSeconds,
                    )
                    liveLocationLastSentAtMillis = System.currentTimeMillis()
                    ensureLiveLocationRefreshLoop()
                    showToast("Sharing live location…")
                } else {
                    telegramManager.sendLocation(chat.id, locInfo.latitude, locInfo.longitude, locInfo.accuracyMeters)
                    showToast("Sending GPS location…")
                }
            },
            onError = { errMsg ->
                showToast(errMsg, true)
            },
        )
    }

    /**
     * Once-a-minute position refresh for active live shares (battery:
     * fetchCurrentLocation reuses a fresh last-known fix before waking
     * GPS). The loop ends when TDLib reports no active shares, and
     * never edits past a share's expiry.
     */
    private fun ensureLiveLocationRefreshLoop() {
        if (liveLocationRefreshJob?.isActive == true) return
        liveLocationRefreshJob =
            lifecycleScope.launch {
                while (isActive) {
                    delay(LiveLocationSharePolicy.REFRESH_INTERVAL_SECONDS * 1000L)
                    val shares = telegramManager.activeLiveShares.value
                    if (shares.isEmpty()) break
                    val now = System.currentTimeMillis()
                    val due =
                        shares.filter {
                            LiveLocationSharePolicy.shouldRefresh(
                                liveLocationLastSentAtMillis,
                                it.expiresAtMillis,
                                now,
                            )
                        }
                    if (due.isEmpty()) continue
                    locationHelper.fetchCurrentLocation(
                        onSuccess = { locInfo ->
                            val sentAt = System.currentTimeMillis()
                            due.forEach { share ->
                                val remaining = ((share.expiresAtMillis - sentAt) / 1000L).toInt()
                                telegramManager.updateLiveLocation(
                                    share.chatId,
                                    share.messageId,
                                    locInfo.latitude,
                                    locInfo.longitude,
                                    locInfo.accuracyMeters,
                                    remaining,
                                )
                            }
                            liveLocationLastSentAtMillis = sentAt
                        },
                        onError = { /* keep sharing the last pin; retry next minute */ },
                    )
                }
                liveLocationRefreshJob = null
            }
    }

    private fun startReplyToMessage(msg: MessageModel) {
        activeReplyMessage = msg
        activeEditMessage = null
        layoutReplyEditBar?.visibility = View.VISIBLE
        val snippet = msg.text.ifBlank { msg.mediaCaption }.take(35)
        tvReplyEditPreview?.text = "↩ Reply to ${msg.senderName}: $snippet"
        etComposeInput?.requestFocus()
    }

    private fun isCaptionableMedia(msg: MessageModel?): Boolean {
        if (msg == null) return false
        return msg.mediaType == MediaType.PHOTO ||
            msg.mediaType == MediaType.VIDEO ||
            msg.mediaType == MediaType.DOCUMENT ||
            msg.mediaType == MediaType.ANIMATION ||
            msg.mediaType == MediaType.AUDIO
    }

    @androidx.annotation.VisibleForTesting
    internal fun startEditingMessage(msg: MessageModel) {
        activeEditMessage = msg
        activeReplyMessage = null
        layoutReplyEditBar?.visibility = View.VISIBLE
        if (isCaptionableMedia(msg)) {
            tvReplyEditPreview?.text = "✏️ Editing Caption: ${msg.mediaCaption.take(35)}"
            etComposeInput?.setText(msg.mediaCaption)
            etComposeInput?.setSelection(msg.mediaCaption.length)
        } else {
            tvReplyEditPreview?.text = "✏️ Editing: ${msg.text.take(35)}"
            etComposeInput?.setText(msg.text)
            etComposeInput?.setSelection(msg.text.length)
        }
        etComposeInput?.requestFocus()
    }

    private fun clearReplyOrEditMode() {
        val wasEditing = activeEditMessage != null
        activeReplyMessage = null
        activeEditMessage = null
        layoutReplyEditBar?.visibility = View.GONE
        if (wasEditing) {
            etComposeInput?.setText("")
        }
        etComposeInput?.requestFocus()
    }

    private fun updatePinnedMessageBanner(
        chat: ChatModel,
        messagesList: List<MessageModel>,
    ) {
        val pinnedIds = chat.getEffectivePinnedMessageIds()
        if (pinnedIds.isEmpty()) {
            layoutPinnedBanner?.visibility = View.GONE
            return
        }

        layoutPinnedBanner?.visibility = View.VISIBLE
        layoutPinnedBanner?.isFocusable = true
        layoutPinnedBanner?.isClickable = true
        val currentIndex = activePinnedIndexMap.getOrDefault(chat.id, 0)
        val idx = if (currentIndex in pinnedIds.indices) currentIndex else 0
        activePinnedIndexMap[chat.id] = idx

        val targetId = pinnedIds[idx]
        val pinnedMsg = messagesList.find { it.id == targetId }
        val snippet =
            if (pinnedMsg != null) {
                pinnedMsg.text.ifBlank { pinnedMsg.mediaCaption }.ifBlank { "Attachment" }
            } else {
                "Message #$targetId"
            }
        tvPinnedBannerText?.text = "📌 Pinned: $snippet"

        layoutPinnedBanner?.setOnClickListener {
            val currentPinnedIds = chat.getEffectivePinnedMessageIds()
            if (currentPinnedIds.isEmpty()) return@setOnClickListener

            val activeIdx = activePinnedIndexMap.getOrDefault(chat.id, 0) % currentPinnedIds.size
            val currentTargetId = currentPinnedIds[activeIdx]

            val pos = messageAdapter?.getPositionForMessageId(currentTargetId) ?: -1
            if (pos >= 0) {
                focusMessageAt(pos)
            } else {
                pendingTargetMessageId = currentTargetId
                lifecycleScope.launch(Dispatchers.IO) {
                    kotlin.runCatching {
                        withTimeoutOrNull(PINNED_MESSAGE_LOAD_TIMEOUT_MS) {
                            telegramManager.loadMessages(
                                chat.id,
                                fromMessageId = currentTargetId,
                                limit = 50,
                                wholeChatHistory = true,
                            )
                        }
                    }
                }
            }

            val nextIdx = (activeIdx + 1) % currentPinnedIds.size
            activePinnedIndexMap[chat.id] = nextIdx
            val nextTargetId = currentPinnedIds[nextIdx]
            val nextMsg = messagesList.find { it.id == nextTargetId }
            val nextSnippet =
                if (nextMsg != null) {
                    nextMsg.text.ifBlank { nextMsg.mediaCaption }.ifBlank { "Attachment" }
                } else {
                    "Message #$nextTargetId"
                }
            tvPinnedBannerText?.text = "📌 Pinned: $nextSnippet"
        }
    }

    private fun showAttachMenu(chat: ChatModel) {
        commitActiveInputEngines()
        val options = mutableListOf<MenuOption>()
        // Paste is a menu item because this phone has no touch long-press or
        // Ctrl+V: when something is copied, Paste appears at the top of the
        // menu and inserts at the compose cursor.
        val clipboardText =
            (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(this)
                ?.toString()
                .orEmpty()
        if (clipboardText.isNotBlank()) {
            options.add(
                MenuOption(options.size + 1, "📋 Paste") {
                    etComposeInput?.requestFocus()
                    composeInputEngine?.insertText(clipboardText)
                },
            )
        }
        if (chat.chatType == ChatType.DIRECT) {
            options.add(
                MenuOption(options.size + 1, "📞 Call Contact") {
                    initiateCallFlow(chat)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "🎤 Record Voice Message (Push-to-Talk)") {
                startVoiceRecordingFlow(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "⭕ Record Video Note (Round)") {
                startVideoNoteFlow(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🎤 Speech-to-Text (Dictate into Message)") {
                startDictationFlow(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📷 Send Photo / Image") {
                showSendMediaPicker(chat, isPhoto = true)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📹 Send Video or GIF") {
                showSendVideoOrGifPicker(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📎 Send File / Document") {
                showSendMediaPicker(chat, isPhoto = false)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📊 Create Telegram Poll") {
                showCreatePollDialog(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🎲 Send Dice / Game...") {
                showDiceGameMenu(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📍 Send Current GPS Location") {
                sendLocationFlow(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🎞️ Send GIF") {
                showGifStickerPickerDialog(chat, initialIsGif = true)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🎨 Send Sticker") {
                showGifStickerPickerDialog(chat, initialIsGif = false)
            },
        )
        if (chat.chatType == ChatType.BOT || chat.chatType == ChatType.GROUP) {
            options.add(
                MenuOption(options.size + 1, "🤖 Bot Commands") {
                    showBotCommandsMenu(chat)
                },
            )
        }
        if (chat.chatType == ChatType.BOT) {
            options.add(
                MenuOption(options.size + 1, "🌐 Open Mini App") {
                    featureMenus.miniApps.openMain(chat)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "Symbols & Emoji (*)") {
                showSymbolsDialog { sym -> composeInputEngine?.insertSymbol(sym) }
            },
        )
        options.add(
            MenuOption(options.size + 1, "Quick Replies") {
                showQuickRepliesMenu(chat)
            },
        )
        if (chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL) {
            options.add(
                MenuOption(options.size + 1, "🧵 Forum Topics / Threads") {
                    showForumTopicsMenu(chat)
                },
            )
            options.add(
                MenuOption(options.size + 1, "👥 Group Members & Admins") {
                    showGroupMembersMenu(chat)
                },
            )
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupInfoEditPolicy.menuLabel(chat.chatType == ChatType.CHANNEL),
                ) {
                    showGroupInfoEditMenu(chat)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "⏱️ Auto-Delete Timer") {
                showSelfDestructTimerMenu(chat)
            },
        )
        val isMuted = telegramManager.isChatMuted(chat.id)
        val muteLabel = if (isMuted) "🔔 Unmute Notifications" else "🔇 Mute Notifications..."
        options.add(
            MenuOption(options.size + 1, muteLabel) {
                chatMuteBlockedUsersDialogs.showChatMuteDialog(chat.id, isMuted, chat.title)
            },
        )
        options.add(
            MenuOption(options.size + 1, "👤 View Profile / Details") {
                showProfileScreen(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📤 Send Options (Silent / Schedule)") {
                showSendOptionsMenu(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🔍 Search in This Chat") {
                showSearchInChatDialog(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📅 Jump to Date...") {
                showJumpToDateMenu(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🗂️ Shared Media...") {
                sharedMediaDialogs.showCategories(chat.id, chat.title)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📥 Import History from Cloud") {
                showImportCloudHistoryDialog(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "💾 Download Chat to SD Card / Storage...") {
                showExportChatHistoryDialog(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🗑️ Clear Chat History") {
                showClearChatHistoryDialog(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📥 Export Chat History") {
                showChatExportFormatDialog(chat.id, chat.title)
            },
        )
        options.add(MenuOption(options.size + 1, "Send photo album (2–10 photos)") { pickPhotoAlbum(chat) })
        options.add(MenuOption(options.size + 1, "Share a contact") { featureMenus.contactPicker(chat.id) })
        options.add(MenuOption(options.size + 1, "Select / forward / delete messages") { featureMenus.selectMessages(chat) })
        options.add(MenuOption(options.size + 1, "Scheduled messages") { featureMenus.scheduled(chat) })
        options.add(
            MenuOption(options.size + 1, "Send formatted draft") {
                commitActiveInputEngines()
                if (activeEditMessage != null) {
                    showToast("Finish editing before sending a formatted message", true)
                } else {
                    val draft = etComposeInput?.text?.toString().orEmpty()
                    val reply = activeReplyMessage?.id ?: 0
                    featureMenus.formatting(chat.id, draft, reply) {
                        if (activeChat?.id == chat.id && etComposeInput?.text?.toString() == draft && (activeReplyMessage?.id ?: 0) == reply) {
                            etComposeInput?.setText("")
                            clearReplyOrEditMode()
                            telegramManager.saveChatDraft(chat.id, "")
                        }
                    }
                }
            },
        )
        if (chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL) {
            options.add(MenuOption(options.size + 1, "Join group / channel") { featureMenus.join(chat) })
        }
        if (chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL) options.add(MenuOption(options.size + 1, "Leave group / channel") { featureMenus.leave(chat) })
        if (!chat.isSecretChat) {
            options.add(
                MenuOption(options.size + 1, ReportChatPolicy.menuLabel(chat.title)) {
                    showReportChatMenu(chat, longArrayOf())
                },
            )
        }
        OptionsMenuDialog(this, "Attach & Actions", options).show()
    }

    private fun dispatchOutboundMessageWithOptions(
        chat: ChatModel,
        disableNotification: Boolean = false,
        schedulingState: org.drinkless.tdlib.TdApi.MessageSchedulingState? = null,
        disableLinkPreview: Boolean = false,
        effectId: Long = 0L,
    ) {
        commitActiveInputEngines()
        draftSyncJob?.cancel()
        draftSyncJob = null
        val text = etComposeInput?.text?.toString()?.trim() ?: ""
        val editing = activeEditMessage
        val replying = activeReplyMessage
        if (text.isEmpty() && (editing == null || !isCaptionableMedia(editing))) {
            showToast("Please enter a message first")
            etComposeInput?.requestFocus()
            return
        }
        val remainingSlowModeSec = telegramManager.getSlowModeRemainingSeconds(chat.id)
        if (remainingSlowModeSec > 0) {
            val minutes = remainingSlowModeSec / 60
            val secs = remainingSlowModeSec % 60
            val formatted = String.format(java.util.Locale.US, "%02d:%02d", minutes, secs)
            val warningText = "Slow mode is active. Wait $formatted to send next message."
            showToast(warningText, isError = true)
            layoutSlowModeBanner?.announceForAccessibility(warningText)
            return
        }
        if (editing != null) {
            if (isCaptionableMedia(editing)) {
                telegramManager.editMessageCaption(chat.id, editing.id, text) {
                    showToast("Caption edited")
                }
            } else {
                telegramManager.editMessageText(chat.id, editing.id, text) {
                    showToast("Message edited")
                }
            }
            clearReplyOrEditMode()
            etComposeInput?.setText("")
        } else if (replying != null) {
            telegramManager.sendMessage(
                chatId = chat.id,
                text = text,
                replyToMessageId = replying.id,
                disableNotification = disableNotification,
                schedulingState = schedulingState,
                disableLinkPreview = disableLinkPreview,
                effectId = effectId,
            )
            clearReplyOrEditMode()
            etComposeInput?.setText("")
        } else {
            telegramManager.sendMessage(
                chatId = chat.id,
                text = text,
                disableNotification = disableNotification,
                schedulingState = schedulingState,
                disableLinkPreview = disableLinkPreview,
                effectId = effectId,
            )
            etComposeInput?.setText("")
        }

        if (disableNotification && schedulingState != null) {
            showToast("Message scheduled silently")
        } else if (disableNotification) {
            showToast("Sending message silently…")
        } else if (schedulingState != null) {
            showToast("Message scheduled")
        } else if (effectId != 0L) {
            showToast("Sending with message effect ✨")
        }
    }

    private fun showSendOptionsMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, "🔕 Send Silently") {
                dispatchOutboundMessageWithOptions(chat, disableNotification = true)
            },
        )
        options.add(
            MenuOption(2, "📅 Schedule Message") {
                showScheduleTimePickerMenu(chat)
            },
        )
        options.add(
            MenuOption(3, "✉️ Send Normally") {
                dispatchOutboundMessageWithOptions(chat, disableNotification = false)
            },
        )
        // B2 step 2: offer the bare-link send only when the draft
        // holds a link TDLib would preview (never while editing).
        val draft = etComposeInput?.text?.toString().orEmpty()
        if (LinkPreviewSendPolicy.shouldOfferNoPreview(draft, activeEditMessage != null)) {
            options.add(
                MenuOption(options.size + 1, "🔗 Send Without Link Preview") {
                    dispatchOutboundMessageWithOptions(chat, disableLinkPreview = true)
                },
            )
        }
        // B13 slice 2: attach a message effect to this text send.
        // Offered only when TDLib has reported available effects
        // and the draft is a fresh (non-edit) message.
        if (MessageEffectPickerPolicy.shouldOffer(
                telegramManager.availableMessageEffectIds.value,
                draft,
                activeEditMessage != null,
            )
        ) {
            options.add(
                MenuOption(options.size + 1, "✨ Send With Message Effect...") {
                    showMessageEffectPicker(chat)
                },
            )
        }
        OptionsMenuDialog(this, "Send Options", options).show()
    }

    /**
     * B13 slice 2: D-pad list of the effects TDLib says Joe can
     * attach to a text message. Premium effects are labelled and
     * refuse with a toast on a non-Premium account instead of
     * failing the whole send server-side.
     */
    private fun showMessageEffectPicker(chat: ChatModel) {
        telegramManager.messageEffectChoices { entries ->
            runOnUiThread {
                if (entries.isEmpty()) {
                    showToast("No message effects available")
                    return@runOnUiThread
                }
                val userIsPremium = telegramManager.currentUserIsPremium
                val options =
                    entries.mapIndexed { index, entry ->
                        MenuOption(
                            index + 1,
                            MessageEffectPickerPolicy.rowLabel(entry, userIsPremium),
                        ) {
                            if (MessageEffectPickerPolicy.canSend(entry, userIsPremium)) {
                                dispatchOutboundMessageWithOptions(
                                    chat,
                                    effectId = entry.id,
                                )
                            } else {
                                showToast(
                                    "That effect needs Telegram Premium",
                                    isError = true,
                                )
                            }
                        }
                    }
                OptionsMenuDialog(this, "Message Effect", options).show()
            }
        }
    }

    private fun showScheduleTimePickerMenu(chat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        val nowSec = (System.currentTimeMillis() / 1000).toInt()

        options.add(
            MenuOption(1, "In 10 minutes") {
                val sendAtDate = nowSec + 10 * 60
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                dispatchOutboundMessageWithOptions(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(2, "In 30 minutes") {
                val sendAtDate = nowSec + 30 * 60
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                dispatchOutboundMessageWithOptions(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(3, "In 1 hour") {
                val sendAtDate = nowSec + 60 * 60
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                dispatchOutboundMessageWithOptions(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(4, "Tomorrow morning (09:00 AM)") {
                val calendar = java.util.Calendar.getInstance()
                calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
                calendar.set(java.util.Calendar.HOUR_OF_DAY, 9)
                calendar.set(java.util.Calendar.MINUTE, 0)
                calendar.set(java.util.Calendar.SECOND, 0)
                val sendAtDate = (calendar.timeInMillis / 1000).toInt()
                val schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate(sendAtDate, 0)
                dispatchOutboundMessageWithOptions(chat, schedulingState = schedulingState)
            },
        )
        options.add(
            MenuOption(5, "Custom delay (minutes)") {
                showCustomScheduleDelayDialog(chat)
            },
        )
        OptionsMenuDialog(this, "Schedule Message", options).show()
    }

    private fun showCustomScheduleDelayDialog(chat: ChatModel) {
        com.teleflip.app.ui.KeypadTextDialog(this, "Schedule delay in minutes", numeric = true) { value ->
            val minutes = value.trim().toLongOrNull()
            val now = System.currentTimeMillis() / 1000
            if (minutes == null || minutes !in 1..525600 || now + minutes * 60 > Int.MAX_VALUE) {
                showToast("Choose 1–525600 minutes")
            } else {
                dispatchOutboundMessageWithOptions(chat, schedulingState = org.drinkless.tdlib.TdApi.MessageSchedulingStateSendAtDate((now + minutes * 60).toInt(), 0))
            }
        }.show()
    }

    /** Dice games (parity queue C8): pick a game, Telegram rolls it. */
    private fun showDiceGameMenu(chat: ChatModel) {
        val options =
            DiceGamePolicy.games.mapIndexed { index, game ->
                MenuOption(index + 1, DiceGamePolicy.menuLabel(game)) {
                    telegramManager.sendDice(chat.id, game.emoji)
                    showToast("${game.emoji} ${game.name} sent — rolling!")
                }
            }
        OptionsMenuDialog(this, "Dice / Games", options).show()
    }

    private fun showCreatePollDialog(chat: ChatModel) {
        commitActiveInputEngines()
        PollDialog(
            context = this,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onCreatePoll = { question, pollOptions, isAnonymous, isQuiz, correctIndex, explanation, allowsMultipleAnswers ->
                telegramManager.sendPoll(
                    chatId = chat.id,
                    question = question,
                    options = pollOptions,
                    isAnonymous = isAnonymous,
                    isQuiz = isQuiz,
                    correctOptionIndex = correctIndex,
                    explanation = explanation,
                    allowsMultipleAnswers = allowsMultipleAnswers,
                )
                showToast(if (isQuiz) "Quiz published!" else "Poll published!")
            },
        ).show()
    }

    private fun showSendVideoOrGifPicker(chat: ChatModel) {
        val searchDirs =
            listOf(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            )
        val allowedExts = setOf("mp4", "mkv", "webm", "3gp", "gif")
        val recentFiles =
            searchDirs
                .filterNotNull()
                .filter { it.exists() && it.isDirectory }
                .flatMap { dir ->
                    dir.walkTopDown().maxDepth(2).filter { f ->
                        f.isFile && f.extension.lowercase() in allowedExts
                    }.toList()
                }
                .sortedByDescending { it.lastModified() }
                .take(7)

        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, "📂 Browse System Videos / GIFs...") {
                try {
                    videoPickerLauncher.launch(pickerIntent("video/*"))
                } catch (e: Exception) {
                    showToast("System video picker unavailable", isError = true)
                }
            },
        )
        val caption = etComposeInput?.text?.toString()?.trim().orEmpty()
        recentFiles.forEach { file ->
            val isGif = file.extension.equals("gif", ignoreCase = true)
            val icon = if (isGif) "🎞️" else "📹"
            options.add(
                MenuOption(options.size + 1, "$icon ${file.name}") {
                    if (isGif) {
                        telegramManager.sendAnimation(chat.id, file.absolutePath, caption)
                        showToast("Sending GIF: ${file.name}")
                    } else {
                        telegramManager.sendVideo(chat.id, file.absolutePath, 0, caption)
                        showToast("Sending video: ${file.name}")
                    }
                    if (caption.isNotEmpty()) {
                        etComposeInput?.setText("")
                    }
                },
            )
        }
        OptionsMenuDialog(this, "Send Video or GIF", options).show()
    }

    private fun showForumTopicsMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadForumTopics(chat.id) { rawTopics ->
            val topics = ForumTopicNavPolicy.sortTopics(rawTopics)
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(options.size + 1, ForumTopicNavPolicy.allTopicsLabel(chat.activeTopicId)) {
                    // All-topics clears the remembered topic, so the
                    // next open shows this list again (slice 4).
                    ForumTopicMemory.forget(this, chat.id)
                    telegramManager.selectForumTopic(chat.id, ForumTopicNavPolicy.ALL_TOPICS_ID, "")
                    openConversation(
                        chat.copy(
                            isForum = true,
                            activeTopicId = ForumTopicNavPolicy.ALL_TOPICS_ID,
                            activeTopicName = "",
                        ),
                        forceConversation = true,
                    )
                },
            )
            // One row per topic (slice 4): pin/unpin used to sit
            // between every pair of topics, doubling the D-pad
            // travel; it now lives in its own submenu below.
            // A hidden General topic is not an openable row
            // (slice 5b); its show/hide row sits below instead.
            val visibleTopics = ForumTopicGatePolicy.visibleTopics(topics)
            visibleTopics.forEach { topic ->
                options.add(
                    MenuOption(
                        options.size + 1,
                        ForumTopicNavPolicy.topicLabel(topic, chat.activeTopicId),
                    ) {
                        ForumTopicMemory.remember(this, chat.id, topic.topicId, topic.name)
                        telegramManager.selectForumTopic(chat.id, topic.topicId, topic.name)
                        val updatedChat =
                            chat.copy(
                                isForum = true,
                                activeTopicId = topic.topicId,
                                activeTopicName = if (topic.topicId == 0L) "" else topic.name,
                            )
                        openConversation(updatedChat)
                    },
                )
            }
            if (visibleTopics.isNotEmpty()) {
                options.add(
                    MenuOption(options.size + 1, ForumTopicRecallPolicy.pinMenuLabel()) {
                        showForumTopicPinMenu(chat, visibleTopics)
                    },
                )
            }
            ForumTopicGatePolicy.generalTopic(topics)?.let { general ->
                options.add(
                    MenuOption(
                        options.size + 1,
                        ForumTopicGatePolicy.generalHideToggleLabel(general),
                    ) {
                        telegramManager.setGeneralTopicHidden(
                            chat.id,
                            hidden = !general.isHidden,
                        ) { nowHidden, errorMsg ->
                            if (errorMsg != null) {
                                showToast(errorMsg, isError = true)
                            } else {
                                showToast(ForumTopicGatePolicy.generalHiddenToast(nowHidden))
                                showForumTopicsMenu(chat)
                            }
                        }
                    },
                )
            }
            options.add(
                MenuOption(options.size + 1, "➕ Create New Topic Thread") {
                    promptNewForumTopicName(chat)
                },
            )
            OptionsMenuDialog(this, "🧵 Forum Topics (${chat.title})", options).show()
        }
    }

    /**
     * Create-topic flow (slice 5): type a name on the keypad,
     * pick an icon colour, then create. The old row silently
     * used the compose draft or invented "Discussion #N".
     */
    private fun promptNewForumTopicName(chat: ChatModel) {
        com.teleflip.app.ui.KeypadTextDialog(
            this,
            "Name for the new topic",
            submitLabel = "Next",
        ) { typed ->
            val error = ForumTopicCreatePolicy.nameError(typed)
            if (error != null) {
                showToast(error, true)
                promptNewForumTopicName(chat)
            } else {
                showForumTopicColourMenu(chat, ForumTopicCreatePolicy.normalizeName(typed))
            }
        }.show()
    }

    private fun showForumTopicColourMenu(
        chat: ChatModel,
        name: String,
    ) {
        val options =
            ForumTopicCreatePolicy.iconColours.mapIndexed { idx, choice ->
                MenuOption(idx + 1, choice.label) {
                    showToast(ForumTopicCreatePolicy.creatingLabel(name))
                    telegramManager.createForumTopic(chat.id, name, iconColour = choice.colour) { created, error ->
                        if (created == null) {
                            showToast(error ?: "Could not create topic", isError = true)
                            return@createForumTopic
                        }
                        showToast("Created topic: ${created.name}")
                        ForumTopicMemory.remember(this, chat.id, created.topicId, created.name)
                        val updatedChat = chat.copy(isForum = true, activeTopicId = created.topicId, activeTopicName = created.name)
                        openConversation(updatedChat)
                    }
                }
            }
        OptionsMenuDialog(this, ForumTopicCreatePolicy.colourMenuTitle(name), options).show()
    }

    /** Pin/unpin submenu: one row per topic, then back to the list. */
    private fun showForumTopicPinMenu(
        chat: ChatModel,
        topics: List<com.teleflip.app.model.ForumTopicModel>,
    ) {
        val options = mutableListOf<MenuOption>()
        topics.forEach { topic ->
            options.add(
                MenuOption(options.size + 1, ForumTopicRecallPolicy.pinToggleLabel(topic)) {
                    telegramManager.toggleForumTopicPin(chat.id, topic.topicId, topic.isPinned) { isNowPinned, errorMsg ->
                        if (errorMsg != null) {
                            showToast(errorMsg)
                        } else {
                            val actionStr = if (isNowPinned) "Pinned" else "Unpinned"
                            showToast("$actionStr topic: ${topic.name}")
                            showForumTopicsMenu(chat)
                        }
                    }
                },
            )
        }
        OptionsMenuDialog(this, ForumTopicRecallPolicy.pinMenuLabel(), options).show()
    }

    private fun showGroupMembersMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadGroupMembers(chat.id) { members, error ->
            if (error != null) showToast(error, isError = true)
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "➕ Add Member to Group") {
                    showAddMemberToGroupMenu(chat)
                },
            )
            options.add(
                MenuOption(2, "🚫 Banned Members") {
                    showBannedMembersMenu(chat)
                },
            )
            options.add(
                MenuOption(3, "🔗 Invite Links") {
                    showInviteLinksMenu(chat)
                },
            )
            options.add(
                MenuOption(4, "🙋 Join Requests") {
                    showJoinRequestsMenu(chat)
                },
            )
            options.add(
                MenuOption(5, "📊 Statistics") {
                    showChatStatisticsMenu(chat)
                },
            )
            options.add(
                MenuOption(6, "🚀 Boosts & Giveaways") {
                    showChatBoostMenu(chat)
                },
            )
            members.forEachIndexed { idx, member ->
                val badge =
                    when {
                        member.isCreator -> "👑 Owner"
                        member.isAdmin -> "🛡️ Admin"
                        else -> "👤 Member"
                    }
                options.add(
                    MenuOption(idx + 7, "${member.name} ($badge • ${member.status})") {
                        showMemberAdminActionsMenu(chat, member)
                    },
                )
            }
            OptionsMenuDialog(this, "👥 Members (${members.size})", options).show()
        }
    }

    private fun showGroupInfoEditMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadGroupInfo(chat.id) { info, error ->
            when {
                info == null -> showToast(error ?: "Could not load group info", true)
                !info.canEdit && !info.canManagePermissions ->
                    showToast(
                        "You need the Change info permission to edit this chat",
                        true,
                    )
                else -> {
                    val options =
                        if (info.canEdit) {
                            groupInfoEditOptions(chat, info)
                        } else {
                            mutableListOf()
                        }
                    if (info.canManagePermissions && info.permissions != null) {
                        options.add(
                            MenuOption(options.size + 1, "🔐 Member Permissions...") {
                                showGroupPermissionsMenu(chat, info)
                            },
                        )
                    }
                    OptionsMenuDialog(this, "Edit Info: ${info.title}", options).show()
                }
            }
        }
    }

    /** Title/description/photo rows, offered only with the change-info right. */
    private fun groupInfoEditOptions(
        chat: ChatModel,
        info: GroupInfoEditPolicy.Info,
    ): MutableList<MenuOption> {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, "✏️ Edit Title") {
                com.teleflip.app.ui.KeypadTextDialog(
                    this,
                    "Group title",
                    initial = info.title,
                ) { value ->
                    telegramManager.updateGroupTitle(chat.id, value) { ok, err ->
                        if (ok) {
                            showToast("Title updated")
                        } else {
                            showToast(err ?: "Could not change the title", true)
                        }
                    }
                }.show()
            },
        )
        options.add(
            MenuOption(options.size + 1, "✏️ Edit Description") {
                com.teleflip.app.ui.KeypadTextDialog(
                    this,
                    "Group description (empty clears it)",
                    initial = info.description,
                ) { value ->
                    telegramManager.updateGroupDescription(
                        chat.id,
                        value,
                    ) { ok, err ->
                        if (ok) {
                            showToast("Description updated")
                        } else {
                            showToast(
                                err ?: "Could not change the description",
                                true,
                            )
                        }
                    }
                }.show()
            },
        )
        options.add(
            MenuOption(
                options.size + 1,
                GroupInfoEditPolicy.photoMenuLabel(info.hasPhoto),
            ) {
                pendingGroupPhotoChatId = chat.id
                try {
                    groupPhotoPickerLauncher.launch(pickerIntent("image/*"))
                } catch (e: Exception) {
                    pendingGroupPhotoChatId = 0L
                    showToast(
                        "System file picker unavailable on this device",
                        true,
                    )
                }
            },
        )
        if (info.hasPhoto) {
            options.add(
                MenuOption(options.size + 1, "🗑️ Remove Photo") {
                    telegramManager.removeGroupPhoto(chat.id) { ok, err ->
                        if (ok) {
                            showToast("Photo removed")
                        } else {
                            showToast(err ?: "Could not remove the photo", true)
                        }
                    }
                },
            )
        }
        return options
    }

    /**
     * C1 slice 3: one toggle row per member permission. Picking a
     * row flips it, then the menu reloads from TDLib so what Joe
     * sees is the state that actually landed.
     */
    private fun showGroupPermissionsMenu(
        chat: ChatModel,
        info: GroupInfoEditPolicy.Info,
        page: Int = 0,
    ) {
        val permissions = info.permissions
        if (permissions == null) {
            showToast("Member permissions are unavailable", true)
            return
        }
        val options =
            GroupInfoEditPolicy.PermissionKey.values().mapIndexed { index, key ->
                val allowed = permissions.isAllowed(key)
                MenuOption(
                    index + 1,
                    GroupInfoEditPolicy.permissionMenuLabel(key, allowed),
                ) {
                    telegramManager.updateGroupPermission(chat.id, key, !allowed) { ok, err ->
                        if (ok) {
                            showToast(
                                "${key.label}: ${if (!allowed) "allowed" else "not allowed"}",
                            )
                            telegramManager.loadGroupInfo(chat.id) { fresh, _ ->
                                if (fresh != null && fresh.canManagePermissions) {
                                    showGroupPermissionsMenu(chat, fresh, key.ordinal / 9)
                                }
                            }
                        } else {
                            showToast(
                                err ?: "Could not change member permissions",
                                true,
                            )
                        }
                    }
                }
            }
        OptionsMenuDialog(this, "Member Permissions: ${info.title}", options, page).show()
    }

    private fun showMemberAdminActionsMenu(
        chat: ChatModel,
        member: com.teleflip.app.model.GroupMember,
    ) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, "💬 Message ${member.name}") {
                telegramManager.resolveAndCreateChat(member.name) { directChat, _ ->
                    if (directChat != null) openConversation(directChat)
                }
            },
        )
        if (!member.isCreator) {
            val adminActionLabel = if (member.isAdmin) "🛡️ Demote from Admin" else "🛡️ Promote to Admin"
            options.add(
                MenuOption(options.size + 1, adminActionLabel) {
                    telegramManager.setChatMemberAdminRole(chat.id, member.userId, !member.isAdmin) { success ->
                        showToast(if (success) "Member role updated" else "Could not change member role", isError = !success)
                    }
                },
            )
            options.add(
                MenuOption(options.size + 1, "🚫 Remove from ${chat.title}") {
                    telegramManager.removeChatMember(chat.id, member.userId) { success ->
                        showToast(if (success) "Removed ${member.name}" else "Could not remove member", isError = !success)
                    }
                },
            )
            options.add(
                MenuOption(options.size + 1, "⛔ Ban from ${chat.title}...") {
                    showBanConfirmMenu(chat, member)
                },
            )
        }
        OptionsMenuDialog(this, member.name, options).show()
    }

    /** C2: D-pad confirm before a ban, since it blocks rejoining. */
    private fun showBanConfirmMenu(
        chat: ChatModel,
        member: com.teleflip.app.model.GroupMember,
    ) {
        val options =
            listOf(
                MenuOption(1, "⛔ Ban ${member.name} permanently") {
                    telegramManager.banChatMember(chat.id, member.userId) { ok, err ->
                        showToast(
                            if (ok) "Banned ${member.name}" else err ?: "Could not ban member",
                            isError = !ok,
                        )
                    }
                },
                MenuOption(2, "Cancel") {},
            )
        OptionsMenuDialog(
            this,
            MemberBanPolicy.banConfirmTitle(member.name, chat.title),
            options,
        ).show()
    }

    /** C2: banned list with per-person unban; basic groups explain. */
    private fun showBannedMembersMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadBannedMembers(chat.id) { members, error ->
            if (error != null) {
                showToast(error, isError = true)
                return@loadBannedMembers
            }
            if (members.isEmpty()) {
                showToast("No banned members in ${chat.title}")
                return@loadBannedMembers
            }
            val options =
                members.mapIndexed { idx, member ->
                    MenuOption(
                        idx + 1,
                        "⛔ ${member.name} (${MemberBanPolicy.bannedUntilLabel(member.bannedUntilDate)})",
                    ) {
                        showUnbanConfirmMenu(chat, member)
                    }
                }
            OptionsMenuDialog(this, "🚫 Banned (${members.size})", options).show()
        }
    }

    private fun showUnbanConfirmMenu(
        chat: ChatModel,
        member: com.teleflip.app.model.GroupMember,
    ) {
        val options =
            listOf(
                MenuOption(1, "✅ Unban ${member.name}") {
                    telegramManager.unbanChatMember(chat.id, member.userId) { ok, err ->
                        showToast(
                            if (ok) "Unbanned ${member.name}" else err ?: "Could not unban member",
                            isError = !ok,
                        )
                    }
                },
                MenuOption(2, "Cancel") {},
            )
        OptionsMenuDialog(
            this,
            MemberBanPolicy.unbanConfirmTitle(member.name, chat.title),
            options,
        ).show()
    }

    /** C3: own invite links, create, copy, revoke — D-pad menus. */
    private fun showInviteLinksMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadInviteLinks(chat.id) { links, error ->
            if (error != null) {
                showToast(error, isError = true)
                return@loadInviteLinks
            }
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "➕ Create Invite Link...") {
                    com.teleflip.app.ui.KeypadTextDialog(
                        this,
                        "Link name (optional, empty is fine)",
                    ) { value ->
                        telegramManager.createInviteLink(chat.id, value) { info, err ->
                            if (info != null) {
                                copyInviteLink(info.link)
                                showToast("Invite link created and copied")
                                showInviteLinkActionsMenu(chat, info)
                            } else {
                                showToast(err ?: "Could not create invite link", true)
                            }
                        }
                    }.show()
                },
            )
            links.forEachIndexed { idx, info ->
                options.add(
                    MenuOption(
                        idx + 2,
                        "🔗 ${InviteLinkPolicy.linkLabel(info)}",
                    ) {
                        showInviteLinkActionsMenu(chat, info)
                    },
                )
            }
            OptionsMenuDialog(
                this,
                "🔗 Invite Links (${links.size})",
                options,
            ).show()
        }
    }

    private fun showInviteLinkActionsMenu(
        chat: ChatModel,
        info: InviteLinkPolicy.InviteLinkInfo,
    ) {
        val options =
            listOf(
                MenuOption(1, "📋 Copy Link") {
                    copyInviteLink(info.link)
                    showToast("Invite link copied: ${info.link}")
                },
                MenuOption(2, "⛔ Revoke Link...") {
                    showRevokeInviteLinkMenu(chat, info)
                },
                MenuOption(3, "Back to Invite Links") {
                    showInviteLinksMenu(chat)
                },
            )
        OptionsMenuDialog(
            this,
            InviteLinkPolicy.linkLabel(info),
            options,
        ).show()
    }

    private fun showRevokeInviteLinkMenu(
        chat: ChatModel,
        info: InviteLinkPolicy.InviteLinkInfo,
    ) {
        val options =
            listOf(
                MenuOption(1, "⛔ Revoke this link") {
                    telegramManager.revokeInviteLink(chat.id, info.link) { ok, err ->
                        val message =
                            if (ok) {
                                "Invite link revoked"
                            } else {
                                err ?: "Could not revoke invite link"
                            }
                        showToast(message, isError = !ok)
                        if (ok) showInviteLinksMenu(chat)
                    }
                },
                MenuOption(2, "Cancel") {},
            )
        OptionsMenuDialog(
            this,
            InviteLinkPolicy.revokeConfirmTitle(info),
            options,
        ).show()
    }

    /** C5: walk Telegram's report steps with D-pad menus. */
    private fun showReportChatMenu(
        chat: ChatModel,
        messageIds: LongArray,
    ) {
        commitActiveInputEngines()
        val options =
            listOf(
                MenuOption(1, "🚩 Start report") {
                    submitReportStep(chat, ByteArray(0), messageIds, "", 0)
                },
                MenuOption(2, "Cancel") {},
            )
        OptionsMenuDialog(
            this,
            ReportChatPolicy.startTitle(chat.title, messageIds.isNotEmpty()),
            options,
        ).show()
    }

    private fun submitReportStep(
        chat: ChatModel,
        optionId: ByteArray,
        messageIds: LongArray,
        text: String,
        stepCount: Int,
    ) {
        if (stepCount > ReportChatPolicy.MAX_STEPS) {
            showToast(ReportChatPolicy.TOO_MANY_STEPS_MESSAGE, isError = true)
            return
        }
        telegramManager.reportChat(chat.id, optionId, messageIds, text) { step, error ->
            when {
                error != null -> showToast(error, isError = true)
                step == null ->
                    showToast("Could not report this chat", isError = true)
                step is ReportChatPolicy.Step.Done ->
                    showToast(ReportChatPolicy.doneMessage(chat.title))
                step is ReportChatPolicy.Step.ChooseOption ->
                    showReportOptionsMenu(chat, step, messageIds, stepCount)
                step is ReportChatPolicy.Step.EnterText ->
                    showReportTextDialog(chat, step, messageIds, stepCount)
                step is ReportChatPolicy.Step.MessagesRequired ->
                    showToast(
                        ReportChatPolicy.MESSAGES_REQUIRED_MESSAGE,
                        isError = true,
                    )
            }
        }
    }

    private fun showReportOptionsMenu(
        chat: ChatModel,
        step: ReportChatPolicy.Step.ChooseOption,
        messageIds: LongArray,
        stepCount: Int,
    ) {
        if (step.options.isEmpty()) {
            showToast("Telegram offered no report options", isError = true)
            return
        }
        val options =
            step.options.mapIndexed { idx, option ->
                MenuOption(idx + 1, ReportChatPolicy.optionLabel(option)) {
                    submitReportStep(
                        chat,
                        option.id,
                        messageIds,
                        "",
                        stepCount + 1,
                    )
                }
            }
        OptionsMenuDialog(
            this,
            ReportChatPolicy.optionTitle(step.title),
            options,
        ).show()
    }

    private fun showReportTextDialog(
        chat: ChatModel,
        step: ReportChatPolicy.Step.EnterText,
        messageIds: LongArray,
        stepCount: Int,
    ) {
        com.teleflip.app.ui.KeypadTextDialog(
            this,
            ReportChatPolicy.textPrompt(step.isOptional),
        ) { value ->
            val refusal = ReportChatPolicy.textRefusal(value, step.isOptional)
            if (refusal != null) {
                showToast(refusal, isError = true)
            } else {
                submitReportStep(
                    chat,
                    step.optionId,
                    messageIds,
                    value.trim(),
                    stepCount + 1,
                )
            }
        }
    }

    /** C4: pending join requests, approve/decline — D-pad menus. */
    private fun showJoinRequestsMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadJoinRequests(chat.id) { requests, error ->
            if (error != null) {
                showToast(error, isError = true)
                return@loadJoinRequests
            }
            if (requests.isEmpty()) {
                showToast("No join requests waiting for ${chat.title}")
                return@loadJoinRequests
            }
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "✅ Approve All (${requests.size})...") {
                    showProcessAllJoinRequestsMenu(chat, requests.size, true)
                },
            )
            options.add(
                MenuOption(2, "⛔ Decline All (${requests.size})...") {
                    showProcessAllJoinRequestsMenu(chat, requests.size, false)
                },
            )
            requests.forEachIndexed { idx, info ->
                options.add(
                    MenuOption(
                        idx + 3,
                        "🙋 ${JoinRequestPolicy.requestLabel(info)}",
                    ) {
                        showJoinRequestActionsMenu(chat, info)
                    },
                )
            }
            OptionsMenuDialog(
                this,
                "🙋 Join Requests (${requests.size})",
                options,
            ).show()
        }
    }

    /** C6: group/channel statistics as D-pad menu rows. */
    private fun showChatStatisticsMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadChatStatistics(chat.id) { lines, error ->
            if (error != null) {
                showToast(error, isError = true)
                return@loadChatStatistics
            }
            if (lines.isEmpty()) {
                showToast("No statistics for ${chat.title} yet")
                return@loadChatStatistics
            }
            val options =
                lines.mapIndexed { idx, line ->
                    MenuOption(idx + 1, line) {}
                }
            OptionsMenuDialog(
                this,
                "📊 Statistics: ${chat.title}",
                options,
            ).show()
        }
    }

    /**
     * C13/D3: boost level and prepaid giveaways as D-pad
     * rows, with a launch row for each prepaid giveaway.
     */
    private fun showChatBoostMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadChatBoostStatus(chat.id) { lines, prepaid, error ->
            if (error != null) {
                showToast(error, isError = true)
                return@loadChatBoostStatus
            }
            if (lines.isEmpty()) {
                showToast("No boost info for ${chat.title} yet")
                return@loadChatBoostStatus
            }
            val options = mutableListOf<MenuOption>()
            lines.forEach { line ->
                options.add(MenuOption(options.size + 1, line) {})
            }
            prepaid.filter { it.id != 0L }.forEach { giveaway ->
                options.add(
                    MenuOption(
                        options.size + 1,
                        GiveawayLaunchPolicy.launchLabel(giveaway),
                    ) {
                        showGiveawayLaunchMenu(chat, giveaway)
                    },
                )
            }
            OptionsMenuDialog(
                this,
                "🚀 Boosts & Giveaways: ${chat.title}",
                options,
            ).show()
        }
    }

    /** D3: pick how long the giveaway runs before winners. */
    private fun showGiveawayLaunchMenu(
        chat: ChatModel,
        prepaid: GiveawayBoostPolicy.Prepaid,
    ) {
        val options =
            GiveawayLaunchPolicy.durationDays.mapIndexed { idx, days ->
                MenuOption(
                    idx + 1,
                    GiveawayLaunchPolicy.durationLabel(days),
                ) {
                    showGiveawayLaunchConfirm(chat, prepaid, days)
                }
            }
        OptionsMenuDialog(
            this,
            GiveawayLaunchPolicy.launchLabel(prepaid),
            options,
        ).show()
    }

    /** D3: plain-words confirm before anything launches. */
    private fun showGiveawayLaunchConfirm(
        chat: ChatModel,
        prepaid: GiveawayBoostPolicy.Prepaid,
        days: Int,
    ) {
        val options =
            listOf(
                MenuOption(
                    1,
                    GiveawayLaunchPolicy.confirmLabel(prepaid, days),
                ) {},
                MenuOption(2, "✅ Launch giveaway") {
                    val date =
                        GiveawayLaunchPolicy.selectionDate(
                            System.currentTimeMillis() / 1000,
                            days,
                        )
                    telegramManager.launchPrepaidGiveaway(
                        chat.id,
                        prepaid,
                        date,
                    ) { ok, error ->
                        if (ok) {
                            showToast("Giveaway launched in ${chat.title}")
                            showChatBoostMenu(chat)
                        } else {
                            showToast(
                                error ?: "Could not launch giveaway",
                                isError = true,
                            )
                        }
                    }
                },
                MenuOption(3, "✖ Cancel") {},
            )
        OptionsMenuDialog(this, "🎁 Launch giveaway?", options).show()
    }

    /** C11: Premium, Stars balance and gifts as D-pad rows. */
    private fun showPremiumStarsMenu() {
        commitActiveInputEngines()
        telegramManager.loadPremiumStars { lines, error ->
            if (error != null) {
                showToast(error, isError = true)
                return@loadPremiumStars
            }
            if (lines.isEmpty()) {
                showToast("Nothing to show yet")
                return@loadPremiumStars
            }
            val options =
                lines.mapIndexed { idx, line ->
                    MenuOption(idx + 1, line) {}
                }
            OptionsMenuDialog(
                this,
                "💎 Premium, Stars & Gifts",
                options,
            ).show()
        }
    }

    private fun showJoinRequestActionsMenu(
        chat: ChatModel,
        info: JoinRequestPolicy.RequestInfo,
    ) {
        val options =
            listOf(
                MenuOption(1, "✅ Approve...") {
                    showProcessJoinRequestMenu(chat, info, true)
                },
                MenuOption(2, "⛔ Decline...") {
                    showProcessJoinRequestMenu(chat, info, false)
                },
                MenuOption(3, "Back to Join Requests") {
                    showJoinRequestsMenu(chat)
                },
            )
        OptionsMenuDialog(
            this,
            JoinRequestPolicy.requestLabel(info),
            options,
        ).show()
    }

    private fun showProcessJoinRequestMenu(
        chat: ChatModel,
        info: JoinRequestPolicy.RequestInfo,
        approve: Boolean,
    ) {
        val title =
            if (approve) {
                JoinRequestPolicy.approveConfirmTitle(info, chat.title)
            } else {
                JoinRequestPolicy.declineConfirmTitle(info, chat.title)
            }
        val action = if (approve) "✅ Approve" else "⛔ Decline"
        val options =
            listOf(
                MenuOption(1, action) {
                    telegramManager.processJoinRequest(
                        chat.id,
                        info.userId,
                        approve,
                    ) { ok, err ->
                        val name = JoinRequestPolicy.displayName(info)
                        val message =
                            when {
                                ok && approve -> "$name approved"
                                ok -> "$name declined"
                                else -> err ?: "Could not handle join request"
                            }
                        showToast(message, isError = !ok)
                        if (ok) showJoinRequestsMenu(chat)
                    }
                },
                MenuOption(2, "Cancel") {},
            )
        OptionsMenuDialog(this, title, options).show()
    }

    private fun showProcessAllJoinRequestsMenu(
        chat: ChatModel,
        count: Int,
        approve: Boolean,
    ) {
        val action = if (approve) "✅ Approve all" else "⛔ Decline all"
        val options =
            listOf(
                MenuOption(1, action) {
                    telegramManager.processAllJoinRequests(
                        chat.id,
                        approve,
                    ) { ok, err ->
                        val message =
                            when {
                                ok && approve -> "All join requests approved"
                                ok -> "All join requests declined"
                                else -> err ?: "Could not handle join requests"
                            }
                        showToast(message, isError = !ok)
                        if (ok) showJoinRequestsMenu(chat)
                    }
                },
                MenuOption(2, "Cancel") {},
            )
        OptionsMenuDialog(
            this,
            JoinRequestPolicy.processAllConfirmTitle(count, approve, chat.title),
            options,
        ).show()
    }

    private fun copyInviteLink(link: String) {
        val clipboard =
            getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Invite Link", link))
    }

    private fun showAddMemberToGroupMenu(chat: ChatModel) {
        commitActiveInputEngines()
        telegramManager.loadContacts { contacts ->
            val options = mutableListOf<MenuOption>()
            contacts.forEachIndexed { idx, contact ->
                val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { contact.phoneNumber }
                options.add(
                    MenuOption(idx + 1, "👤 Add $name") {
                        telegramManager.addChatMember(chat.id, contact.userId) { success, err ->
                            if (success) {
                                showToast("Added $name to ${chat.title}")
                            } else {
                                showToast("Could not add member: ${err ?: "Failed"}", isError = true)
                            }
                        }
                    },
                )
            }
            if (options.isEmpty()) {
                showToast("No Telegram contacts found")
            } else {
                OptionsMenuDialog(this, "➕ Add Member to ${chat.title}", options).show()
            }
        }
    }

    /**
     * Jump-to-date (parity queue B7): preset rows plus a numeric
     * YYYYMMDD entry, all D-pad driven. The manager resolves the
     * date to a message and merges a history page ending there;
     * the conversation then scrolls to it through the same
     * pending-target path search results use.
     */
    private fun showJumpToDateMenu(chat: ChatModel) {
        commitActiveInputEngines()
        val options = mutableListOf<MenuOption>()
        for (preset in JumpToDatePolicy.PRESETS) {
            options.add(
                MenuOption(options.size + 1, "📅 ${preset.label}") {
                    val epochSec =
                        JumpToDatePolicy.presetEpochSec(
                            preset,
                            System.currentTimeMillis(),
                            java.util.TimeZone.getDefault(),
                        )
                    jumpConversationToDate(chat, epochSec)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "⌨️ Enter date (YYYYMMDD)...") {
                com.teleflip.app.ui.KeypadTextDialog(this, "Jump to date (YYYYMMDD)", numeric = true) { value ->
                    val epochSec =
                        JumpToDatePolicy.parseDateInput(
                            value,
                            System.currentTimeMillis(),
                            java.util.TimeZone.getDefault(),
                        )
                    if (epochSec == null) {
                        showToast("Enter a real past date as YYYYMMDD, e.g. 20260115", isError = true)
                    } else {
                        jumpConversationToDate(chat, epochSec)
                    }
                }.show()
            },
        )
        OptionsMenuDialog(this, "📅 Jump to Date — ${chat.title}", options).show()
    }

    private fun jumpConversationToDate(
        chat: ChatModel,
        epochSec: Int,
    ) {
        showToast("Jumping to date...")
        telegramManager.jumpToDate(chat.id, epochSec) { messageId ->
            if (activeChat?.id != chat.id || currentScreen != Screen.CONVERSATION) return@jumpToDate
            if (messageId == null) {
                showToast("No messages at that date", isError = true)
                return@jumpToDate
            }
            focusConversationMessage(messageId)
        }
    }

    /** Shared-media selection: merge + scroll to the picked message. */
    private fun jumpConversationToMessage(
        chatId: Long,
        messageId: Long,
    ) {
        if (activeChat?.id != chatId || currentScreen != Screen.CONVERSATION) return
        showToast("Jumping to message...")
        telegramManager.jumpToMessage(chatId, messageId) { found ->
            if (activeChat?.id != chatId || currentScreen != Screen.CONVERSATION) return@jumpToMessage
            if (!found) {
                showToast("That message is no longer available", isError = true)
                return@jumpToMessage
            }
            focusConversationMessage(messageId)
        }
    }

    private fun focusConversationMessage(messageId: Long) {
        // If the target is already in the adapter (it was loaded
        // before the jump), the merge emits nothing new, so focus
        // it directly; otherwise the messages collector scrolls
        // to the pending target when the page lands.
        val pos = messageAdapter?.getPositionForMessageId(messageId) ?: -1
        if (pos >= 0) {
            rvMessages?.scrollToPosition(pos)
            focusMessageAt(pos)
        } else {
            pendingTargetMessageId = messageId
            initialConversationScrollDone = true
        }
    }

    private fun showSearchInChatDialog(chat: ChatModel) {
        commitActiveInputEngines()
        SearchInChatDialog(
            context = this,
            chatTitle = chat.title,
            timeoutMs = telegramManager.keypadTimeoutMs,
        ) { query ->
            telegramManager.searchChatMessages(chat.id, query) { results ->
                if (results.isEmpty()) {
                    showToast("No messages found matching \"$query\"")
                } else {
                    val options =
                        results.mapIndexed { idx, res ->
                            val snippet = if (res.text.length > 50) "${res.text.take(50)}..." else res.text
                            MenuOption(idx + 1, "[${res.time}] ${res.senderName}: $snippet") {
                                val pos = messageAdapter?.getPositionForMessageId(res.messageId) ?: -1
                                if (pos != -1) {
                                    rvMessages?.scrollToPosition(pos)
                                    rvMessages?.post {
                                        rvMessages?.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                                    }
                                } else {
                                    showToast("Jumped to message #${res.messageId}")
                                }
                            }
                        }
                    OptionsMenuDialog(this@MainActivity, "Results for \"$query\" (${results.size})", options).show()
                }
            }
        }.show()
    }

    private fun showClearChatHistoryDialog(chat: ChatModel) {
        commitActiveInputEngines()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Clear Chat History?")
            .setMessage("Are you sure you want to delete all messages in \"${chat.title}\"? This action cannot be undone.")
            .setPositiveButton("Clear History") { dialog, _ ->
                dialog.dismiss()
                telegramManager.deleteChatHistory(chat.id, revoke = true) {
                    showToast("Chat history cleared")
                }
            }
            .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun showImportCloudHistoryDialog(chat: ChatModel) {
        commitActiveInputEngines()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("📥 Import History from Cloud")
            .setMessage("Fetch all previous messages and media for \"${chat.title}\" directly from Telegram cloud servers?")
            .setPositiveButton("Import All") { dialog, _ ->
                dialog.dismiss()
                var importJob: Job? = null
                val progressDialog =
                    ChatExportProgressDialog(this) {
                        importJob?.cancel()
                    }
                progressDialog.show()
                importJob =
                    lifecycleScope.launch {
                        try {
                            val result =
                                telegramManager.importChatHistoryFromCloud(
                                    chatId = chat.id,
                                    autoDownloadMedia = true,
                                    onProgress = { loadedMsgs, queuedMedia ->
                                        progressDialog.updateProgress(
                                            ChatExportProgress(
                                                stage = ExportStage.FETCHING_CLOUD_HISTORY,
                                                messagesProcessed = loadedMsgs,
                                                totalMessages = loadedMsgs,
                                                mediaDownloaded = queuedMedia,
                                                totalMedia = queuedMedia,
                                                statusText = "Imported $loadedMsgs messages ($queuedMedia media queued)...",
                                            ),
                                        )
                                    },
                                )
                            progressDialog.dismiss()
                            showToast("✅ Imported ${result.first} messages from cloud (${result.second} media syncing)")
                            val updated = telegramManager.messages.value[chat.id] ?: emptyList()
                            messageAdapter?.submitList(updated)
                            if (updated.isNotEmpty()) {
                                rvMessages?.scrollToPosition(updated.size - 1)
                            }
                        } catch (e: Exception) {
                            progressDialog.dismiss()
                            if (e !is kotlinx.coroutines.CancellationException) {
                                showToast("Failed to import history: ${e.message}")
                            }
                        }
                    }
            }
            .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun showExportChatHistoryDialog(chat: ChatModel) {
        commitActiveInputEngines()
        ChatExportDialog(this, chat.id, chat.title) { options ->
            var exportJob: Job? = null
            val progressDialog =
                ChatExportProgressDialog(this) {
                    exportJob?.cancel()
                }
            progressDialog.show()

            exportJob =
                lifecycleScope.launch {
                    val result =
                        telegramManager.exportChatHistory(
                            chatId = chat.id,
                            chatTitle = chat.title,
                            options = options,
                            onProgress = { progress ->
                                progressDialog.updateProgress(progress)
                            },
                        )
                    if (result.isSuccess) {
                        val exportDir = result.getOrNull()
                        progressDialog.dismiss()
                        val targetName = if (options.targetStorageType == StorageLocationType.SD_CARD) "SD Card" else "Internal Storage"
                        androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle("✅ Chat Downloaded to $targetName")
                            .setMessage("Chat \"${chat.title}\" was successfully exported to:\n\n${exportDir?.absolutePath}\n\nContains messages.html, messages.txt, messages.json, and downloaded media.")
                            .setPositiveButton("OK") { d, _ -> d.dismiss() }
                            .show()
                    } else {
                        progressDialog.dismiss()
                        val err = result.exceptionOrNull()
                        if (err !is kotlinx.coroutines.CancellationException) {
                            showToast("Download failed: ${err?.message}")
                        }
                    }
                }
        }.show()
    }

    private fun showContactsMenu() {
        commitActiveInputEngines()
        telegramManager.loadContacts { contacts ->
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "➕ Add New Contact") {
                    showAddContactDialog()
                },
            )
            contacts.forEachIndexed { idx, contact ->
                val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { contact.phoneNumber }
                val statusIcon = if (contact.isOnline) "🟢" else "👤"
                val phoneSnippet = if (contact.phoneNumber.isNotBlank()) " (${contact.phoneNumber})" else ""
                val lastSeenSuffix =
                    if (!contact.isOnline && contact.lastSeenMillis != null) {
                        " — Last seen ${formatLastSeenMillis(contact.lastSeenMillis, is24Hour = DateFormat.is24HourFormat(this))}"
                    } else {
                        ""
                    }
                options.add(
                    MenuOption(idx + 2, "$statusIcon $name$phoneSnippet$lastSeenSuffix") {
                        val query = contact.phoneNumber.ifBlank { contact.username.ifBlank { contact.userId.toString() } }
                        telegramManager.resolveAndCreateChat(query) { directChat, _ ->
                            if (directChat != null) openConversation(directChat)
                        }
                    },
                )
            }
            OptionsMenuDialog(this, "👥 Contacts (${contacts.size})", options).show()
        }
    }

    private fun showAddContactDialog() {
        commitActiveInputEngines()
        AddContactDialog(this, telegramManager.keypadTimeoutMs) { first, last, phone ->
            telegramManager.addContact(phone, first, last) { success, err ->
                if (success) {
                    showToast("Contact added: $first")
                    telegramManager.resolveAndCreateChat(phone) { directChat, _ ->
                        if (directChat != null) openConversation(directChat)
                    }
                } else {
                    showToast("Error adding contact: ${err ?: "Unknown"}", isError = true)
                }
            }
        }.show()
    }

    /** C12: set/change or remove the account's own profile photo. */
    private fun showProfilePhotoMenu() {
        commitActiveInputEngines()
        val photoId = telegramManager.currentUser.value?.profilePhotoId ?: 0L
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, ProfilePhotoPolicy.pickLabel(photoId)) {
                try {
                    profilePhotoPickerLauncher.launch(pickerIntent("image/*"))
                } catch (e: Exception) {
                    showToast(
                        "System file picker unavailable on this device",
                        true,
                    )
                }
            },
        )
        if (ProfilePhotoPolicy.canRemove(photoId)) {
            options.add(
                MenuOption(options.size + 1, "🗑️ Remove Profile Photo") {
                    AlertDialog.Builder(this)
                        .setTitle("Remove profile photo?")
                        .setMessage(ProfilePhotoPolicy.removeConfirmMessage())
                        .setPositiveButton("Remove") { dialog, _ ->
                            dialog.dismiss()
                            telegramManager.deleteProfilePhoto { ok, err ->
                                if (ok) {
                                    showToast("Profile photo removed")
                                } else {
                                    showToast(
                                        err ?: "Could not remove the profile photo",
                                        true,
                                    )
                                }
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                },
            )
        }
        OptionsMenuDialog(this, "🖼️ Profile Photo", options).show()
    }

    /**
     * D1: move the account to a new phone number. Warning
     * first, then the new number on the numeric keypad, a
     * plain-words confirm, the code Telegram sends to the NEW
     * number, and a retry/resend path on a wrong code. Back
     * cancels at every step; the full number is never shown.
     */
    private fun showChangePhoneFlow() {
        commitActiveInputEngines()
        if (telegramManager.authState.value !is AuthState.Ready) {
            showToast("Log in first, then change the number.", true)
            return
        }
        val current = telegramManager.currentUser.value?.phoneNumber.orEmpty()
        val warning =
            if (current.isBlank()) {
                "This moves your Telegram account to a new phone number."
            } else {
                "This account now uses the number ending " +
                    "${ChangePhonePolicy.maskedLabel(current)}. " +
                    "Changing it moves the account to the new number."
            }
        AlertDialog.Builder(this)
            .setTitle("📞 Change Phone Number")
            .setMessage(
                "$warning\n\nYou will need the new phone nearby: " +
                    "Telegram sends it a code to enter here.",
            )
            .setPositiveButton("Continue") { dialog, _ ->
                dialog.dismiss()
                promptNewPhoneNumber(current)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptNewPhoneNumber(current: String) {
        com.teleflip.app.ui.KeypadTextDialog(
            this,
            "New number with country code (US starts with 1)",
            numeric = true,
            submitLabel = "Next",
        ) { typed ->
            val error = ChangePhonePolicy.newNumberError(typed, current)
            if (error != null) {
                showToast(error, true)
                promptNewPhoneNumber(current)
            } else {
                confirmChangePhone(ChangePhonePolicy.normalize(typed))
            }
        }.show()
    }

    private fun confirmChangePhone(newNumber: String) {
        AlertDialog.Builder(this)
            .setTitle("Send the code?")
            .setMessage(ChangePhonePolicy.confirmMessage(newNumber))
            .setPositiveButton("Send Code") { dialog, _ ->
                dialog.dismiss()
                showToast("Asking Telegram to send the code...")
                telegramManager.startChangePhoneNumber(newNumber) { ok, err ->
                    if (ok) {
                        promptChangePhoneCode(newNumber)
                    } else {
                        showToast(err ?: "Telegram could not send a code.", true)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptChangePhoneCode(newNumber: String) {
        com.teleflip.app.ui.KeypadTextDialog(
            this,
            "Code sent to number ending ${ChangePhonePolicy.maskedLabel(newNumber)}",
            numeric = true,
            submitLabel = "Finish",
        ) { typed ->
            val error = ChangePhonePolicy.codeError(typed)
            if (error != null) {
                showToast(error, true)
                promptChangePhoneCode(newNumber)
            } else {
                telegramManager.checkChangePhoneNumberCode(typed.trim()) { ok, err ->
                    if (ok) {
                        showToast(ChangePhonePolicy.successMessage(newNumber))
                        if (currentScreen == Screen.SETTINGS) renderSettingsScreen()
                    } else {
                        showChangePhoneCodeRetry(newNumber, err)
                    }
                }
            }
        }.show()
    }

    private fun showChangePhoneCodeRetry(
        newNumber: String,
        error: String?,
    ) {
        val options =
            listOf(
                MenuOption(1, "⌨️ Try the Code Again") {
                    promptChangePhoneCode(newNumber)
                },
                MenuOption(2, "✉️ Send a New Code") {
                    telegramManager.resendChangePhoneNumberCode { ok, err ->
                        if (ok) {
                            showToast("A new code is on its way to the new number.")
                            promptChangePhoneCode(newNumber)
                        } else {
                            showToast(err ?: "Telegram could not send a new code.", true)
                        }
                    }
                },
                MenuOption(3, "✖️ Stop for Now") {},
            )
        OptionsMenuDialog(
            this,
            error ?: "That code did not work.",
            options,
        ).show()
    }

    private fun showEditProfileMenu() {
        commitActiveInputEngines()
        EditProfileDialog(this, telegramManager).show()
    }

    private fun showActiveSessionsMenu() {
        commitActiveInputEngines()
        telegramManager.loadActiveSessions { sessions ->
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "🚫 Terminate All Other Sessions") {
                    telegramManager.terminateAllOtherSessions { ok, err ->
                        if (ok) {
                            showToast("All other sessions terminated")
                            showActiveSessionsMenu()
                        } else {
                            showToast("Error: ${err ?: "Failed"}", isError = true)
                        }
                    }
                },
            )
            sessions.forEachIndexed { idx, session ->
                val currentBadge = if (session.isCurrent) " [This Device]" else ""
                val info = "${session.deviceModel} • ${session.platform} • ${session.ip}$currentBadge"
                options.add(
                    MenuOption(idx + 2, "📱 $info") {
                        if (session.isCurrent) {
                            showToast("Current device session cannot be removed")
                        } else {
                            AlertDialog.Builder(this)
                                .setTitle("Stop Session?")
                                .setMessage(
                                    "${session.deviceModel} (${session.platform})\n" +
                                        "${session.appName} ${session.appVersion}\n" +
                                        "IP: ${session.ip}\n" +
                                        "Last active: ${session.activeDate}",
                                )
                                .setPositiveButton("Stop Session") { _, _ ->
                                    telegramManager.terminateSession(session.id) { ok, err ->
                                        if (ok) {
                                            showToast("Session terminated")
                                            showActiveSessionsMenu()
                                        } else {
                                            showToast("Error: ${err ?: "Failed"}", isError = true)
                                        }
                                    }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    },
                )
            }
            OptionsMenuDialog(this, "📱 Active Sessions (${sessions.size})", options).show()
        }
    }

    // =========================================================================
    // Passcode Lock — dialogs + unlock screen live in
    // ui/PasscodeLockDialogs (CODE-01 slice 3). What stays here is the
    // reflection surface the NavigationInterceptorTest suite reaches
    // (passcodeEntry + attemptPasscodeUnlock) and the three host
    // behaviours the helper calls back into.
    // =========================================================================
    @JvmName("attemptPasscodeUnlock")
    internal fun attemptPasscodeUnlock() {
        passcodeLockDialogs.attemptPasscodeUnlock()
    }

    // Post-unlock continuation, verbatim from the old
    // attemptPasscodeUnlock: a pending proxy prompt, share, Telegram
    // link or navigation action runs first; otherwise the chat list
    // or the login screen.
    private fun handlePasscodeUnlocked() {
        if (pendingProxyItem != null) {
            val proxyItem = pendingProxyItem
            pendingProxyItem = null
            ProxySettingsDialog(
                context = this,
                telegramManager = telegramManager,
                initialProxyItem = proxyItem,
                onProxyChanged = {
                    if (currentScreen == Screen.LOGIN) {
                        updateLoginConnectionState(telegramManager.connectionState.value)
                    }
                },
            ).show()
        }
        maybeOpenPendingShare()
        maybeOpenPendingTelegramLink()
        if (pendingTargetChatId != 0L) {
            val targetId = pendingTargetChatId
            pendingTargetChatId = 0L
            pendingNavigationAction = null
            val targetChat =
                telegramManager.chats.value.find { it.id == targetId }
                    ?: ChatModel(
                        id = targetId,
                        title = "Chat #$targetId",
                        lastMessage = "",
                        time = "",
                        unreadCount = 0,
                        chatType = ChatType.DIRECT,
                        avatarLetters = "TG",
                    )
            openConversation(targetChat)
        } else {
            val pending = pendingNavigationAction
            pendingNavigationAction = null
            if (pending != null) {
                pending.invoke()
            } else {
                showMainOrLogin()
            }
        }
    }

    // Shared by the biometric unlock success path (via the host) and
    // the post-unlock continuation above: the chat list when signed
    // in, otherwise the login screen for the current auth state.
    private fun showMainOrLogin() {
        if (telegramManager.authState.value is AuthState.Ready) {
            showChatListScreen()
        } else {
            showLoginScreen(telegramManager.authState.value)
        }
    }

    // "Log Out & Reset" from the forgot-passcode dialog: clear pending
    // navigation state, clear the passcode, sign out, and show login.
    private fun handlePasscodeReset() {
        pendingTargetChatId = 0L
        pendingNavigationAction = null
        PasscodeManager.disablePasscode(this)
        telegramManager.logOut()
        showLoginScreen(AuthState.WaitPhoneNumber())
    }

    private fun handlePasscodeLockKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        return when {
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                passcodeLockDialogs.focusForgotButton()
                true
            }
            keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                passcodeLockDialogs.focusPasscodeDots()
                true
            }
            keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                passcodeLockDialogs.focusPasscodeDots()
                val digit = (keyCode - KeyEvent.KEYCODE_0).toString()
                if (passcodeEntry.length < PASSCODE_PIN_LENGTH) {
                    passcodeEntry += digit
                    passcodeLockDialogs.updatePasscodeDotsDisplay()
                    if (passcodeEntry.length == PASSCODE_PIN_LENGTH) {
                        attemptPasscodeUnlock()
                    }
                }
                true
            }
            keyCode == KeyEvent.KEYCODE_DEL -> {
                passcodeLockDialogs.focusPasscodeDots()
                if (passcodeEntry.isNotEmpty()) {
                    passcodeEntry = passcodeEntry.dropLast(1)
                    passcodeLockDialogs.updatePasscodeDotsDisplay()
                }
                true
            }
            SoftkeyUtils.isCenterKey(keyCode) -> {
                if (passcodeLockDialogs.isForgotButtonFocused()) {
                    passcodeLockDialogs.performForgotClick()
                } else if (passcodeEntry.length == PASSCODE_PIN_LENGTH) {
                    attemptPasscodeUnlock()
                } else {
                    softkeyManager.handleKeyEvent(keyCode, event)
                }
                true
            }
            else -> false
        }
    }

    private fun formatAutoDeleteTimer(sec: Int): String {
        return when {
            sec <= 0 -> "Off"
            sec == 5 -> "5s"
            sec == 15 -> "15s"
            sec == 30 -> "30s"
            sec == 60 -> "1m"
            sec == 3600 -> "1h"
            sec == 86400 -> "24 Hours"
            sec == 604800 -> "7 Days"
            sec == 2592000 -> "30 Days"
            sec % 86400 == 0 -> "${sec / 86400} Days"
            sec % 3600 == 0 -> "${sec / 3600} Hours"
            sec % 60 == 0 -> "${sec / 60}m"
            else -> "${sec}s"
        }
    }

    private fun showSelfDestructTimerMenu(chat: ChatModel) {
        val presets =
            if (chat.isSecretChat) {
                listOf(
                    0 to "Off (Keep Messages)",
                    5 to "5 Seconds",
                    15 to "15 Seconds",
                    30 to "30 Seconds",
                    60 to "1 Minute",
                    3600 to "1 Hour",
                )
            } else {
                listOf(
                    0 to "Off (Keep Messages)",
                    86400 to "24 Hours",
                    604800 to "7 Days",
                    2592000 to "30 Days",
                )
            }
        val options =
            presets.mapIndexed { idx, (sec, label) ->
                val prefix = if (chat.selfDestructTimerSec == sec) "✓ " else ""
                MenuOption(idx + 1, "$prefix⏱️ $label") {
                    telegramManager.setSelfDestructTimer(chat.id, sec) { success, err, appliedSec ->
                        if (success) {
                            val updated = chat.copy(selfDestructTimerSec = appliedSec)
                            activeChat = updated
                            val timerLabel = formatAutoDeleteTimer(appliedSec)
                            showToast(
                                if (appliedSec == 0) {
                                    "Auto-delete timer turned OFF"
                                } else {
                                    "Auto-delete timer set to $timerLabel"
                                },
                            )
                            if (currentScreen == Screen.CONVERSATION) {
                                openConversation(updated)
                            } else if (currentScreen == Screen.PROFILE) {
                                showProfileScreen(updated)
                            }
                        } else if (err != null) {
                            showToast(err, isError = true)
                        }
                    }
                }
            }
        OptionsMenuDialog(this, "⏱️ Auto-Delete Timer", options).show()
    }

    private fun showSendMediaPicker(
        chat: ChatModel,
        isPhoto: Boolean,
        isSticker: Boolean = false,
    ) {
        val searchDirs =
            if (isPhoto) {
                listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                )
            } else {
                listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                )
            }

        val allowedExts =
            if (isPhoto) {
                setOf("jpg", "jpeg", "png", "webp", "gif")
            } else {
                setOf("pdf", "txt", "zip", "apk", "doc", "docx", "xls", "xlsx", "csv", "mp3", "mp4", "jpg", "png")
            }

        val recentFiles =
            searchDirs
                .filterNotNull()
                .filter { it.exists() && it.isDirectory }
                .flatMap { dir ->
                    dir.walkTopDown().maxDepth(2).filter { file ->
                        file.isFile && (isPhoto.not() || file.extension.lowercase() in allowedExts)
                    }.toList()
                }
                .sortedByDescending { it.lastModified() }
                .take(7)

        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, if (isPhoto) "📂 Browse System Gallery..." else "📂 Browse System Files...") {
                try {
                    val intent = pickerIntent(if (isPhoto) "image/*" else "*/*")
                    when {
                        isSticker -> stickerPickerLauncher.launch(intent)
                        isPhoto -> photoPickerLauncher.launch(intent)
                        else -> documentPickerLauncher.launch(intent)
                    }
                } catch (e: Exception) {
                    showToast("System file picker unavailable on this device", isError = true)
                }
            },
        )

        val caption = etComposeInput?.text?.toString()?.trim().orEmpty()
        recentFiles.forEach { file ->
            val label = if (isPhoto) "📷 ${file.name}" else "📄 ${file.name}"
            options.add(
                MenuOption(options.size + 1, label) {
                    if (isSticker) {
                        telegramManager.sendLocalSticker(chat.id, file.absolutePath)
                    } else if (isPhoto) {
                        telegramManager.sendPhoto(chat.id, file.absolutePath, caption)
                        showToast("Sending photo: ${file.name}")
                    } else {
                        telegramManager.sendDocument(chat.id, file.absolutePath, caption)
                        showToast("Sending document: ${file.name}")
                    }
                    if (caption.isNotEmpty()) {
                        etComposeInput?.setText("")
                    }
                },
            )
        }

        val title = if (isPhoto) "Send Photo / Image" else "Send File / Document"
        OptionsMenuDialog(this, title, options).show()
    }

    private fun showGifStickerPickerDialog(
        chat: ChatModel,
        initialIsGif: Boolean = true,
    ) {
        commitActiveInputEngines()
        GifStickerPickerDialog(
            context = this,
            chat = chat,
            telegramManager = telegramManager,
            initialIsGif = initialIsGif,
        ).show()
    }

    internal fun showStickerPickerMenu(chat: ChatModel) {
        val picker = MediaPickerBottomSheetDialog.newInstance(chat.id)
        picker.show(supportFragmentManager, "media_picker")
    }

    internal fun showGifPickerMenu(chat: ChatModel) {
        val picker = MediaPickerBottomSheetDialog.newInstance(chat.id)
        picker.show(supportFragmentManager, "media_picker")
    }

    private fun showBotCommandsMenu(chat: ChatModel) {
        featureMenus.commands(chat)
    }

    private fun showReactionPickerDialog(msg: MessageModel) {
        val reactionChoices =
            listOf(
                "👍" to "👍 Thumbs Up",
                "❤️" to "❤️ Heart",
                "😂" to "😂 Laugh",
                "🔥" to "🔥 Fire",
                "🎉" to "🎉 Celebrate",
                "🙏" to "🙏 Thanks",
                "😢" to "😢 Sad",
                "👀" to "👀 Eyes",
            )
        val options = mutableListOf<MenuOption>()
        reactionChoices.forEachIndexed { idx, (emoji, label) ->
            val hasReaction = msg.reactions.contains(emoji)
            val prefix = if (hasReaction) "✓ " else ""
            options.add(
                MenuOption(idx + 1, "$prefix$label") {
                    telegramManager.toggleMessageReaction(msg.chatId, msg.id, emoji)
                    showToast(if (hasReaction) "Removed $emoji reaction" else "Reacted with $emoji")
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "✨ Custom Emoji...") {
                showCustomEmojiPickerDialog(msg)
            },
        )
        OptionsMenuDialog(this, "React to Message", options).show()
    }

    private fun showCustomEmojiPickerDialog(msg: MessageModel) {
        telegramManager.fetchCustomEmojiStickers { customEmojis ->
            val options =
                customEmojis.mapIndexed { idx, item ->
                    val key = "custom_emoji_${item.fileId}"
                    val hasReaction = msg.reactions.contains(key)
                    val prefix = if (hasReaction) "✓ " else ""
                    val label = "$prefix${item.emoji} ${item.setName}"
                    MenuOption(idx + 1, label) {
                        telegramManager.toggleMessageReaction(msg.chatId, msg.id, key)
                        showToast(if (hasReaction) "Removed custom emoji reaction" else "Reacted with ${item.emoji}")
                    }
                }
            if (options.isEmpty()) {
                showToast("No custom emojis available")
            } else {
                OptionsMenuDialog(this, "Select Custom Emoji", options).show()
            }
        }
    }

    private fun initiateCallFlow(chat: ChatModel) {
        if (chat.chatType != ChatType.DIRECT) {
            showToast("Direct voice calling is only available for 1-on-1 chats")
            return
        }

        val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
        val phoneNumber = telegramManager.getUserPhoneNumber(userId)

        val options = mutableListOf<MenuOption>()

        if (!phoneNumber.isNullOrBlank()) {
            options.add(
                MenuOption(options.size + 1, "📞 Phone Call ($phoneNumber)") {
                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phoneNumber"))
                    try {
                        startActivity(dialIntent)
                    } catch (e: Exception) {
                        showToast("Could not open phone dialer: ${e.message}", true)
                    }
                },
            )
        } else {
            options.add(
                MenuOption(options.size + 1, "📞 Cellular Dialer") {
                    val dialIntent = Intent(Intent.ACTION_DIAL)
                    try {
                        startActivity(dialIntent)
                    } catch (e: Exception) {
                        showToast("Could not open phone dialer: ${e.message}", true)
                    }
                },
            )
        }

        options.add(
            MenuOption(options.size + 1, "📱 Telegram Voice Call") {
                showToast("Connecting Telegram Voice Call to ${chat.title}...")
                initiateAudioCall(userId) { success, msg ->
                    if (success) {
                        showToast("Calling ${chat.title}...")
                    } else {
                        showToast(msg ?: "Telegram call failed", true)
                    }
                }
            },
        )

        OptionsMenuDialog(this, "Call ${chat.title}", options).show()
    }

    private fun showForwardDialog(msg: MessageModel) {
        val allChats = telegramManager.chats.value
        val targetChats = allChats.filter { it.id != msg.chatId }
        if (targetChats.isEmpty()) {
            showToast("No other chats available to forward to")
            return
        }
        showChatPickerDialog(
            title = "Forward Message To...",
            chats = targetChats,
            onChatChosen = { chat -> showForwardCustomizationDialog(msg, chat) },
            rowLabel = { chat -> "↪ ${chat.title} (${chat.chatType})" },
        )
    }

    private fun showForwardCustomizationDialog(
        msg: MessageModel,
        targetChat: ChatModel,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
    ) {
        val options = mutableListOf<MenuOption>()
        val hasCaption = msg.mediaType != MediaType.NONE && msg.mediaCaption.isNotBlank()

        val senderLabel = if (sendCopy) "✓ Hide Sender Name" else "Hide Sender Name"
        options.add(
            MenuOption(options.size + 1, senderLabel) {
                showForwardCustomizationDialog(
                    msg = msg,
                    targetChat = targetChat,
                    sendCopy = !sendCopy,
                    removeCaption = removeCaption,
                )
            },
        )

        if (hasCaption) {
            val captionLabel = if (removeCaption) "✓ Remove Caption" else "Remove Caption"
            options.add(
                MenuOption(options.size + 1, captionLabel) {
                    showForwardCustomizationDialog(
                        msg = msg,
                        targetChat = targetChat,
                        sendCopy = sendCopy,
                        removeCaption = !removeCaption,
                    )
                },
            )
        }

        options.add(
            MenuOption(options.size + 1, "Send Message") {
                telegramManager.forwardMessage(
                    fromChatId = msg.chatId,
                    toChatId = targetChat.id,
                    messageId = msg.id,
                    sendCopy = sendCopy,
                    removeCaption = removeCaption,
                ) { success ->
                    if (success) {
                        showToast("Forwarded to ${targetChat.title}")
                    } else {
                        showToast("Failed to forward message", true)
                    }
                }
            },
        )

        OptionsMenuDialog(this, "Forward Options (${targetChat.title})", options).show()
    }

    private fun saveMessageToDevice(msg: MessageModel) {
        val path = msg.mediaFilePath
        if (msg.mediaType != MediaType.NONE && !path.isNullOrBlank() && File(path).exists()) {
            saveMediaMessageToDevice(msg, File(path))
        } else if (msg.mediaFileId != 0) {
            withDownloadedMedia(msg) { saveMessageToDevice(it) }
        } else if (msg.mediaType == MediaType.NONE && msg.text.isNotBlank()) {
            saveTextNoteToDevice(msg)
        } else {
            showToast("Nothing to save in this message")
        }
    }

    // MAN-02 split: the media half of saveMessageToDevice, kept apart
    // so the dispatcher stays under the LongMethod gate.
    private fun saveMediaMessageToDevice(
        msg: MessageModel,
        sourceFile: File,
    ) {
        try {
            val displayName = mediaSaveDisplayName(msg, sourceFile)
            val useSdCard =
                com.teleflip.app.storage.StorageManager.getSelectedStorageType(this) == com.teleflip.app.storage.StorageLocationType.SD_CARD
            if (!useSdCard && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // MAN-02: on Android 10+ the raw File write to a public
                // folder is scoped-storage blocked, so save through
                // MediaStore instead — same folders as the legacy path
                // (Pictures/TeleFlip, Music/TeleFlip, ...), already
                // indexed, no storage permission needed. The SD-card
                // branch and API 28 and below keep the File path.
                val target =
                    com.teleflip.app.storage.MediaSaveTarget.forMedia(
                        com.teleflip.app.storage.MediaSaveTarget.kindFor(msg.mediaType.name),
                        sourceFile.extension,
                        Build.VERSION.SDK_INT,
                    )
                val uri =
                    target?.let {
                        com.teleflip.app.storage.MediaStoreSaver.saveFile(this, sourceFile, displayName, it)
                    }
                if (uri != null && target != null) {
                    showToast("Saved to ${target.relativePath}/$displayName")
                } else {
                    showToast("Failed to save file", true)
                }
            } else {
                val publicDir = legacyMediaSaveDir(msg, useSdCard)
                if (!publicDir.exists()) {
                    publicDir.mkdirs()
                }
                val destFile = File(publicDir, displayName)

                sourceFile.copyTo(destFile, overwrite = true)

                MediaScannerConnection.scanFile(
                    this,
                    arrayOf(destFile.absolutePath),
                    null,
                ) { scannedPath, _ ->
                    Log.i("TeleFlip", "Media indexed: $scannedPath")
                }

                showToast("Saved to ${publicDir.name}/${destFile.name}")
            }
        } catch (e: Exception) {
            Log.e("TeleFlip", "Failed to save file: ${e.message}", e)
            showToast("Failed to save file: ${e.message}", true)
        }
    }

    private fun mediaSaveDisplayName(
        msg: MessageModel,
        sourceFile: File,
    ): String {
        val extension =
            sourceFile.extension.ifBlank {
                when (msg.mediaType) {
                    MediaType.PHOTO -> "jpg"
                    MediaType.STICKER -> "webp"
                    MediaType.ANIMATION -> "gif"
                    MediaType.VOICE, MediaType.AUDIO -> "m4a"
                    MediaType.VIDEO -> "mp4"
                    else -> "bin"
                }
            }
        val baseName =
            if (msg.mediaCaption.isNotBlank() && !msg.mediaCaption.contains("\n")) {
                msg.mediaCaption.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(30)
            } else {
                "TeleFlip_${msg.id}"
            }
        return "$baseName.$extension"
    }

    private fun legacyMediaSaveDir(
        msg: MessageModel,
        useSdCard: Boolean,
    ): File {
        if (useSdCard) {
            return com.teleflip.app.storage.StorageManager.getDownloadDirectory(this)
        }
        val targetDirType =
            when (msg.mediaType) {
                MediaType.PHOTO, MediaType.STICKER, MediaType.ANIMATION -> Environment.DIRECTORY_PICTURES
                MediaType.VOICE, MediaType.AUDIO -> Environment.DIRECTORY_MUSIC
                MediaType.VIDEO -> Environment.DIRECTORY_MOVIES
                else -> Environment.DIRECTORY_DOWNLOADS
            }
        return File(Environment.getExternalStoragePublicDirectory(targetDirType), "TeleFlip")
    }

    // MAN-02 split: the text-note half of saveMessageToDevice.
    private fun saveTextNoteToDevice(msg: MessageModel) {
        try {
            val noteName = "TeleFlip_Note_${msg.id}.txt"
            val noteContent = "Chat: ${activeChat?.title ?: ""}\nSender: ${msg.senderName}\nTime: ${msg.time}\n\n${msg.text}\n"
            val useSdCard =
                com.teleflip.app.storage.StorageManager.getSelectedStorageType(this) == com.teleflip.app.storage.StorageLocationType.SD_CARD
            if (!useSdCard && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // MAN-02: same MediaStore route as the media branch
                // above — the note lands in the public Downloads folder
                // on Android 10+, where the File path is blocked.
                val target = com.teleflip.app.storage.MediaSaveTarget.forTextNote(Build.VERSION.SDK_INT)
                val uri =
                    target?.let {
                        com.teleflip.app.storage.MediaStoreSaver.writeText(this, noteName, it, noteContent)
                    }
                if (uri != null && target != null) {
                    showToast("Saved note to ${target.relativePath}/$noteName")
                } else {
                    showToast("Failed to save note", true)
                }
            } else {
                val publicDir = com.teleflip.app.storage.StorageManager.getDownloadDirectory(this)
                if (!publicDir.exists()) {
                    publicDir.mkdirs()
                }
                val destFile = File(publicDir, noteName)
                destFile.writeText(noteContent)

                MediaScannerConnection.scanFile(
                    this,
                    arrayOf(destFile.absolutePath),
                    null,
                    null,
                )
                showToast("Saved note to TeleFlip_Downloads/${destFile.name}")
            }
        } catch (e: Exception) {
            Log.e("TeleFlip", "Failed to save note: ${e.message}", e)
            showToast("Failed to save note: ${e.message}", true)
        }
    }

    private fun showMessageOptionsMenu(msg: MessageModel) {
        commitActiveInputEngines()
        val options = mutableListOf<MenuOption>()

        if (msg.status == MessageStatus.FAILED) {
            options.add(
                MenuOption(options.size + 1, "Resend Message") {
                    handleResendMessage(msg)
                },
            )
        }

        options.add(
            MenuOption(options.size + 1, "😊 React with Emoji") {
                showReactionPickerDialog(msg)
            },
        )
        options.add(
            MenuOption(options.size + 1, "↩ Reply to Message") {
                startReplyToMessage(msg)
            },
        )
        if (msg.isOutbound) {
            if (msg.mediaType == MediaType.NONE && msg.text.isNotBlank()) {
                options.add(
                    MenuOption(options.size + 1, "✏️ Edit Message") {
                        startEditingMessage(msg)
                    },
                )
            } else if (isCaptionableMedia(msg)) {
                options.add(
                    MenuOption(options.size + 1, "✏️ Edit Caption") {
                        startEditingMessage(msg)
                    },
                )
            }
        }
        options.add(
            MenuOption(options.size + 1, if (msg.isPinned) "📌 Unpin Message" else "📌 Pin Message") {
                if (msg.isPinned) {
                    telegramManager.togglePinMessage(msg.chatId, msg.id, msg.isPinned) { isNowPinned ->
                        showToast(if (isNowPinned) "Message pinned" else "Message unpinned")
                    }
                } else {
                    showPinMessageOptionsDialog(msg)
                }
            },
        )
        options.add(
            MenuOption(options.size + 1, "Copy Text") {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Message", msg.text))
                showToast("Copied to clipboard")
            },
        )
        if (msg.text.isNotBlank() || msg.mediaCaption.isNotBlank()) {
            options.add(
                MenuOption(options.size + 1, getString(R.string.mcp_read_aloud)) {
                    readMessageAloud(msg)
                },
            )
            options.add(
                MenuOption(options.size + 1, getString(R.string.mcp_translate)) {
                    translateMessage(msg)
                },
            )
            options.add(
                MenuOption(options.size + 1, getString(R.string.mcp_summarize)) {
                    summarizeMessage(msg)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "↪ Forward Message") {
                showForwardDialog(msg)
            },
        )

        if (msg.mediaType == MediaType.PHOTO || msg.mediaType == MediaType.VIDEO || msg.mediaType == MediaType.ANIMATION || msg.mediaType == MediaType.STICKER) {
            options.add(
                MenuOption(options.size + 1, "🔍 View Full-Screen / Play Media") {
                    openMediaViewer(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.PHOTO && hasLocalPhotoFile(msg)) {
            options.add(
                MenuOption(options.size + 1, getString(R.string.mcp_describe_image)) {
                    describeMessageImage(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.PAID_MEDIA) {
            if (msg.isPaidMediaLocked) {
                options.add(
                    MenuOption(options.size + 1, "🔓 Unlock Content (⭐ ${msg.starCount} Stars)") {
                        handlePaidMediaAction(msg)
                    },
                )
            } else {
                options.add(
                    MenuOption(options.size + 1, "🔍 View Full-Screen / Play Media") {
                        openMediaViewer(msg)
                    },
                )
            }
        }
        if (msg.mediaType == MediaType.POLL) {
            options.add(
                MenuOption(options.size + 1, "📊 Vote / Manage Poll") {
                    showPollVoteMenu(msg)
                },
            )
        }
        if (msg.mediaType == MediaType.STICKER) {
            options.add(
                MenuOption(options.size + 1, "⭐ Save Sticker") {
                    telegramManager.saveSticker(
                        fileId = msg.mediaFileId,
                        emoji = msg.stickerEmoji,
                        setName = "",
                        filePath = msg.mediaFilePath,
                    ) { success ->
                        runOnUiThread {
                            showToast(if (success) "Sticker saved" else "Could not save sticker")
                        }
                    }
                },
            )
        }
        if (msg.mediaType == MediaType.ANIMATION) {
            options.add(
                MenuOption(options.size + 1, "💾 Save GIF") {
                    telegramManager.saveGif(
                        fileId = msg.mediaFileId,
                        duration = msg.durationSeconds,
                        caption = msg.mediaCaption.ifBlank { msg.text },
                        filePath = msg.mediaFilePath,
                    ) { success ->
                        runOnUiThread {
                            showToast(if (success) "GIF saved" else "Could not save GIF")
                        }
                    }
                },
            )
        }
        if (msg.mediaType != MediaType.NONE && msg.mediaType != MediaType.CONTACT) {
            options.add(
                MenuOption(options.size + 1, "💾 Save Media to Device") {
                    saveMessageToDevice(msg)
                },
            )
        } else if (msg.text.isNotBlank()) {
            options.add(
                MenuOption(options.size + 1, "💾 Save Text to File") {
                    saveMessageToDevice(msg)
                },
            )
        }

        if (msg.mediaType == MediaType.LOCATION) {
            options.add(
                MenuOption(options.size + 1, "Open in Organic Maps") {
                    LocationHelper.openInOrganicMaps(this, msg.latitude, msg.longitude)
                },
            )
            options.add(
                MenuOption(options.size + 1, "Copy Google Maps Link") {
                    LocationHelper.copyGoogleMapsLink(this, msg.latitude, msg.longitude)
                },
            )
        }

        if (msg.mediaType in setOf(MediaType.VOICE, MediaType.AUDIO)) {
            val isPlaying = msg.mediaFilePath != null && voicePlayer.isPlayingPath(msg.mediaFilePath)
            val isPaused = msg.mediaFilePath != null && voicePlayer.isPausedPath(msg.mediaFilePath)
            val voiceActionLabel =
                when {
                    isPlaying -> "Pause Voice Note"
                    isPaused -> "Resume Voice Note"
                    else -> "Play Voice Note"
                }
            options.add(
                MenuOption(options.size + 1, voiceActionLabel) {
                    handlePlayVoiceMessage(msg)
                },
            )
            options.add(
                MenuOption(options.size + 1, "Speed 1.0x") {
                    voicePlayer.setPlaybackSpeed(1.0f)
                    messageAdapter?.setPlaybackSpeed(1.0f)
                    activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                },
            )
            options.add(
                MenuOption(options.size + 1, "Speed 1.5x") {
                    voicePlayer.setPlaybackSpeed(1.5f)
                    messageAdapter?.setPlaybackSpeed(1.5f)
                    activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                },
            )
            options.add(
                MenuOption(options.size + 1, "Speed 2.0x") {
                    voicePlayer.setPlaybackSpeed(2.0f)
                    messageAdapter?.setPlaybackSpeed(2.0f)
                    activeChat?.let { updateSoftkeysForFocusedMessage(it, msg) }
                },
            )
            options.add(
                MenuOption(options.size + 1, "🔤 Transcribe Voice Note") {
                    handleTranscribeVoiceMessage(msg)
                },
            )
        }

        if (msg.formatting.orEmpty().any { it.kind == "url" }) options.add(MenuOption(options.size + 1, "Open a link in this message") { featureMenus.links(msg) })
        if (msg.formatting.orEmpty().any { it.kind == "spoiler" }) options.add(MenuOption(options.size + 1, "Reveal spoilers") { featureMenus.reveal(msg) })
        options.add(MenuOption(options.size + 1, "Save to Saved Messages") { featureMenus.save(msg) })
        if (activeChat?.chatType in setOf(ChatType.GROUP, ChatType.CHANNEL)) options.add(MenuOption(options.size + 1, "Replies / comments") { featureMenus.replies(msg) })
        options.add(MenuOption(options.size + 1, "Copy message link") { featureMenus.link(msg) })
        if (msg.text.isNotBlank() || msg.mediaCaption.isNotBlank()) options.add(MenuOption(options.size + 1, "Translate message") { featureMenus.translate(msg) })
        if (msg.hasBotButtons) options.add(MenuOption(options.size + 1, "Bot buttons") { featureMenus.buttons(msg) })
        if (msg.mediaType == MediaType.CONTACT) options.add(MenuOption(options.size + 1, "Open contact") { featureMenus.contact(msg) })
        if (msg.isOutbound && msg.mediaType in setOf(MediaType.PHOTO, MediaType.VIDEO, MediaType.ANIMATION, MediaType.AUDIO, MediaType.VOICE, MediaType.DOCUMENT)) {
            options.add(
                MenuOption(
                    options.size + 1,
                    "Edit caption",
                ) {
                    featureMenus.caption(msg)
                },
            )
        }
        if (!msg.isOutbound) {
            options.add(
                MenuOption(options.size + 1, ReportChatPolicy.messageMenuLabel()) {
                    val chat = activeChat
                    if (chat != null && chat.id == msg.chatId) {
                        showReportChatMenu(chat, longArrayOf(msg.id))
                    }
                },
            )
        }
        options.add(MenuOption(options.size + 1, "Delete Message") { featureMenus.delete(msg) })

        OptionsMenuDialog(this, "Message Actions", options).show()
    }

    private fun showPinMessageOptionsDialog(msg: MessageModel) {
        val options =
            listOf(
                MenuOption(1, "🔔 Pin and Notify Members") {
                    telegramManager.togglePinMessage(
                        chatId = msg.chatId,
                        messageId = msg.id,
                        currentPinned = false,
                        disableNotification = false,
                    ) { isNowPinned ->
                        showToast(if (isNowPinned) "Message pinned" else "Message unpinned")
                    }
                },
                MenuOption(2, "🔕 Pin Silently") {
                    telegramManager.togglePinMessage(
                        chatId = msg.chatId,
                        messageId = msg.id,
                        currentPinned = false,
                        disableNotification = true,
                    ) { isNowPinned ->
                        showToast(if (isNowPinned) "Message pinned" else "Message unpinned")
                    }
                },
            )
        OptionsMenuDialog(this, "Pin Message", options).show()
    }

    private fun handleChatAccessibilityAction(
        actionId: Int,
        chat: ChatModel,
    ): Boolean {
        return when (actionId) {
            R.id.action_chat_open -> {
                openConversation(chat)
                true
            }
            R.id.action_chat_pin, R.id.action_chat_unpin -> {
                telegramManager.toggleChatPin(chat.id, chat.isPinned) { isPinned ->
                    showToast(if (isPinned) "Chat pinned" else "Chat unpinned")
                }
                true
            }
            R.id.action_chat_mute, R.id.action_chat_unmute -> {
                telegramManager.toggleChatMute(chat.id, chat.isMuted) { isMuted ->
                    showToast(if (isMuted) "Chat muted" else "Chat unmuted")
                }
                true
            }
            R.id.action_chat_archive, R.id.action_chat_unarchive -> {
                telegramManager.toggleChatArchived(chat.id, chat.isArchived) { isArchived ->
                    showToast(if (isArchived) "Chat archived" else "Chat unarchived")
                }
                true
            }
            else -> false
        }
    }

    private fun handleMessageAccessibilityAction(
        actionId: Int,
        msg: MessageModel,
    ): Boolean {
        return when (actionId) {
            R.id.action_message_reply -> {
                startReplyToMessage(msg)
                true
            }
            R.id.action_message_react -> {
                showReactionPickerDialog(msg)
                true
            }
            R.id.action_message_copy -> {
                if (msg.text.isNotBlank()) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Message", msg.text))
                    showToast("Copied to clipboard")
                    true
                } else {
                    false
                }
            }
            R.id.action_message_delete -> {
                telegramManager.deleteMessage(msg.chatId, msg.id)
                showToast("Message deleted")
                true
            }
            R.id.action_message_transcribe -> {
                handleTranscribeVoiceMessage(msg)
                true
            }
            R.id.action_message_play_voice -> {
                handlePlayVoiceMessage(msg)
                true
            }
            R.id.action_message_open_link -> {
                featureMenus.links(msg)
                true
            }
            R.id.action_message_pin, R.id.action_message_unpin -> {
                telegramManager.togglePinMessage(msg.chatId, msg.id, msg.isPinned) { isNowPinned ->
                    showToast(if (isNowPinned) "Message pinned" else "Message unpinned")
                }
                true
            }
            else -> false
        }
    }

    private fun showQuickRepliesMenu(chat: ChatModel) {
        commitActiveInputEngines()
        val quicks =
            listOf(
                "OK! 👍",
                "On my way! 🚗",
                "Call you in a few minutes.",
                "Sounds good!",
                "Can't talk right now, will reply later.",
                "Sent from my Android Flip Phone 📱",
            )
        val options =
            quicks.mapIndexed { index, text ->
                MenuOption(index + 1, text) {
                    telegramManager.sendMessage(chat.id, text)
                }
            }
        OptionsMenuDialog(this, "Quick Replies", options).show()
    }

    private fun showSymbolsDialog(onSelected: (String) -> Unit) {
        commitActiveInputEngines()
        SymbolsDialog(this, onSelected).show()
    }

    // =========================================================================
    // SCREEN 3: LOGIN
    // =========================================================================
    private fun showLoginScreen(state: AuthState) {
        navigateTo(Screen.LOGIN) {
            renderLoginScreen(state)
        }
    }

    private fun renderLoginScreen(state: AuthState) {
        commitActiveInputEngines()
        currentScreen = Screen.LOGIN
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_login, mainContainer, true)

        val livLoginInput = view.findViewById<LabeledInputView>(R.id.liv_login_input)
        val btnCountry = view.findViewById<Button>(R.id.btn_login_country)
        val layoutRegistrationContainer = view.findViewById<View>(R.id.layout_registration_container)
        val livRegisterFirstName = view.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val livRegisterLastName = view.findViewById<LabeledInputView>(R.id.liv_register_last_name)
        val tvStatus = view.findViewById<TextView>(R.id.tv_login_status)
        val tvMode = livLoginInput?.modeView
        etLoginInput = livLoginInput?.editText
        etRegisterFirstName = livRegisterFirstName?.editText
        etRegisterLastName = livRegisterLastName?.editText
        val btnSubmit = view.findViewById<Button>(R.id.btn_login_submit)

        if (state !is AuthState.WaitRegistration) {
            pendingRegisterFirstName = ""
            pendingRegisterLastName = ""
        }

        val layoutQrContainer = view.findViewById<View>(R.id.layout_qr_container)
        val ivQrCode = view.findViewById<ImageView>(R.id.iv_login_qr)
        val btnPhoneLogin = view.findViewById<Button>(R.id.btn_phone_login)
        val btnQrLogin = view.findViewById<Button>(R.id.btn_qr_login)

        val btnRetry = view.findViewById<Button>(R.id.btn_retry_connection)
        val btnForgotPassword = view.findViewById<Button>(R.id.btn_forgot_password)
        val btnResetAccount = view.findViewById<Button>(R.id.btn_reset_account)
        val btnUseSim = view.findViewById<Button>(R.id.btn_use_sim_number)
        val btnLoginProxy = view.findViewById<Button>(R.id.btn_login_proxy)
        val btnConfig = view.findViewById<Button>(R.id.btn_config_credentials)

        btnLoginProxy?.setOnClickListener {
            ProxySettingsDialog(this, telegramManager) {
                updateLoginConnectionState(telegramManager.connectionState.value)
            }.show()
        }

        btnQrLogin?.setOnClickListener {
            telegramManager.requestQrCodeLogin()
        }
        btnPhoneLogin?.setOnClickListener {
            telegramManager.showPhoneNumberLogin()
        }

        loginInputEngine =
            KeypadInputEngine(
                editText = etLoginInput!!,
                modeIndicator = tvMode,
                timeoutMs = telegramManager.keypadTimeoutMs,
            ) {
                showSymbolsDialog { symbol -> loginInputEngine?.insertSymbol(symbol) }
            }

        registerFirstNameEngine =
            etRegisterFirstName?.let { firstField ->
                firstField.filters = arrayOf(android.text.InputFilter.LengthFilter(com.teleflip.app.model.RegistrationPolicy.MAX_NAME_LENGTH))
                KeypadInputEngine(
                    editText = firstField,
                    modeIndicator = livRegisterFirstName?.modeView,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                ) {
                    showSymbolsDialog { symbol -> registerFirstNameEngine?.insertSymbol(symbol) }
                }.apply {
                    isModeSwitchingEnabled = true
                    isSymbolPickerEnabled = true
                    setMode(com.teleflip.app.input.InputMode.CAP_FIRST)
                }
            }
        registerLastNameEngine =
            etRegisterLastName?.let { lastField ->
                lastField.filters = arrayOf(android.text.InputFilter.LengthFilter(com.teleflip.app.model.RegistrationPolicy.MAX_NAME_LENGTH))
                KeypadInputEngine(
                    editText = lastField,
                    modeIndicator = livRegisterLastName?.modeView,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                ) {
                    showSymbolsDialog { symbol -> registerLastNameEngine?.insertSymbol(symbol) }
                }.apply {
                    isModeSwitchingEnabled = true
                    isSymbolPickerEnabled = true
                    setMode(com.teleflip.app.input.InputMode.CAP_FIRST)
                }
            }
        layoutRegistrationContainer?.visibility = View.GONE

        btnRetry?.setOnClickListener {
            telegramManager.retryConnection()
        }
        btnCountry?.visibility = View.GONE
        btnForgotPassword?.visibility = View.GONE
        btnResetAccount?.visibility = View.GONE
        loginInputEngine?.isPhonePlusEnabled = false

        qrGenerationJob?.cancel()

        when (state) {
            is AuthState.WaitPhoneNumber -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "Phone Number (with +country code):"
                    liv.modeView.visibility = View.VISIBLE
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.VISIBLE
                val tf = etLoginInput?.typeface
                etLoginInput?.inputType = InputType.TYPE_CLASS_PHONE
                etLoginInput?.typeface = tf
                loginInputEngine?.isModeSwitchingEnabled = true
                loginInputEngine?.isSymbolPickerEnabled = true
                loginInputEngine?.isPhonePlusEnabled = true
                loginInputEngine?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
                btnSubmit.text = "Send Code"
                setupLoginCountryPicker(btnCountry, btnUseSim, btnSubmit, tvStatus, state)
            }
            is AuthState.WaitOtherDeviceConfirmation -> {
                livLoginInput?.visibility = View.GONE
                layoutQrContainer?.visibility = View.VISIBLE
                btnSubmit.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                btnQrLogin?.visibility = View.GONE

                qrGenerationJob =
                    lifecycleScope.launch {
                        val qrBitmap = com.teleflip.app.ui.QrCodeGenerator.generateQrCodeBitmapAsync(state.link)
                        if (qrBitmap != null) {
                            ivQrCode?.setImageBitmap(qrBitmap)
                        }
                    }

                if (state.errorMessage != null) {
                    val errorMessage = "⚠️ Error: ${state.errorMessage}"
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    tvStatus.text = "Scan QR code with Telegram on your main phone"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
            }
            is AuthState.WaitCode -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "Verification Code (numbers only):"
                    liv.modeView.visibility = View.GONE
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                val tf = etLoginInput?.typeface
                etLoginInput?.inputType = InputType.TYPE_CLASS_NUMBER
                etLoginInput?.typeface = tf
                loginInputEngine?.isModeSwitchingEnabled = false
                loginInputEngine?.isSymbolPickerEnabled = false
                loginInputEngine?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
                btnUseSim?.visibility = View.GONE
                etLoginInput?.hint = "12345"
                btnSubmit.text = "Verify Code"
                if (state.errorMessage != null) {
                    val errorMessage = "⚠️ Error: ${state.errorMessage}"
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    tvStatus.text = "Enter code sent via Telegram or SMS"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
            }
            is AuthState.WaitPassword -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "2-Step Verification Password:"
                    liv.modeView.visibility = View.VISIBLE
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                val tf = etLoginInput?.typeface
                etLoginInput?.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                etLoginInput?.typeface = tf
                loginInputEngine?.isModeSwitchingEnabled = true
                loginInputEngine?.isSymbolPickerEnabled = true
                loginInputEngine?.setMode(com.teleflip.app.input.InputMode.LOWER)
                btnUseSim?.visibility = View.GONE
                btnForgotPassword?.visibility = View.VISIBLE
                btnResetAccount?.visibility = View.VISIBLE

                btnSubmit.nextFocusDownId = R.id.btn_forgot_password
                btnForgotPassword?.nextFocusUpId = R.id.btn_login_submit
                btnForgotPassword?.nextFocusDownId = R.id.btn_reset_account
                btnResetAccount?.nextFocusUpId = R.id.btn_forgot_password
                btnResetAccount?.nextFocusDownId = R.id.btn_login_proxy
                btnLoginProxy?.nextFocusUpId = R.id.btn_reset_account
                btnLoginProxy?.nextFocusDownId = R.id.btn_config_credentials
                btnConfig.nextFocusUpId = R.id.btn_login_proxy

                btnForgotPassword?.setOnClickListener {
                    telegramManager.requestPasswordRecovery()
                }
                btnResetAccount?.setOnClickListener {
                    showAccountResetConfirmationDialog()
                }
                etLoginInput?.hint = "Cloud Password (letters, numbers, symbols)"
                btnSubmit.text = "Submit Password"
                if (state.errorMessage != null) {
                    val errorMessage = "⚠️ Error: ${state.errorMessage}"
                    tvStatus.text = errorMessage
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                    tvStatus.announceForAccessibility(errorMessage)
                } else {
                    val statusText =
                        buildString {
                            if (state.hint.isNotBlank()) append("Hint: ${state.hint}") else append("Enter 2-Step Verification Password")
                            if (state.hasRecoveryEmailAddress && state.recoveryEmailAddressPattern.isNotBlank()) {
                                append(" • Email: ${state.recoveryEmailAddressPattern}")
                            }
                        }
                    tvStatus.text = statusText
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
            }
            is AuthState.WaitPasswordRecoveryCode -> {
                livLoginInput?.let { liv ->
                    liv.visibility = View.VISIBLE
                    liv.labelText = "Email Recovery Code (numbers only):"
                    liv.modeView.visibility = View.GONE
                }
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                val tf = etLoginInput?.typeface
                etLoginInput?.inputType = InputType.TYPE_CLASS_NUMBER
                etLoginInput?.typeface = tf
                loginInputEngine?.isModeSwitchingEnabled = false
                loginInputEngine?.isSymbolPickerEnabled = false
                loginInputEngine?.setMode(com.teleflip.app.input.InputMode.NUMERIC)
                btnUseSim?.visibility = View.GONE
                btnForgotPassword?.visibility = View.GONE
                btnResetAccount?.visibility = View.GONE

                btnSubmit.nextFocusDownId = R.id.btn_login_proxy
                btnLoginProxy?.nextFocusUpId = R.id.btn_login_submit
                btnLoginProxy?.nextFocusDownId = R.id.btn_config_credentials
                btnConfig.nextFocusUpId = R.id.btn_login_proxy

                etLoginInput?.hint = "123456"
                etLoginInput?.setText("")
                btnSubmit.text = "Submit Recovery Code"

                if (state.errorMessage != null) {
                    tvStatus.text = "⚠️ Error: ${state.errorMessage}"
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                } else {
                    tvStatus.text =
                        if (state.recoveryEmailPattern.isNotBlank()) {
                            "Code sent to ${state.recoveryEmailPattern}"
                        } else {
                            "Enter code sent to recovery email"
                        }
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                }
            }
            is AuthState.WaitRegistration -> {
                configureRegistrationLoginViews(view, state)
            }
            is AuthState.Error -> {
                livLoginInput?.visibility = View.VISIBLE
                layoutQrContainer?.visibility = View.GONE
                btnSubmit.visibility = View.VISIBLE
                btnQrLogin?.visibility = View.GONE
                btnUseSim?.visibility = View.GONE
                btnSubmit.nextFocusDownId = R.id.btn_login_proxy
                btnLoginProxy?.nextFocusUpId = R.id.btn_login_submit
                btnLoginProxy?.nextFocusDownId = R.id.btn_config_credentials
                btnConfig.nextFocusUpId = R.id.btn_login_proxy
                val errorMessage = "⚠️ Error: ${state.message}"
                tvStatus.text = errorMessage
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                tvStatus.announceForAccessibility(errorMessage)
                com.teleflip.app.report.AdbReporter.reportError("Auth", state.message)
            }
            else -> {}
        }

        val progressLogin = view.findViewById<View>(R.id.progress_login)
        val doSubmit: () -> Unit = doSubmit@{
            loginInputEngine?.commitCurrentChar()
            registerFirstNameEngine?.commitCurrentChar()
            registerLastNameEngine?.commitCurrentChar()
            if (telegramManager.authState.value is AuthState.WaitRegistration) {
                handleRegistrationSubmit(
                    livRegisterFirstName = livRegisterFirstName,
                    livRegisterLastName = livRegisterLastName,
                    tvStatus = tvStatus,
                    btnSubmit = btnSubmit,
                    progressLogin = progressLogin,
                )
            } else if (telegramManager.isAuthQueryInProgress) {
                com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submit ignored: authorization query already in flight")
            } else {
                val text = etLoginInput?.text?.toString()?.trim() ?: ""
                if (text.isNotEmpty()) {
                    val currentAuth = telegramManager.authState.value
                    var normalizedPhone: String? = null
                    if (currentAuth is AuthState.WaitPhoneNumber) {
                        val knownCodes = loginCountryCatalog.map { it.callingCode }.toSet()
                        when (
                            val result =
                                com.teleflip.app.input.PhoneNumberNormalizer.normalize(
                                    rawInput = text,
                                    defaultCallingCode = selectedLoginCountry?.callingCode,
                                    knownCallingCodes = knownCodes,
                                )
                        ) {
                            is com.teleflip.app.input.PhoneNormalizationResult.Valid -> {
                                normalizedPhone = result.e164
                            }
                            is com.teleflip.app.input.PhoneNormalizationResult.Invalid -> {
                                val errMsg = "⚠️ ${result.reason}"
                                tvStatus.text = errMsg
                                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                                tvStatus.announceForAccessibility(result.reason)
                                showToast(result.reason, true)
                                etLoginInput?.requestFocus()
                                return@doSubmit
                            }
                        }
                    }
                    btnSubmit.isEnabled = false
                    btnSubmit.text = "Sending..."
                    tvStatus.text = "Contacting Telegram servers..."
                    tvStatus.setTextColor(ContextCompat.getColor(this, R.color.focus_highlight_gold))
                    progressLogin?.visibility = View.VISIBLE
                    val authStateName =
                        when (currentAuth) {
                            is AuthState.WaitPhoneNumber -> "phone"
                            is AuthState.WaitCode -> "code"
                            is AuthState.WaitPassword -> "password"
                            is AuthState.WaitPasswordRecoveryCode -> "recovery-code"
                            else -> "other"
                        }
                    com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submitting credentials/code for $authStateName")
                    when (currentAuth) {
                        is AuthState.WaitPhoneNumber ->
                            telegramManager.sendPhoneNumber(
                                normalizedPhone ?: text,
                                selectedLoginCountry?.callingCode,
                            )
                        is AuthState.WaitCode -> telegramManager.checkCode(text)
                        is AuthState.WaitPassword -> telegramManager.checkPassword(text)
                        is AuthState.WaitPasswordRecoveryCode -> telegramManager.recoverPassword(text)
                        else -> {
                            btnSubmit.isEnabled = true
                            progressLogin?.visibility = View.GONE
                        }
                    }
                } else {
                    val hint =
                        when (telegramManager.authState.value) {
                            is AuthState.WaitCode -> "Please enter verification code"
                            is AuthState.WaitPassword -> "Please enter password"
                            is AuthState.WaitPasswordRecoveryCode -> "Please enter recovery code"
                            else -> "Please enter a phone number"
                        }
                    showToast(hint, true)
                }
            }
        }

        btnSubmit.setOnClickListener { doSubmit() }
        btnConfig.setOnClickListener { showSettingsScreen() }

        // Paste for the login fields: keypad phones have no long-press, so a
        // copied phone number / verification code / password could not be
        // entered at all. The button only appears when the input is visible
        // and the clipboard holds text.
        val btnPaste = view.findViewById<Button>(R.id.btn_paste_login)
        val clipboardText =
            (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(this)
                ?.toString()
                .orEmpty()
        val inputVisible = livLoginInput?.visibility == View.VISIBLE
        btnPaste?.visibility = if (inputVisible && clipboardText.isNotBlank()) View.VISIBLE else View.GONE
        btnPaste?.setOnClickListener {
            val (digitsOnly, allowLeadingPlus) =
                when (telegramManager.authState.value) {
                    is AuthState.WaitCode, is AuthState.WaitPasswordRecoveryCode -> true to false
                    is AuthState.WaitPhoneNumber -> true to true
                    else -> false to false
                }
            val pasted = LoginPasteSanitizer.sanitize(clipboardText, digitsOnly, allowLeadingPlus)
            if (pasted.isEmpty()) {
                showToast("Clipboard has nothing to paste here", true)
            } else {
                etLoginInput?.requestFocus()
                loginInputEngine?.insertText(pasted)
                showToast("Pasted")
            }
        }

        updateLoginConnectionState(telegramManager.connectionState.value)
        updateLoginProgressState(telegramManager.isAuthQueryInProgress)

        val isPasswordScreen = state is AuthState.WaitPassword
        val isRegistrationScreen = state is AuthState.WaitRegistration
        softkeyManager.update(
            left = if (isPasswordScreen || isRegistrationScreen) "Symbols" else "Settings",
            center =
                when (state) {
                    is AuthState.WaitCode, is AuthState.WaitPasswordRecoveryCode -> "Verify"
                    is AuthState.WaitPassword -> "Submit"
                    is AuthState.WaitRegistration -> "Register"
                    is AuthState.WaitOtherDeviceConfirmation -> "Phone Login"
                    else -> "Send"
                },
            right = "Exit",
            onLeft = {
                if (isPasswordScreen) {
                    showSymbolsDialog { symbol -> loginInputEngine?.insertSymbol(symbol) }
                } else if (isRegistrationScreen) {
                    val activeEngine =
                        if (etRegisterLastName?.hasFocus() == true) {
                            registerLastNameEngine
                        } else {
                            registerFirstNameEngine
                        }
                    showSymbolsDialog { symbol -> activeEngine?.insertSymbol(symbol) }
                } else {
                    showSettingsScreen()
                }
            },
            onCenter = {
                if (currentFocus?.id == R.id.btn_retry_connection) {
                    telegramManager.retryConnection()
                } else if (currentFocus?.id == R.id.btn_login_country) {
                    btnCountry?.performClick()
                } else if (state is AuthState.WaitOtherDeviceConfirmation) {
                    telegramManager.showPhoneNumberLogin()
                } else {
                    doSubmit()
                }
            },
            onRight = { finish() },
        )

        if (state is AuthState.WaitRegistration) {
            etRegisterFirstName?.requestFocus()
        } else if (livLoginInput?.visibility == View.VISIBLE) {
            etLoginInput?.requestFocus()
        } else if (state is AuthState.WaitOtherDeviceConfirmation) {
            btnPhoneLogin?.requestFocus()
        }
    }

    private fun configureRegistrationLoginViews(
        view: View,
        state: AuthState.WaitRegistration,
    ) {
        view.findViewById<View>(R.id.liv_login_input)?.visibility = View.GONE
        view.findViewById<View>(R.id.layout_qr_container)?.visibility = View.GONE
        view.findViewById<View>(R.id.layout_registration_container)?.visibility = View.VISIBLE
        view.findViewById<Button>(R.id.btn_login_submit)?.apply {
            visibility = View.VISIBLE
            text = "Register"
        }
        view.findViewById<View>(R.id.btn_use_sim_number)?.visibility = View.GONE
        view.findViewById<View>(R.id.btn_qr_login)?.visibility = View.GONE

        view.findViewById<LabeledInputView>(R.id.liv_register_first_name)?.let { liv ->
            liv.modeView.visibility = View.VISIBLE
            liv.setError(null)
            if (pendingRegisterFirstName.isNotEmpty() && liv.text.isEmpty()) {
                liv.text = pendingRegisterFirstName
                liv.setSelection(pendingRegisterFirstName.length)
            }
        }
        view.findViewById<LabeledInputView>(R.id.liv_register_last_name)?.let { liv ->
            liv.modeView.visibility = View.VISIBLE
            liv.setError(null)
            if (pendingRegisterLastName.isNotEmpty() && liv.text.isEmpty()) {
                liv.text = pendingRegisterLastName
                liv.setSelection(pendingRegisterLastName.length)
            }
        }

        val tvRegisterTerms = view.findViewById<TextView>(R.id.tv_register_terms)
        val termsNotice = com.teleflip.app.model.RegistrationPolicy.formatTermsNotice(state.termsOfServiceText, state.minUserAge)
        if (termsNotice.isNotEmpty()) {
            tvRegisterTerms?.text = termsNotice
            tvRegisterTerms?.visibility = View.VISIBLE
        } else {
            tvRegisterTerms?.visibility = View.GONE
        }

        val tvStatus = view.findViewById<TextView>(R.id.tv_login_status) ?: return
        if (state.errorMessage != null) {
            val errorMessage = "⚠️ Error: ${state.errorMessage}"
            tvStatus.text = errorMessage
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
            tvStatus.announceForAccessibility(errorMessage)
        } else {
            tvStatus.text = "New number! Enter your name to create your Telegram account."
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun handleRegistrationSubmit(
        livRegisterFirstName: LabeledInputView?,
        livRegisterLastName: LabeledInputView?,
        tvStatus: TextView,
        btnSubmit: Button,
        progressLogin: View?,
    ) {
        if (telegramManager.isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo("Login", "Registration submit ignored: authorization query already in flight")
            return
        }
        val firstName = etRegisterFirstName?.text?.toString().orEmpty()
        val lastName = etRegisterLastName?.text?.toString().orEmpty()
        livRegisterFirstName?.setError(null)
        livRegisterLastName?.setError(null)

        when (val result = com.teleflip.app.model.RegistrationPolicy.validate(firstName, lastName)) {
            is com.teleflip.app.model.RegistrationPolicy.ValidationResult.Invalid -> {
                val warning = "⚠️ ${result.message}"
                if (result.isFirstNameError) {
                    livRegisterFirstName?.setError(result.message)
                    etRegisterFirstName?.requestFocus()
                } else {
                    livRegisterLastName?.setError(result.message)
                    etRegisterLastName?.requestFocus()
                }
                tvStatus.text = warning
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
                tvStatus.announceForAccessibility(warning)
                showToast(result.message, true)
            }
            is com.teleflip.app.model.RegistrationPolicy.ValidationResult.Valid -> {
                pendingRegisterFirstName = result.firstName
                pendingRegisterLastName = result.lastName
                val currentAuth = telegramManager.authState.value as? AuthState.WaitRegistration
                val shouldPromptTerms =
                    currentAuth != null &&
                        currentAuth.showTermsPopup &&
                        (currentAuth.termsOfServiceText.isNotBlank() || currentAuth.minUserAge > 0)
                if (shouldPromptTerms && currentAuth != null) {
                    showRegistrationTermsDialog(currentAuth, result.firstName, result.lastName, tvStatus, btnSubmit, progressLogin)
                } else {
                    dispatchRegistration(result.firstName, result.lastName, tvStatus, btnSubmit, progressLogin)
                }
            }
        }
    }

    private fun showRegistrationTermsDialog(
        state: AuthState.WaitRegistration,
        firstName: String,
        lastName: String,
        tvStatus: TextView,
        btnSubmit: Button,
        progressLogin: View?,
    ) {
        val message = com.teleflip.app.model.RegistrationPolicy.formatTermsNotice(state.termsOfServiceText, state.minUserAge)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Terms of Service")
            .setMessage(message)
            .setPositiveButton("Accept & Register") { dialog, _ ->
                dialog.dismiss()
                dispatchRegistration(firstName, lastName, tvStatus, btnSubmit, progressLogin)
            }
            .setNegativeButton("Cancel") { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun dispatchRegistration(
        firstName: String,
        lastName: String,
        tvStatus: TextView,
        btnSubmit: Button,
        progressLogin: View?,
    ) {
        if (telegramManager.isAuthQueryInProgress) {
            return
        }
        btnSubmit.isEnabled = false
        btnSubmit.text = "Registering..."
        tvStatus.text = "Creating your Telegram account..."
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.focus_highlight_gold))
        progressLogin?.visibility = View.VISIBLE
        com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submitting registration details")
        telegramManager.registerUser(firstName = firstName, lastName = lastName)
    }

    private fun updateLoginConnectionState(status: String) {
        val btnRetry = findViewById<Button>(R.id.btn_retry_connection) ?: return
        val tvStatus = findViewById<TextView>(R.id.tv_login_status) ?: return

        if (status == "Init error") {
            btnRetry.visibility = View.VISIBLE
            btnRetry.setOnClickListener { telegramManager.retryConnection() }
            val currentAuth = telegramManager.authState.value
            val err =
                when (currentAuth) {
                    is AuthState.WaitPhoneNumber -> currentAuth.errorMessage
                    is AuthState.WaitOtherDeviceConfirmation -> currentAuth.errorMessage
                    is AuthState.WaitCode -> currentAuth.errorMessage
                    is AuthState.WaitPassword -> currentAuth.errorMessage
                    is AuthState.WaitRegistration -> currentAuth.errorMessage
                    is AuthState.Error -> currentAuth.message
                    else -> null
                }
            tvStatus.text = err?.let { "⚠️ Error: $it" } ?: "⚠️ Connection Init Error. Native client failed to start."
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
        } else {
            btnRetry.visibility = View.GONE
        }
        updateLoginFocusChain()
    }

    private fun updateLoginProgressState(inProgress: Boolean) {
        val btnSubmit = findViewById<Button>(R.id.btn_login_submit) ?: return
        val progressLogin = findViewById<View>(R.id.progress_login) ?: return

        if (inProgress) {
            btnSubmit.isEnabled = false
            btnSubmit.text = "Sending..."
            progressLogin.visibility = View.VISIBLE
        } else {
            btnSubmit.isEnabled = true
            progressLogin.visibility = View.GONE
            val defaultText =
                when (telegramManager.authState.value) {
                    is AuthState.WaitCode -> "Verify Code"
                    is AuthState.WaitPassword -> "Submit Password"
                    is AuthState.WaitRegistration -> "Register"
                    is AuthState.WaitOtherDeviceConfirmation -> "Waiting for Scan..."
                    else -> "Send Code"
                }
            btnSubmit.text = defaultText
        }
    }

    private fun setupLoginCountryPicker(
        btnCountry: Button?,
        btnUseSim: Button?,
        btnSubmit: Button,
        tvStatus: TextView,
        state: AuthState.WaitPhoneNumber,
    ) {
        loginCountryCatalog = com.teleflip.app.ui.CountryCatalog.loadFromAssets(this)
        if (selectedLoginCountry == null) {
            selectedLoginCountry =
                com.teleflip.app.ui.CountryCatalog.resolveDefaultCountry(
                    entries = loginCountryCatalog,
                    simCountryIso = getSimCountryIso(),
                    phoneFormatDefaultCountry = getPhoneFormatDefaultCountry(),
                    localeCountry = java.util.Locale.getDefault().country,
                )
        }

        val applyCountryUi: (com.teleflip.app.ui.CountryEntry?) -> Unit = { country ->
            btnCountry?.text = country?.buttonLabel ?: "Select Country"
            etLoginInput?.hint = country?.exampleHint ?: "+1 555 123 4567"
        }

        btnCountry?.visibility = View.VISIBLE
        applyCountryUi(selectedLoginCountry)

        val detected = getDevicePhoneNumber()
        applyInitialLoginPhonePrefill(detected, btnUseSim, btnSubmit, applyCountryUi)
        attachLoginPhonePrefixSync(applyCountryUi)
        wireLoginCountryButton(btnCountry, applyCountryUi)

        if (state.errorMessage != null) {
            val errorMessage = "⚠️ Error: ${state.errorMessage}"
            tvStatus.text = errorMessage
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_error))
            tvStatus.announceForAccessibility(errorMessage)
        } else if (!detected.isNullOrBlank()) {
            tvStatus.text = "Detected SIM phone number"
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.focus_highlight_gold))
        } else {
            tvStatus.text = "Enter phone number linked to Telegram"
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun applyInitialLoginPhonePrefill(
        detected: String?,
        btnUseSim: Button?,
        btnSubmit: Button,
        applyCountryUi: (com.teleflip.app.ui.CountryEntry?) -> Unit,
    ) {
        if (!detected.isNullOrBlank()) {
            val formatted = com.teleflip.app.input.PhoneNumberNormalizer.formatForDisplay(detected)
            com.teleflip.app.ui.CountryCatalog.matchPrefix(
                loginCountryCatalog,
                formatted,
                selectedLoginCountry,
            )?.let {
                selectedLoginCountry = it
                applyCountryUi(it)
            }
            if (etLoginInput?.text.isNullOrEmpty()) {
                etLoginInput?.setText(formatted)
                etLoginInput?.setSelection(etLoginInput?.text?.length ?: 0)
            }
            btnUseSim?.visibility = View.VISIBLE
            btnUseSim?.text = "Use SIM ($formatted)"
            btnUseSim?.setOnClickListener {
                etLoginInput?.setText(formatted)
                etLoginInput?.setSelection(etLoginInput?.text?.length ?: 0)
                com.teleflip.app.ui.CountryCatalog.matchPrefix(
                    loginCountryCatalog,
                    formatted,
                    selectedLoginCountry,
                )?.let {
                    selectedLoginCountry = it
                    applyCountryUi(it)
                }
                btnSubmit.requestFocus()
            }
        } else {
            btnUseSim?.visibility = View.GONE
            if (etLoginInput?.text.isNullOrEmpty()) {
                selectedLoginCountry?.let { country ->
                    etLoginInput?.setText(country.formattedCallingCode)
                    etLoginInput?.setSelection(etLoginInput?.text?.length ?: 0)
                }
            }
        }
    }

    private fun attachLoginPhonePrefixSync(applyCountryUi: (com.teleflip.app.ui.CountryEntry?) -> Unit) {
        etLoginInput?.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {}

                override fun afterTextChanged(s: android.text.Editable?) {
                    val current = s?.toString().orEmpty()
                    val matched =
                        com.teleflip.app.ui.CountryCatalog.matchPrefix(
                            loginCountryCatalog,
                            current,
                            selectedLoginCountry,
                        )
                    if (matched != null && matched != selectedLoginCountry) {
                        selectedLoginCountry = matched
                        applyCountryUi(matched)
                    }
                }
            },
        )
    }

    private fun wireLoginCountryButton(
        btnCountry: Button?,
        applyCountryUi: (com.teleflip.app.ui.CountryEntry?) -> Unit,
    ) {
        btnCountry?.setOnClickListener {
            loginInputEngine?.commitCurrentChar()
            com.teleflip.app.ui.CountrySelectDialog(
                context = this,
                countries = loginCountryCatalog,
                selectedCountry = selectedLoginCountry,
                keypadTimeoutMs = telegramManager.keypadTimeoutMs,
            ) { picked ->
                val prev = selectedLoginCountry
                selectedLoginCountry = picked
                applyCountryUi(picked)
                val replaced =
                    com.teleflip.app.ui.CountryCatalog.replaceCallingCodePrefix(
                        currentInput = etLoginInput?.text?.toString().orEmpty(),
                        previousCountry = prev,
                        newCountry = picked,
                        entries = loginCountryCatalog,
                    )
                val formatted = com.teleflip.app.input.PhoneNumberNormalizer.formatForDisplay(replaced)
                etLoginInput?.setText(formatted)
                etLoginInput?.setSelection(etLoginInput?.text?.length ?: 0)
                etLoginInput?.requestFocus()
            }.show()
        }
    }

    private fun getSimCountryIso(): String? {
        return try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            tm?.simCountryIso?.takeIf { it.isNotBlank() }
                ?: tm?.networkCountryIso?.takeIf { it.isNotBlank() }
        } catch (ignored: Throwable) {
            null
        }
    }

    private fun getPhoneFormatDefaultCountry(): String? {
        return try {
            org.telegram.PhoneFormat.PhoneFormat.getInstance().defaultCountry?.takeIf { it.isNotBlank() }
        } catch (ignored: Throwable) {
            null
        }
    }

    private fun updateLoginFocusChain() {
        val btnSubmit = findViewById<Button>(R.id.btn_login_submit) ?: return
        val btnRetry = findViewById<Button>(R.id.btn_retry_connection) ?: return
        val btnSim = findViewById<Button>(R.id.btn_use_sim_number) ?: return
        val btnProxy = findViewById<Button>(R.id.btn_login_proxy)
        val btnConfig = findViewById<Button>(R.id.btn_config_credentials) ?: return
        val regContainer = findViewById<View>(R.id.layout_registration_container)
        val isRegVisible = regContainer?.visibility == View.VISIBLE

        if (isRegVisible) {
            etRegisterFirstName?.nextFocusDownId = R.id.liv_register_last_name
            etRegisterLastName?.nextFocusUpId = R.id.liv_register_first_name
            etRegisterLastName?.nextFocusDownId = R.id.btn_login_submit
            btnSubmit.nextFocusUpId = R.id.liv_register_last_name
        } else if (!linkStandardLoginInputFocusChain(btnSubmit)) {
            return
        }

        var prevId = R.id.btn_login_submit

        if (btnRetry.visibility == View.VISIBLE) {
            findViewById<View>(prevId)?.nextFocusDownId = R.id.btn_retry_connection
            btnRetry.nextFocusUpId = prevId
            prevId = R.id.btn_retry_connection
        }

        if (btnSim.visibility == View.VISIBLE) {
            findViewById<View>(prevId)?.nextFocusDownId = R.id.btn_use_sim_number
            btnSim.nextFocusUpId = prevId
            prevId = R.id.btn_use_sim_number
        }

        if (isRegVisible && btnProxy?.visibility == View.VISIBLE) {
            findViewById<View>(prevId)?.nextFocusDownId = R.id.btn_login_proxy
            btnProxy.nextFocusUpId = prevId
            prevId = R.id.btn_login_proxy
        }

        findViewById<View>(prevId)?.nextFocusDownId = R.id.btn_config_credentials
        btnConfig.nextFocusUpId = prevId
    }

    private fun linkStandardLoginInputFocusChain(btnSubmit: Button): Boolean {
        val etInput = etLoginInput ?: return false
        val btnCountry = findViewById<Button>(R.id.btn_login_country)
        if (btnCountry != null && btnCountry.visibility == View.VISIBLE) {
            btnCountry.nextFocusDownId = R.id.liv_login_input
            etInput.nextFocusUpId = R.id.btn_login_country
        } else {
            etInput.nextFocusUpId = View.NO_ID
        }

        val btnPaste = findViewById<Button>(R.id.btn_paste_login)
        if (btnPaste != null && btnPaste.visibility == View.VISIBLE) {
            etInput.nextFocusDownId = R.id.btn_paste_login
            btnPaste.nextFocusUpId = R.id.liv_login_input
            btnPaste.nextFocusDownId = R.id.btn_login_submit
            btnSubmit.nextFocusUpId = R.id.btn_paste_login
        } else {
            etInput.nextFocusDownId = R.id.btn_login_submit
            btnSubmit.nextFocusUpId = R.id.liv_login_input
        }
        return true
    }

    private fun showAccountResetConfirmationDialog() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Reset Account?")
            .setMessage(
                "Warning: Resetting your account will permanently delete your session and cloud messages for this account. This action cannot be undone. Are you sure you want to reset your account?",
            )
            .setPositiveButton("Reset Account") { dialog, _ ->
                dialog.dismiss()
                telegramManager.resetAccount()
            }
            .setNegativeButton("Cancel") { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun hasTelephonyPermission(): Boolean {
        val hasPhoneState = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val hasPhoneNumbers = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_NUMBERS) == PackageManager.PERMISSION_GRANTED
        return hasPhoneState || hasPhoneNumbers
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun getDevicePhoneNumberApi33(): String? {
        try {
            val sm = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            if (sm != null) {
                try {
                    @Suppress("MissingPermission")
                    val activeList = sm.activeSubscriptionInfoList
                    if (!activeList.isNullOrEmpty()) {
                        for (sub in activeList) {
                            try {
                                @Suppress("MissingPermission", "NewApi", "InlinedApi")
                                val raw = sm.getPhoneNumber(sub.subscriptionId)
                                val formatted = cleanAndFormatPhoneNumber(raw)
                                if (formatted != null) return formatted
                            } catch (e: SecurityException) {
                                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ sub SecurityException: ${e.message}")
                            } catch (e: Throwable) {
                                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ sub getPhoneNumber failed: ${e.message}")
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    org.telegram.messenger.FileLog.e(
                        "getDevicePhoneNumber API 33+ activeSubscriptionInfoList SecurityException: ${e.message}",
                    )
                } catch (e: Throwable) {
                    org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ activeSubscriptionInfoList failed: ${e.message}")
                }

                // Fallback to DEFAULT_SUBSCRIPTION_ID on API 33+
                try {
                    @Suppress("MissingPermission", "NewApi", "InlinedApi")
                    val raw = sm.getPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID)
                    val formatted = cleanAndFormatPhoneNumber(raw)
                    if (formatted != null) return formatted
                } catch (e: SecurityException) {
                    org.telegram.messenger.FileLog.e(
                        "getDevicePhoneNumber API 33+ DEFAULT_SUBSCRIPTION_ID SecurityException: ${e.message}",
                    )
                } catch (e: Throwable) {
                    org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ DEFAULT_SUBSCRIPTION_ID failed: ${e.message}")
                }
            }
        } catch (e: SecurityException) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ SubscriptionManager SecurityException: ${e.message}")
        } catch (e: Throwable) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ failed: ${e.message}")
        }
        return null
    }

    @android.annotation.SuppressLint("NewApi", "InlinedApi")
    private fun getDevicePhoneNumber(): String? {
        if (!hasTelephonyPermission()) {
            return null
        }

        // Branch 1: API Level 33 and newer (Android 13+ / TIRAMISU+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return getDevicePhoneNumberApi33()
        }

        // Branch 2: API Level 30 to 32 (Android 11 to Android 12L / R..S_V2)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val sm = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                if (sm != null) {
                    @Suppress("MissingPermission", "DEPRECATION")
                    val activeList = sm.activeSubscriptionInfoList
                    if (!activeList.isNullOrEmpty()) {
                        for (sub in activeList) {
                            @Suppress("DEPRECATION")
                            val raw = sub.number
                            val formatted = cleanAndFormatPhoneNumber(raw)
                            if (formatted != null) return formatted
                        }
                    }
                }
            } catch (e: SecurityException) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 SubscriptionManager SecurityException: ${e.message}")
            } catch (e: Throwable) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 SubscriptionManager failed: ${e.message}")
            }

            // Fallback to TelephonyManager for API 30-32
            try {
                val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                if (tm != null) {
                    @Suppress("MissingPermission", "DEPRECATION")
                    val raw = tm.line1Number
                    val formatted = cleanAndFormatPhoneNumber(raw)
                    if (formatted != null) return formatted
                }
            } catch (e: SecurityException) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 TelephonyManager SecurityException: ${e.message}")
            } catch (e: Throwable) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 TelephonyManager failed: ${e.message}")
            }

            return null
        }

        // Branch 3: API Level below 30 (Legacy API levels < 30)
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (tm != null) {
                @Suppress("MissingPermission", "DEPRECATION")
                val raw = tm.line1Number
                val formatted = cleanAndFormatPhoneNumber(raw)
                if (formatted != null) return formatted
            }
        } catch (e: SecurityException) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy TelephonyManager SecurityException: ${e.message}")
        } catch (e: Throwable) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy TelephonyManager failed: ${e.message}")
        }

        try {
            val sm = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            if (sm != null) {
                @Suppress("MissingPermission", "DEPRECATION")
                val activeList = sm.activeSubscriptionInfoList
                if (!activeList.isNullOrEmpty()) {
                    for (sub in activeList) {
                        @Suppress("DEPRECATION")
                        val raw = sub.number
                        val formatted = cleanAndFormatPhoneNumber(raw)
                        if (formatted != null) return formatted
                    }
                }
            }
        } catch (e: SecurityException) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy SubscriptionManager SecurityException: ${e.message}")
        } catch (e: Throwable) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy SubscriptionManager failed: ${e.message}")
        }

        return null
    }

    // =========================================================================
    // SCREEN 4: SETTINGS & CONFIGURATION
    // =========================================================================
    private fun openBrowser(
        url: String? = null,
        miniApp: Boolean = false,
    ) {
        val intent = Intent(this, BrowserActivity::class.java)
        if (!url.isNullOrBlank()) intent.putExtra(BrowserActivity.EXTRA_URL, url)
        if (miniApp) intent.putExtra(BrowserActivity.EXTRA_MINI_APP, true)
        startActivity(intent)
    }

    /**
     * Image browser (phase108 spec §2a/§2b): the dialog lists SD-card
     * pictures; opening one builds a synthetic [MessageModel] so the
     * media viewer can show it — `.gif` maps to ANIMATION so it routes
     * through the animated path, the rest are PHOTO. `mediaFileId = 0`
     * is the guard: the viewer's `!= 0` checks never fire a download
     * request for a gallery file, and Save copies the file to the
     * phone's Pictures folder. The whole sorted list rides along as
     * the viewer's playlist, so `7`/`9` step through it (step 4).
     */
    private fun showImageBrowser() {
        ImageBrowserDialog(
            context = this,
            onOpenImage = { _, entries, position ->
                val playlist = entries.map { galleryMessage(it) }
                openMediaViewer(playlist[position], playlist, position)
            },
        ).show()
    }

    /** Synthetic viewer model for one gallery file (phase108 spec §2b). */
    private fun galleryMessage(entry: ImageBrowserHelper.ImageEntry): MessageModel =
        MessageModel(
            id = -1L,
            chatId = 0L,
            senderName = "",
            text = entry.name,
            time = "",
            isOutbound = false,
            mediaType = ImageBrowserHelper.mediaTypeForFile(entry.name),
            mediaFilePath = entry.path,
            mediaFileId = 0,
        )

    private fun showMcpTestDialog() {
        val config = McpStorage.getConfig(this)
        McpTestDialog(this, lifecycleScope, config) {
            McpSettingsDialog(this, telegramManager.keypadTimeoutMs).show()
        }.show()
    }

    // ---- Self-update (1.0.7, Phase 1.0.7 spec §2 / §4) ----

    private fun updateManager(): UpdateManager =
        UpdateManager(
            currentVersionCode = BuildConfig.VERSION_CODE,
            signerChecker = PackageManagerSignerChecker(this),
            installer = SystemUpdateInstaller(this),
        )

    /**
     * The dialog the manual check and the launch prompt share: the
     * caller drives the UpdateManager and renders each state; LSK /
     * Center downloads or installs, RSK / Back dismisses (Later).
     * Installing clears the worker's pending record — the update is
     * in the system installer's hands, so the next launch must not
     * re-prompt for the version just installed.
     *
     * Bug (c): Back / RSK during a download CANCELS it (the dialog's
     * Downloading / Verifying states label the key "Cancel"), and a
     * Download tap never starts a second writer on the same APK file
     * — a restart first cancels-and-joins any in-flight download, so
     * two coroutines can never interleave bytes into one file (that
     * corruption is what the SHA-256 gate was deleting, bug (h)).
     * The partial file is kept either way, so the next attempt
     * resumes it with Range.
     */
    private fun newUpdateDialog(manager: UpdateManager): UpdateDialog {
        var dialog: UpdateDialog? = null
        dialog =
            UpdateDialog(
                context = this,
                onDownload = { info ->
                    if (!updateDownloadStarting) {
                        updateDownloadStarting = true
                        lifecycleScope.launch {
                            try {
                                updateDownloadJob?.cancelAndJoin()
                                val cancelled = AtomicBoolean(false)
                                updateDownloadCancelled = cancelled
                                updateDownloadJob =
                                    lifecycleScope.launch(Dispatchers.IO) {
                                        val result =
                                            manager.downloadUpdate(
                                                info,
                                                UpdateManager.targetFile(filesDir),
                                                isCancelled = { cancelled.get() },
                                            ) { state -> dialog?.render(state) }
                                        withContext(Dispatchers.Main) {
                                            dialog?.render(result)
                                        }
                                    }
                            } finally {
                                updateDownloadStarting = false
                            }
                        }
                    }
                },
                onInstall = { apkFile ->
                    val result = manager.installUpdate(apkFile)
                    dialog?.render(result)
                    if (result is UpdateState.Installing) {
                        UpdateStore.clearPendingUpdate(this)
                    }
                },
                onOpenUnknownSources = {
                    startActivity(unknownAppSourcesIntent(this))
                },
                onClosed = {
                    updateDownloadCancelled?.set(true)
                    updateDownloadJob?.cancel()
                },
            )
        return requireNotNull(dialog)
    }

    /**
     * Shows the daily worker's pending update once per launch, on
     * the chat list the login lands on. Nothing when there is no
     * record, the record is stale, or the version is not newer than
     * the installed one. Tapping Later leaves the record in place —
     * the next launch offers the same update again.
     */
    private fun maybeShowPendingUpdatePrompt() {
        if (pendingUpdatePromptShown) return
        pendingUpdatePromptShown = true
        val info = UpdateStore.pendingUpdate(this) ?: return
        if (!UpdateCheck.isUpdateAvailable(info, BuildConfig.VERSION_CODE)) return
        val dialog = newUpdateDialog(updateManager())
        dialog.show()
        dialog.render(UpdateState.UpdateAvailable(info))
    }

    /**
     * Crash-reporter attach + first flush for this activity
     * (crash-report port P-01; bug-report auto-send step 3):
     * [AdbReporter.init] re-attaches the log file / queue (the
     * handler itself installed once, in TeleFlipApp.onCreate),
     * then any reports queued by a crashed run flush before new
     * work starts. 1.1.4: guarded like the TeleFlipApp startup —
     * the reporter must never break activity start, so any
     * failure here is swallowed whole.
     */
    private fun initCrashReporter() {
        try {
            AdbReporter.init(this)
            AdbReporter.flushQueuedReports()
        } catch (ignored: Throwable) {
            // Diagnostics only; activity start continues regardless.
        }
    }

    /**
     * Flushes queued bug reports whenever connectivity returns
     * (queue item 6, spec §6 step 3) — the app's existing
     * [ConnectivityManager.NetworkCallback] pattern, as in
     * [TeleFlipNotificationService]. `onAvailable` also fires once
     * for the current network at registration, which is a harmless
     * second launch flush. Never throws; unregistered in [onDestroy].
     */
    private fun registerReportFlushNetworkCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            reportFlushConnectivityManager = cm
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        AdbReporter.flushQueuedReports()
                    }
                }
            reportFlushNetworkCallback = callback
            cm.registerDefaultNetworkCallback(callback)
        } catch (ignored: Throwable) {
        }
    }

    private fun unregisterReportFlushNetworkCallback() {
        try {
            reportFlushNetworkCallback?.let { reportFlushConnectivityManager?.unregisterNetworkCallback(it) }
        } catch (ignored: Throwable) {
        }
        reportFlushNetworkCallback = null
    }

    /**
     * Sends the oldest queued bug report by opening the phone's mail
     * composer with To / Subject / Body auto-filled (full body via
     * [ReportMailSender], `mailto:` fallback). The report stays queued
     * until Joe confirms the mail was sent — the composer gives no
     * result back, so the confirm dialog is the shell's confirmation
     * (bug-report-email README pattern). No mail app on the phone is a
     * plain-language message, not a crash, and the report stays queued.
     * Backing out of the confirm with RSK/Back keeps the report queued,
     * same as "Not yet" — nothing is dropped unless he taps "Yes, sent".
     */
    private fun sendOldestQueuedReport(onDone: (() -> Unit)? = null) {
        val report = AdbReporter.oldestPendingReport()
        if (report == null) {
            showToast("No bug reports queued.")
            onDone?.invoke()
            return
        }
        if (!ReportMailSender.sendReport(this, report)) {
            val dialog = AlertDialog.Builder(this)
            dialog.setTitle("Bug reports")
            dialog.setMessage("No email app found on this phone — the report stays queued.")
            dialog.setPositiveButton("OK", null)
            dialog.show()
            onDone?.invoke()
            return
        }
        val confirm = AlertDialog.Builder(this)
        confirm.setTitle("Bug reports")
        confirm.setMessage("Did the email send?")
        confirm.setPositiveButton("Yes, sent") { _, _ ->
            AdbReporter.dropReport(report.id)
            showToast("Bug report sent — thanks.")
            onDone?.invoke()
        }
        confirm.setNegativeButton("Not yet") { _, _ -> onDone?.invoke() }
        confirm.show()
    }

    /**
     * Manual "Check for Updates" from Settings: runs the live check
     * on a background thread and renders the result — the prompt when
     * an update exists, "You're up to date" when there is none, the
     * plain-language reason on a failed check. Up-to-date also drops
     * a stale pending record so the launch prompt stays quiet.
     */
    private fun runManualUpdateCheck() {
        val manager = updateManager()
        val dialog = newUpdateDialog(manager)
        dialog.show()
        dialog.render(UpdateState.Checking)
        lifecycleScope.launch(Dispatchers.IO) {
            val state = manager.checkForUpdates()
            withContext(Dispatchers.Main) {
                dialog.render(state)
                if (state is UpdateState.UpToDate) {
                    UpdateStore.clearPendingUpdate(this@MainActivity)
                }
            }
        }
    }

    private fun showSettingsScreen() {
        navigateTo(Screen.SETTINGS) {
            renderSettingsScreen()
        }
    }

    private fun renderSettingsScreen() {
        commitActiveInputEngines()
        currentScreen = Screen.SETTINGS
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_settings, mainContainer, true)

        val layoutProfileCard = view.findViewById<View>(R.id.layout_settings_profile_card)
        val livId = view.findViewById<LabeledInputView>(R.id.liv_api_id)
        val livHash = view.findViewById<LabeledInputView>(R.id.liv_api_hash)
        val etId = livId?.editText
        val etHash = livHash?.editText
        val spTimeout = view.findViewById<Spinner>(R.id.sp_keypad_timeout)
        val btnBgPush = view.findViewById<Button>(R.id.btn_toggle_bg_notifications)
        val btnSyncContacts = view.findViewById<Button>(R.id.btn_sync_contacts)
        val btnEditProfile = view.findViewById<Button>(R.id.btn_edit_profile)
        val btnProfilePhoto = view.findViewById<Button>(R.id.btn_profile_photo)
        val btnChangePhone = view.findViewById<Button>(R.id.btn_change_phone)
        val btnAccounts = view.findViewById<Button>(R.id.btn_accounts)
        val btnTelegramPrivacy = view.findViewById<Button>(R.id.btn_telegram_privacy)
        val btnTwoStep = view.findViewById<Button>(R.id.btn_two_step)
        btnTelegramPrivacy?.setOnClickListener { featureMenus.privacy() }
        btnTwoStep?.setOnClickListener { featureMenus.twoStep() }
        val btnActiveSessions = view.findViewById<Button>(R.id.btn_active_sessions)
        val btnBlockedUsers = view.findViewById<Button>(R.id.btn_blocked_users)
        val btnPasscodeLock = view.findViewById<Button>(R.id.btn_passcode_lock)
        val btnProxySettings = view.findViewById<Button>(R.id.btn_proxy_settings)
        val btnMcpSettings = view.findViewById<Button>(R.id.btn_mcp_settings)
        val btnVoiceModel = view.findViewById<Button>(R.id.btn_voice_model)
        val btnStorageLocation = view.findViewById<Button>(R.id.btn_storage_location)
        val btnTheme = view.findViewById<Button>(R.id.btn_theme)
        val btnFontSize = view.findViewById<Button>(R.id.btn_font_size)
        val btnKeypad = view.findViewById<Button>(R.id.btn_keypad)
        val btnAutoDownload = view.findViewById<Button>(R.id.btn_auto_download)
        val btnDownloads = view.findViewById<Button>(R.id.btn_downloads)
        val btnKeepMedia = view.findViewById<Button>(R.id.btn_keep_media)
        val btnChatCacheSize = view.findViewById<Button>(R.id.btn_chat_cache_size)
        val btnSaveToGallery = view.findViewById<Button>(R.id.btn_save_to_gallery)
        val btnClearCache = view.findViewById<Button>(R.id.btn_clear_cache)
        val btnBackupSession = view.findViewById<Button>(R.id.btn_backup_session)
        val btnRestoreSession = view.findViewById<Button>(R.id.btn_restore_session)
        val btnCheckUpdates = view.findViewById<Button>(R.id.btn_check_updates)
        val btnAskQuestion = view.findViewById<Button>(R.id.btn_ask_question)
        val btnTelegramFaq = view.findViewById<Button>(R.id.btn_telegram_faq)
        val btnSendBugReports = view.findViewById<Button>(R.id.btn_send_bug_reports)
        val btnSave = view.findViewById<Button>(R.id.btn_save_config)
        val btnLogout = view.findViewById<Button>(R.id.btn_logout)
        val btnBack = view.findViewById<Button>(R.id.btn_back_to_chats)

        val tvUser = view.findViewById<TextView>(R.id.tv_settings_user)
        val tvStatus = view.findViewById<TextView>(R.id.tv_settings_status)

        telegramManager.loadCurrentUser()
        lifecycleScope.launch {
            telegramManager.currentUser.collectLatest { profile ->
                if (profile != null) {
                    val name = "${profile.firstName} ${profile.lastName}".trim().ifBlank { "User #${profile.userId}" }
                    val phone = if (profile.phoneNumber.isNotBlank()) " (${profile.phoneNumber})" else ""
                    tvUser?.text = "Account: $name$phone"
                    val handle = if (profile.username.isNotBlank()) "@${profile.username} • " else ""
                    tvStatus?.text = "${handle}Bio: ${profile.bio.ifBlank { "None" }}"
                    btnProfilePhoto?.text =
                        ProfilePhotoPolicy.settingsLabel(profile.profilePhotoId)
                    btnChangePhone?.text =
                        ChangePhonePolicy.settingsLabel(profile.phoneNumber)
                }
            }
        }

        fun updateStorageLabels() {
            val currentStorage = com.teleflip.app.storage.StorageManager.getSelectedStorageType(this)
            val storageLabel =
                if (currentStorage == com.teleflip.app.storage.StorageLocationType.SD_CARD) {
                    "MicroSD Card"
                } else {
                    "Internal Storage"
                }
            btnStorageLocation?.text = "💾 Storage: $storageLabel"

            val autoMode = com.teleflip.app.storage.StorageManager.getAutoDownloadMode(this)
            btnAutoDownload?.text = "📥 Auto-Download: ${autoMode.label}"

            val keepMedia = com.teleflip.app.storage.StorageManager.getKeepMediaDuration(this)
            btnKeepMedia?.text = "⏳ Keep Media: ${keepMedia.label}"

            btnChatCacheSize?.text = "💬 Chat Cache Size: ${ChatCacheSizeOptions.labelFor(telegramManager.getChatCacheMaxBytes())}"

            val saveEnabled = com.teleflip.app.storage.StorageManager.isSaveToDownloadsEnabled(this)
            btnSaveToGallery?.text = "📁 Save to Downloads: ${if (saveEnabled) "ON" else "OFF"}"
        }
        updateStorageLabels()

        layoutProfileCard?.setOnClickListener { showEditProfileMenu() }
        btnEditProfile?.setOnClickListener { showEditProfileMenu() }
        btnProfilePhoto?.setOnClickListener { showProfilePhotoMenu() }
        btnChangePhone?.setOnClickListener { showChangePhoneFlow() }

        // Accounts (parity B12 slice 2): label names the active
        // slot and the count against the 3-account cap; selecting
        // opens the D-pad account list (switch / add account).
        btnAccounts?.text =
            com.teleflip.app.model.AccountListLabels.settingsLabel(
                activeSlot = com.teleflip.app.storage.AccountSlots.activeSlot(this),
                occupied = com.teleflip.app.storage.AccountSlots.occupiedSlots(this),
                savedLabel =
                    com.teleflip.app.storage.AccountSlots.label(
                        this,
                        com.teleflip.app.storage.AccountSlots.activeSlot(this),
                    ),
            )
        btnAccounts?.setOnClickListener { accountSwitchDialogs.showAccountsDialog() }
        btnActiveSessions?.setOnClickListener { showActiveSessionsMenu() }
        btnBlockedUsers?.setOnClickListener { chatMuteBlockedUsersDialogs.showBlockedUsersDialog() }

        fun updatePasscodeLabel() {
            val isEnabled = PasscodeManager.isEnabled(this)
            val timeoutLabel = PasscodeManager.getAutoLockLabel(this)
            btnPasscodeLock?.text = if (isEnabled) "🔒 App Passcode: ON ($timeoutLabel)" else "🔒 App Passcode Lock: OFF"
        }
        updatePasscodeLabel()
        btnPasscodeLock?.setOnClickListener {
            passcodeLockDialogs.showPasscodeSettingsDialog {
                updatePasscodeLabel()
            }
        }

        fun updateProxyLabel() {
            val enabledProxy = telegramManager.getEnabledProxy()
            btnProxySettings?.text =
                if (enabledProxy != null) {
                    "🌐 Proxy: [${enabledProxy.type.name}] ${enabledProxy.server}:${enabledProxy.port}"
                } else {
                    "🌐 Proxy Settings: Disabled"
                }
        }
        updateProxyLabel()
        btnProxySettings?.setOnClickListener {
            com.teleflip.app.ui.ProxySettingsDialog(this, telegramManager, telegramManager.keypadTimeoutMs) {
                updateProxyLabel()
            }.show()
        }

        fun updateMcpLabel() {
            val config = McpStorage.getConfig(this)
            val normalized = McpConfig.normalizeServerUrl(config.serverUrl)
            btnMcpSettings?.text =
                when {
                    normalized == null -> "🎤 Speech Server: Not set up"
                    !config.enabled -> "🎤 Speech Server: Disabled"
                    else -> "🎤 Speech Server: ${URI(normalized).host ?: normalized}"
                }
        }
        updateMcpLabel()
        btnMcpSettings?.setOnClickListener {
            McpSettingsDialog(this, telegramManager.keypadTimeoutMs) {
                updateMcpLabel()
            }.show()
        }

        // On-device voice model (parity B10 slice 2): label carries
        // the download state; selecting downloads/cancels/manages it.
        btnVoiceModel?.text = voiceModelSettings.settingsLabel()
        btnVoiceModel?.setOnClickListener {
            voiceModelSettings.onSettingsClick { label -> btnVoiceModel.text = label }
        }

        btnStorageLocation?.setOnClickListener { storageSettingsDialogs.showStorageLocationDialog { updateStorageLabels() } }

        // Theme picker (1.1.0 scope, Joe-reported 1.0.7 bug (f)):
        // cycle button like the other Settings controls — D-pad +
        // soft-key only, no radio list. Stores the next palette and
        // recreates so setTheme() picks it up; onCreate re-opens
        // Settings (EXTRA_REOPEN_SETTINGS) so Joe stays put.
        fun updateThemeLabel() {
            btnTheme?.text = "🎨 Theme: ${ThemePalettes.labelFor(ThemeApplier.currentPaletteId(this))}"
        }
        updateThemeLabel()
        btnTheme?.setOnClickListener {
            val next = ThemePalettes.next(ThemeApplier.currentPaletteId(this))
            ThemeApplier.storePalette(this, next.id)
            intent.putExtra(EXTRA_REOPEN_SETTINGS, true)
            recreate()
        }

        // Font size (parity B6): cycle button like Theme — stores
        // the next size and recreates so attachBaseContext re-wraps
        // at the new scale; Settings re-opens after the recreate.
        fun updateFontSizeLabel() {
            btnFontSize?.text =
                "🔤 Font Size: ${FontSizePolicy.labelFor(FontSizeApplier.currentOptionId(this))}"
        }
        updateFontSizeLabel()
        btnFontSize?.setOnClickListener {
            val next = FontSizePolicy.next(FontSizeApplier.currentOptionId(this))
            FontSizeApplier.storeOption(this, next.id)
            intent.putExtra(EXTRA_REOPEN_SETTINGS, true)
            recreate()
        }

        // Keypad reference (standards gap A11Y-02): the README keypad
        // map, reachable from the phone — read-only dialog, D-pad
        // scrolls the text, RSK/Back closes.
        btnKeypad?.setOnClickListener { KeypadReferenceDialog(this).show() }

        btnAutoDownload?.setOnClickListener { storageSettingsDialogs.showAutoDownloadDialog { updateStorageLabels() } }
        // Download manager (parity B8): label carries the live count
        // at render time; the list itself re-reads progress on open.
        btnDownloads?.text =
            DownloadManagerPolicy.settingsLabel(
                telegramManager.downloadProgress.value.values.count { it.isActive },
            )
        btnDownloads?.setOnClickListener { downloadManagerDialogs.showDownloadManager() }
        btnKeepMedia?.setOnClickListener { storageSettingsDialogs.showKeepMediaDialog { updateStorageLabels() } }
        btnChatCacheSize?.setOnClickListener { storageSettingsDialogs.showChatCacheSizeDialog { updateStorageLabels() } }
        btnSaveToGallery?.setOnClickListener {
            val newState = !com.teleflip.app.storage.StorageManager.isSaveToDownloadsEnabled(this)
            com.teleflip.app.storage.StorageManager.setSaveToDownloadsEnabled(this, newState)
            updateStorageLabels()
            if (newState) {
                storageSettingsDialogs.requestPublicDownloadsPermission()
                showToast("Automatic save to downloads enabled")
            } else {
                showToast("Automatic save to downloads disabled")
            }
        }
        btnClearCache?.setOnClickListener {
            telegramManager.clearMediaCache { _, freed ->
                val mb = freed / BYTES_PER_MB
                showToast("Cleared media cache ($mb MB freed)")
            }
        }

        // Session backup / restore (parity A1): copies the signed-in
        // session to the public TeleFlipBackup folder (SD card when
        // selected) so an erase/reinstall can restore it; the confirm
        // dialogs carry the sensitivity warning.
        btnBackupSession?.setOnClickListener { sessionBackupDialogs.showBackupConfirm() }
        btnRestoreSession?.setOnClickListener { sessionBackupDialogs.showRestoreConfirm() }

        // 1.0.7 self-update: manual check from Settings. The label shows
        // the installed version so Joe can see what he is running.
        btnCheckUpdates?.text = "🔄 Check for Updates (v${BuildConfig.VERSION_NAME})"
        btnCheckUpdates?.setOnClickListener { runManualUpdateCheck() }

        btnAskQuestion?.setOnClickListener { showAskQuestionDialog() }
        btnTelegramFaq?.setOnClickListener { com.teleflip.app.ui.TelegramFaqDialog(this).show() }

        // Bug reports (queue item 6): manual send from Settings — the
        // manual mail-composer fallback. Reports now flush
        // automatically (launch / after capture / on reconnect); this
        // entry stays for when Joe wants to send one by mail instead.
        // The label carries the queued count so Joe can see what is
        // waiting without opening anything.
        fun updateBugReportsLabel() {
            val count = AdbReporter.pendingReportCount()
            btnSendBugReports?.text =
                if (count > 0) {
                    "📧 Send Bug Reports ($count queued)"
                } else {
                    "📧 Send Bug Reports"
                }
        }
        updateBugReportsLabel()
        btnSendBugReports?.setOnClickListener {
            if (AdbReporter.pendingReportCount() <= 0) {
                showToast("No bug reports queued.")
            } else {
                sendOldestQueuedReport { updateBugReportsLabel() }
            }
        }

        fun updateBgPushLabel(enabled: Boolean) {
            btnBgPush?.text =
                if (enabled) {
                    "🔔 Closed-Flip Background Push: ON"
                } else {
                    "🔕 Closed-Flip Background Push: OFF"
                }
        }
        updateBgPushLabel(telegramManager.backgroundPushEnabled)
        btnBgPush?.setOnClickListener {
            val newState = !telegramManager.backgroundPushEnabled
            telegramManager.backgroundPushEnabled = newState
            updateBgPushLabel(newState)
            TeleFlipNotificationService.startOrStop(this, newState)
            showToast(if (newState) "Closed-flip background notifications enabled" else "Background notifications disabled")
        }

        fun updateSyncContactsLabel(enabled: Boolean) {
            btnSyncContacts?.text = if (enabled) "👥 Sync Contacts: ON" else "👥 Sync Contacts: OFF"
        }
        updateSyncContactsLabel(telegramManager.syncContactsEnabled)
        btnSyncContacts?.setOnClickListener {
            val newState = !telegramManager.syncContactsEnabled
            telegramManager.syncContactsEnabled = newState
            updateSyncContactsLabel(newState)
            if (newState) {
                val hasPerm =
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.READ_CONTACTS,
                    ) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) {
                    telegramManager.syncContacts()
                    showToast("Contact sync enabled")
                } else {
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.READ_CONTACTS),
                        REQ_PHONE_PERM,
                    )
                }
            } else {
                showToast("Contact sync disabled")
            }
        }

        val tvSettingsInputMode = view.findViewById<TextView>(R.id.tv_settings_input_mode)
        settingsInputEngines.clear()
        listOfNotNull(etId, etHash).forEach { field ->
            val modeIndicator = tvSettingsInputMode ?: if (field === etId) livId?.modeView else livHash?.modeView
            val engine =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = modeIndicator,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                    onSymbolRequested = {
                        com.teleflip.app.ui.SymbolsDialog(this) { sym ->
                            settingsInputEngines[field.id]?.insertSymbol(sym)
                        }.show()
                    },
                )
            if (field === etId) {
                engine.setMode(InputMode.NUMERIC)
            } else if (field === etHash) {
                engine.setMode(InputMode.LOWER)
            }
            settingsInputEngines[field.id] = engine
        }

        etId?.setText(telegramManager.apiId.toString())
        etHash?.setText(telegramManager.apiHash)

        val timeoutValues = listOf(300L, 500L, 900L)
        val timeoutLabels = listOf("300 ms (Fast)", "500 ms (Normal)", "900 ms (Slow)")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, timeoutLabels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spTimeout.adapter = adapter

        val currentTimeout = telegramManager.keypadTimeoutMs
        val initialIndex =
            when (currentTimeout) {
                300L -> 0
                900L -> 2
                else -> 1
            }
        spTimeout.setSelection(initialIndex)

        val doSave = {
            commitActiveInputEngines()
            val selIndex = spTimeout.selectedItemPosition
            if (selIndex in timeoutValues.indices) {
                telegramManager.keypadTimeoutMs = timeoutValues[selIndex]
                settingsInputEngines.values.forEach { it.timeoutMs = timeoutValues[selIndex] }
            }
            val idStr = etId?.text?.toString()?.trim().orEmpty()
            val hashStr = etHash?.text?.toString()?.trim().orEmpty()
            if (idStr.isNotEmpty() && hashStr.isNotEmpty()) {
                telegramManager.apiId = idStr.toIntOrNull() ?: telegramManager.apiId
                telegramManager.apiHash = hashStr
                showToast("Saved! Reconnecting...")
                telegramManager.retryConnection()
                showChatListScreen()
            } else {
                showToast("Saved!")
            }
        }

        val onBack: () -> Unit = {
            if (telegramManager.authState.value is AuthState.Ready) {
                showChatListScreen()
            } else {
                showLoginScreen(telegramManager.authState.value)
            }
        }

        btnSave.setOnClickListener { doSave() }
        btnLogout.setOnClickListener {
            telegramManager.logOut()
            showLoginScreen(AuthState.WaitPhoneNumber())
        }
        btnBack.setOnClickListener { onBack() }

        fun updateSettingsSoftkeysForView(focusedView: View?) {
            val isCredentialInput = focusedView == null || focusedView == etId || focusedView == etHash
            val centerLabel =
                if (isCredentialInput) {
                    "Save"
                } else {
                    SETTINGS_CENTER_LABELS[focusedView?.id] ?: "Select"
                }
            val onCenterAction: () -> Unit =
                if (isCredentialInput) {
                    { doSave() }
                } else {
                    { focusedView?.performClick() }
                }
            softkeyManager.update(
                left = "Save",
                center = centerLabel,
                right = "Back",
                onLeft = { doSave() },
                onCenter = onCenterAction,
                onRight = onBack,
            )
            updateActiveCallOverlay()
        }

        val focusableControls =
            listOfNotNull(
                layoutProfileCard,
                etId,
                etHash,
                spTimeout,
                btnBgPush,
                btnSyncContacts,
                btnEditProfile,
                btnProfilePhoto,
                btnChangePhone,
                btnAccounts,
                btnTelegramPrivacy,
                btnTwoStep,
                btnActiveSessions,
                btnBlockedUsers,
                btnPasscodeLock,
                btnProxySettings,
                btnMcpSettings,
                btnVoiceModel,
                btnStorageLocation,
                btnTheme,
                btnFontSize,
                btnKeypad,
                btnAutoDownload,
                btnDownloads,
                btnKeepMedia,
                btnChatCacheSize,
                btnSaveToGallery,
                btnClearCache,
                btnBackupSession,
                btnRestoreSession,
                btnCheckUpdates,
                btnSendBugReports,
                btnSave,
                btnLogout,
                btnBack,
            )

        rebuildProfileFocusChain(focusableControls)

        focusableControls.forEach { control ->
            val previousListener = control.onFocusChangeListener
            control.setOnFocusChangeListener { v, hasFocus ->
                previousListener?.onFocusChange(v, hasFocus)
                if (hasFocus) {
                    updateSettingsSoftkeysForView(v)
                }
            }
        }

        updateSettingsSoftkeysForView(etId ?: btnEditProfile)

        if (livId?.requestFocus() != true) {
            btnEditProfile?.requestFocus() ?: view.requestFocus()
        }
        updateActiveCallOverlay()
    }

    private fun showAskQuestionDialog() {
        commitActiveInputEngines()
        if (telegramManager.authState.value !is AuthState.Ready) {
            showToast("Please log in first to contact Telegram Support.", isError = true)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("💬 Ask a Question")
            .setMessage(
                "Telegram Support is staffed by volunteers. Please check the Telegram FAQ first for quick answers.\n\n" +
                    "Continue to open a direct chat with Telegram Support?",
            )
            .setPositiveButton("Continue") { dialog, _ ->
                dialog.dismiss()
                showToast("Connecting to Telegram Support...")
                telegramManager.openSupportChat { chat, err ->
                    if (chat != null) {
                        openConversation(chat)
                    } else {
                        showToast(err ?: "Could not open Telegram Support", isError = true)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // =========================================================================
    // SCREEN 4: IN-CALL SCREEN (FLIP PHONE OPTIMIZED)
    // =========================================================================
    private fun showInCallScreen(call: ActiveCall) {
        navigateTo(Screen.IN_CALL) {
            renderInCallScreen(call)
        }
    }

    private fun renderInCallScreen(call: ActiveCall) {
        commitActiveInputEngines()
        currentScreen = Screen.IN_CALL
        mainContainer.removeAllViews()

        findViewById<View>(R.id.layout_active_call_overlay)?.visibility = View.GONE

        val view = LayoutInflater.from(this).inflate(R.layout.view_in_call, mainContainer, true)

        val ivAvatar = view.findViewById<ImageView>(R.id.iv_call_avatar)
        val tvAvatar = view.findViewById<TextView>(R.id.tv_call_avatar)
        val tvName = view.findViewById<TextView>(R.id.tv_call_name)
        val btnAccept = view.findViewById<Button>(R.id.btn_call_accept)
        val btnMute = view.findViewById<Button>(R.id.btn_call_mute)
        val btnSpeaker = view.findViewById<Button>(R.id.btn_call_speaker)
        val btnEnd = view.findViewById<Button>(R.id.btn_call_end)

        tvName.text = call.userName
        val avatarLetters = if (call.userName.isNotBlank()) call.userName.take(2).uppercase() else "TG"
        val chat = telegramManager.chats.value.find { it.id == call.userId }
        ivAvatar.loadCircularAvatarOrFallback(chat?.avatarPath, chat?.avatarLetters ?: avatarLetters, tvAvatar)

        btnAccept.setOnClickListener {
            acceptAudioCall(call.callId)
        }
        btnMute.setOnClickListener {
            toggleInCallMute()
        }
        btnSpeaker.setOnClickListener {
            toggleInCallSpeaker()
        }
        btnEnd.setOnClickListener {
            telegramManager.discardCall(call.callId, callDurationSec)
        }

        listOf(btnAccept, btnMute, btnSpeaker, btnEnd).forEach { button ->
            button.setOnFocusChangeListener { _, focused ->
                if (focused) telegramManager.activeCall.value?.let { updateInCallUI(it) }
            }
        }
        updateInCallUI(call)
        if (!call.isOutgoing && call.state == CallState.PENDING) btnAccept.requestFocus() else btnMute.requestFocus()
    }

    private fun updateInCallUI(call: ActiveCall) {
        callDurationSec = call.durationSec
        findViewById<TextView>(R.id.tv_call_encryption_badge)?.text = if (call.verificationEmojis.isEmpty()) "🔒 End-to-End Encrypted Telegram Call" else "🔒 ${call.verificationEmojis.joinToString(" ")}\nCompare these emoji with your contact"
        findViewById<View>(R.id.layout_active_call_overlay)?.visibility = View.GONE
        val tvStatus = findViewById<TextView>(R.id.tv_call_status) ?: return
        val tvMuteInd = findViewById<TextView>(R.id.tv_call_mute_indicator)
        val tvSpeakerInd = findViewById<TextView>(R.id.tv_call_speaker_indicator)
        val btnAccept = findViewById<Button>(R.id.btn_call_accept)
        val btnMute = findViewById<Button>(R.id.btn_call_mute)
        val btnSpeaker = findViewById<Button>(R.id.btn_call_speaker)
        val btnEnd = findViewById<Button>(R.id.btn_call_end)

        val wasAcceptVisible = btnAccept?.visibility == View.VISIBLE
        val isIncomingPending = !call.isOutgoing && call.state == CallState.PENDING
        btnAccept?.visibility = if (isIncomingPending) View.VISIBLE else View.GONE

        if (isIncomingPending) {
            btnAccept?.post { btnAccept.requestFocus() }
        } else {
            val focused = currentFocus
            val isCallButtonFocused = focused == btnMute || focused == btnSpeaker || focused == btnEnd
            if (wasAcceptVisible || !isCallButtonFocused) {
                btnMute?.post { btnMute.requestFocus() }
            }
        }

        tvMuteInd?.text = if (call.isMuted) "🎤 Mic: Muted" else "🎤 Mic: On"
        tvSpeakerInd?.text = if (call.isSpeakerOn) "🔊 Speaker: On" else "🔈 Earpiece"

        btnMute?.text = if (call.isMuted) "Unmute Mic" else "Mute Mic"
        btnSpeaker?.text = if (call.isSpeakerOn) "Earpiece" else "Speaker"

        when (call.state) {
            CallState.PENDING -> {
                tvStatus.text = CallLabels.pendingStatus(call.isOutgoing, call.isVideo)
                stopCallTimer()
            }
            CallState.EXCHANGING_KEYS -> {
                tvStatus.text = "Exchanging encryption keys..."
            }
            CallState.CONNECTING -> {
                tvStatus.text = "Connecting audio..."
            }
            CallState.READY -> {
                tvStatus.text =
                    CallLabels.inCallStatus(call.isVideo, formatCallDuration(call.durationSec))
            }
            CallState.HANGING_UP -> {
                tvStatus.text = "Hanging up..."
                stopCallTimer()
            }
            CallState.DISCARDED -> {
                tvStatus.text = "Call Ended (${formatCallDuration(callDurationSec)})"
                stopCallTimer()
            }
            CallState.ERROR -> {
                tvStatus.text = "Call Failed"
                stopCallTimer()
            }
        }

        val focusedButton = currentFocus as? Button
        val centerLabel =
            focusedButton?.text?.toString() ?: if (isIncomingPending) {
                "Speaker"
            } else if (call.isMuted) {
                "Unmute"
            } else {
                "Mute"
            }
        if (!isIncomingPending && btnAccept?.hasFocus() == true) btnMute?.requestFocus()
        if (isIncomingPending) {
            softkeyManager.update(
                left = "Accept",
                center = centerLabel,
                right = "Decline",
                onLeft = { acceptAudioCall(call.callId) },
                onCenter = { if (focusedButton != null) focusedButton.performClick() else toggleInCallSpeaker() },
                onRight = { telegramManager.discardCall(call.callId, 0) },
            )
        } else {
            softkeyManager.update(
                left = "Minimize",
                center = centerLabel,
                right = "End Call",
                onLeft = { minimizeCall() },
                onCenter = { if (focusedButton != null) focusedButton.performClick() else toggleInCallMute() },
                onRight = { telegramManager.discardCall(call.callId, call.durationSec) },
            )
        }
    }

    private var pendingCallPermission: (() -> Unit)? = null

    private fun withCallMicrophone(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            pendingCallPermission = action
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_CALL_AUDIO_PERM)
        }
    }

    private fun initiateAudioCall(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        withCallMicrophone {
            cancelActiveVoiceOperations()
            telegramManager.initiateTelegramCall(userId) { success, message ->
                if (!success) showToast(message ?: "Unable to start call", isError = true)
                onResult?.invoke(success, message)
            }
        }
    }

    private fun acceptAudioCall(callId: Int) {
        withCallMicrophone {
            cancelActiveVoiceOperations()
            telegramManager.acceptCall(callId) { success, message ->
                if (!success) showToast(message ?: "Unable to accept call", isError = true)
            }
        }
    }

    private fun toggleInCallMute() {
        val current = telegramManager.activeCall.value ?: return
        telegramManager.updateCallAudioState(isMuted = !current.isMuted)
    }

    private fun toggleInCallSpeaker() {
        val current = telegramManager.activeCall.value ?: return
        telegramManager.updateCallAudioState(isSpeakerOn = !current.isSpeakerOn)
    }

    private fun cleanupInCallAudio() {
        if (::telegramManager.isInitialized) {
            telegramManager.stopDialTone()
        }
        stopCallTimer()
        callDurationSec = 0
    }

    private fun stopCallTimer() {
        callTimerJob?.cancel()
        callTimerJob = null
    }

    private fun formatCallDuration(seconds: Int): String {
        val mins = seconds / 60
        val secs = seconds % 60
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    private fun minimizeCall() {
        if (currentScreen == Screen.IN_CALL) {
            if (activeChat != null) {
                openConversation(activeChat!!)
            } else {
                showChatListScreen()
            }
        }
    }

    private fun returnToCall() {
        val call = telegramManager.activeCall.value
        if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
            showInCallScreen(call)
        }
    }

    private fun updateActiveCallOverlay() {
        val overlayView = findViewById<View>(R.id.layout_active_call_overlay) ?: return
        val call = telegramManager.activeCall.value

        if (call != null &&
            call.state != CallState.DISCARDED &&
            call.state != CallState.ERROR &&
            currentScreen != Screen.IN_CALL &&
            activeDialogCount <= 0 &&
            currentScreen != Screen.PASSCODE_LOCK &&
            currentScreen != Screen.LOGIN
        ) {
            overlayView.visibility = View.VISIBLE
            val tvName = overlayView.findViewById<TextView>(R.id.tv_overlay_name)
            val tvStatus = overlayView.findViewById<TextView>(R.id.tv_overlay_status)

            tvName?.text = call.userName
            val statusText =
                when (call.state) {
                    CallState.PENDING -> CallLabels.pendingStatus(call.isOutgoing, call.isVideo)
                    CallState.EXCHANGING_KEYS -> "Exchanging encryption keys..."
                    CallState.CONNECTING -> "Connecting audio..."
                    CallState.READY ->
                        CallLabels.inCallStatus(call.isVideo, formatCallDuration(call.durationSec))
                    CallState.HANGING_UP -> "Hanging up..."
                    CallState.DISCARDED -> "Call Ended"
                    CallState.ERROR -> "Call Failed"
                }
            tvStatus?.text = statusText

            overlayView.setOnClickListener {
                returnToCall()
            }

            softkeyManager.update(
                left = "Return to Call",
                center = if (call.isMuted) "Unmute" else "Mute",
                right = "End Call",
                onLeft = { returnToCall() },
                onCenter = { toggleInCallMute() },
                onRight = { telegramManager.discardCall(call.callId, callDurationSec) },
            )
        } else {
            overlayView.visibility = View.GONE
        }
    }

    private fun restoreCurrentScreenSoftkeys() {
        if (activeDialogCount > 0) return
        when (currentScreen) {
            Screen.CHAT_LIST -> {
                showChatListScreen()
            }
            Screen.CONVERSATION -> {
                activeChat?.let { restoreConversationSoftkeys(it) }
            }
            Screen.SETTINGS -> {
                showSettingsScreen()
            }
            Screen.PROFILE -> {
                activeChat?.let { showProfileScreen(it) }
            }
            else -> {}
        }
    }

    // =========================================================================
    // SCREEN 5: PROFILE & CHAT INFO (FLIP PHONE OPTIMIZED)
    // =========================================================================
    private fun showProfileScreen(chat: ChatModel) {
        navigateTo(Screen.PROFILE) {
            renderProfileScreen(chat)
        }
    }

    private fun rebuildProfileFocusChain(allViews: List<View>) {
        val visibleViews = allViews.filter { it.visibility == View.VISIBLE }
        for (i in visibleViews.indices) {
            val curr = visibleViews[i]
            val prev = visibleViews.getOrNull(i - 1)
            val next = visibleViews.getOrNull(i + 1)
            curr.nextFocusUpId = prev?.id ?: curr.id
            curr.nextFocusDownId = next?.id ?: curr.id
        }
    }

    private data class ProfileSoftkeyAction(
        val left: String,
        val center: String,
        val onLeft: () -> Unit,
        val onCenter: () -> Unit = onLeft,
    )

    private fun renderProfileScreen(chat: ChatModel) {
        commitActiveInputEngines()
        currentScreen = Screen.PROFILE
        mainContainer.removeAllViews()

        val view = LayoutInflater.from(this).inflate(R.layout.view_profile, mainContainer, true)

        val ivAvatar = view.findViewById<ImageView>(R.id.iv_profile_avatar)
        val tvAvatar = view.findViewById<TextView>(R.id.tv_profile_avatar)
        val tvTitle = view.findViewById<TextView>(R.id.tv_profile_title)
        val tvStatus = view.findViewById<TextView>(R.id.tv_profile_status)
        val tvPremium = view.findViewById<TextView>(R.id.tv_profile_premium)

        val rowPhone = view.findViewById<View>(R.id.layout_profile_phone_row)
        val tvPhone = view.findViewById<TextView>(R.id.tv_profile_phone)
        val rowUsername = view.findViewById<View>(R.id.layout_profile_username_row)
        val tvUsername = view.findViewById<TextView>(R.id.tv_profile_username)
        val rowBio = view.findViewById<View>(R.id.layout_profile_bio_row)
        val tvBio = view.findViewById<TextView>(R.id.tv_profile_bio)
        val tvBioLabel = view.findViewById<TextView>(R.id.tv_profile_bio_label)

        val btnTgCall = view.findViewById<Button>(R.id.btn_profile_tg_call)
        val btnCellCall = view.findViewById<Button>(R.id.btn_profile_cell_call)
        val btnSecretChat = view.findViewById<Button>(R.id.btn_profile_secret_chat)
        val btnSelfDestruct = view.findViewById<Button>(R.id.btn_profile_self_destruct)
        val btnMembers = view.findViewById<Button>(R.id.btn_profile_members)
        val btnForumTopics = view.findViewById<Button>(R.id.btn_profile_forum_topics)
        val btnSendMsg = view.findViewById<Button>(R.id.btn_profile_send_msg)
        val btnToggleMute = view.findViewById<Button>(R.id.btn_profile_toggle_mute)
        val btnBlock = view.findViewById<Button>(R.id.btn_profile_block_user)
        val btnSearch = view.findViewById<Button>(R.id.btn_profile_search)
        val btnExportHistory = view.findViewById<Button>(R.id.btn_profile_export_history)

        var currentProfile: ChatProfile? = null

        val dialAction =
            View.OnClickListener {
                val phone = tvPhone.text.toString().trim()
                if (phone.isNotEmpty()) {
                    try {
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                    } catch (e: Exception) {
                        showToast("Could not open dialer: ${e.message}", true)
                    }
                }
            }
        rowPhone?.setOnClickListener(dialAction)
        btnCellCall?.setOnClickListener(dialAction)

        rowUsername?.setOnClickListener {
            val uname = tvUsername.text.toString().trim()
            if (uname.isNotEmpty()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Username", uname))
                showToast("Copied $uname to clipboard")
            }
        }

        rowBio?.setOnClickListener {
            val bio = tvBio.text.toString().trim()
            if (bio.isNotEmpty()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Bio", bio))
                showToast("Copied bio to clipboard")
            }
        }

        val focusableControls =
            listOfNotNull(
                rowPhone,
                rowUsername,
                rowBio,
                btnTgCall,
                btnCellCall,
                btnSecretChat,
                btnSelfDestruct,
                btnMembers,
                btnForumTopics,
                btnSendMsg,
                btnToggleMute,
                btnBlock,
                btnSearch,
                btnExportHistory,
            )

        fun updateProfileFocusChaining() {
            rebuildProfileFocusChain(focusableControls)
        }

        val onBack: () -> Unit = {
            if (activeChat != null && activeChat?.id == chat.id) {
                openConversation(chat)
            } else {
                showChatListScreen()
            }
        }

        fun updateProfileSoftkeysForView(focusedView: View?) {
            val copyUsername = {
                val uname = tvUsername.text.toString().trim()
                if (uname.isNotEmpty()) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Username", uname))
                    showToast("Copied $uname to clipboard")
                }
            }
            val copyBio = {
                val bio = tvBio.text.toString().trim()
                if (bio.isNotEmpty()) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Bio", bio))
                    showToast("Copied bio to clipboard")
                }
            }

            val config =
                when (focusedView?.id) {
                    R.id.layout_profile_phone_row -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(rowPhone) })
                    R.id.btn_profile_cell_call -> ProfileSoftkeyAction("Dial", "Dial", { dialAction.onClick(btnCellCall) })
                    R.id.layout_profile_username_row -> ProfileSoftkeyAction("Copy", "Copy", copyUsername)
                    R.id.layout_profile_bio_row -> ProfileSoftkeyAction("Copy", "Copy", copyBio)
                    R.id.btn_profile_tg_call -> {
                        val callAction: () -> Unit = {
                            val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                            initiateAudioCall(userId)
                        }
                        ProfileSoftkeyAction("Call", "Call", callAction)
                    }
                    R.id.btn_profile_secret_chat -> ProfileSoftkeyAction("Start", "Start", { btnSecretChat.performClick() })
                    R.id.btn_profile_self_destruct -> ProfileSoftkeyAction("Timer", "Timer", { btnSelfDestruct.performClick() })
                    R.id.btn_profile_members -> ProfileSoftkeyAction("Members", "Members", { btnMembers.performClick() })
                    R.id.btn_profile_forum_topics -> ProfileSoftkeyAction("Topics", "Topics", { btnForumTopics.performClick() })
                    R.id.btn_profile_send_msg -> ProfileSoftkeyAction("Open", "Open", { btnSendMsg.performClick() })
                    R.id.btn_profile_toggle_mute -> {
                        val isMuted = currentProfile?.isMuted ?: chat.isMuted
                        val label = if (isMuted) "Unmute" else "Mute"
                        ProfileSoftkeyAction(label, label, { btnToggleMute.performClick() })
                    }
                    R.id.btn_profile_block_user -> ProfileSoftkeyAction("Block", "Block", { btnBlock.performClick() })
                    R.id.btn_profile_search -> ProfileSoftkeyAction("Search", "Search", { btnSearch.performClick() })
                    R.id.btn_profile_export_history -> ProfileSoftkeyAction("Export", "Export", { btnExportHistory.performClick() })
                    else -> {
                        val defaultLabel = if (chat.chatType == ChatType.DIRECT) "Call" else "Select"
                        val defaultLeftAction: () -> Unit = {
                            if (chat.chatType == ChatType.DIRECT) {
                                val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                                initiateAudioCall(userId)
                            } else {
                                currentFocus?.performClick()
                            }
                        }
                        ProfileSoftkeyAction(defaultLabel, "Select", defaultLeftAction, { currentFocus?.performClick() })
                    }
                }

            softkeyManager.update(
                left = config.left,
                center = config.center,
                right = "Back",
                onLeft = config.onLeft,
                onCenter = config.onCenter,
                onRight = onBack,
            )
            updateActiveCallOverlay()
        }

        btnExportHistory?.setOnClickListener {
            showChatExportFormatDialog(chat.id, chat.title)
        }

        if (chat.chatType == ChatType.DIRECT) {
            btnSecretChat?.visibility = if (chat.isSecretChat) View.GONE else View.VISIBLE
            btnMembers?.visibility = View.GONE
            btnForumTopics?.visibility = View.GONE
            btnBlock?.visibility = View.VISIBLE
        } else {
            btnSecretChat?.visibility = View.GONE
            btnMembers?.visibility = View.VISIBLE
            btnForumTopics?.visibility = View.VISIBLE
            btnBlock?.visibility = View.GONE
            btnTgCall?.visibility = View.GONE
            btnCellCall?.visibility = View.GONE
            tvBioLabel.text = "Group / Channel Info"
        }

        btnTgCall?.setOnClickListener {
            val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
            initiateAudioCall(userId)
        }

        btnSendMsg?.setOnClickListener {
            openConversation(chat)
        }

        btnSearch?.setOnClickListener {
            showSearchDialog()
        }

        btnToggleMute?.setOnClickListener {
            chatMuteBlockedUsersDialogs.showChatMuteDialog(chat.id, chat.isMuted, chat.title) { newMuted ->
                val updatedProfile = currentProfile?.copy(isMuted = newMuted)
                currentProfile = updatedProfile
                btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                updateProfileSoftkeysForView(btnToggleMute)
            }
        }

        if (chat.chatType == ChatType.DIRECT) {
            btnBlock?.setOnClickListener {
                val targetUserId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                chatMuteBlockedUsersDialogs.confirmBlockUser(targetUserId, chat.title)
            }
        }
        btnSelfDestruct?.visibility = View.VISIBLE
        val ttlLabel = formatAutoDeleteTimer(chat.selfDestructTimerSec)
        btnSelfDestruct?.text = "⏱️ Auto-Delete Timer: $ttlLabel"

        btnSecretChat?.setOnClickListener {
            val targetUserId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
            telegramManager.startSecretChat(chat.title, targetUserId) { secretChat, err ->
                if (secretChat != null) {
                    showToast("🔒 Secret Chat started with ${secretChat.title}")
                    openConversation(secretChat)
                } else {
                    showToast(err ?: "Unable to start Secret Chat", isError = true)
                }
            }
        }
        btnSelfDestruct?.setOnClickListener {
            showSelfDestructTimerMenu(chat)
        }
        btnMembers?.setOnClickListener {
            showGroupMembersMenu(chat)
        }
        btnForumTopics?.setOnClickListener {
            showForumTopicsMenu(chat)
        }

        tvTitle.text = chat.title
        tvPremium.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
        ivAvatar.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvAvatar)

        focusableControls.forEach { control ->
            control.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    updateProfileSoftkeysForView(v)
                }
            }
        }

        updateProfileFocusChaining()
        updateActiveCallOverlay()

        val initialFocus =
            if (btnSendMsg?.visibility == View.VISIBLE) {
                btnSendMsg
            } else {
                focusableControls.firstOrNull { it.visibility == View.VISIBLE }
            }
        initialFocus?.let {
            updateProfileSoftkeysForView(it)
            it.post {
                it.requestFocus()
            }
        }

        telegramManager.loadChatProfile(chat.id) { profile ->
            currentProfile = profile
            tvTitle.text = profile.title
            tvStatus.text = profile.statusText
            tvPremium.visibility = if (profile.isPremium) View.VISIBLE else View.GONE

            if (profile.phoneNumber.isNotBlank()) {
                rowPhone.visibility = View.VISIBLE
                btnCellCall.visibility = View.VISIBLE
                tvPhone.text = profile.phoneNumber
            } else {
                rowPhone.visibility = View.GONE
                btnCellCall.visibility = View.GONE
            }

            if (profile.username.isNotBlank()) {
                rowUsername.visibility = View.VISIBLE
                tvUsername.text = profile.username
            } else {
                rowUsername.visibility = View.GONE
            }

            if (profile.bio.isNotBlank()) {
                rowBio.visibility = View.VISIBLE
                tvBio.text = profile.bio
            } else {
                rowBio.visibility = View.GONE
            }

            btnToggleMute.text = if (profile.isMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
            btnToggleMute.setOnClickListener {
                chatMuteBlockedUsersDialogs.showChatMuteDialog(profile.chatId, profile.isMuted, profile.title) { newMuted ->
                    val updatedProfile = currentProfile?.copy(isMuted = newMuted) ?: profile
                    currentProfile = updatedProfile
                    btnToggleMute.text = if (newMuted) "🔔 Notifications: Muted" else "🔔 Notifications: Sound"
                    updateProfileSoftkeysForView(btnToggleMute)
                }
            }

            if (chat.chatType == ChatType.DIRECT) {
                btnBlock?.visibility = View.VISIBLE
                btnBlock?.setOnClickListener {
                    val targetUserId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                    chatMuteBlockedUsersDialogs.confirmBlockUser(targetUserId, chat.title)
                }
            } else {
                btnBlock?.visibility = View.GONE
            }

            btnTgCall.setOnClickListener {
                val userId = telegramManager.getDirectChatUserId(profile.chatId) ?: profile.chatId
                initiateAudioCall(userId)
            }

            btnSendMsg.setOnClickListener {
                openConversation(chat)
            }

            btnSearch.setOnClickListener {
                showSearchDialog()
            }

            updateProfileFocusChaining()

            val focused = currentFocus
            if (focused != null && focused.visibility == View.VISIBLE && focusableControls.contains(focused)) {
                updateProfileSoftkeysForView(focused)
            } else if (currentFocus == null || currentFocus?.visibility != View.VISIBLE) {
                val fallbackFocus =
                    if (btnSendMsg?.visibility == View.VISIBLE) {
                        btnSendMsg
                    } else {
                        focusableControls.firstOrNull { it.visibility == View.VISIBLE }
                    }
                fallbackFocus?.let {
                    updateProfileSoftkeysForView(it)
                    it.requestFocus()
                }
            }
        }
    }

    // =========================================================================
    // HARDWARE KEYPAD & D-PAD EVENT ROUTING
    // =========================================================================
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_UP) return true
        if (keyCode == KeyEvent.KEYCODE_CALL && event.repeatCount > 0) return true
        if (keyCode == KeyEvent.KEYCODE_HEADSETHOOK && telegramManager.hasOngoingCall) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val call = telegramManager.activeCall.value
                if (call != null && !call.isOutgoing && call.state == CallState.PENDING) {
                    acceptAudioCall(call.callId)
                } else {
                    telegramManager.endCurrentCall()
                }
            }
            return true
        }

        // Top Left hardware softkey always triggers softkey action
        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            if (softkeyManager.handleKeyEvent(keyCode, event)) return true
        }

        // Top Right hardware softkey handling (isolated from KEYCODE_BACK)
        if (SoftkeyUtils.isSoftRightKey(keyCode)) {
            if (softkeyManager.handleKeyEvent(keyCode, event)) return true
        }

        // Passcode Unlock Screen Key Routing
        if (currentScreen == Screen.PASSCODE_LOCK &&
            event.action == KeyEvent.ACTION_DOWN &&
            handlePasscodeLockKeyDown(keyCode, event)
        ) {
            return true
        }

        // Dedicated Call button: Start call in direct chat or accept if incoming call
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_DOWN) {
            val call = telegramManager.activeCall.value
            if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
                if (!call.isOutgoing && call.state == CallState.PENDING) {
                    acceptAudioCall(call.callId)
                    return true
                } else if (currentScreen != Screen.IN_CALL) {
                    returnToCall()
                    return true
                }
                return true
            }
            if (currentScreen == Screen.PROFILE) {
                activeChat?.let { chat ->
                    if (chat.chatType == ChatType.DIRECT) {
                        val userId = telegramManager.getDirectChatUserId(chat.id) ?: chat.id
                        initiateAudioCall(userId)
                        return true
                    }
                }
            } else if (currentScreen == Screen.CONVERSATION) {
                activeChat?.let { chat ->
                    if (voiceRecorder.isRecording()) {
                        stopRecordingFlow(chat)
                    } else if (chat.chatType == ChatType.DIRECT) {
                        initiateCallFlow(chat)
                    } else {
                        startVoiceRecordingFlow(chat)
                    }
                }
                return true
            }
        }

        // Dedicated End Call button
        if (keyCode == KeyEvent.KEYCODE_ENDCALL && event.action == KeyEvent.ACTION_DOWN) {
            if (telegramManager.hasOngoingCall) {
                telegramManager.endCurrentCall()
                return true
            }
        }

        // D-Pad Center / Enter Key
        if (SoftkeyUtils.isCenterKey(keyCode) && event.action == KeyEvent.ACTION_DOWN) {
            // A held Center key repeats DOWN events, and each repeat would
            // re-run the softkey action — for a play/pause toggle that means
            // one long press looks like two taps (play, then stop). Only the
            // first DOWN of a press acts; repeats are swallowed. Same guard
            // the Call key already has at the top of this function.
            if (event.repeatCount > 0) return true
            if (voiceRecorder.isRecording()) {
                activeChat?.let { stopRecordingFlow(it) }
                return true
            }
            val focused = currentFocus ?: window.decorView.findFocus()
            if (focused is Button || focused is Spinner) {
                focused.performClick()
                return true
            }
            if (softkeyManager.handleKeyEvent(keyCode, event)) {
                return true
            }
        }

        // In Conversation: D-Pad navigation between message list and compose input
        if (currentScreen == Screen.CONVERSATION && event.action == KeyEvent.ACTION_DOWN) {
            val count = messageAdapter?.itemCount ?: 0
            val focused = currentFocus
            val vh = focused?.let { rvMessages?.findContainingViewHolder(it) }

            if (etComposeInput?.hasFocus() == true) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    val cursor = etComposeInput?.selectionStart ?: 0
                    val isAtTopLine = (etComposeInput?.layout?.getLineForOffset(cursor) ?: 0) == 0
                    if (isAtTopLine && count > 0) {
                        focusMessageAt(count - 1, fromDirection = -1)
                        return true
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val cursor = etComposeInput?.selectionStart ?: 0
                    val layout = etComposeInput?.layout
                    val line = layout?.getLineForOffset(cursor) ?: 0
                    val lastLine = ((layout?.lineCount ?: 1) - 1).coerceAtLeast(0)
                    if (line >= lastLine) {
                        // Already on the last line: keep focus in compose input instead of falling out
                        return true
                    }
                    // Not on the last line: fall through so the EditText moves the cursor down a line
                }
            } else if (vh != null) {
                val rv = rvMessages!!
                val pos = vh.adapterPosition
                val portTop = rv.paddingTop
                val portBottom = rv.height - rv.paddingBottom
                val portHeight = (portBottom - portTop).coerceAtLeast(1)

                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (vh.itemView.top < portTop) {
                        val delta = maxOf(vh.itemView.top - portTop, -(portHeight * 2 / 3))
                        rv.scrollBy(0, delta)
                        return true
                    }
                    if (pos > 0) {
                        if (pos - 1 <= 3) {
                            activeChat?.let { c ->
                                val msgs =
                                    visibleTopicMessages(
                                        c,
                                        telegramManager.messages.value[c.id] ?: emptyList(),
                                    )
                                if (msgs.isNotEmpty()) {
                                    telegramManager.loadMessages(c.id, fromMessageId = msgs.first().id)
                                }
                            }
                        }
                        focusMessageAt(pos - 1, fromDirection = -1)
                        return true
                    } else {
                        // Already at top-most loaded message; trigger history load and keep focus inside list
                        activeChat?.let { c ->
                            val msgs =
                                visibleTopicMessages(
                                    c,
                                    telegramManager.messages.value[c.id] ?: emptyList(),
                                )
                            if (msgs.isNotEmpty()) {
                                telegramManager.loadMessages(c.id, fromMessageId = msgs.first().id)
                            }
                        }
                        vh.itemView.requestFocus()
                        return true
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (vh.itemView.bottom > portBottom) {
                        val delta = minOf(vh.itemView.bottom - portBottom, portHeight * 2 / 3)
                        rv.scrollBy(0, delta)
                        return true
                    }
                    if (pos in 0 until (count - 1)) {
                        focusMessageAt(pos + 1, fromDirection = 1)
                        return true
                    } else {
                        focusedMessageId = null
                        etComposeInput?.requestFocus()
                        return true
                    }
                }
            }
        }

        // In Conversation: `4`/`6` seek the focused voice/audio row ±5s
        // while it is playing or paused (phase110 step 1). Runs before the
        // compose engine below, which owns the digits as T9 input while
        // typing; when no seek runs, the keys fall through unchanged.
        val isVoiceSeekKey = keyCode == KeyEvent.KEYCODE_4 || keyCode == KeyEvent.KEYCODE_6
        if (currentScreen == Screen.CONVERSATION && event.action == KeyEvent.ACTION_DOWN && isVoiceSeekKey) {
            val delta = if (keyCode == KeyEvent.KEYCODE_4) -5000 else 5000
            if (seekFocusedVoiceMessage(delta)) return true
        }

        // In Conversation: Route keypad keys (digits, *, #) to compose box engine even if scrolling messages
        if (currentScreen == Screen.CONVERSATION) {
            val isComposeInputKey =
                (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                    keyCode == KeyEvent.KEYCODE_STAR ||
                    keyCode == KeyEvent.KEYCODE_POUND ||
                    (etComposeInput?.hasFocus() == true && (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT))
            if (isComposeInputKey) {
                if (etComposeInput?.hasFocus() != true) {
                    etComposeInput?.requestFocus()
                }
                if (composeInputEngine?.handleKeyEvent(keyCode, event) == true) {
                    return true
                }
            }
        }

        // In Login: Route keypad keys to login input engine
        if (currentScreen == Screen.LOGIN) {
            val isInputKey =
                (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                    keyCode == KeyEvent.KEYCODE_STAR ||
                    keyCode == KeyEvent.KEYCODE_POUND ||
                    keyCode == KeyEvent.KEYCODE_DEL ||
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            if (isInputKey && etRegisterFirstName?.isShown == true) {
                val handled =
                    if (etRegisterLastName?.hasFocus() == true) {
                        registerLastNameEngine?.handleKeyEvent(keyCode, event) == true
                    } else {
                        if (etRegisterFirstName?.hasFocus() != true) {
                            etRegisterFirstName?.requestFocus()
                        }
                        registerFirstNameEngine?.handleKeyEvent(keyCode, event) == true
                    }
                if (handled) {
                    return true
                }
            } else if (isInputKey && etLoginInput?.isShown == true) {
                if (etLoginInput?.hasFocus() != true) {
                    etLoginInput?.requestFocus()
                }
                if (loginInputEngine?.handleKeyEvent(keyCode, event) == true) {
                    return true
                }
            }
        }

        // In Settings: Route keypad keys to settings input engine matching focused field
        if (currentScreen == Screen.SETTINGS) {
            val focusedView =
                currentFocus
                    ?: settingsInputEngines.keys
                        .mapNotNull { findViewById<View>(it) }
                        .firstOrNull { it.hasFocus() }
            val focusedId = focusedView?.id
            if (focusedId != null) {
                val engine = settingsInputEngines[focusedId]
                if (engine != null && engine.handleKeyEvent(keyCode, event)) {
                    return true
                }
            }
        }

        // In Chat List: Keypad 0 opens Settings, numbers 1-9 directly open chat 1-9!
        if (currentScreen == Screen.CHAT_LIST && event.action == KeyEvent.ACTION_DOWN) {
            if (keyCode == KeyEvent.KEYCODE_0) {
                showSettingsScreen()
                return true
            }
            if (keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
                val index = keyCode - KeyEvent.KEYCODE_1
                val target = chatListAdapter?.getItemAt(index)
                if (target != null) {
                    openConversation(target)
                    return true
                }
            }

            if (isTabViewFocused()) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    cycleTabs(-1)
                    focusSelectedTabView()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    cycleTabs(1)
                    focusSelectedTabView()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val itemCount = chatListAdapter?.itemCount ?: 0
                    if (itemCount > 0) {
                        focusChatAt(0)
                    }
                    return true
                }
            } else {
                // Left/Right D-pad keys cycle filter tabs when list is focused
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    cycleTabs(-1)
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    cycleTabs(1)
                    return true
                }
                val vh = currentFocus?.let { rvChats?.findContainingViewHolder(it) }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val total = chatListAdapter?.itemCount ?: 0
                    if (vh != null) {
                        val pos = vh.adapterPosition
                        if (pos in 0 until (total - 1)) {
                            if (pos + 1 >= total - 4 && total >= 10) {
                                telegramManager.loadMoreChats()
                            }
                            focusChatAt(pos + 1)
                            return true
                        } else if (pos >= total - 1) {
                            telegramManager.loadMoreChats()
                            vh.itemView.requestFocus()
                            return true
                        }
                    } else if (total > 0) {
                        focusChatAt(0)
                        return true
                    }
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (vh != null) {
                        val pos = vh.adapterPosition
                        if (pos > 0) {
                            focusChatAt(pos - 1)
                            return true
                        } else if (pos == 0) {
                            focusSelectedTabView()
                            return true
                        }
                    }
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun focusSelectedTabView() {
        val targetTabId =
            when {
                isArchivedTabSelected -> R.id.tab_archived
                isFoldersTabSelected -> R.id.tab_folders
                currentChatTypeFilter == ChatType.DIRECT -> R.id.tab_direct
                currentChatTypeFilter == ChatType.GROUP -> R.id.tab_groups
                currentChatTypeFilter == ChatType.CHANNEL -> R.id.tab_channels
                currentChatTypeFilter == ChatType.BOT -> R.id.tab_bots
                else -> R.id.tab_all
            }
        findViewById<View>(targetTabId)?.requestFocus()
    }

    private fun focusChatAt(position: Int) {
        val rv = rvChats ?: return
        val total = chatListAdapter?.itemCount ?: 0
        if (position !in 0 until total) return
        focusedChatId = chatListAdapter?.getItemAt(position)?.id
        val existingVh = rv.findViewHolderForAdapterPosition(position)
        if (existingVh != null) {
            val portTop = rv.paddingTop
            val portBottom = rv.height - rv.paddingBottom
            if (existingVh.itemView.top < portTop) {
                rv.scrollBy(0, existingVh.itemView.top - portTop)
            } else if (existingVh.itemView.bottom > portBottom) {
                rv.scrollBy(0, existingVh.itemView.bottom - portBottom)
            }
            existingVh.itemView.requestFocus()
        } else {
            rv.scrollToPosition(position)
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(position)
                if (vh != null) {
                    vh.itemView.requestFocus()
                } else {
                    rv.scrollToPosition(position)
                    rv.post {
                        rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    private fun focusMessageAt(
        position: Int,
        fromDirection: Int = 0,
    ) {
        val rv = rvMessages ?: return
        val count = messageAdapter?.itemCount ?: 0
        if (position !in 0 until count) return
        focusedMessageId = messageAdapter?.getItemAt(position)?.id
        val portTop = rv.paddingTop
        val portBottom = rv.height - rv.paddingBottom
        val portHeight = (portBottom - portTop).coerceAtLeast(1)
        val existingVh = rv.findViewHolderForAdapterPosition(position)
        if (existingVh != null) {
            val viewTop = existingVh.itemView.top
            val viewBottom = existingVh.itemView.bottom
            val viewHeight = viewBottom - viewTop
            if (viewHeight > portHeight) {
                if (fromDirection < 0) {
                    if (viewBottom > portBottom || viewTop > portTop) {
                        rv.scrollBy(0, viewBottom - portBottom)
                    }
                } else {
                    if (viewTop < portTop || viewBottom < portBottom) {
                        rv.scrollBy(0, viewTop - portTop)
                    }
                }
            } else {
                if (viewTop < portTop) {
                    rv.scrollBy(0, viewTop - portTop)
                } else if (viewBottom > portBottom) {
                    rv.scrollBy(0, viewBottom - portBottom)
                }
            }
            existingVh.itemView.requestFocus()
        } else {
            rv.scrollToPosition(position)
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(position)
                if (vh != null) {
                    val viewTop = vh.itemView.top
                    val viewBottom = vh.itemView.bottom
                    val viewHeight = viewBottom - viewTop
                    if (viewHeight > portHeight) {
                        if (fromDirection < 0) {
                            rv.scrollBy(0, viewBottom - portBottom)
                        } else {
                            rv.scrollBy(0, viewTop - portTop)
                        }
                    } else if (viewTop < portTop) {
                        rv.scrollBy(0, viewTop - portTop)
                    } else if (viewBottom > portBottom) {
                        rv.scrollBy(0, viewBottom - portBottom)
                    }
                    vh.itemView.requestFocus()
                } else {
                    rv.scrollToPosition(position)
                    rv.post {
                        rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    private fun cycleTabs(direction: Int) {
        val currentIndex =
            TabCycle.indexFor(currentChatTypeFilter, isArchivedTabSelected, isFoldersTabSelected)
        val selection = TabCycle.selectionForIndex(TabCycle.nextIndex(currentIndex, direction))
        applyChatFilterAndDebounce(
            selection.filter,
            archivedMode = selection.archivedMode,
            foldersMode = selection.foldersMode,
        )
    }

    private fun pickPhotoAlbum(chat: ChatModel) {
        commitActiveInputEngines()
        pendingAlbumChatId = chat.id
        pendingAlbumCaption = etComposeInput?.text?.toString().orEmpty()
        pendingAlbumReplyId = activeReplyMessage?.id ?: 0
        try {
            albumPickerLauncher.launch(pickerIntent("image/*", allowMultiple = true))
        } catch (_: android.content.ActivityNotFoundException) {
            pendingAlbumChatId = null
            showToast("No image picker is installed", true)
        }
    }

    private fun receivePhotoAlbum(
        resultCode: Int,
        data: Intent?,
    ) {
        val chatId = pendingAlbumChatId ?: return
        val caption = pendingAlbumCaption
        val replyId = pendingAlbumReplyId
        pendingAlbumChatId = null
        pendingAlbumCaption = ""
        pendingAlbumReplyId = 0
        if (resultCode != RESULT_OK || data == null) return
        val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        if (uris.size !in 2..10) {
            showToast("Select 2–10 photos for an album", true)
            return
        }
        val albumCacheDir = StorageManager.getCacheDirectory(this)
        lifecycleScope.launch {
            val files = mutableListOf<File>()
            try {
                withContext(Dispatchers.IO) {
                    uris.forEach { uri ->
                        takePickerUriPermission(uri)
                        val mime = contentResolver.getType(uri).orEmpty()
                        require(mime.startsWith("image/")) { "Choose image files only" }
                        val file = File.createTempFile("album_", ".image", albumCacheDir)
                        files.add(file)
                        val stream = contentResolver.openInputStream(uri) ?: error("Cannot read selected photo")
                        stream.use { source -> file.outputStream().use { target -> source.copyTo(target) } }
                        require(file.length() > 0) { "Selected photo is empty" }
                    }
                }
                telegramManager.features.sendAlbum(chatId, files.map { it.absolutePath }, caption, replyId) { result ->
                    if (result.isFailure) files.forEach { it.delete() }
                    runOnUiThread {
                        if (isDestroyed || isFinishing) return@runOnUiThread
                        if (result.isSuccess) {
                            showToast("Album queued for sending")
                            if (activeChat?.id == chatId && etComposeInput?.text?.toString() == caption && (activeReplyMessage?.id ?: 0L) == replyId) {
                                etComposeInput?.setText("")
                                clearReplyOrEditMode()
                            }
                        } else {
                            showToast(result.exceptionOrNull()?.message ?: "Album could not be sent", true)
                        }
                    }
                }
            } catch (error: Exception) {
                files.forEach { it.delete() }
                if (error is kotlinx.coroutines.CancellationException) throw error
                showToast(error.message ?: "Could not prepare album", true)
            }
        }
    }

    private fun handlePickerResult(
        result: ActivityResult,
        ext: String,
        successToast: String,
        sendAction: (chatId: Long, path: String, caption: String) -> Unit,
    ) {
        if (result.resultCode != RESULT_OK || result.data?.data == null) return
        val uri = result.data?.data ?: return
        val chat = activeChat ?: return
        try {
            takePickerUriPermission(uri)
            val tempFile = File(StorageManager.getCacheDirectory(this), "upload_${System.currentTimeMillis()}.$ext")
            contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (tempFile.exists() && tempFile.length() > 0L) {
                val caption = etComposeInput?.text?.toString()?.trim().orEmpty()
                sendAction(chat.id, tempFile.absolutePath, caption)
                if (successToast.isNotEmpty()) {
                    showToast(successToast)
                }
                if (caption.isNotEmpty()) {
                    etComposeInput?.setText("")
                }
            }
        } catch (e: Exception) {
            showToast("Failed to attach file: ${e.message}", isError = true)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CALL_AUDIO_PERM) {
            val action = pendingCallPermission
            pendingCallPermission = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                action?.invoke()
            } else {
                showToast("Microphone permission is required for calls", isError = true)
            }
        }
        if (requestCode == REQ_AUDIO_PERM && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            activeChat?.let { startVoiceRecordingFlow(it) }
        }
        if (requestCode == REQ_VIDEO_NOTE_PERM) {
            if (VideoNoteRecorder.hasPermissions(this)) {
                activeChat?.let { startVideoNoteFlow(it) }
            } else {
                showToast("Camera and microphone permission are needed for video notes", isError = true)
            }
        }
        if (requestCode == REQ_LOC_PERM && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            activeChat?.let { sendLocationFlow(it) }
        }
        if (requestCode == REQ_STORAGE_PERM) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                showToast("Downloads will save to the public Downloads folder")
            } else {
                showToast("Storage permission denied — downloads stay in the app folder", isError = true)
            }
        }
        if (requestCode == REQ_NOTIFICATION_PERM && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            showToast("Notifications are off — allow them in Settings to get message alerts", isError = true)
        }
        if (requestCode == REQ_PHONE_PERM && grantResults.isNotEmpty()) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
                telegramManager.authState.value is AuthState.Ready &&
                telegramManager.syncContactsEnabled
            ) {
                telegramManager.syncContacts()
            }
            if (currentScreen == Screen.LOGIN) {
                showLoginScreen(telegramManager.authState.value)
            }
        }
    }
}
