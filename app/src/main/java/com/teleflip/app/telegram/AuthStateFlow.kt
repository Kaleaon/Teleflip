package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.security.DatabaseKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File

/**
 * Authorization-state handling: TDLib parameter setup (account
 * slot database directory, legacy rename, database encryption
 * key), wait-state mapping onto AuthState, the Ready-branch
 * loaders, and closed-client restart. Extracted verbatim from
 * TelegramManager (CODE-01 slice 122); TelegramManager keeps a
 * delegating stub with the original signature. The auth
 * submission flow (AuthFlow, slice 101) stays in the manager:
 * its timeout safeguard and in-flight flag arrive as seams, as
 * do the prefs-backed apiId/apiHash (re-read per access), the
 * test-used mapWaitCodeState, and the synchronized closed-client
 * release (clientLock/quiesceLatch stay in the manager).
 */
@Suppress("LongParameterList")
class AuthStateFlow(
    private val context: Context,
    private val tag: String,
    private val scope: CoroutineScope,
    private val authState: MutableStateFlow<AuthState>,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val apiId: () -> Int,
    private val apiHash: () -> String,
    private val clearAuthTimeoutSafeguard: () -> Unit,
    private val setAuthQueryInProgress: (Boolean) -> Unit,
    private val mapWaitCodeState: (TdApi.AuthenticationCodeInfo?) -> AuthState.WaitCode,
    private val loadChats: (Int) -> Unit,
    private val loadActiveStories: () -> Unit,
    private val loadCurrentUser: () -> Unit,
    private val loadChatFolders: () -> Unit,
    private val loadScopeNotificationSettings: () -> Unit,
    private val scheduleAutoContactSync: () -> Unit,
    private val resumePendingDownloads: suspend () -> Unit,
    private val clearCallSession: () -> Unit,
    private val releaseClosedClient: () -> Boolean,
    private val start: () -> Unit,
    private val fetchAutoDownloadPresets: () -> Unit = {},
    private val fetchAutoSaveSettings: () -> Unit = {},
) {
    fun handleAuthState(state: TdApi.AuthorizationState) {
        clearAuthTimeoutSafeguard()
        setAuthQueryInProgress(false)
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Auth state updated: ${state.javaClass.simpleName}")
        // Crash-report port (P-04, spec §5.3): auth transitions
        // are trail points — a connect crash then shows how far
        // auth got.
        com.teleflip.app.report.AdbReporter.recordBreadcrumb("telegram", "auth state: ${state.javaClass.simpleName}")
        when (state.constructor) {
            TdApi.AuthorizationStateWaitTdlibParameters.CONSTRUCTOR -> {
                if (apiId() == 0 || apiHash().isBlank()) {
                    authState.value = AuthState.WaitPhoneNumber(errorMessage = "Please configure your Telegram API ID & Hash in Settings (Config)")
                    return
                }
                // Multi-account (B12): resolve the active slot's
                // database directory. Slot 1 is the original
                // tdlib_<apiId> (legacy rename included); later
                // slots get their own suffixed directory and key.
                val accountSlot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
                val targetDbDir =
                    File(
                        context.filesDir,
                        com.teleflip.app.model.AccountSlotPolicy.databaseDirName(
                            apiId(),
                            accountSlot,
                        ),
                    )
                val legacyDbDir = File(context.filesDir, "tdlib")
                val shouldRenameLegacy =
                    accountSlot == com.teleflip.app.model.AccountSlotPolicy.PRIMARY_SLOT &&
                        !targetDbDir.exists() && legacyDbDir.exists() && legacyDbDir.isDirectory
                if (shouldRenameLegacy) {
                    legacyDbDir.renameTo(targetDbDir)
                }
                // Stay signed in (Joe, Dec 24 2026): if the configured
                // apiId changed, the target dir is new/empty while the
                // real session sits in the old apiId's dir — adopt that
                // single orphan instead of starting logged out. Runs
                // before the encryption key resolves so the adopted
                // dir counts as the existing database.
                val adoptedDbDir =
                    com.teleflip.app.model.AccountSlotPolicy.adoptOrphanedDatabaseDir(
                        context.filesDir,
                        targetDbDir.name,
                        accountSlot,
                    )
                if (adoptedDbDir != null) {
                    com.teleflip.app.report.AdbReporter.reportInfo(
                        tag,
                        "Adopted existing session database from a previous API ID configuration; staying signed in.",
                    )
                }
                // SEC-03: encrypt the TDLib database. Fresh installs get a
                // Keystore-wrapped random key; existing unencrypted databases
                // keep running unencrypted (TDLib cannot re-key in place)
                // and are flagged for a later re-encrypt action.
                val encryptionKey = DatabaseKeyStore.resolveDatabaseKey(context, targetDbDir, accountSlot)
                if (encryptionKey == null) {
                    // Saved session is encrypted but its key is
                    // unavailable this launch. Do not hand TDLib an
                    // empty key (cannot open the database, looks
                    // logged out) or a fresh directory (shadows the
                    // saved session): change nothing, say so, and
                    // let the next launch retry.
                    com.teleflip.app.report.AdbReporter.reportWarning(
                        tag,
                        "Saved session locked this launch; TDLib not started, database untouched.",
                    )
                    authState.value =
                        AuthState.WaitPhoneNumber(
                            errorMessage =
                                "Your saved session is locked this launch and was left untouched. " +
                                    "You are not logged out. Close and reopen TeleFlip; " +
                                    "do not log in again or clear app data.",
                        )
                    return
                }
                if (!targetDbDir.exists()) {
                    targetDbDir.mkdirs()
                }
                val dbDir = targetDbDir.absolutePath
                val mediaDir = com.teleflip.app.storage.StorageManager.getFilesDirectory(context)
                com.teleflip.app.storage.StorageManager.rememberTdMediaDirectory(mediaDir)
                val filesDir = mediaDir.absolutePath
                val params =
                    TdApi.SetTdlibParameters().apply {
                        databaseDirectory = dbDir
                        databaseEncryptionKey = encryptionKey
                        filesDirectory = filesDir
                        useFileDatabase = true
                        useMessageDatabase = true
                        useSecretChats = true
                        apiId = apiId()
                        apiHash = apiHash()
                        systemLanguageCode = "en"
                        deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim().ifEmpty { "Schok SC3218" }
                        systemVersion = "Android ${android.os.Build.VERSION.RELEASE}"
                        applicationVersion = org.telegram.messenger.BuildVars.BUILD_VERSION_STRING
                    }
                tdClient()?.send(params, resultHandler)
            }
            TdApi.AuthorizationStateWaitPhoneNumber.CONSTRUCTOR -> {
                authState.value = AuthState.WaitPhoneNumber()
            }
            TdApi.AuthorizationStateWaitOtherDeviceConfirmation.CONSTRUCTOR -> {
                val waitOther = state as TdApi.AuthorizationStateWaitOtherDeviceConfirmation
                authState.value = AuthState.WaitOtherDeviceConfirmation(link = waitOther.link ?: "")
            }
            TdApi.AuthorizationStateWaitCode.CONSTRUCTOR -> {
                val waitCode = state as TdApi.AuthorizationStateWaitCode
                authState.value = mapWaitCodeState(waitCode.codeInfo)
            }
            TdApi.AuthorizationStateWaitPassword.CONSTRUCTOR -> {
                val waitPass = state as TdApi.AuthorizationStateWaitPassword
                val hint = waitPass.passwordHint ?: ""
                val hasEmail = waitPass.hasRecoveryEmailAddress
                val pattern = waitPass.recoveryEmailAddressPattern ?: ""
                authState.value =
                    AuthState.WaitPassword(
                        hint = hint,
                        hasRecoveryEmailAddress = hasEmail,
                        recoveryEmailAddressPattern = pattern,
                    )
            }
            TdApi.AuthorizationStateReady.CONSTRUCTOR -> {
                com.teleflip.app.storage.AccountSlots.markOccupied(
                    context,
                    com.teleflip.app.storage.AccountSlots.activeSlot(context),
                )
                authState.value = AuthState.Ready
                loadChats(100)
                loadActiveStories()
                loadCurrentUser()
                loadChatFolders()
                loadScopeNotificationSettings()
                fetchAutoDownloadPresets()
                fetchAutoSaveSettings()
                scheduleAutoContactSync()
                scope.launch { resumePendingDownloads() }
                tdClient()?.let { TdMediaCacheBudget.trim(context, it) }
            }
            TdApi.AuthorizationStateClosing.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib is closing gracefully...")
            }
            TdApi.AuthorizationStateLoggingOut.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib is logging out...")
                authState.value = AuthState.Initial
            }
            TdApi.AuthorizationStateWaitRegistration.CONSTRUCTOR -> {
                val waitReg = state as TdApi.AuthorizationStateWaitRegistration
                val tos = waitReg.termsOfService
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib requires registration (new user)")
                authState.value =
                    AuthState.WaitRegistration(
                        termsOfServiceText = tos?.text?.text.orEmpty(),
                        minUserAge = tos?.minUserAge ?: 0,
                        showTermsPopup = tos?.showPopup ?: false,
                    )
            }
            TdApi.AuthorizationStateWaitEmailAddress.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib requires email address")
                authState.value = AuthState.WaitEmailAddress()
            }
            TdApi.AuthorizationStateWaitEmailCode.CONSTRUCTOR -> {
                val waitEmailCode = state as TdApi.AuthorizationStateWaitEmailCode
                val codeInfo = waitEmailCode.codeInfo
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib requires email verification code")
                authState.value =
                    AuthState.WaitEmailCode(
                        emailAddressPattern = codeInfo?.emailAddressPattern.orEmpty(),
                        codeLength = codeInfo?.length ?: 0,
                    )
            }
            TdApi.AuthorizationStateWaitPremiumPurchase.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "TDLib requires premium purchase")
                authState.value = AuthState.WaitPhoneNumber(errorMessage = "Premium subscription required.")
            }
            TdApi.AuthorizationStateClosed.CONSTRUCTOR -> {
                clearCallSession()
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "AuthorizationStateClosed received. Previous client released.")
                val shouldRestart = releaseClosedClient()
                authState.value = AuthState.Initial
                if (shouldRestart) {
                    start()
                }
            }
        }
    }
}
