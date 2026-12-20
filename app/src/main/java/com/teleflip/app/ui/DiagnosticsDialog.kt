package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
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

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(R.layout.dialog_diagnostics)
            window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            updateSoftkeys(closeFocused = false)

            val tvLogs = findViewById<TextView>(R.id.tv_diag_logs)
            val btnClose = findViewById<Button>(R.id.btn_close_diag)
            val scrollView = findViewById<ScrollView>(R.id.scroll_diag_logs)

            tvLogs?.text = LOADING_LOGS_TEXT
            dialogScope.launch {
                val logs = withContext(ioDispatcher) { loadLogs(MAX_LOG_LINES) }
                tvLogs?.text = logs.joinToString("\n")
            }

            btnClose?.setOnClickListener {
                dismiss()
            }
            btnClose?.setOnFocusChangeListener { _, hasFocus ->
                updateSoftkeys(hasFocus)
            }

            scrollView?.let {
                registerDpadScroll(
                    scrollView = it,
                    requestInitialFocus = true,
                    entryFocusView = { btnClose },
                )
            }
        }

        private fun updateSoftkeys(closeFocused: Boolean) {
            if (closeFocused) {
                setupSoftkeys(
                    left = "",
                    center = "Close",
                    right = "Close",
                    onLeft = null,
                    onCenter = { dismiss() },
                    onRight = { dismiss() },
                )
            } else {
                setupSoftkeys(
                    left = "",
                    center = "",
                    right = "Close",
                    onLeft = null,
                    onCenter = null,
                    onRight = { dismiss() },
                )
            }
        }

        override fun onStop() {
            dialogJob.cancelChildren()
            super.onStop()
        }

        override fun onBackPressed() {
            dismiss()
        }

        private companion object {
            const val MAX_LOG_LINES = 30
            const val LOADING_LOGS_TEXT = "Loading logs..."
        }
    }
