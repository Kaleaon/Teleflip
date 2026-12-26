package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.mcp.control.McpControl

/**
 * MCP controls settings (Joe, Dec 18 2026): toggle, status, the
 * copy-paste connection block (center-button press copies it), and
 * the recent-events log. Phone-only and internet-reachable: the app
 * dials out to the relay, Joe pastes the block to his agent.
 */
class McpControlDialog(
    context: Context,
    private var onChanged: (() -> Unit)? = null,
    private var onBeforeEnable: (() -> Unit)? = null,
) : BaseDialog(context) {
    private val handler = Handler(Looper.getMainLooper())
    private var refreshAction: (() -> Unit)? = null
    private var autoRefreshPaused: Boolean = false
    private var lastStatusText: String? = null
    private var lastMcpEnabled: Boolean? = null
    private var lastEventsText: String? = null
    private var lastAutoRefreshPaused: Boolean? = null
    private val refreshTicker =
        object : Runnable {
            override fun run() {
                if (autoRefreshPaused) return
                val action = refreshAction ?: return
                action.invoke()
                if (!autoRefreshPaused) {
                    handler.postDelayed(this, REFRESH_INTERVAL_MS)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_control)
        setupDismissKeys()

        lastStatusText = null
        lastMcpEnabled = null
        lastEventsText = null
        lastAutoRefreshPaused = null

        val tvStatus = findViewById<TextView>(R.id.tv_mcp_control_status)
        val tvEvents = findViewById<TextView>(R.id.tv_mcp_control_events)
        val btnToggle = findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnCopy = findViewById<Button>(R.id.btn_mcp_control_copy)
        val btnAutoRefresh = findViewById<Button>(R.id.btn_mcp_control_auto_refresh)
        val btnClear = findViewById<Button>(R.id.btn_mcp_control_clear)
        val btnClose = findViewById<Button>(R.id.btn_mcp_control_close)

        fun syncAutoRefreshButton() {
            if (autoRefreshPaused == lastAutoRefreshPaused) return
            lastAutoRefreshPaused = autoRefreshPaused
            btnAutoRefresh?.text = if (autoRefreshPaused) "Resume auto-refresh" else "Pause auto-refresh"
            AccessibilitySemantics.applyToggle(
                view = btnAutoRefresh,
                checked = !autoRefreshPaused,
                role = AccessibilitySemantics.ToggleRole.SWITCH,
                label = "Auto-refresh",
            )
        }

        fun refreshViews() {
            val statusText = "Status: ${McpControl.statusLine()}"
            if (statusText != lastStatusText) {
                lastStatusText = statusText
                tvStatus?.text = statusText
            }
            val mcpEnabled = McpControl.enabled
            if (mcpEnabled != lastMcpEnabled) {
                lastMcpEnabled = mcpEnabled
                btnToggle?.text = if (mcpEnabled) "Turn MCP controls OFF" else "Turn MCP controls ON"
                AccessibilitySemantics.applyToggle(
                    view = btnToggle,
                    checked = mcpEnabled,
                    role = AccessibilitySemantics.ToggleRole.SWITCH,
                    label = "MCP controls",
                )
                btnCopy?.isEnabled = mcpEnabled
            }
            syncAutoRefreshButton()
            val recent = McpControl.events(context).takeLast(12)
            val eventsText = if (recent.isEmpty()) "No events yet." else recent.joinToString("\n")
            if (eventsText != lastEventsText) {
                lastEventsText = eventsText
                tvEvents?.text = eventsText
            }
        }

        fun copyBlock() {
            val block = McpControl.connectionBlock()
            if (block == null) {
                StatusMessageDispatcher.showStatus(context, "Turn MCP controls on first", isError = true)
                return
            }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("TeleFlip MCP connection", block))
            McpControl.log("connection block copied")
            StatusMessageDispatcher.showStatus(context, "Connection block copied - paste it to your agent", isError = false)
            refreshViews()
        }

        btnToggle?.setOnClickListener {
            if (McpControl.enabled) {
                McpControl.disable()
                StatusMessageDispatcher.showStatus(context, "MCP controls off - pasted block revoked", isError = false)
            } else {
                onBeforeEnable?.invoke()
                McpControl.enable(context)
                StatusMessageDispatcher.showStatus(context, "MCP controls on - center press copies the block", isError = false)
            }
            refreshViews()
            onChanged?.invoke()
        }
        btnCopy?.setOnClickListener { copyBlock() }
        btnAutoRefresh?.setOnClickListener {
            autoRefreshPaused = !autoRefreshPaused
            syncAutoRefreshButton()
            if (autoRefreshPaused) {
                stopRefreshTicker()
                StatusMessageDispatcher.showStatus(context, "Auto-refresh paused", isError = false)
            } else {
                refreshViews()
                startRefreshTicker()
                StatusMessageDispatcher.showStatus(context, "Auto-refresh resumed", isError = false)
            }
        }
        btnClear?.setOnClickListener {
            McpControl.clearEvents(context)
            refreshViews()
        }
        btnClose?.setOnClickListener { dismiss() }

        // Center press copies the block, exactly as Joe asked; the
        // toggle stays on its own button so copying never flips state.
        setupSoftkeys(
            left = "On/Off",
            center = "Copy block",
            right = "Close",
            onLeft = { btnToggle?.performClick() },
            onCenter = { copyBlock() },
            onRight = { dismiss() },
        )

        refreshAction = ::refreshViews
        refreshViews()
        btnToggle?.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        refreshAction?.invoke()
        startRefreshTicker()
    }

    override fun onStop() {
        stopRefreshTicker()
        super.onStop()
    }

    override fun dismiss() {
        stopRefreshTicker()
        refreshAction = null
        onChanged = null
        onBeforeEnable = null
        super.dismiss()
    }

    private fun startRefreshTicker() {
        handler.removeCallbacks(refreshTicker)
        if (refreshAction != null && !autoRefreshPaused) {
            handler.postDelayed(refreshTicker, REFRESH_INTERVAL_MS)
        }
    }

    private fun stopRefreshTicker() {
        handler.removeCallbacks(refreshTicker)
    }

    internal fun hasPendingRefreshForTesting(): Boolean = handler.hasMessages(0)

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (isBackOrRightSoftKey(keyCode)) {
            dismiss()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private companion object {
        const val REFRESH_INTERVAL_MS = 2_000L
    }
}
