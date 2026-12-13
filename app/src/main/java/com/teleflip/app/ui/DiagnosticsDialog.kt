package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.report.CoroutineFailureHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DiagnosticsDialog
    @JvmOverloads
    constructor(
        context: Context,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        private val loadLogs: (Int) -> List<String> = { maxLines -> AdbReporter.getRecentLogs(maxLines) },
    ) : BaseDialog(context) {
        private val dialogJob = SupervisorJob()
        private val dialogScope =
            CoroutineScope(
                Dispatchers.Main + dialogJob +
                    CoroutineFailureHandler.handler("DiagnosticsDialog"),
            )
        private var scrollController: DialogDpadScrollController? = null
        private var btnClose: Button? = null

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(R.layout.dialog_diagnostics)
            setupSoftkeys(
                left = "",
                center = "",
                right = "Close",
                onLeft = null,
                onCenter = null,
                onRight = { dismiss() },
            )

            val tvLogs = findViewById<TextView>(R.id.tv_diag_logs)
            btnClose = findViewById(R.id.btn_close_diag)
            scrollController = findViewById<ScrollView>(R.id.scroll_diag_logs)?.let { DialogDpadScrollController(it) }

            tvLogs?.text = LOADING_LOGS_TEXT
            dialogScope.launch {
                val logs = withContext(ioDispatcher) { loadLogs(MAX_LOG_LINES) }
                tvLogs?.text = logs.joinToString("\n")
            }

            btnClose?.setOnClickListener {
                dismiss()
            }

            scrollController?.focus()
        }

        override fun onStop() {
            dialogJob.cancelChildren()
            super.onStop()
        }

        override fun onBackPressed() {
            dismiss()
        }

        override fun onKeyDown(
            keyCode: Int,
            event: KeyEvent,
        ): Boolean =
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> handleDpadDown()
                KeyEvent.KEYCODE_DPAD_UP -> handleDpadUp()
                else -> super.onKeyDown(keyCode, event)
            }

        private fun handleDpadDown(): Boolean {
            val controller = scrollController ?: return false
            if (btnClose?.isFocused != true) {
                controller.handleDpadDownWhenFocused {
                    btnClose?.requestFocus()
                    true
                }
            }
            return true
        }

        private fun handleDpadUp(): Boolean {
            val controller = scrollController ?: return false
            if (btnClose?.isFocused == true) {
                controller.focus()
            } else {
                controller.handleDpadUpWhenFocused()
            }
            return true
        }

        private companion object {
            const val MAX_LOG_LINES = 30
            const val LOADING_LOGS_TEXT = "Loading logs..."
        }
    }
