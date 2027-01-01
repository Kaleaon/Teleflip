// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.widget.doOnTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatModel
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Searchable, uncapped, multi-select chat picker dialog with pinned Saved Messages
 * and inline category filter tabs for forwarding and Android share flows.
 */
class ChatPickerDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val config: ChatPickerConfig,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
) : BaseDialog(context) {
    private lateinit var tvTitle: TextView
    private lateinit var tvSelectedCount: TextView
    private lateinit var tvSubtitle: TextView
    internal lateinit var etSearchInput: EditText
    private lateinit var tvInputMode: TextView
    internal lateinit var rvChats: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var progressSearch: ProgressBar
    private lateinit var tabViews: Map<ForwardTargetCategory, TextView>
    private lateinit var adapter: ChatPickerAdapter
    private lateinit var keyRouter: ChatPickerKeyRouter

    internal var keypadEngine: KeypadInputEngine? = null
    internal var currentCategory: ForwardTargetCategory = ForwardTargetCategory.ALL
        private set

    private var currentQuery: String = ""
    private var remoteMatches: List<ChatModel> = emptyList()
    private val selectedChatsById = LinkedHashMap<Long, ChatModel>()
    private var confirmed = false
    private var cancelDispatched = false

    private var searchSequence: Long = 0L
    private var searchJob: Job? = null
    private var dialogScope: CoroutineScope = newDialogScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_chat_picker)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        bindViews()
        setupKeypadAndSearch()
        setupTabsAndList()
        keyRouter = ChatPickerKeyRouter(this)

        setOnCancelListener { dispatchCancelIfNeeded() }
        updateTabSelectionVisuals()
        refreshVisibleChats()
        refreshSelectionChrome()
        etSearchInput.requestFocus()
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tv_picker_title)
        tvSelectedCount = findViewById(R.id.tv_picker_selected_count)
        tvSubtitle = findViewById(R.id.tv_picker_subtitle)
        val livSearch = findViewById<LabeledInputView>(R.id.liv_picker_search)
        etSearchInput = livSearch.editText
        tvInputMode = livSearch.modeView
        rvChats = findViewById(R.id.rv_picker_chats)
        tvEmpty = findViewById(R.id.tv_picker_empty)
        progressSearch = findViewById(R.id.progress_picker_search)

        tvTitle.text = config.title
        val sub = config.subtitle?.trim().orEmpty()
        if (sub.isNotEmpty()) {
            tvSubtitle.text = sub
            tvSubtitle.visibility = View.VISIBLE
        } else {
            tvSubtitle.visibility = View.GONE
        }

        tabViews =
            linkedMapOf(
                ForwardTargetCategory.ALL to findViewById(R.id.tab_picker_all),
                ForwardTargetCategory.PERSONAL to findViewById(R.id.tab_picker_personal),
                ForwardTargetCategory.GROUPS to findViewById(R.id.tab_picker_groups),
                ForwardTargetCategory.CHANNELS to findViewById(R.id.tab_picker_channels),
                ForwardTargetCategory.BOTS to findViewById(R.id.tab_picker_bots),
            )
    }

    private fun setupKeypadAndSearch() {
        val engine =
            KeypadInputEngine(
                editText = etSearchInput,
                modeIndicator = tvInputMode,
                timeoutMs = timeoutMs,
                onSymbolRequested = {
                    SymbolsDialog(context) { sym -> keypadEngine?.insertSymbol(sym) }.show()
                },
            )
        keypadEngine = engine
        registerKeypadInput(etSearchInput, engine)

        etSearchInput.doOnTextChanged { text, _, _, _ ->
            val updated = text?.toString().orEmpty()
            if (updated != currentQuery) {
                currentQuery = updated
                onQueryChanged(updated)
            }
        }
    }

    private fun setupTabsAndList() {
        tabViews.forEach { (category, view) ->
            view.text = category.tabLabel
            view.setOnClickListener { selectCategory(category) }
        }
        rvChats.layoutManager = LinearLayoutManager(context)
        rvChats.itemAnimator = null
        adapter =
            ChatPickerAdapter(
                isSavedMessages = { chat -> isSavedMessages(chat) },
                isSelected = { id -> selectedChatsById.containsKey(id) },
                onToggleChat = { chat -> toggleChatSelection(chat) },
            )
        rvChats.adapter = adapter
    }

    private fun onQueryChanged(query: String) {
        searchJob?.cancel()
        searchSequence += 1L
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            remoteMatches = emptyList()
            progressSearch.visibility = View.GONE
            refreshVisibleChats()
            refreshSelectionChrome()
            return
        }
        refreshVisibleChats()
        refreshSelectionChrome()
        val requestId = searchSequence
        progressSearch.visibility = View.VISIBLE
        searchJob =
            dialogScope.launch {
                delay(DEBOUNCE_DELAY_MS)
                performRemoteChatSearch(trimmed, requestId)
            }
    }

    private fun performRemoteChatSearch(
        trimmed: String,
        requestId: Long,
    ) {
        telegramManager.searchChats(trimmed) { outcome ->
            if (requestId == searchSequence && trimmed == currentQuery.trim()) {
                progressSearch.visibility = View.GONE
                remoteMatches = outcome.items
                refreshVisibleChats()
            }
        }
    }

    internal fun selectCategory(category: ForwardTargetCategory) {
        if (currentCategory == category) return
        currentCategory = category
        updateTabSelectionVisuals()
        refreshVisibleChats()
    }

    internal fun cycleCategoryTab(delta: Int) {
        val categories = ForwardTargetCategory.MENU_ORDER
        val nextIndex = (categories.indexOf(currentCategory) + delta + categories.size) % categories.size
        selectCategory(categories[nextIndex])
    }

    internal fun focusActiveTab() {
        tabViews[currentCategory]?.requestFocus()
    }

    internal fun isTabView(view: View?): Boolean = view != null && tabViews.values.contains(view)

    internal fun focusedView(): View? = currentFocus ?: window?.decorView?.findFocus()

    private fun updateTabSelectionVisuals() {
        tabViews.forEach { (category, view) ->
            view.isSelected = category == currentCategory
        }
    }

    private fun refreshVisibleChats() {
        val spec =
            ChatPickerFilterSpec(
                query = currentQuery,
                category = currentCategory,
                excludeChatId = config.excludeChatId,
                excludeSecretChats = config.excludeSecretChats,
                isSavedMessagesChatId = { id -> telegramManager.isSavedMessagesChat(id) },
            )
        val filtered = ChatPickerPolicy.filterAndOrderChats(config.chats, remoteMatches, spec)
        adapter.submitList(filtered)
        tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        rvChats.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE
    }

    internal fun toggleChatSelection(chat: ChatModel) {
        if (selectedChatsById.containsKey(chat.id)) {
            selectedChatsById.remove(chat.id)
        } else {
            selectedChatsById[chat.id] = chat
        }
        val visibleIndex = adapter.currentItems().indexOfFirst { it.id == chat.id }
        if (visibleIndex >= 0) {
            adapter.notifyItemChanged(visibleIndex)
        }
        refreshSelectionChrome()
    }

    private fun refreshSelectionChrome() {
        val count = selectedChatsById.size
        tvSelectedCount.text = ChatPickerPolicy.formatSelectionCount(count)
        val rightLabel = if (currentQuery.isNotEmpty()) "Clear" else "Back"
        setupSoftkeys(
            left = ChatPickerPolicy.formatConfirmLabel(config.confirmLabel, count),
            center = "Toggle",
            right = rightLabel,
            onLeft = { handleConfirmPress() },
            onCenter = { handleCenterPress() },
            onRight = { handleBackOrClear() },
        )
    }

    internal fun handleCenterPress(): Boolean {
        val focused = focusedView()
        val matchingTab = tabViews.entries.firstOrNull { it.value == focused }?.key
        return when {
            focused == etSearchInput -> {
                keypadEngine?.commitCurrentChar()
                if (adapter.itemCount > 0) {
                    keyRouter.focusRowAt(0)
                } else {
                    focusActiveTab()
                }
                true
            }
            matchingTab != null -> {
                selectCategory(matchingTab)
                true
            }
            else -> {
                val vh = focused?.let { rvChats.findContainingViewHolder(it) }
                val pos = vh?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
                val chat = adapter.itemAt(pos)
                if (chat != null) {
                    toggleChatSelection(chat)
                    true
                } else {
                    false
                }
            }
        }
    }

    internal fun handleConfirmPress() {
        keypadEngine?.commitCurrentChar()
        if (selectedChatsById.isEmpty()) {
            showDialogError("Select at least one chat")
            return
        }
        confirmed = true
        val chosen = selectedChatsById.values.toList()
        dismiss()
        config.onChatsChosen(chosen)
    }

    internal fun handleBackOrClear() {
        keypadEngine?.commitCurrentChar()
        if (currentQuery.isNotEmpty()) {
            currentQuery = ""
            etSearchInput.setText("")
            onQueryChanged("")
            etSearchInput.requestFocus()
            return
        }
        dismiss()
        dispatchCancelIfNeeded()
    }

    private fun dispatchCancelIfNeeded() {
        if (!confirmed && !cancelDispatched) {
            cancelDispatched = true
            config.onCancel?.invoke()
        }
    }

    private fun isSavedMessages(chat: ChatModel): Boolean = ChatPickerPolicy.isSavedMessages(chat) { id -> telegramManager.isSavedMessagesChat(id) }

    override fun resolveKeypadEngine(event: KeyEvent): KeypadInputEngine? =
        if (::keyRouter.isInitialized) {
            keyRouter.resolveKeypadEngine(event, isKeypadInputKey(event.keyCode))
        } else {
            super.resolveKeypadEngine(event)
        }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean =
        if (::keyRouter.isInitialized) {
            keyRouter.handleKeyDown(keyCode, event) { super.onKeyDown(keyCode, event) }
        } else {
            super.onKeyDown(keyCode, event)
        }

    override fun handleBackPress() {
        handleBackOrClear()
    }

    override fun onStop() {
        searchJob?.cancel()
        dialogScope.cancel()
        dialogScope = newDialogScope()
        super.onStop()
    }

    internal fun visibleChatsForTesting(): List<ChatModel> = adapter.currentItems()

    internal fun selectedChatsForTesting(): List<ChatModel> = selectedChatsById.values.toList()

    private fun newDialogScope(): CoroutineScope =
        CoroutineScope(
            Dispatchers.Main + SupervisorJob() +
                CoroutineFailureHandler.handler("ChatPickerDialog"),
        )

    companion object {
        internal const val DEBOUNCE_DELAY_MS = 300L
    }
}
