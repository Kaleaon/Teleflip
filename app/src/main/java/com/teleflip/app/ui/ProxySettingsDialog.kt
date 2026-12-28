package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.ProxyType
import com.teleflip.app.storage.ProxyStorage
import com.teleflip.app.telegram.TelegramManager

@Suppress("MagicNumber", "LongMethod", "ComplexMethod")
class ProxySettingsDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val initialProxyItem: ProxyItem? = null,
    private val onProxyChanged: (() -> Unit)? = null,
) : BaseDialog(context) {
    internal val engines = mutableMapOf<Int, KeypadInputEngine>()
    private var selectedType = ProxyType.SOCKS5
    private var tvError: TextView? = null

    override fun getErrorTextView(): TextView? = tvError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_proxy_settings)
        setupDismissKeys()

        tvError = findViewById(R.id.tv_proxy_error)
        val tvStatus = findViewById<TextView>(R.id.tv_proxy_active_status)
        val btnSocks5 = findViewById<Button>(R.id.btn_proxy_type_socks5)
        val btnMtproto = findViewById<Button>(R.id.btn_proxy_type_mtproto)
        val livServer = findViewById<LabeledInputView>(R.id.liv_proxy_server)
        val livPort = findViewById<LabeledInputView>(R.id.liv_proxy_port)
        val livUsername = findViewById<LabeledInputView>(R.id.liv_proxy_username)
        val livPassword = findViewById<LabeledInputView>(R.id.liv_proxy_password)
        val livSecret = findViewById<LabeledInputView>(R.id.liv_proxy_secret)

        val etServer = livServer?.editText
        val etPort = livPort?.editText
        val etUsername = livUsername?.editText
        val etPassword = livPassword?.editText
        val etSecret = livSecret?.editText
        val layoutSocks5 = findViewById<LinearLayout>(R.id.layout_socks5_credentials)
        val layoutMtproto = findViewById<LinearLayout>(R.id.layout_mtproto_credentials)
        val btnSaveEnable = findViewById<Button>(R.id.btn_proxy_save_enable)
        val btnDisable = findViewById<Button>(R.id.btn_proxy_disable)
        val btnAutoFailoverToggle = findViewById<Button>(R.id.btn_auto_failover_toggle)
        val btnClose = findViewById<Button>(R.id.btn_proxy_close)
        val containerSaved = findViewById<LinearLayout>(R.id.layout_saved_proxies_container)

        fun updateAutoFailoverButton() {
            val autoEnabled = ProxyStorage.isAutoProxyFailoverEnabled(context)
            btnAutoFailoverToggle?.text = if (autoEnabled) "🔄 Auto Failover: Enabled" else "⏸️ Auto Failover: Disabled (Manual)"
            btnAutoFailoverToggle?.setTextColor(
                ThemeApplier.resolveColor(
                    context,
                    if (autoEnabled) R.attr.tfFocusGold else R.attr.tfTextSecondary,
                ),
            )
            AccessibilitySemantics.applyToggle(
                view = btnAutoFailoverToggle,
                checked = autoEnabled,
                role = AccessibilitySemantics.ToggleRole.SWITCH,
                label = "Auto Failover",
                stateDescription = if (autoEnabled) "Enabled" else "Disabled",
            )
        }

        btnAutoFailoverToggle?.setOnClickListener {
            val current = ProxyStorage.isAutoProxyFailoverEnabled(context)
            ProxyStorage.setAutoProxyFailoverEnabled(context, !current)
            updateAutoFailoverButton()
            clearDialogError()
            StatusMessageDispatcher.showStatus(
                context,
                if (!current) "Auto failover enabled" else "Auto failover disabled (manual mode)",
                isError = false,
            )
        }
        updateAutoFailoverButton()

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }

        val labeledInputs = listOfNotNull(livServer, livPort, livUsername, livPassword, livSecret)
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
        listOfNotNull(etServer, etUsername, etSecret).forEach { field ->
            engines[field.id]?.setMode(InputMode.LOWER)
        }
        etPort?.id?.let { portId ->
            engines[portId]?.apply {
                isModeSwitchingEnabled = false
                setMode(InputMode.NUMERIC)
            }
        }

        listOfNotNull(btnSocks5, btnMtproto, btnSaveEnable, btnDisable, btnAutoFailoverToggle, btnClose).forEach {
            it.onFocusChangeListener = focusChangeListener
        }

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        etServer?.nextFocusUpId = R.id.btn_proxy_type_socks5
        etServer?.nextFocusDownId = R.id.liv_proxy_port
        etPort?.nextFocusUpId = R.id.liv_proxy_server
        etPort?.nextFocusDownId = R.id.liv_proxy_username
        etUsername?.nextFocusUpId = R.id.liv_proxy_port
        etUsername?.nextFocusDownId = R.id.liv_proxy_password
        etPassword?.nextFocusUpId = R.id.liv_proxy_username
        etPassword?.nextFocusDownId = R.id.btn_proxy_save_enable
        etSecret?.nextFocusUpId = R.id.liv_proxy_port
        etSecret?.nextFocusDownId = R.id.btn_proxy_save_enable

        fun updateTypeSelection(type: ProxyType) {
            selectedType = type
            val isSocks5 = type == ProxyType.SOCKS5
            if (isSocks5) {
                layoutSocks5?.visibility = View.VISIBLE
                layoutMtproto?.visibility = View.GONE
                livPort?.nextFocusDownId = R.id.liv_proxy_username
                etPort?.nextFocusDownId = R.id.liv_proxy_username
                btnSaveEnable?.nextFocusUpId = R.id.liv_proxy_password
            } else {
                layoutSocks5?.visibility = View.GONE
                layoutMtproto?.visibility = View.VISIBLE
                livPort?.nextFocusDownId = R.id.liv_proxy_secret
                etPort?.nextFocusDownId = R.id.liv_proxy_secret
                btnSaveEnable?.nextFocusUpId = R.id.liv_proxy_secret
            }
            AccessibilitySemantics.applyRadioOption(btnSocks5, selected = isSocks5)
            AccessibilitySemantics.applyRadioOption(btnMtproto, selected = !isSocks5)
        }

        btnSocks5?.setOnClickListener { updateTypeSelection(ProxyType.SOCKS5) }
        btnMtproto?.setOnClickListener { updateTypeSelection(ProxyType.MTPROTO) }
        updateTypeSelection(initialProxyItem?.type ?: ProxyType.SOCKS5)

        if (initialProxyItem != null) {
            etServer?.setText(initialProxyItem.server)
            etPort?.setText(context.getString(R.string.ui_number_format, initialProxyItem.port))
            if (initialProxyItem.type == ProxyType.SOCKS5) {
                etUsername?.setText(initialProxyItem.username)
                etPassword?.setText(initialProxyItem.password)
            } else {
                etSecret?.setText(initialProxyItem.secret)
            }
        }

        fun refreshSavedProxiesList(
            focusProxyId: Int? = null,
            focusRowIndex: Int? = null,
        ) {
            containerSaved?.removeAllViews()
            val proxies = telegramManager.getProxies()
            val active = telegramManager.getEnabledProxy()
            val restoreFocus = focusProxyId != null || focusRowIndex != null
            val emptyFallback = btnAutoFailoverToggle ?: btnDisable ?: btnClose

            if (active != null) {
                tvStatus?.let {
                    it.text =
                        it.context.getString(
                            R.string.ui_proxysettingsdialog_status_active_proxy, active.type.name, active.server,
                            active.port,
                        )
                }
            } else {
                tvStatus?.setText(R.string.ui_proxysettingsdialog_status_proxy_disabled_direct_connection)
            }

            val prevAboveId = btnAutoFailoverToggle?.id ?: R.id.btn_proxy_disable
            if (proxies.isEmpty()) {
                if (btnAutoFailoverToggle != null) {
                    btnDisable?.nextFocusDownId = R.id.btn_auto_failover_toggle
                    btnAutoFailoverToggle.nextFocusDownId = R.id.btn_proxy_close
                } else {
                    btnDisable?.nextFocusDownId = R.id.btn_proxy_close
                }
                btnClose?.nextFocusUpId = prevAboveId
                val emptyTv =
                    TextView(context).apply {
                        setText(R.string.ui_proxysettingsdialog_no_proxy_servers_configured)
                        setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextHint))
                        textSize = 12f
                        setPadding(0, 8, 0, 8)
                    }
                containerSaved?.addView(emptyTv)
                if (restoreFocus) {
                    emptyFallback?.requestFocus()
                    updateSoftkeys()
                }
                return
            }

            var prevToggleBtn: Button? = null
            var prevDelBtn: Button? = null
            var firstToggleBtn: Button? = null
            var focusTarget: View? = null
            val targetRowIndex = focusRowIndex?.coerceIn(0, proxies.lastIndex)

            for ((index, proxy) in proxies.withIndex()) {
                val row =
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.bg_item_selector)
                        setPadding(12, 10, 12, 10)
                        val lp =
                            LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                            )
                        lp.setMargins(0, 0, 0, 8)
                        layoutParams = lp
                    }

                val titleTv =
                    TextView(context).apply {
                        val statusText = if (proxy.isEnabled) " [ACTIVE]" else ""
                        text = context.getString(R.string.ui_proxysettingsdialog_text, proxy.type.name, proxy.server, proxy.port, statusText)
                        setTextColor(
                            ThemeApplier.resolveColor(
                                context,
                                if (proxy.isEnabled) R.attr.tfFocusGold else R.attr.tfTextPrimary,
                            ),
                        )
                        textSize = 13f
                    }
                row.addView(titleTv)

                telegramManager.pingProxy(proxy) { latencyMs ->
                    val statusText = if (proxy.isEnabled) " [ACTIVE]" else ""
                    val pingText = if (latencyMs != null) " • $latencyMs ms" else " • Offline"
                    titleTv.text =
                        titleTv.context.getString(
                            R.string.ui_proxysettingsdialog_text_2, proxy.type.name, proxy.server, proxy.port, statusText,
                            pingText,
                        )
                }

                val buttonLayout =
                    LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        val lp =
                            LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                            )
                        lp.setMargins(0, 6, 0, 0)
                        layoutParams = lp
                    }

                val proxyLabel = formatProxyAccessibilityLabel(proxy, index)
                val actionLabel =
                    context.getString(
                        if (proxy.isEnabled) {
                            R.string.ui_proxysettingsdialog_disable
                        } else {
                            R.string.ui_proxysettingsdialog_enable
                        },
                    )

                val btnToggle =
                    Button(context).apply {
                        id = View.generateViewId()
                        text = actionLabel
                        contentDescription =
                            context.getString(R.string.ui_proxysettingsdialog_action_cd, actionLabel, proxyLabel)
                        textSize = 11f
                        setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextPrimary))
                        setBackgroundResource(if (proxy.isEnabled) R.drawable.bg_item_selector else R.drawable.bg_button_selector)
                        isFocusable = true
                        isFocusableInTouchMode = true
                        onFocusChangeListener = focusChangeListener
                        layoutParams = ScalableControls.weightedRowLayoutParams(context, weight = 1f, marginEndDp = 6)
                        ScalableControls.configureScalableButton(
                            button = this,
                            minHeightDp = ScalableControls.COMPACT_36_MIN_HEIGHT_DP,
                        )
                        setOnClickListener {
                            if (proxy.isEnabled) {
                                telegramManager.disableProxy { _, _ ->
                                    refreshSavedProxiesList(focusProxyId = proxy.id)
                                    onProxyChanged?.invoke()
                                }
                            } else {
                                telegramManager.enableProxy(proxy.id) { success, err ->
                                    if (success) {
                                        clearDialogError()
                                        refreshSavedProxiesList(focusProxyId = proxy.id)
                                        onProxyChanged?.invoke()
                                    } else {
                                        showDialogError(err ?: "Error enabling proxy")
                                    }
                                }
                            }
                        }
                    }

                val btnDel =
                    Button(context).apply {
                        id = View.generateViewId()
                        setText(R.string.ui_proxysettingsdialog_delete)
                        contentDescription = context.getString(R.string.ui_proxysettingsdialog_delete_cd, proxyLabel)
                        textSize = 11f
                        setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextError))
                        setBackgroundResource(R.drawable.bg_item_selector)
                        isFocusable = true
                        isFocusableInTouchMode = true
                        onFocusChangeListener = focusChangeListener
                        layoutParams = ScalableControls.weightedRowLayoutParams(context, weight = 1f)
                        ScalableControls.configureScalableButton(
                            button = this,
                            minHeightDp = ScalableControls.COMPACT_36_MIN_HEIGHT_DP,
                        )
                        setOnClickListener {
                            showDestructiveConfirmation(
                                context = context,
                                title = "Delete Proxy?",
                                message = "Delete saved proxy ${proxy.server}:${proxy.port}?",
                                confirmLabel = "Delete Proxy",
                                onConfirm = {
                                    telegramManager.deleteProxy(proxy.id) { _, _ ->
                                        refreshSavedProxiesList(focusRowIndex = index)
                                        onProxyChanged?.invoke()
                                    }
                                },
                                onCancel = {
                                    requestFocus()
                                },
                            )
                        }
                    }

                btnToggle.nextFocusRightId = btnDel.id
                btnDel.nextFocusLeftId = btnToggle.id

                if (index == 0) {
                    firstToggleBtn = btnToggle
                    if (btnAutoFailoverToggle != null) {
                        btnDisable?.nextFocusDownId = R.id.btn_auto_failover_toggle
                        btnAutoFailoverToggle.nextFocusDownId = btnToggle.id
                    } else {
                        btnDisable?.nextFocusDownId = btnToggle.id
                    }
                    btnToggle.nextFocusUpId = prevAboveId
                    btnDel.nextFocusUpId = prevAboveId
                } else {
                    prevToggleBtn?.nextFocusDownId = btnToggle.id
                    prevDelBtn?.nextFocusDownId = btnDel.id
                    btnToggle.nextFocusUpId = prevToggleBtn?.id ?: View.NO_ID
                    btnDel.nextFocusUpId = prevDelBtn?.id ?: View.NO_ID
                }

                if (focusProxyId != null && proxy.id == focusProxyId) {
                    focusTarget = btnToggle
                } else if (focusProxyId == null && targetRowIndex == index) {
                    focusTarget = btnToggle
                }

                prevToggleBtn = btnToggle
                prevDelBtn = btnDel

                buttonLayout.addView(btnToggle)
                buttonLayout.addView(btnDel)

                row.addView(buttonLayout)
                containerSaved?.addView(row)
            }

            prevToggleBtn?.nextFocusDownId = R.id.btn_proxy_close
            prevDelBtn?.nextFocusDownId = R.id.btn_proxy_close
            btnClose?.nextFocusUpId = prevToggleBtn?.id ?: prevAboveId

            if (restoreFocus) {
                (focusTarget ?: firstToggleBtn ?: emptyFallback)?.requestFocus()
                updateSoftkeys()
            }
        }

        refreshSavedProxiesList()
        updateSoftkeys()

        btnSaveEnable?.setOnClickListener {
            commitAllKeypadEngines()

            val server = etServer?.text?.toString()?.trim().orEmpty()
            val portStr = etPort?.text?.toString()?.trim().orEmpty()
            val port = portStr.toIntOrNull() ?: 1080

            if (server.isEmpty()) {
                showDialogError("Please enter a valid server address", etServer)
                return@setOnClickListener
            }

            val username = etUsername?.text?.toString()?.trim().orEmpty()
            val password = etPassword?.text?.toString()?.trim().orEmpty()
            val secret = etSecret?.text?.toString()?.trim().orEmpty()

            telegramManager.addProxy(
                server = server,
                port = port,
                type = selectedType,
                username = username,
                password = password,
                secret = secret,
                enableNow = true,
            ) { success, errorMsg ->
                if (success) {
                    clearDialogError()
                    StatusMessageDispatcher.showStatus(context, "Proxy enabled successfully!", isError = false)
                    etServer?.text?.clear()
                    etPort?.text?.clear()
                    etUsername?.text?.clear()
                    etPassword?.text?.clear()
                    etSecret?.text?.clear()
                    refreshSavedProxiesList()
                    onProxyChanged?.invoke()
                } else {
                    showDialogError(errorMsg ?: "Failed to set proxy", etServer)
                }
            }
        }

        btnDisable?.setOnClickListener {
            telegramManager.disableProxy { success, _ ->
                if (success) {
                    clearDialogError()
                    StatusMessageDispatcher.showStatus(context, "Proxy disabled", isError = false)
                    refreshSavedProxiesList()
                    onProxyChanged?.invoke()
                }
            }
        }

        btnClose?.setOnClickListener {
            commitAllKeypadEngines()
            dismiss()
        }
    }

    private fun formatProxyAccessibilityLabel(
        proxy: ProxyItem,
        index: Int,
    ): String {
        val host = proxy.server.trim()
        return if (host.isNotEmpty()) {
            "${proxy.type.name} $host:${proxy.port}"
        } else {
            "${proxy.type.name} proxy ${index + 1}"
        }
    }

    private fun updateSoftkeys() {
        val focused = currentFocus
        applySoftkeyProfile(
            DialogSoftkeyProfile.EditableForm(
                isInputFocused = focused is EditText,
                onClear = {
                    val edit = focused as? EditText ?: return@EditableForm
                    engines[edit.id]?.commitCurrentChar()
                    edit.setText("")
                },
                onSubmit = {
                    commitAllKeypadEngines()
                    findViewById<Button>(R.id.btn_proxy_save_enable)?.performClick()
                },
                onSelect = {
                    commitAllKeypadEngines()
                    val current = currentFocus
                    if (current is Button) {
                        current.performClick()
                    } else {
                        findViewById<Button>(R.id.btn_proxy_save_enable)?.performClick()
                    }
                },
                onCancel = {
                    commitAllKeypadEngines()
                    dismiss()
                },
            ),
        )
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
