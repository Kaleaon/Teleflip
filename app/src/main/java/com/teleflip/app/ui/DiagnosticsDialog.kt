package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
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
        private var scrollLogs: ScrollView? = null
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
            scrollLogs = findViewById(R.id.scroll_diag_logs)
            scrollLogs?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS

            tvLogs?.text = LOADING_LOGS_TEXT
            dialogScope.launch {
                val logs = withContext(ioDispatcher) { loadLogs(MAX_LOG_LINES) }
                tvLogs?.text = logs.joinToString("\n")
            }

            btnClose?.setOnClickListener {
                dismiss()
            }

            scrollLogs?.requestFocus()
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
            val scroll = scrollLogs ?: return false
            if (btnClose?.isFocused != true) {
                if (scroll.scrollY < maxScrollY(scroll)) {
                    scroll.smoothScrollBy(0, scrollStepPx(scroll))
                } else {
                    btnClose?.requestFocus()
                }
            }
            return true
        }

        private fun handleDpadUp(): Boolean {
            val scroll = scrollLogs ?: return false
            if (btnClose?.isFocused == true) {
                scroll.requestFocus()
            } else if (scroll.scrollY > 0) {
                scroll.smoothScrollBy(0, -scrollStepPx(scroll))
            }
            return true
        }

        private fun maxScrollY(scroll: ScrollView): Int {
            val child = scroll.getChildAt(0) ?: return 0
            val visibleHeight = scroll.height - scroll.paddingTop - scroll.paddingBottom
            return (child.height - visibleHeight).coerceAtLeast(0)
        }

        private fun scrollStepPx(scroll: ScrollView): Int {
            val minStepPx = (DEFAULT_SCROLL_STEP_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
            return (scroll.height / SCROLL_STEP_DIVISOR).coerceAtLeast(minStepPx)
        }

        private companion object {
            const val MAX_LOG_LINES = 30
            const val LOADING_LOGS_TEXT = "Loading logs..."
            const val DEFAULT_SCROLL_STEP_DP = 48
            const val SCROLL_STEP_DIVISOR = 3
        }
    }
