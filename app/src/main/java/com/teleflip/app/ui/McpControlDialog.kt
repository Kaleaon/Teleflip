package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.mcp.control.McpControl

/**
 * MCP controls settings (Joe, Dec 18 2026): toggle, status, the
 * copy-paste connection block, and the recent-events log. Phone-only
 * and internet-reachable: the app dials out to the relay, Joe pastes
 * the block to his agent.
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

        refreshAction = {
            refreshViews(tvStatus, tvEvents, btnToggle, btnCopy, btnClear)
        }

        btnToggle?.setOnClickListener {
            if (McpControl.enabled) {
                McpControl.disable()
                StatusMessageDispatcher.showStatus(context, "MCP controls off - pasted block revoked", isError = false)
            } else {
                onBeforeEnable?.invoke()
                McpControl.enable(context)
                StatusMessageDispatcher.showStatus(context, "MCP controls on - select Copy connection block to copy", isError = false)
            }
            refreshAction?.invoke()
            onChanged?.invoke()
        }
        btnCopy?.setOnClickListener { copyBlock() }
        btnClear?.setOnClickListener {
            McpControl.clearEvents(context)
            refreshAction?.invoke()
        }
        btnClose?.setOnClickListener { dismiss() }

        val focusListener =
            View.OnFocusChangeListener { view, hasFocus ->
                if (hasFocus) {
                    updateCenterSoftkey(view)
                }
            }
        listOfNotNull(btnToggle, btnCopy, btnClear, btnClose).forEach { button ->
            button.onFocusChangeListener = focusListener
        }

        // Leave onCenter null so DPAD_CENTER and ENTER activate whichever button has focus.
        setupSoftkeys(
            left = "On/Off",
            center = centerLabelFor(btnToggle),
            right = "Close",
            onLeft = { btnToggle?.performClick() },
            onCenter = null,
            onRight = { dismiss() },
        )

        refreshAction?.invoke()
        btnToggle?.requestFocus()
    }

    private fun refreshViews(
        tvStatus: TextView?,
        tvEvents: TextView?,
        btnToggle: Button?,
        btnCopy: Button?,
        btnClear: Button?,
    ) {
        val enabled = McpControl.enabled
        tvStatus?.text = "Status: ${McpControl.statusLine()}"
        btnToggle?.text = if (enabled) "Turn MCP controls OFF" else "Turn MCP controls ON"
        AccessibilitySemantics.applyToggle(
            view = btnToggle,
            checked = enabled,
            role = AccessibilitySemantics.ToggleRole.SWITCH,
            label = "MCP controls",
        )
        val movedFocusToToggle = !enabled && btnCopy?.hasFocus() == true
        if (movedFocusToToggle) {
            btnToggle?.requestFocus()
        }
        btnCopy?.isEnabled = enabled
        btnCopy?.isFocusable = enabled
        btnCopy?.isFocusableInTouchMode = enabled
        btnToggle?.nextFocusDownId = if (enabled) R.id.btn_mcp_control_copy else R.id.btn_mcp_control_clear
        btnClear?.nextFocusUpId = if (enabled) R.id.btn_mcp_control_copy else R.id.btn_mcp_control_toggle
        val recent = McpControl.events(context).takeLast(12)
        tvEvents?.text = if (recent.isEmpty()) "No events yet." else recent.joinToString("\n")
        updateCenterSoftkey(if (movedFocusToToggle) btnToggle else currentFocus ?: window?.decorView?.findFocus())
    }

    private fun copyBlock() {
        val block = McpControl.connectionBlock()
        if (block == null) {
            StatusMessageDispatcher.showStatus(context, "Turn MCP controls on first", isError = true)
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("TeleFlip MCP connection", block))
        McpControl.log("connection block copied")
        StatusMessageDispatcher.showStatus(context, "Connection block copied - paste it to your agent", isError = false)
        refreshAction?.invoke()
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

    private fun centerLabelFor(view: View?): String =
        when (view?.id) {
            R.id.btn_mcp_control_toggle -> if (McpControl.enabled) "Turn Off" else "Turn On"
            R.id.btn_mcp_control_copy -> "Copy"
            R.id.btn_mcp_control_clear -> "Clear"
            R.id.btn_mcp_control_close -> "Close"
            else -> if (McpControl.enabled) "Turn Off" else "Turn On"
        }

    private fun updateCenterSoftkey(focusedView: View? = currentFocus ?: window?.decorView?.findFocus()) {
        softkeyManager?.updateCenterLabel(centerLabelFor(focusedView))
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
