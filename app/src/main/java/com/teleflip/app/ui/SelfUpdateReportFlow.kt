package com.teleflip.app.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.BuildConfig
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.report.ReportMailSender
import com.teleflip.app.update.PackageManagerSignerChecker
import com.teleflip.app.update.SystemUpdateInstaller
import com.teleflip.app.update.UpdateCheck
import com.teleflip.app.update.UpdateDialogGate
import com.teleflip.app.update.UpdateManager
import com.teleflip.app.update.UpdateState
import com.teleflip.app.update.UpdateStore
import com.teleflip.app.update.unknownAppSourcesIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Self-update (manual check, launch prompt, download/install dialog
 * wiring) and bug-report plumbing (crash-reporter attach, reconnect
 * flush, mail-composer send of the oldest queued report). Extracted
 * verbatim from `MainActivity` (CODE-01 slice 27); the download and
 * report-flush state lives here with the code that owns it. Toasts
 * arrive through [notify].
 */
class SelfUpdateReportFlow(
    private val activity: AppCompatActivity,
    private val notify: (String, Boolean) -> Unit,
) {
    // Self-update State (1.0.7): the daily worker's pending-update prompt
    // shows once per launch, never on every return to the chat list.
    private var pendingUpdatePromptShown = false

    // Slice 1013: one update dialog at a time, whichever path asks.
    // Neither show path checked for an already-showing dialog, so
    // repeated triggers stacked copies down the screen (Joe's
    // Dec 30 2026 photo). The gate is acquired before show() and
    // released on dismiss; the active reference lets teardown
    // dismiss it instead of leaking a window across a recreate.
    private val updateDialogGate = UpdateDialogGate()

    // Slice 1014: one bug-report send at a time; repeat Settings
    // taps queued a mail composer + confirm dialog per tap.
    private val bugReportSendInFlight = AtomicBoolean(false)
    private var activeUpdateDialog: UpdateDialog? = null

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

    // ---- Self-update (1.0.7, Phase 1.0.7 spec §2 / §4) ----

    private fun updateManager(): UpdateManager =
        UpdateManager(
            currentVersionCode = BuildConfig.VERSION_CODE,
            signerChecker = PackageManagerSignerChecker(activity),
            installer = SystemUpdateInstaller(activity),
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
                context = activity,
                onDownload = { info ->
                    if (!updateDownloadStarting) {
                        updateDownloadStarting = true
                        activity.lifecycleScope.launch {
                            try {
                                updateDownloadJob?.cancelAndJoin()
                                val cancelled = AtomicBoolean(false)
                                updateDownloadCancelled = cancelled
                                updateDownloadJob =
                                    activity.lifecycleScope.launch(Dispatchers.IO) {
                                        val result =
                                            manager.downloadUpdate(
                                                info,
                                                UpdateManager.targetFile(activity.filesDir),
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
                        UpdateStore.clearPendingUpdate(activity)
                    }
                },
                onOpenUnknownSources = {
                    activity.startActivity(unknownAppSourcesIntent(activity))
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
    fun maybeShowPendingUpdatePrompt() {
        if (pendingUpdatePromptShown) return
        pendingUpdatePromptShown = true
        val info = UpdateStore.pendingUpdate(activity) ?: return
        if (!UpdateCheck.isUpdateAvailable(info, BuildConfig.VERSION_CODE)) return
        val dialog = showSingleUpdateDialog(updateManager()) ?: return
        dialog.render(UpdateState.UpdateAvailable(info))
    }

    /**
     * Shows the update dialog only when none is already showing
     * (slice 1013); returns null when one is, so the caller does
     * nothing instead of stacking a second copy. Dismissing frees
     * the slot, so a later manual check can show it again.
     */
    private fun showSingleUpdateDialog(manager: UpdateManager): UpdateDialog? {
        if (!updateDialogGate.tryAcquire()) return null
        val dialog = newUpdateDialog(manager)
        activeUpdateDialog = dialog
        dialog.setOnDismissListener {
            if (activeUpdateDialog === dialog) {
                activeUpdateDialog = null
            }
            updateDialogGate.release()
        }
        dialog.show()
        return dialog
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
    fun initCrashReporter() {
        try {
            AdbReporter.init(activity)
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
    fun registerReportFlushNetworkCallback() {
        try {
            val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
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

    fun unregisterReportFlushNetworkCallback() {
        // Slice 1013: never leak a showing update dialog across an
        // activity recreate — a leaked window plus the recreated
        // activity's fresh prompt is another stacked copy.
        activeUpdateDialog?.dismiss()
        activeUpdateDialog = null
        updateDialogGate.release()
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
    fun sendOldestQueuedReport(onDone: (() -> Unit)? = null) {
        if (!bugReportSendInFlight.compareAndSet(false, true)) return
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val report = AdbReporter.oldestPendingReport()
            withContext(Dispatchers.Main) {
                if (activity.isFinishing || activity.isDestroyed) {
                    bugReportSendInFlight.set(false)
                    return@withContext
                }
                if (report == null) {
                    bugReportSendInFlight.set(false)
                    notify("No bug reports queued.", false)
                    onDone?.invoke()
                    return@withContext
                }
                if (!ReportMailSender.sendReport(activity, report)) {
                    PromptDialog(
                        activity,
                        PromptSpec(
                            title = "Bug reports",
                            message = "No email app found on this phone — the report stays queued.",
                        ),
                    ).showSingleInstance("bug-report-prompt")
                    bugReportSendInFlight.set(false)
                    onDone?.invoke()
                    return@withContext
                }
                val confirmShown =
                    PromptDialog(
                        activity,
                        PromptSpec(
                            title = "Bug reports",
                            message = "Did the email send?",
                            positive =
                                PromptAction("Yes, sent") {
                                    activity.lifecycleScope.launch(Dispatchers.IO) {
                                        AdbReporter.dropReport(report.id)
                                        withContext(Dispatchers.Main) {
                                            bugReportSendInFlight.set(false)
                                            notify("Bug report sent — thanks.", false)
                                            onDone?.invoke()
                                        }
                                    }
                                },
                            negative =
                                PromptAction("Not yet") {
                                    bugReportSendInFlight.set(false)
                                    onDone?.invoke()
                                },
                            onCancel = {
                                bugReportSendInFlight.set(false)
                                onDone?.invoke()
                            },
                        ),
                    ).showSingleInstance("bug-report-prompt")
                if (!confirmShown) {
                    bugReportSendInFlight.set(false)
                    onDone?.invoke()
                }
            }
        }
    }

    /**
     * Manual "Check for Updates" from Settings: runs the live check
     * on a background thread and renders the result — the prompt when
     * an update exists, "You're up to date" when there is none, the
     * plain-language reason on a failed check. Up-to-date also drops
     * a stale pending record so the launch prompt stays quiet.
     */
    fun runManualUpdateCheck() {
        val manager = updateManager()
        val dialog = showSingleUpdateDialog(manager) ?: return
        dialog.render(UpdateState.Checking)
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val state = manager.checkForUpdates()
            withContext(Dispatchers.Main) {
                dialog.render(state)
                if (state is UpdateState.UpToDate) {
                    UpdateStore.clearPendingUpdate(activity)
                }
            }
        }
    }
}
