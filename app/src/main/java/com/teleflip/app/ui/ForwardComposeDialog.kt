// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatModel

/** Configuration for [ForwardComposeDialog]. */
data class ForwardComposeConfig(
    val targetChats: List<ChatModel>,
    val payloadSummary: String,
    val showSenderToggle: Boolean = true,
    val showCaptionToggle: Boolean = false,
    val initialSendCopy: Boolean = false,
    val initialRemoveCaption: Boolean = false,
    val onSend: (ForwardComposeResult) -> Unit,
    val onCancel: (() -> Unit)? = null,
)

/** Confirmed composer payload from [ForwardComposeDialog]. */
data class ForwardComposeResult(
    val comment: String,
    val sendCopy: Boolean,
    val removeCaption: Boolean,
)

/**
 * Unified post-picker forward composer with an inline multiline T9 comment input,
 * conditional Hide Sender Name and Remove Caption toggles, and a fixed softkey bar.
 */
class ForwardComposeDialog(
    context: Context,
    private val config: ForwardComposeConfig,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
) : BaseDialog(context) {
    internal lateinit var livComment: LabeledInputView
        private set
    internal lateinit var etComment: EditText
        private set
    internal lateinit var rowHideSender: LinearLayout
        private set
    internal lateinit var rowRemoveCaption: LinearLayout
        private set
    internal var engine: KeypadInputEngine? = null
        private set

    private lateinit var tvTitle: TextView
    private lateinit var tvSummary: TextView
    private lateinit var optionsContainer: View
    private lateinit var tvHideSenderLabel: TextView
    private lateinit var tvHideSenderCheck: TextView
    private lateinit var tvRemoveCaptionLabel: TextView
    private lateinit var tvRemoveCaptionCheck: TextView

    private var sendCopy: Boolean = config.initialSendCopy
    private var removeCaption: Boolean = config.initialRemoveCaption
    private var submitted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_forward_compose)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        bindViews()
        configureCommentInput()
        configureToggleRows()
        configureFocusNavigation()
        configureKeypadEngine()

        etComment.requestFocus()
        updateSoftkeys()
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tv_forward_compose_title)
        tvSummary = findViewById(R.id.tv_forward_compose_summary)
        livComment = findViewById(R.id.liv_forward_compose_comment)
        etComment = livComment.editText
        optionsContainer = findViewById(R.id.layout_forward_compose_options)
        rowHideSender = findViewById(R.id.row_forward_hide_sender)
        tvHideSenderLabel = findViewById(R.id.tv_forward_hide_sender_label)
        tvHideSenderCheck = findViewById(R.id.tv_forward_hide_sender_check)
        rowRemoveCaption = findViewById(R.id.row_forward_remove_caption)
        tvRemoveCaptionLabel = findViewById(R.id.tv_forward_remove_caption_label)
        tvRemoveCaptionCheck = findViewById(R.id.tv_forward_remove_caption_check)

        tvTitle.text = formatHeader(config.targetChats)
        tvSummary.text = formatSummary(config.payloadSummary, config.targetChats)
    }

    private fun configureCommentInput() {
        val density = context.resources.displayMetrics.density
        val minFieldHeight = (MIN_COMMENT_HEIGHT_DP * density).toInt()
        val verticalPad = (COMMENT_VERTICAL_PADDING_DP * density).toInt()

        etComment.layoutParams =
            etComment.layoutParams.apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
        etComment.minHeight = minFieldHeight
        etComment.gravity = Gravity.TOP or Gravity.START
        etComment.setPadding(etComment.paddingLeft, verticalPad, etComment.paddingRight, verticalPad)
        etComment.inputType =
            InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        etComment.isSingleLine = false
        etComment.maxLines = COMMENT_MAX_LINES
        etComment.contentDescription = context.getString(R.string.layout_dialog_forward_compose_write_comment)
    }

    private fun configureToggleRows() {
        val anyOptionsVisible = config.showSenderToggle || config.showCaptionToggle
        optionsContainer.visibility = if (anyOptionsVisible) View.VISIBLE else View.GONE
        rowHideSender.visibility = if (config.showSenderToggle) View.VISIBLE else View.GONE
        rowRemoveCaption.visibility = if (config.showCaptionToggle) View.VISIBLE else View.GONE

        rowHideSender.setOnClickListener { toggleHideSender() }
        rowRemoveCaption.setOnClickListener { toggleRemoveCaption() }

        renderToggleStates()
    }

    private fun renderToggleStates() {
        val checkGlyph = context.getString(R.string.layout_dialog_forward_compose_check_mark)
        tvHideSenderLabel.text =
            context.getString(
                if (sendCopy) {
                    R.string.layout_dialog_forward_compose_hide_sender_checked
                } else {
                    R.string.layout_dialog_forward_compose_hide_sender
                },
            )
        tvHideSenderCheck.text = if (sendCopy) checkGlyph else ""
        tvHideSenderCheck.setBackgroundResource(
            if (sendCopy) R.drawable.bg_selection_checkbox_checked else R.drawable.bg_picker_checkbox_unchecked,
        )

        tvRemoveCaptionLabel.text =
            context.getString(
                if (removeCaption) {
                    R.string.layout_dialog_forward_compose_remove_caption_checked
                } else {
                    R.string.layout_dialog_forward_compose_remove_caption
                },
            )
        tvRemoveCaptionCheck.text = if (removeCaption) checkGlyph else ""
        tvRemoveCaptionCheck.setBackgroundResource(
            if (removeCaption) R.drawable.bg_selection_checkbox_checked else R.drawable.bg_picker_checkbox_unchecked,
        )
    }

    private fun configureFocusNavigation() {
        val focusChain =
            buildList<View> {
                add(etComment)
                if (config.showSenderToggle) add(rowHideSender)
                if (config.showCaptionToggle) add(rowRemoveCaption)
            }
        val focusChangeListener = View.OnFocusChangeListener { _, _ -> updateSoftkeys() }
        focusChain.forEachIndexed { index, view ->
            if (view === etComment) {
                livComment.addOnFocusChangeListener(focusChangeListener)
            } else {
                view.onFocusChangeListener = focusChangeListener
            }
            val prev = focusChain[(index - 1 + focusChain.size) % focusChain.size]
            val next = focusChain[(index + 1) % focusChain.size]
            view.nextFocusUpId = prev.id
            view.nextFocusDownId = next.id
        }
        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }
    }

    private fun configureKeypadEngine() {
        livComment.modeView.visibility = View.VISIBLE
        val keypadEngine =
            KeypadInputEngine(
                editText = etComment,
                modeIndicator = livComment.modeView,
                timeoutMs = timeoutMs,
                onSymbolRequested = {
                    SymbolsDialog(context) { sym ->
                        engine?.insertSymbol(sym)
                    }.show()
                },
            ).apply {
                setMode(InputMode.LOWER)
            }
        engine = keypadEngine
        registerKeypadInput(etComment, keypadEngine)
    }

    private fun toggleHideSender() {
        sendCopy = !sendCopy
        renderToggleStates()
    }

    private fun toggleRemoveCaption() {
        removeCaption = !removeCaption
        renderToggleStates()
    }

    private fun updateSoftkeys() {
        if (!::rowHideSender.isInitialized) return
        val focused = currentFocus ?: window?.decorView?.findFocus()
        val sendLabel = context.getString(R.string.softkey_send)
        val backLabel = context.getString(R.string.softkey_back)
        when (focused) {
            rowHideSender ->
                setupSoftkeys(
                    left = sendLabel,
                    center = context.getString(R.string.softkey_toggle),
                    right = backLabel,
                    onLeft = { submit() },
                    onCenter = { toggleHideSender() },
                    onRight = { dismiss() },
                )
            rowRemoveCaption ->
                setupSoftkeys(
                    left = sendLabel,
                    center = context.getString(R.string.softkey_toggle),
                    right = backLabel,
                    onLeft = { submit() },
                    onCenter = { toggleRemoveCaption() },
                    onRight = { dismiss() },
                )
            else ->
                setupSoftkeys(
                    left = sendLabel,
                    center = context.getString(R.string.softkey_edit),
                    right = backLabel,
                    onLeft = { submit() },
                    onCenter = {
                        engine?.commitCurrentChar()
                        etComment.requestFocus()
                    },
                    onRight = { dismiss() },
                )
        }
    }

    private fun submit() {
        if (submitted) return
        submitted = true
        commitAllKeypadEngines()
        val result =
            ForwardComposeResult(
                comment = normalizeComment(etComment.text?.toString().orEmpty()),
                sendCopy = if (config.showSenderToggle) sendCopy else false,
                removeCaption = if (config.showCaptionToggle) removeCaption else false,
            )
        dismiss()
        config.onSend(result)
    }

    override fun dismiss() {
        commitAllKeypadEngines()
        super.dismiss()
        if (!submitted) {
            config.onCancel?.invoke()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && ::etComment.isInitialized) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                val focused = currentFocus ?: window?.decorView?.findFocus()
                val targetId = focused?.nextFocusDownId ?: View.NO_ID
                if (targetId != View.NO_ID && targetId != focused?.id) {
                    findViewById<View>(targetId)?.requestFocus()
                    return true
                }
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                val focused = currentFocus ?: window?.decorView?.findFocus()
                val targetId = focused?.nextFocusUpId ?: View.NO_ID
                if (targetId != View.NO_ID && targetId != focused?.id) {
                    findViewById<View>(targetId)?.requestFocus()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private const val MIN_COMMENT_HEIGHT_DP = 68
        private const val COMMENT_VERTICAL_PADDING_DP = 8
        private const val COMMENT_MAX_LINES = 4
        private const val MAX_SUMMARY_CHAT_NAMES = 2

        fun normalizeComment(raw: String): String = raw.trim()

        fun formatHeader(targetChats: List<ChatModel>): String =
            when (targetChats.size) {
                0 -> "Forward"
                1 -> "Forward to ${targetChats.first().title}"
                else -> "Forward to ${targetChats.size} chats"
            }

        fun formatSummary(
            payloadSummary: String,
            targetChats: List<ChatModel>,
        ): String {
            if (targetChats.isEmpty()) return payloadSummary
            val names =
                targetChats.take(MAX_SUMMARY_CHAT_NAMES).joinToString(", ") { it.title } +
                    if (targetChats.size > MAX_SUMMARY_CHAT_NAMES) {
                        " +${targetChats.size - MAX_SUMMARY_CHAT_NAMES}"
                    } else {
                        ""
                    }
            return "$payloadSummary • $names"
        }
    }
}
