package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.TtsSource
import com.teleflip.app.storage.McpStorage

/**
 * MCP speech-server settings (Phase 3a).
 *
 * Follows the `ProxySettingsDialog` pattern: two `LabeledInputView`
 * fields wired to [KeypadInputEngine] (T9 entry, `#` mode, `*` symbols),
 * full-width D-pad-reachable buttons, a status line, and an error line.
 * Unlike the proxy dialog it needs no `TelegramManager`.
 */
@Suppress("MagicNumber", "LongMethod", "ComplexMethod")
class McpSettingsDialog(
    context: Context,
    private val timeoutMs: Long = 500L,
    private val onChanged: (() -> Unit)? = null,
) : BaseDialog(context) {
    private val engines = mutableMapOf<Int, KeypadInputEngine>()
    private var tvError: TextView? = null

    override fun getErrorTextView(): TextView? = tvError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_settings)
        setupDismissKeys()

        tvError = findViewById(R.id.tv_mcp_error)
        val tvMode = findViewById<TextView>(R.id.tv_mcp_input_mode)
        val tvStatus = findViewById<TextView>(R.id.tv_mcp_status)
        val livServer = findViewById<LabeledInputView>(R.id.liv_mcp_server)
        val livToken = findViewById<LabeledInputView>(R.id.liv_mcp_token)
        val etServer = livServer?.editText
        val etToken = livToken?.editText
        val btnSave = findViewById<Button>(R.id.btn_mcp_save)
        val btnDisable = findViewById<Button>(R.id.btn_mcp_disable)
        val btnClose = findViewById<Button>(R.id.btn_mcp_close)
        val btnTtsSource = findViewById<Button>(R.id.btn_mcp_tts_source)

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }

        val editTexts = listOfNotNull(etServer, etToken)
        editTexts.forEach { field ->
            field.onFocusChangeListener = focusChangeListener
            engines[field.id] =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = tvMode,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = {
                        SymbolsDialog(context) { sym -> engines[field.id]?.insertSymbol(sym) }.show()
                    },
                )
        }

        listOfNotNull(btnSave, btnDisable, btnClose, btnTtsSource).forEach {
            it.onFocusChangeListener = focusChangeListener
        }

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        etServer?.nextFocusUpId = R.id.btn_mcp_close
        etServer?.nextFocusDownId = R.id.liv_mcp_token
        etToken?.nextFocusUpId = R.id.liv_mcp_server
        etToken?.nextFocusDownId = R.id.btn_mcp_tts_source
        btnTtsSource?.nextFocusUpId = R.id.liv_mcp_token
        btnTtsSource?.nextFocusDownId = R.id.btn_mcp_save
        btnSave?.nextFocusUpId = R.id.btn_mcp_tts_source
        btnSave?.nextFocusDownId = R.id.btn_mcp_disable
        btnDisable?.nextFocusUpId = R.id.btn_mcp_save
        btnDisable?.nextFocusDownId = R.id.btn_mcp_close
        btnClose?.nextFocusUpId = R.id.btn_mcp_disable

        fun refreshStatus() {
            val config = McpStorage.getConfig(context)
            val normalized = McpConfig.normalizeServerUrl(config.serverUrl)
            tvStatus?.text =
                when {
                    normalized == null -> context.getString(R.string.mcp_not_configured)
                    !config.enabled -> "Disabled — server: $normalized"
                    else -> "Server: $normalized"
                }
        }

        val stored = McpStorage.getConfig(context)
        etServer?.setText(stored.serverUrl)
        etToken?.setText(stored.bearerToken)
        refreshStatus()

        // Read-aloud voice source (Phase 5b): Center cycles the choice and
        // saves it immediately — a preference, not a field needing Save.
        var ttsSource = McpStorage.getTtsSource(context)

        fun refreshTtsSourceButton() {
            btnTtsSource?.text = ttsSourceLabel(ttsSource)
        }
        refreshTtsSourceButton()
        btnTtsSource?.setOnClickListener {
            ttsSource =
                when (ttsSource) {
                    TtsSource.AUTO -> TtsSource.SERVER
                    TtsSource.SERVER -> TtsSource.DEVICE
                    TtsSource.DEVICE -> TtsSource.AUTO
                }
            McpStorage.saveTtsSource(context, ttsSource)
            refreshTtsSourceButton()
        }

        updateSoftkeys()

        btnSave?.setOnClickListener {
            engines.values.forEach { it.commitCurrentChar() }
            val serverRaw =
                etServer
                    ?.text
                    ?.toString()
                    ?.trim()
                    .orEmpty()
            val token =
                etToken
                    ?.text
                    ?.toString()
                    ?.trim()
                    .orEmpty()
            val normalized = McpConfig.normalizeServerUrl(serverRaw)
            if (normalized == null) {
                showDialogError("Enter a server address like https://…", etServer)
                return@setOnClickListener
            }
            McpStorage.saveConfig(context, McpConfig(serverUrl = normalized, bearerToken = token, enabled = true))
            clearDialogError()
            StatusMessageDispatcher.showStatus(context, "Speech server saved", isError = false)
            refreshStatus()
            onChanged?.invoke()
        }

        btnDisable?.setOnClickListener {
            McpStorage.setEnabled(context, false)
            clearDialogError()
            StatusMessageDispatcher.showStatus(context, "Speech server disabled", isError = false)
            refreshStatus()
            onChanged?.invoke()
        }

        btnClose?.setOnClickListener {
            engines.values.forEach { it.commitCurrentChar() }
            dismiss()
        }
    }

    private fun ttsSourceLabel(source: TtsSource): String =
        when (source) {
            TtsSource.AUTO -> context.getString(R.string.mcp_tts_source_auto)
            TtsSource.SERVER -> context.getString(R.string.mcp_tts_source_server)
            TtsSource.DEVICE -> context.getString(R.string.mcp_tts_source_device)
        }

    private fun updateSoftkeys() {
        val focused = currentFocus
        if (focused is EditText) {
            setupSoftkeys(
                left = "Clear",
                center = "Save",
                right = "Close",
                onLeft = {
                    engines[focused.id]?.commitCurrentChar()
                    focused.setText("")
                },
                onCenter = {
                    engines.values.forEach { it.commitCurrentChar() }
                    findViewById<Button>(R.id.btn_mcp_save)?.performClick()
                },
                onRight = {
                    engines.values.forEach { it.commitCurrentChar() }
                    dismiss()
                },
            )
        } else {
            setupSoftkeys(
                left = "",
                center = "Select",
                right = "Close",
                onLeft = null,
                onCenter = {
                    engines.values.forEach { it.commitCurrentChar() }
                    val current = currentFocus
                    if (current is Button) {
                        current.performClick()
                    } else {
                        findViewById<Button>(R.id.btn_mcp_save)?.performClick()
                    }
                },
                onRight = {
                    engines.values.forEach { it.commitCurrentChar() }
                    dismiss()
                },
            )
        }
    }

    override fun dismiss() {
        engines.values.forEach { it.commitCurrentChar() }
        super.dismiss()
    }

    override fun onBackPressed() {
        engines.values.forEach { it.commitCurrentChar() }
        dismiss()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }

        if (isBackOrRightSoftKey(keyCode)) {
            engines.values.forEach { it.commitCurrentChar() }
            dismiss()
            return true
        }

        if (isDpadNavigationKey(keyCode)) {
            engines.values.forEach { it.commitCurrentChar() }
        }

        val focusedEdit = currentFocus as? EditText
        if (focusedEdit != null) {
            if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
                engines[focusedEdit.id]?.commitCurrentChar()
                focusedEdit.setText("")
                return true
            }
            val isInputKey =
                (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                    keyCode == KeyEvent.KEYCODE_STAR ||
                    keyCode == KeyEvent.KEYCODE_POUND ||
                    keyCode == KeyEvent.KEYCODE_DEL
            if (isInputKey && engines[focusedEdit.id]?.handleKeyEvent(keyCode, event) == true) {
                return true
            }
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun isDpadNavigationKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
}
