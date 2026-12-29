package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.InlineBotPolicy
import com.teleflip.app.model.InlineBotResult
import com.teleflip.app.model.InlineBotSwitchPm
import com.teleflip.app.model.InlineQueryOutcome
import com.teleflip.app.model.InlineQueryPage
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.model.ParsedInlineQuery
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.Locale

/** MainActivity seams for the compose-integrated inline bot drawer. */
interface InlineBotDrawerHost {
    fun activeChat(): ChatModel?

    fun activeReplyMessage(): MessageModel?

    fun activeEditMessage(): MessageModel?

    fun clearReplyOrEditMode()

    fun cancelDraftSync()

    fun updateComposeSoftkeys(chat: ChatModel)

    fun openChat(chat: ChatModel)

    fun focusAboveDrawer(): Boolean

    fun showToast(
        msg: String,
        isError: Boolean,
    )
}

/**
 * Controller for the collapsible inline bot result drawer above `layout_compose`.
 *
 * Handles `@bot query` prefix detection with >= 400 ms debounce and stale-request
 * cancellation, pagination via `nextOffset`, switch-PM bot setup buttons, D-pad
 * navigation, softkey bindings, and `TdApi.SendInlineQueryResultMessage` dispatch.
 */
class InlineBotDrawerController(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val softkeyManager: () -> SoftkeyManager,
    private val scope: () -> CoroutineScope,
    private val host: InlineBotDrawerHost,
    private val getBinding: () -> InlineBotDrawerBinding? = { null },
    private val setBinding: (InlineBotDrawerBinding?) -> Unit = {},
    private val openInlineWebApp: (Long, Long, String, String) -> Unit = { _, _, _, _ -> },
) {
    private val drawerContainer: View?
        get() = getBinding()?.drawerContainer
    private val tvHeader: TextView?
        get() = getBinding()?.tvHeader
    private val btnSwitchPm: Button?
        get() = getBinding()?.btnSwitchPm
    private val tvStatus: TextView?
        get() = getBinding()?.tvStatus
    private val rvResults: RecyclerView?
        get() = getBinding()?.rvResults
    private val etComposeInput: EditText?
        get() = getBinding()?.etComposeInput
    private val adapter: InlineBotResultAdapter?
        get() = getBinding()?.adapter
    private var debounceJob: Job?
        get() = getBinding()?.debounceJob
        set(value) {
            getBinding()?.debounceJob = value
        }

    private var requestGeneration: Long = 0L
    private var dismissedText: String? = null
    private var activeQuery: ParsedInlineQuery? = null
    private var activeBotUserId: Long = 0L
    private var activeNextOffset: String = ""
    private var activeSwitchPm: InlineBotSwitchPm? = null
    private val currentResults = mutableListOf<InlineBotResult>()
    private var isLoadingMore: Boolean = false

    fun bind(
        conversationView: View,
        composeInput: EditText?,
    ) {
        unbind()
        val drawerBinding = InlineBotDrawerBinding(conversationView, composeInput)
        setBinding(drawerBinding)

        val metrics = activity.resources.displayMetrics
        val maxListHeight = InlineBotPolicy.drawerMaxHeightPx(metrics.heightPixels, metrics.density)
        drawerBinding.rvResults?.layoutParams =
            drawerBinding.rvResults?.layoutParams?.apply {
                height = maxListHeight
            }
        drawerBinding.rvResults?.layoutManager = LinearLayoutManager(activity)
        drawerBinding.rvResults?.itemAnimator = null

        val resultAdapter =
            InlineBotResultAdapter(
                onResultFocused = { item -> bindResultSoftkeys(item) },
                onResultSelected = { item -> sendResult(item) },
                onLoadMoreFocused = { bindLoadMoreSoftkeys() },
                onLoadMoreSelected = { loadNextPage() },
            )
        drawerBinding.adapter = resultAdapter
        drawerBinding.rvResults?.adapter = resultAdapter

        drawerBinding.btnSwitchPm?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) bindSwitchPmSoftkeys()
        }
        drawerBinding.btnSwitchPm?.setOnClickListener { triggerSwitchPm() }
    }

    fun unbind() {
        getBinding()?.unbind()
        setBinding(null)
        requestGeneration++
        dismissedText = null
        clearState()
    }

    fun isVisible(): Boolean = drawerContainer?.visibility == View.VISIBLE

    fun isViewInsideDrawer(view: View?): Boolean {
        if (view == null || !isVisible()) return false
        return view.id == R.id.btn_inline_switch_pm || rvResults?.findContainingViewHolder(view) != null
    }

    /** Called by compose TextWatcher whenever `etComposeInput` text changes. */
    fun onComposeTextChanged(rawText: String) {
        if (host.activeEditMessage() != null) {
            hideDrawer(keepDismissed = false)
            return
        }
        if (dismissedText != null && dismissedText == rawText) {
            return
        }
        dismissedText = null
        val parsed = InlineBotPolicy.parseComposePrefix(rawText)
        if (parsed == null) {
            hideDrawer(keepDismissed = false)
            return
        }
        scheduleQuery(parsed, debounceMs = InlineBotPolicy.DEBOUNCE_MS)
    }

    /** Prefill `@bot query` (from SwitchInline) and query TDLib immediately. */
    fun prefillAndQuery(prefillText: String) {
        dismissedText = null
        val input = etComposeInput ?: return
        input.setText(prefillText)
        input.setSelection(prefillText.length)
        input.requestFocus()
        val parsed = InlineBotPolicy.parseComposePrefix(prefillText) ?: return
        scheduleQuery(parsed, debounceMs = 0L)
    }

    /** Close the drawer without erasing the user's compose text. */
    fun dismiss(preserveText: Boolean = true) {
        if (preserveText) {
            dismissedText = etComposeInput?.text?.toString()
        } else {
            dismissedText = null
        }
        hideDrawer(keepDismissed = preserveText)
        etComposeInput?.requestFocus()
        host.activeChat()?.let { host.updateComposeSoftkeys(it) }
    }

    /** Move D-pad focus into the drawer from `etComposeInput` / `btnSendMessage`. */
    fun focusFromCompose(): Boolean {
        if (!isVisible()) return false
        val itemCount = adapter?.itemCount ?: 0
        val focused =
            when {
                itemCount > 0 -> focusResultAt(0)
                btnSwitchPm?.visibility == View.VISIBLE -> btnSwitchPm?.requestFocus() == true
                else -> false
            }
        return focused
    }

    /** Move D-pad focus into the drawer from above (messages / reply bar). */
    fun focusFromAbove(): Boolean {
        if (!isVisible()) return false
        val itemCount = adapter?.itemCount ?: 0
        val focused =
            when {
                btnSwitchPm?.visibility == View.VISIBLE -> btnSwitchPm?.requestFocus() == true
                itemCount > 0 -> focusResultAt(0)
                else -> false
            }
        return focused
    }

    /** Handle D-pad Up/Down when focus is inside the inline bot drawer. */
    fun handleDpadKey(
        keyCode: Int,
        focused: View?,
    ): Boolean {
        if (!isVisible() || focused == null) return false
        if (focused.id == R.id.btn_inline_switch_pm) {
            return handleSwitchPmDpad(keyCode)
        }
        val vh = rvResults?.findContainingViewHolder(focused) ?: return false
        return handleResultRowDpad(keyCode, vh.bindingAdapterPosition)
    }

    private fun handleSwitchPmDpad(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> host.focusAboveDrawer()
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                val count = adapter?.itemCount ?: 0
                if (count > 0) focusResultAt(0) else etComposeInput?.requestFocus() == true
            }
            else -> false
        }

    private fun handleResultRowDpad(
        keyCode: Int,
        position: Int,
    ): Boolean {
        val count = adapter?.itemCount ?: 0
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (position > 0) {
                    focusResultAt(position - 1)
                } else if (btnSwitchPm?.visibility == View.VISIBLE) {
                    btnSwitchPm?.requestFocus() == true
                } else {
                    host.focusAboveDrawer()
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (position + 1 < count) {
                    focusResultAt(position + 1)
                } else {
                    etComposeInput?.requestFocus() == true
                }
            }
            else -> false
        }
    }

    private fun focusResultAt(
        position: Int,
        defer: Boolean = false,
    ): Boolean {
        val rv = rvResults ?: return false
        val count = adapter?.itemCount ?: 0
        if (position !in 0 until count) return false
        rv.scrollToPosition(position)
        val vh = if (defer || rv.hasPendingAdapterUpdates()) null else rv.findViewHolderForAdapterPosition(position)
        if (vh != null) {
            vh.itemView.requestFocus()
        } else {
            rv.post {
                val target = rv.findViewHolderForAdapterPosition(position)
                if (target != null) {
                    target.itemView.requestFocus()
                } else {
                    rv.scrollToPosition(position)
                    rv.post { rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() }
                }
            }
        }
        return true
    }

    private fun scheduleQuery(
        parsed: ParsedInlineQuery,
        debounceMs: Long,
    ) {
        debounceJob?.cancel()
        val generation = ++requestGeneration
        activeQuery = parsed
        debounceJob =
            scope().launch {
                if (debounceMs > 0L) {
                    delay(debounceMs)
                }
                if (generation != requestGeneration) return@launch
                executePageQuery(parsed, offset = "", append = false, generation = generation)
            }
    }

    private fun isFocusInsideDrawer(): Boolean {
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        return isViewInsideDrawer(focused)
    }

    private fun executePageQuery(
        parsed: ParsedInlineQuery,
        offset: String,
        append: Boolean,
        generation: Long,
    ) {
        val chat = host.activeChat() ?: return
        if (!append) {
            showLoading(parsed.username)
        } else {
            val hadDrawerFocus = isFocusInsideDrawer()
            isLoadingMore = true
            adapter?.submitResults(currentResults, hasMorePages = activeNextOffset.isNotBlank(), isLoadingMore = true)
            if (hadDrawerFocus) {
                if (!isFocusInsideDrawer() && adapter?.isLoadMoreRow(currentResults.size) == true) {
                    focusResultAt(currentResults.size)
                }
                bindLoadMoreSoftkeys()
            }
        }
        telegramManager.inlineBots.queryInlineBot(
            username = parsed.username,
            chatId = chat.id,
            query = parsed.query,
            offset = offset,
            verifyInlineFlag = true,
        ) { outcome ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || generation != requestGeneration) return@runOnUiThread
                isLoadingMore = false
                handleOutcome(parsed, outcome, append)
            }
        }
    }

    private fun handleOutcome(
        parsed: ParsedInlineQuery,
        outcome: InlineQueryOutcome,
        append: Boolean,
    ) {
        when (outcome) {
            InlineQueryOutcome.NotInlineBot -> {
                if (!append) hideDrawer(keepDismissed = false)
            }
            is InlineQueryOutcome.Error -> showError(parsed.username, outcome.message)
            is InlineQueryOutcome.Success -> renderPage(outcome.page, append)
        }
    }

    private fun showLoading(username: String) {
        drawerContainer?.visibility = View.VISIBLE
        tvHeader?.let { it.text = it.context.getString(R.string.ui_inlinebotdrawercontroller_loading, username) }
        btnSwitchPm?.visibility = View.GONE
        tvStatus?.let { it.text = it.context.getString(R.string.ui_inlinebotdrawercontroller_searching, username) }
        tvStatus?.visibility = View.VISIBLE
        rvResults?.visibility = View.GONE
        host.activeChat()?.let { host.updateComposeSoftkeys(it) }
    }

    private fun showError(
        username: String,
        message: String,
    ) {
        val hadDrawerFocus = isFocusInsideDrawer()
        drawerContainer?.visibility = View.VISIBLE
        tvHeader?.let { it.text = it.context.getString(R.string.ui_inlinebotdrawercontroller_error, username) }
        btnSwitchPm?.visibility = View.GONE
        tvStatus?.text = message
        tvStatus?.visibility = View.VISIBLE
        rvResults?.visibility = View.GONE
        currentResults.clear()
        activeNextOffset = ""
        adapter?.submitResults(emptyList(), hasMorePages = false)
        if (hadDrawerFocus) {
            etComposeInput?.requestFocus()
        }
        host.activeChat()?.let { host.updateComposeSoftkeys(it) }
    }

    private fun renderPage(
        page: InlineQueryPage,
        append: Boolean,
    ) {
        val hadDrawerFocus = isFocusInsideDrawer()
        val previousCount = currentResults.size
        activeBotUserId = page.botUserId
        activeNextOffset = page.nextOffset
        activeSwitchPm = page.switchPm
        if (!append) {
            currentResults.clear()
        }
        currentResults.addAll(page.items)

        drawerContainer?.visibility = View.VISIBLE
        val countLabel =
            if (currentResults.isEmpty()) {
                "No results"
            } else {
                val suffix = if (activeNextOffset.isNotBlank()) "+" else ""
                "${currentResults.size}$suffix results"
            }
        tvHeader?.let { it.text = it.context.getString(R.string.ui_inlinebotdrawercontroller_text, page.botUsername, countLabel) }

        val pm = page.switchPm
        if (pm != null) {
            val label =
                if (pm.webAppUrl.isNotBlank()) MiniAppPolicy.buttonLabel(pm.text) else "⚙ ${pm.text}"
            btnSwitchPm?.text = label
            btnSwitchPm?.contentDescription = label
            btnSwitchPm?.visibility = View.VISIBLE
        } else {
            btnSwitchPm?.contentDescription = null
            btnSwitchPm?.visibility = View.GONE
        }

        if (currentResults.isEmpty()) {
            tvStatus?.text =
                if (pm != null && pm.webAppUrl.isNotBlank()) {
                    "No results yet. Select \"${pm.text}\" to open its Mini App."
                } else if (pm != null) {
                    "No results yet. Select \"${pm.text}\" to configure @${page.botUsername}."
                } else {
                    "No inline results returned by @${page.botUsername}."
                }
            tvStatus?.visibility = View.VISIBLE
            rvResults?.visibility = View.GONE
            adapter?.submitResults(emptyList(), hasMorePages = false)
        } else {
            tvStatus?.visibility = View.GONE
            rvResults?.visibility = View.VISIBLE
            adapter?.submitResults(currentResults, hasMorePages = activeNextOffset.isNotBlank())
        }
        syncFocusAndSoftkeysAfterPage(page, append, hadDrawerFocus, previousCount)
    }

    private fun syncFocusAndSoftkeysAfterPage(
        page: InlineQueryPage,
        append: Boolean,
        hadDrawerFocus: Boolean,
        previousCount: Int,
    ) {
        if (append && hadDrawerFocus && currentResults.isNotEmpty()) {
            val targetPos = if (page.items.isNotEmpty()) previousCount else currentResults.lastIndex
            focusResultAt(targetPos, defer = true)
            bindResultSoftkeys(currentResults[targetPos])
            return
        }
        if (!hadDrawerFocus && !isFocusInsideDrawer()) {
            host.activeChat()?.let { host.updateComposeSoftkeys(it) }
        } else if (currentResults.isEmpty()) {
            if (page.switchPm != null) {
                btnSwitchPm?.requestFocus()
                bindSwitchPmSoftkeys()
            } else {
                etComposeInput?.requestFocus()
                host.activeChat()?.let { host.updateComposeSoftkeys(it) }
            }
        }
    }

    private fun loadNextPage() {
        val parsed = activeQuery ?: return
        if (isLoadingMore || activeNextOffset.isBlank()) return
        executePageQuery(parsed, offset = activeNextOffset, append = true, generation = requestGeneration)
    }

    private fun triggerSwitchPm() {
        val pm = activeSwitchPm ?: return
        val botId = activeBotUserId
        if (botId == 0L) return
        if (pm.webAppUrl.isNotBlank()) {
            val chatId = host.activeChat()?.id ?: return
            openInlineWebApp(chatId, botId, pm.text, pm.webAppUrl)
            return
        }
        telegramManager.inlineBots.openSwitchPmChat(botId, pm.parameter) { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { chat ->
                        dismiss(preserveText = false)
                        host.openChat(telegramManager.featureChat(chat))
                    },
                    onFailure = { err ->
                        host.showToast(err.message ?: "Could not open bot chat", true)
                    },
                )
            }
        }
    }

    private fun sendResult(
        item: InlineBotResult,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        val chat = host.activeChat() ?: return
        val remainingSlowMode = telegramManager.getSlowModeRemainingSeconds(chat.id)
        if (remainingSlowMode > 0) {
            val formatted = String.format(Locale.US, "%02d:%02d", remainingSlowMode / 60, remainingSlowMode % 60)
            host.showToast("Slow mode is active. Wait $formatted to send next message.", true)
            return
        }
        val replyToId = host.activeReplyMessage()?.id ?: 0L
        host.cancelDraftSync()
        telegramManager.sendInlineQueryResult(
            chatId = chat.id,
            queryId = item.queryId,
            resultId = item.id,
            disableNotification = disableNotification,
            schedulingState = schedulingState,
            replyToMessageId = replyToId,
        ) { result ->
            result.fold(
                onSuccess = {
                    etComposeInput?.setText("")
                    telegramManager.saveChatDraft(chat.id, "")
                    if (host.activeReplyMessage() != null) {
                        host.clearReplyOrEditMode()
                    }
                    hideDrawer(keepDismissed = false)
                    etComposeInput?.requestFocus()
                    host.updateComposeSoftkeys(chat)
                    val notice =
                        when {
                            disableNotification && schedulingState != null -> "Inline result scheduled silently"
                            disableNotification -> "Sent silently"
                            schedulingState != null -> "Inline result scheduled"
                            else -> null
                        }
                    if (notice != null) host.showToast(notice, false)
                },
                onFailure = { err ->
                    host.showToast(err.message ?: "Failed to send inline result", true)
                },
            )
        }
    }

    private fun showSendOptionsMenu(item: InlineBotResult) {
        OptionsMenuDialog(
            context = activity,
            title = "Send: ${item.title.take(24)}",
            options =
                listOf(
                    MenuOption(1, UiText.resource(R.string.menu_inline_bot_drawer_controller_send_now)) { sendResult(item) },
                    MenuOption(2, UiText.resource(R.string.menu_inline_bot_drawer_controller_send_silently)) { sendResult(item, disableNotification = true) },
                    MenuOption(3, UiText.resource(R.string.menu_inline_bot_drawer_controller_schedule_send)) {
                        promptScheduleInlineResult(
                            item,
                            silent = false,
                        )
                    },
                    MenuOption(4, UiText.resource(R.string.menu_inline_bot_drawer_controller_schedule_silently)) {
                        promptScheduleInlineResult(
                            item,
                            silent = true,
                        )
                    },
                ),
        ).show()
    }

    private fun promptScheduleInlineResult(
        item: InlineBotResult,
        silent: Boolean,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Schedule (minutes from now)",
            initial = "5",
            timeoutMs = telegramManager.keypadTimeoutMs,
            submitLabel = "Schedule",
            numeric = true,
        ) { raw ->
            val minutes = raw.trim().toLongOrNull()
            if (minutes == null || minutes <= 0L) {
                host.showToast("Enter a positive number of minutes", true)
            } else {
                val sendAt = ((System.currentTimeMillis() / 1000L) + (minutes * 60L)).toInt()
                sendResult(
                    item = item,
                    disableNotification = silent,
                    schedulingState = TdApi.MessageSchedulingStateSendAtDate().apply { sendDate = sendAt },
                )
            }
        }.show()
    }

    private fun bindResultSoftkeys(item: InlineBotResult) {
        softkeyManager().update(
            left = "Options",
            center = "Send",
            right = "Close",
            onLeft = { showSendOptionsMenu(item) },
            onCenter = { sendResult(item) },
            onRight = { dismiss(preserveText = true) },
        )
    }

    private fun bindLoadMoreSoftkeys() {
        softkeyManager().update(
            left = "",
            center = "Load",
            right = "Close",
            onCenter = { loadNextPage() },
            onRight = { dismiss(preserveText = true) },
        )
    }

    private fun bindSwitchPmSoftkeys() {
        softkeyManager().update(
            left = "",
            center = "Open",
            right = "Close",
            onCenter = { triggerSwitchPm() },
            onRight = { dismiss(preserveText = true) },
        )
    }

    private fun hideDrawer(keepDismissed: Boolean) {
        debounceJob?.cancel()
        debounceJob = null
        requestGeneration++
        if (!keepDismissed) {
            dismissedText = null
        }
        clearState()
        drawerContainer?.visibility = View.GONE
        btnSwitchPm?.visibility = View.GONE
        tvStatus?.visibility = View.GONE
        rvResults?.visibility = View.GONE
        adapter?.submitResults(emptyList(), hasMorePages = false)
    }

    private fun clearState() {
        activeQuery = null
        activeBotUserId = 0L
        activeNextOffset = ""
        activeSwitchPm = null
        isLoadingMore = false
        currentResults.clear()
    }
}
