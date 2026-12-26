package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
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
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val onChanged: (() -> Unit)? = null,
    private val onOpenSpeechTest: (() -> Unit)? = null,
) : BaseDialog(context) {
    private val engines = mutableMapOf<Int, KeypadInputEngine>()
    private var tvError: TextView? = null

    override fun getErrorTextView(): TextView? = tvError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_settings)
        setupDismissKeys()

        tvError = findViewById(R.id.tv_mcp_error)
        val tvStatus = findViewById<TextView>(R.id.tv_mcp_status)
        val livServer = findViewById<LabeledInputView>(R.id.liv_mcp_server)
        val livToken = findViewById<LabeledInputView>(R.id.liv_mcp_token)
        val etServer = livServer?.editText
        val etToken = livToken?.editText
        val btnSave = findViewById<Button>(R.id.btn_mcp_save)
        val btnDisable = findViewById<Button>(R.id.btn_mcp_disable)
        val btnSpeechTest = findViewById<Button>(R.id.btn_mcp_speech_test)
        val btnClose = findViewById<Button>(R.id.btn_mcp_close)
        val btnTtsSource = findViewById<Button>(R.id.btn_mcp_tts_source)

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }

        val labeledInputs = listOfNotNull(livServer, livToken)
        labeledInputs.forEach { liv ->
            val field = liv.editText
            field.onFocusChangeListener = focusChangeListener
            val engine =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = liv.modeView,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = {
                        SymbolsDialog(context) { sym -> engines[field.id]?.insertSymbol(sym) }.show()
                    },
                    showModeIndicatorOnlyWhenFocused = true,
                )
            engines[field.id] = engine
            registerKeypadInput(field, engine)
        }
        etServer?.id?.let { serverId ->
            engines[serverId]?.setMode(InputMode.LOWER)
        }

        listOfNotNull(btnSave, btnDisable, btnSpeechTest, btnClose, btnTtsSource).forEach {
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
        if (onOpenSpeechTest != null) {
            btnSpeechTest?.visibility = View.VISIBLE
            btnDisable?.nextFocusDownId = R.id.btn_mcp_speech_test
            btnSpeechTest?.nextFocusUpId = R.id.btn_mcp_disable
            btnSpeechTest?.nextFocusDownId = R.id.btn_mcp_close
            btnClose?.nextFocusUpId = R.id.btn_mcp_speech_test
        } else {
            btnSpeechTest?.visibility = View.GONE
            btnDisable?.nextFocusDownId = R.id.btn_mcp_close
            btnClose?.nextFocusUpId = R.id.btn_mcp_disable
        }

        fun refreshStatus() {
            val config = McpStorage.getConfig(context)
            val normalized = McpConfig.normalizeServerUrl(config.serverUrl)
            // A token saved before save-time validation (or by
            // another path) can be present yet unusable as a
            // header value; the client then calls without it
            // and auth fails silently, so name it here.
            val tokenUnusable =
                config.bearerToken.isNotBlank() &&
                    McpConfig.usableBearerToken(config.bearerToken) == null
            tvStatus?.text =
                when {
                    normalized == null -> context.getString(R.string.mcp_not_configured)
                    tokenUnusable -> "Server: $normalized — token unusable, re-enter it"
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
            commitAllKeypadEngines()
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
            // A non-empty token the client could never send
            // (internal spaces or other unsupported characters
            // from a bad paste) must not save as if it worked:
            // calls would go out unauthenticated with no hint
            // why. An empty token stays allowed (open server).
            if (token.isNotEmpty() && McpConfig.usableBearerToken(token) == null) {
                showDialogError("Token has spaces or unsupported characters — check the paste", etToken)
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

        btnSpeechTest?.setOnClickListener {
            commitAllKeypadEngines()
            dismiss()
            onOpenSpeechTest?.invoke()
        }

        btnClose?.setOnClickListener {
            commitAllKeypadEngines()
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
                    commitAllKeypadEngines()
                    findViewById<Button>(R.id.btn_mcp_save)?.performClick()
                },
                onRight = {
                    commitAllKeypadEngines()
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
                    commitAllKeypadEngines()
                    val current = currentFocus
                    if (current is Button) {
                        current.performClick()
                    } else {
                        findViewById<Button>(R.id.btn_mcp_save)?.performClick()
                    }
                },
                onRight = {
                    commitAllKeypadEngines()
                    dismiss()
                },
            )
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }

        if (isBackOrRightSoftKey(keyCode)) {
            commitAllKeypadEngines()
            dismiss()
            return true
        }

        val focusedEdit = currentFocus as? EditText
        if (focusedEdit != null && SoftkeyUtils.isSoftLeftKey(keyCode)) {
            engines[focusedEdit.id]?.commitCurrentChar()
            focusedEdit.setText("")
            return true
        }

        return super.onKeyDown(keyCode, event)
    }
}
