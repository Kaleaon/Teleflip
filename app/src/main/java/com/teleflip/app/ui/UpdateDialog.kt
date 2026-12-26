// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.update.UpdateDialogContent
import com.teleflip.app.update.UpdateDialogText
import com.teleflip.app.update.UpdateInfo
import com.teleflip.app.update.UpdateState
import java.io.File

/*
 * Self-update dialog (1.0.7, Phase 1.0.7 spec §2 / §4).
 *
 * Renders the UpdateState values the UpdateManager reports — prompt /
 * progress / done / error — as one keypad-driven dialog, mirroring
 * McpTranslationDialog's LSK/RSK handling: LSK runs the state action
 * (Download / Install / Open settings), Center repeats it, RSK / Back
 * dismisses (Later / Close). No touch gesture, no long-press.
 *
 * The dialog owns no download and no thread: the caller (the Settings
 * entry / the UpdateCheckWorker step) drives the UpdateManager and
 * calls render(state) with each new state; render() posts to the main
 * thread when it is called from a background one. Dismissing mid-
 * download CANCELS it (1.0.7 bug (c)): the caller's onClosed stops the
 * download job, the partial file is kept, and tapping Download again
 * resumes it with Range — so render() no-ops once the dialog is gone,
 * and a cancelled download never renders an install offer.
 *
 * Install goes through onInstall only after the system reports
 * installs are allowed; when it does not, the dialog shows the
 * one-line unknown-sources prompt once and deep-links Joe to the
 * per-app toggle through onOpenUnknownSources (the caller fires
 * unknownAppSourcesIntent). The dialog never loops him there: each
 * visit to Settings is one tap of his, and coming back leaves the
 * Install action in front of him again.
 */
class UpdateDialog(
    context: Context,
    private val onDownload: (UpdateInfo) -> Unit = {},
    private val onInstall: (File) -> Unit = {},
    private val onOpenUnknownSources: () -> Unit = {},
    private val onClosed: () -> Unit = {},
) : BaseDialog(context) {
    private var currentState: UpdateState = UpdateState.Idle
    private var showingInstallNotAllowed = false

    private var tvTitle: TextView? = null
    private var tvMessage: TextView? = null
    private var tvDetail: TextView? = null
    private var progressBar: ProgressBar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_update)
        setupDismissKeys { close() }

        tvTitle = findViewById(R.id.tv_update_title)
        tvMessage = findViewById(R.id.tv_update_message)
        tvDetail = findViewById(R.id.tv_update_detail)
        progressBar = findViewById(R.id.pb_update_progress)
        findViewById<ScrollView>(R.id.scroll_update_body)?.let {
            registerDpadScroll(it, requestInitialFocus = true)
        }
        applyState(currentState)
    }

    /**
     * Renders a new manager state. Safe to call from a background
     * thread; no-ops when the dialog is already gone.
     */
    fun render(state: UpdateState) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyState(state)
        } else {
            Handler(Looper.getMainLooper()).post { applyState(state) }
        }
    }

    private fun applyState(state: UpdateState) {
        if (!isShowing) return
        currentState = state
        showingInstallNotAllowed = false
        applyContent(UpdateDialogText.forState(state))
    }

    private fun applyContent(content: UpdateDialogContent) {
        resetDpadScroll()
        tvTitle?.text = content.title
        tvMessage?.text = content.message
        tvMessage?.announceForAccessibility(content.message)
        val detail = content.detail
        if (detail != null) {
            tvDetail?.text = detail
            tvDetail?.visibility = View.VISIBLE
        } else {
            tvDetail?.visibility = View.GONE
        }
        val bar = progressBar
        if (content.showProgressBar) {
            bar?.visibility = View.VISIBLE
            bar?.isIndeterminate = content.progressPercent == null
            bar?.progress = content.progressPercent ?: 0
        } else {
            bar?.visibility = View.GONE
        }
        setupSoftkeys(
            left = content.leftLabel,
            center = content.centerLabel,
            right = content.rightLabel,
            onLeft = leftAction(),
            onCenter = centerAction(),
            onRight = { close() },
        )
    }

    /** LSK action for the current content; null when the state has none. */
    private fun leftAction(): (() -> Unit)? {
        if (showingInstallNotAllowed) return { openUnknownSources() }
        return when (val state = currentState) {
            is UpdateState.UpdateAvailable -> downloadAction(state.info)
            is UpdateState.Cancelled -> state.info?.let(::downloadAction)
            is UpdateState.Error -> state.info?.let(::downloadAction)
            is UpdateState.ReadyToInstall -> {
                { installOrPrompt(state.apkFile) }
            }
            else -> null
        }
    }

    private fun downloadAction(info: UpdateInfo): () -> Unit = { onDownload(info) }

    /** Center repeats the LSK action, except on the one-line prompt. */
    private fun centerAction(): (() -> Unit)? = if (showingInstallNotAllowed) null else leftAction()

    private fun installOrPrompt(apkFile: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            showInstallNotAllowed()
            return
        }
        onInstall(apkFile)
    }

    private fun showInstallNotAllowed() {
        showingInstallNotAllowed = true
        applyContent(UpdateDialogText.forInstallNotAllowed())
    }

    private fun openUnknownSources() {
        onOpenUnknownSources()
        // Back to the ready state when Joe returns from Settings: the
        // Install action is in front of him again, no re-check needed.
        applyState(currentState)
    }

    private fun close() {
        onClosed()
        if (isShowing) {
            dismiss()
        }
    }

    override fun handleBackPress() {
        close()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (isBackOrRightSoftKey(keyCode)) {
            close()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
