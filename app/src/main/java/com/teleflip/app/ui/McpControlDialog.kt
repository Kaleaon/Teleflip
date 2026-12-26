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
    private val refreshTicker =
        object : Runnable {
            override fun run() {
                val action = refreshAction ?: return
                action.invoke()
                handler.postDelayed(this, REFRESH_INTERVAL_MS)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_control)
        setupDismissKeys()

        val tvStatus = findViewById<TextView>(R.id.tv_mcp_control_status)
        val tvEvents = findViewById<TextView>(R.id.tv_mcp_control_events)
        val btnToggle = findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnCopy = findViewById<Button>(R.id.btn_mcp_control_copy)
        val btnClear = findViewById<Button>(R.id.btn_mcp_control_clear)
        val btnClose = findViewById<Button>(R.id.btn_mcp_control_close)

        fun refreshViews() {
            tvStatus?.let { it.text = it.context.getString(R.string.ui_mcpcontroldialog_status, McpControl.statusLine()) }
            btnToggle?.text = if (McpControl.enabled) "Turn MCP controls OFF" else "Turn MCP controls ON"
            AccessibilitySemantics.applyToggle(
                view = btnToggle,
                checked = McpControl.enabled,
                role = AccessibilitySemantics.ToggleRole.SWITCH,
                label = "MCP controls",
            )
            btnCopy?.isEnabled = McpControl.enabled
            val recent = McpControl.events(context).takeLast(12)
            tvEvents?.text = if (recent.isEmpty()) "No events yet." else recent.joinToString("\n")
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
        if (refreshAction != null) {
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
