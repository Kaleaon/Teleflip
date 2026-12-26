// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.media.QrCodeScanner

/**
 * D-pad-controlled QR scanner dialog for linking Telegram Desktop / Web,
 * modeled on [VideoNoteRecordDialog].
 *
 * Softkeys:
 * - Left (`Paste Link`): closes camera and opens manual link entry.
 * - Center (`Retry`): restarts scanning / triggers autofocus.
 * - Right / Back (`Back`): stops camera and dismisses.
 */
class QrScannerDialog(
    context: Context,
    private val onQrDecoded: (String) -> Unit,
    private val onPasteLink: () -> Unit,
    private val onCameraUnavailable: () -> Unit,
    private val onStatus: (String, Boolean) -> Unit = { _, _ -> },
) : BaseDialog(context) {
    internal var scanner: QrCodeScanner = QrCodeScanner(context)
    internal var surfaceHolder: SurfaceHolder? = null
    private var previewSurfaceView: SurfaceView? = null
    private var surfaceCallback: SurfaceHolder.Callback? = null
    private lateinit var statusLabel: TextView
    private lateinit var hintLabel: TextView
    private var starting = false
    private var finished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_qr_scanner)
        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        statusLabel = findViewById(R.id.tv_qr_scanner_status)
        statusLabel.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        hintLabel = findViewById(R.id.tv_qr_scanner_hint)
        statusLabel.text = DEFAULT_STATUS_TEXT
        hintLabel.text = DEFAULT_HINT_TEXT

        val preview = findViewById<SurfaceView>(R.id.sv_qr_scanner_preview)
        previewSurfaceView = preview
        val callback =
            object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    surfaceHolder = holder
                    startCameraScanning()
                }

                override fun surfaceChanged(
                    holder: SurfaceHolder,
                    format: Int,
                    width: Int,
                    height: Int,
                ) {
                    surfaceHolder = holder
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    surfaceHolder = null
                    starting = false
                    scanner.stopScanning()
                }
            }
        surfaceCallback = callback
        preview.holder.addCallback(callback)

        setupSoftkeys(
            left = "Paste Link",
            center = "Retry",
            right = "Back",
            onLeft = { switchToManualPaste() },
            onCenter = { retryScanning() },
            onRight = { cancelAndClose() },
        )
        setCanceledOnTouchOutside(false)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_CALL &&
            (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP)
        ) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        cancelAndClose()
    }

    override fun onStop() {
        teardownResources()
        super.onStop()
    }

    override fun dismiss() {
        teardownResources()
        super.dismiss()
    }

    private fun teardownResources() {
        starting = false
        detachSurfaceCallback()
        scanner.stopScanning()
    }

    private fun detachSurfaceCallback() {
        val callback = surfaceCallback
        if (callback != null) {
            surfaceCallback = null
            previewSurfaceView?.holder?.removeCallback(callback)
        }
        surfaceHolder = null
    }

    private fun startCameraScanning() {
        if (finished || starting) return
        val holder = surfaceHolder ?: return
        starting = true
        statusLabel.text = DEFAULT_STATUS_TEXT
        hintLabel.text = DEFAULT_HINT_TEXT
        scanner.startScanning(
            holder = holder,
            onQrDecoded = { validLink -> handleDecodedLink(validLink) },
            onInvalidQr = { handleInvalidQr() },
            onStarted = { started -> handleStartResult(started) },
        )
    }

    private fun handleStartResult(started: Boolean) {
        starting = false
        if (finished || !isShowing) return
        if (!started) {
            finished = true
            teardownResources()
            dismiss()
            onStatus("Camera unavailable — enter the tg://login link manually", true)
            onCameraUnavailable()
        }
    }

    private fun handleDecodedLink(link: String) {
        if (finished) return
        finished = true
        dismiss()
        onQrDecoded(link)
    }

    private fun handleInvalidQr() {
        if (finished) return
        if (statusLabel.text?.toString() == INVALID_QR_STATUS_TEXT) {
            statusLabel.text = ""
        }
        statusLabel.text = INVALID_QR_STATUS_TEXT
        hintLabel.text = INVALID_QR_HINT_TEXT
        onStatus(INVALID_QR_STATUS_TEXT, true)
    }

    private fun retryScanning() {
        if (finished) return
        if (scanner.isScanning()) {
            scanner.requestAutoFocus()
            statusLabel.text = DEFAULT_STATUS_TEXT
            hintLabel.text = DEFAULT_HINT_TEXT
        } else if (!starting) {
            startCameraScanning()
        }
    }

    private fun switchToManualPaste() {
        if (finished) return
        finished = true
        dismiss()
        onPasteLink()
    }

    private fun cancelAndClose() {
        if (finished) return
        finished = true
        dismiss()
    }

    companion object {
        internal const val DEFAULT_STATUS_TEXT = "Point rear camera at desktop QR code"
        internal const val DEFAULT_HINT_TEXT = "Or press Left softkey to paste a tg://login link"
        internal const val INVALID_QR_STATUS_TEXT = "Invalid QR code — expected a tg://login?token= link"
        internal const val INVALID_QR_HINT_TEXT = "Press Center to retry or Left softkey to paste link"
    }
}
