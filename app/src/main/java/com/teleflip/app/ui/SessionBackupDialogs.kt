package com.teleflip.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.teleflip.app.BuildConfig
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.security.DatabaseKeyStore
import com.teleflip.app.storage.AccountSlots
import com.teleflip.app.storage.FirstRunRestoreOffer
import com.teleflip.app.storage.SessionBackupCoordinator
import com.teleflip.app.storage.SessionBackupMessages
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import java.io.File
import kotlin.system.exitProcess

/**
 * Settings entries for the SD-card session backup (parity A1 step 4b;
 * Joe's order Dec 7, 2026): "Back Up Session" and "Restore Session"
 * buttons, D-pad + soft-key only (PromptDialog, Center picks,
 * Back cancels). The ordering logic lives in
 * [SessionBackupCoordinator]; this class supplies the Android pieces
 * — the public backup folder, the TDLib database directory, the
 * shared_prefs directory, DatabaseKeyStore export/import, and the
 * TDLib quiesce — and runs the copy on a background thread.
 *
 * The backup folder is as sensitive as the signed-in session, so the
 * confirm dialog says so plainly before anything is written (see
 * [SessionBackupMessages]). A restore ends in a process restart:
 * SharedPreferences caches in memory and TDLib must not start until
 * the restored files and key are the ones on disk.
 */
class SessionBackupDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val storagePermissionRequestCode: Int,
) {
    @Volatile
    private var running = false

    // First-run offer (step 5): at most once per process, set before
    // the dialog shows so declining never re-nags on later auth
    // emissions. In-memory only — a fresh process with still no
    // session may offer again.
    private var firstRunOffered = false

    fun showBackupConfirm() {
        // B12 slice 3b: backup covers the ACTIVE account slot —
        // its own database directory, key, and backup folder — so
        // accounts never overwrite each other's backups. The slot
        // is captured here and threaded through, so a switch while
        // the confirm dialog is up cannot redirect the backup.
        val slot = AccountSlots.activeSlot(activity)
        if (running) {
            notify(SessionBackupMessages.ALREADY_RUNNING, true)
            return
        }
        if (!hasStoragePermission()) {
            requestStoragePermission()
            notify(SessionBackupMessages.NEED_STORAGE_PERMISSION, true)
            return
        }
        val backupDir = StorageManager.getSessionBackupDirectory(activity, slot)
        if (backupDir == null) {
            notify(SessionBackupMessages.NO_BACKUP_FOLDER, true)
            return
        }
        PromptDialog(
            activity,
            PromptSpec(
                title = "💾 Back Up Session",
                message = SessionBackupMessages.backupWarning(backupDir.absolutePath),
                positive = PromptAction("Back Up") { runBackup(backupDir, slot) },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    fun showRestoreConfirm() {
        val slot = AccountSlots.activeSlot(activity)
        if (running) {
            notify(SessionBackupMessages.ALREADY_RUNNING, true)
            return
        }
        if (!hasStoragePermission()) {
            requestStoragePermission()
            notify(SessionBackupMessages.NEED_STORAGE_PERMISSION, true)
            return
        }
        val backupDir = firstRestorableCandidate(slot)
        if (backupDir == null) {
            notify(SessionBackupMessages.NO_RESTORABLE_BACKUP, true)
            return
        }
        PromptDialog(
            activity,
            PromptSpec(
                title = "💾 Restore Session",
                message = SessionBackupMessages.restoreWarning(backupDir.absolutePath),
                positive = PromptAction("Restore") { restoreFrom(backupDir, slot) },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    /**
     * First-run restore offer (parity A1 step 5): called when auth
     * first waits for a phone number — a fresh install / erased app
     * with no session. If a restorable backup is on the phone or SD
     * card, offer to restore it (signs in without a code) over the
     * login screen; declining (or Back) just leaves the login
     * screen. Silent skip when storage permission is missing — no
     * first-run permission ambush; Settings > Restore Session is
     * the manual path. Decision logic: [FirstRunRestoreOffer].
     */
    fun maybeOfferFirstRunRestore() {
        if (running || activity.isFinishing || activity.isDestroyed) return
        // Adding a later account also waits for a phone number —
        // the first-run offer is the primary slot's backup only,
        // never offered into a later slot.
        if (AccountSlots.activeSlot(activity) != AccountSlotPolicy.PRIMARY_SLOT) return
        var backupDir: File? = null
        val offer =
            FirstRunRestoreOffer.shouldOffer(
                isWaitPhoneNumber = true,
                alreadyOffered = firstRunOffered,
                hasStoragePermission = hasStoragePermission(),
            ) {
                backupDir = firstRestorableCandidate(AccountSlotPolicy.PRIMARY_SLOT)
                backupDir != null
            }
        val dir = backupDir
        if (!offer || dir == null) return
        firstRunOffered = true
        PromptDialog(
            activity,
            PromptSpec(
                title = "💾 Session Backup Found",
                message = SessionBackupMessages.firstRunOffer(dir.absolutePath),
                positive = PromptAction("Restore") { restoreFrom(dir, AccountSlotPolicy.PRIMARY_SLOT) },
                negative = PromptAction("Sign In Instead"),
            ),
        ).show()
    }

    // The stored storage choice dies with an erased app, so both
    // the phone and the SD card are checked, phone first.
    private fun firstRestorableCandidate(slot: Int): File? =
        StorageManager.getSessionBackupCandidates(activity, slot)
            .firstOrNull { SessionBackupCoordinator.hasRestorableBackup(it, slot) }

    private fun runBackup(
        backupDir: File,
        slot: Int,
    ) {
        running = true
        notify(SessionBackupMessages.BACKING_UP, false)
        Thread {
            val outcome =
                try {
                    SessionBackupCoordinator.backup(
                        backupDir = backupDir,
                        tdlibDir =
                            File(
                                activity.filesDir,
                                AccountSlotPolicy.databaseDirName(telegramManager.apiId, slot),
                            ),
                        sharedPrefsDir = sharedPrefsDir(),
                        exportRawKey = { DatabaseKeyStore.exportRawKeyForBackup(activity, slot) },
                        quiesceTdlib = {
                            telegramManager.quiesceForSessionBackupBlocking(QUIESCE_TIMEOUT_MS)
                        },
                        createdAtMillis = System.currentTimeMillis(),
                        appVersion = BuildConfig.VERSION_NAME,
                    )
                } finally {
                    // Whatever happened — refusal before quiesce, a
                    // timed-out close, a failed copy — Telegram comes
                    // back. start() no-ops while a client is active
                    // and queues behind a late close.
                    telegramManager.restartAfterSessionBackup()
                    running = false
                }
            activity.runOnUiThread {
                if (outcome.ok) {
                    notify(SessionBackupMessages.backupDone(backupDir.absolutePath), false)
                } else {
                    notify(outcome.message, true)
                }
            }
        }.start()
    }

    /** Shared restore path for Settings and the first-run offer. */
    private fun restoreFrom(
        backupDir: File,
        slot: Int,
    ) {
        running = true
        notify(SessionBackupMessages.RESTORING, false)
        Thread {
            // TDLib must be stopped before its database directory is
            // swapped under it; the coordinator verifies the backup
            // before touching any target.
            if (!telegramManager.quiesceForSessionBackupBlocking(QUIESCE_TIMEOUT_MS)) {
                telegramManager.restartAfterSessionBackup()
                running = false
                activity.runOnUiThread {
                    notify("Telegram did not stop; restore not started", true)
                }
                return@Thread
            }
            val outcome =
                SessionBackupCoordinator.restore(
                    backupDir = backupDir,
                    filesDir = activity.filesDir,
                    sharedPrefsDir = sharedPrefsDir(),
                    expectedSlot = slot,
                    importRawKey = { key ->
                        DatabaseKeyStore.importRawKeyFromBackup(activity, key, slot)
                    },
                )
            when {
                outcome.ok -> restartProcess()
                SessionBackupMessages.isKeyImportFailure(outcome.message) -> {
                    // Files landed but the key did not import: leave
                    // Telegram stopped rather than opening the
                    // restored database with the wrong key.
                    running = false
                    activity.runOnUiThread { notify(outcome.message, true) }
                }
                else -> {
                    telegramManager.restartAfterSessionBackup()
                    running = false
                    activity.runOnUiThread { notify(outcome.message, true) }
                }
            }
        }.start()
    }

    private fun restartProcess() {
        val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
        if (launch?.component != null) {
            activity.startActivity(Intent.makeRestartActivityTask(launch.component))
        }
        activity.finishAffinity()
        exitProcess(0)
    }

    private fun sharedPrefsDir(): File = File(activity.dataDir, "shared_prefs")

    /**
     * The public Downloads folder needs the WRITE_EXTERNAL_STORAGE
     * runtime grant on Android 8.1 Go (Joe's phone), same as the
     * downloads path. On Android 10+ the File-based public path is
     * scoped-storage blocked anyway, so there is nothing to ask for.
     */
    private fun hasStoragePermission(): Boolean {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) return true
        return ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestStoragePermission() {
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
            storagePermissionRequestCode,
        )
    }

    companion object {
        private const val QUIESCE_TIMEOUT_MS = 30_000L
    }
}
