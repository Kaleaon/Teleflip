package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.widget.doOnTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SearchDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val onChatSelected: (ChatModel) -> Unit,
    private val onMessageSelected: (chatId: Long, messageId: Long) -> Unit,
    private val scopedChat: ChatModel? = null,
    initialAttachmentFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
    private val onJumpToDate: ((epochSec: Int) -> Unit)? = null,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val initialQuery: String = "",
) : BaseDialog(context) {
    enum class SearchTab {
        CHATS,
        CONTACTS,
        MESSAGES,
    }

    internal var currentTab: SearchTab = SearchTab.CHATS
    internal var currentAttachmentFilter: SearchFilterPolicy.AttachmentFilter = initialAttachmentFilter
    internal var currentDateBounds: SearchFilterPolicy.DateBounds = SearchFilterPolicy.DateBounds()
    internal var currentSenderUserId: Long? = null
    internal var currentSenderName: String? = null

    internal val isChatScoped: Boolean
        get() = scopedChat != null

    private lateinit var tvSearchTitle: TextView
    internal lateinit var etSearchInput: EditText
    private lateinit var tvInputMode: TextView
    private lateinit var layoutTabs: View
    private lateinit var tabChats: TextView
    private lateinit var tabContacts: TextView
    private lateinit var tabMessages: TextView
    private lateinit var layoutFilters: View
    private lateinit var btnFilterType: TextView
    private lateinit var btnFilterDate: TextView
    private lateinit var btnFilterSender: TextView
    internal lateinit var rvResults: RecyclerView
    private lateinit var layoutEmpty: View
    private lateinit var tvEmptyTitle: TextView
    private lateinit var progressBar: ProgressBar
    internal lateinit var recentsHelper: SearchRecentsViewHelper

    internal var keypadEngine: KeypadInputEngine? = null
    private lateinit var keyRouter: SearchDialogKeyRouter

    private var chatAdapter: ChatListAdapter? = null
    private var messageSearchAdapter: MessageSearchResultAdapter? = null

    private var currentQuery: String = ""
    private var messageNextOffset: String = ""
    private var chatNextFromMessageId: Long = 0L
    private var isMessageLoading: Boolean = false
    private val maxResultsLimit = 50

    private var searchJob: Job? = null
    private var dialogScope: CoroutineScope =
        CoroutineScope(
            Dispatchers.Main + SupervisorJob() +
                CoroutineFailureHandler.handler("SearchDialog"),
        )
    private var searchSequence: Long = 0L

    companion object {
        private const val DEBOUNCE_DELAY_MS = 300L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_search)

        window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )

        bindViewsAndHeader()
        setupSoftkeys(
            left = "Clear",
            center = "Select",
            right = "Back",
            onLeft = { handleClearPress() },
            onCenter = { handleCenterPress() },
            onRight = {
                keypadEngine?.commitCurrentChar()
                dismiss()
            },
        )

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

        setupAdapters()
        tabChats.setOnClickListener { selectTab(SearchTab.CHATS) }
        tabContacts.setOnClickListener { selectTab(SearchTab.CONTACTS) }
        tabMessages.setOnClickListener { selectTab(SearchTab.MESSAGES) }
        bindSearchFilterButtons(this, btnFilterType, btnFilterDate, btnFilterSender, scopedChat, telegramManager, onJumpToDate)
        updateFilterChips()
        etSearchInput.doOnTextChanged { s, _, _, _ ->
            val text = s?.toString() ?: ""
            if (text != currentQuery) {
                currentQuery = text
                onQueryChanged(text)
            }
        }
        attachMessagePagination(rvResults, { currentTab == SearchDialog.SearchTab.MESSAGES }, ::canLoadMoreMessages, ::loadMoreMessageResults)
        keyRouter = SearchDialogKeyRouter(this)

        val openMessagesTab = isChatScoped || initialQuery.isNotBlank() || currentAttachmentFilter != SearchFilterPolicy.AttachmentFilter.ALL
        selectTab(if (openMessagesTab) SearchTab.MESSAGES else SearchTab.CHATS)
        if (initialQuery.isNotBlank()) {
            currentQuery = initialQuery
            etSearchInput.setText(initialQuery)
            etSearchInput.setSelection(initialQuery.length)
            triggerImmediateSearch()
        }
        etSearchInput.requestFocus()
    }

    private fun bindViewsAndHeader() {
        tvSearchTitle = findViewById(R.id.tv_search_title)
        val livSearchInput = findViewById<LabeledInputView>(R.id.liv_search_input)
        etSearchInput = livSearchInput.editText
        tvInputMode = livSearchInput.modeView
        layoutTabs = findViewById(R.id.layout_search_tabs)
        tabChats = findViewById(R.id.tab_search_chats)
        tabContacts = findViewById(R.id.tab_search_contacts)
        tabMessages = findViewById(R.id.tab_search_messages)
        layoutFilters = findViewById(R.id.layout_search_filters)
        btnFilterType = findViewById(R.id.btn_search_filter_type)
        btnFilterDate = findViewById(R.id.btn_search_filter_date)
        btnFilterSender = findViewById(R.id.btn_search_filter_sender)
        rvResults = findViewById(R.id.rv_search_results)
        layoutEmpty = findViewById(R.id.layout_search_empty)
        tvEmptyTitle = findViewById(R.id.tv_search_empty_title)
        progressBar = findViewById(R.id.progress_search)
        recentsHelper =
            SearchRecentsViewHelper.attach(this) { query ->
                keypadEngine?.commitCurrentChar()
                etSearchInput.setText(query)
                etSearchInput.setSelection(query.length)
                currentQuery = query
                triggerImmediateSearch()
            }
        val chat = scopedChat
        if (chat != null) {
            tvSearchTitle.text = "🔍 Search in ${chat.title}"
            layoutTabs.visibility = View.GONE
            layoutFilters.visibility = View.VISIBLE
            btnFilterSender.visibility = if (chat.chatType != ChatType.DIRECT) View.VISIBLE else View.GONE
        } else {
            layoutTabs.visibility = View.VISIBLE
            btnFilterSender.visibility = View.GONE
        }
    }

    private fun setupAdapters() {
        rvResults.layoutManager = LinearLayoutManager(context)
        rvResults.itemAnimator = null

        chatAdapter =
            ChatListAdapter(
                onChatSelected = { chat -> openSelectedChat(chat) },
                onChatAction = { actionId, chat ->
                    if (actionId == R.id.action_chat_open) {
                        openSelectedChat(chat)
                        true
                    } else {
                        false
                    }
                },
            )

        messageSearchAdapter =
            MessageSearchResultAdapter(
                onItemClick = { result ->
                    recentsHelper.recordQuery(currentQuery)
                    dismiss()
                    onMessageSelected(result.chatId, result.messageId)
                },
                onSearchResultAccessibilityAction = { actionId, result ->
                    if (actionId == R.id.action_search_jump) {
                        recentsHelper.recordQuery(currentQuery)
                        dismiss()
                        onMessageSelected(result.chatId, result.messageId)
                        true
                    } else {
                        false
                    }
                },
                isChatScoped = isChatScoped,
            )
    }

    internal fun setAttachmentFilter(filter: SearchFilterPolicy.AttachmentFilter) {
        currentAttachmentFilter = filter
        applyFilterChange()
    }

    internal fun setDateBounds(bounds: SearchFilterPolicy.DateBounds) {
        currentDateBounds = bounds
        applyFilterChange()
    }

    internal fun setSenderFilter(
        userId: Long?,
        displayName: String?,
    ) {
        currentSenderUserId = userId
        currentSenderName = displayName
        applyFilterChange()
    }

    @Suppress("DEPRECATION")
    private fun applyFilterChange() {
        updateFilterChips()
        val text = SearchFilterPolicy.buildFilterAnnouncement(currentAttachmentFilter, currentDateBounds, currentSenderName)
        layoutFilters.announceForAccessibility(text)
        triggerImmediateSearch()
    }

    private fun updateFilterChips() {
        btnFilterType.text = "Type: ${currentAttachmentFilter.chipLabel}"
        btnFilterType.isSelected = currentAttachmentFilter != SearchFilterPolicy.AttachmentFilter.ALL
        btnFilterType.contentDescription = "Attachment filter: ${currentAttachmentFilter.spokenLabel}"

        btnFilterDate.text = "Date: ${currentDateBounds.chipLabel}"
        btnFilterDate.isSelected = currentDateBounds.isActive
        btnFilterDate.contentDescription = "Date filter: ${currentDateBounds.spokenLabel}"

        val senderLabel = currentSenderName?.takeIf { it.isNotBlank() } ?: "Any"
        btnFilterSender.text = "Sender: $senderLabel"
        btnFilterSender.isSelected = currentSenderUserId != null
        btnFilterSender.contentDescription = "Sender filter: $senderLabel"
    }

    @Suppress("DEPRECATION")
    internal fun handleClearPress() {
        keypadEngine?.commitCurrentChar()
        val hasFilters =
            currentAttachmentFilter != SearchFilterPolicy.AttachmentFilter.ALL ||
                currentDateBounds.isActive ||
                currentSenderUserId != null
        if (etSearchInput.text?.isNotEmpty() == true) {
            etSearchInput.setText("")
        } else if (hasFilters) {
            currentAttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL
            currentDateBounds = SearchFilterPolicy.DateBounds()
            currentSenderUserId = null
            currentSenderName = null
            updateFilterChips()
            layoutFilters.announceForAccessibility("Filters cleared")
            triggerImmediateSearch()
        }
        etSearchInput.requestFocus()
    }

    internal fun visibleFilterViews(): List<View> {
        if (layoutFilters.visibility != View.VISIBLE) return emptyList()
        return listOf(btnFilterType, btnFilterDate, btnFilterSender).filter { it.visibility == View.VISIBLE }
    }

    internal fun isTabView(view: View?): Boolean = view == tabChats || view == tabContacts || view == tabMessages

    internal fun isFilterView(view: View?): Boolean = view == btnFilterType || view == btnFilterDate || view == btnFilterSender

    fun selectTab(tab: SearchTab) {
        val prevFocused = currentFocus
        val effectiveTab = if (isChatScoped) SearchTab.MESSAGES else tab
        currentTab = effectiveTab
        tabChats.isSelected = (effectiveTab == SearchTab.CHATS)
        tabContacts.isSelected = (effectiveTab == SearchTab.CONTACTS)
        tabMessages.isSelected = (effectiveTab == SearchTab.MESSAGES)

        layoutFilters.visibility = if (effectiveTab == SearchTab.MESSAGES) View.VISIBLE else View.GONE

        when (effectiveTab) {
            SearchTab.CHATS, SearchTab.CONTACTS -> {
                rvResults.adapter = chatAdapter
            }
            SearchTab.MESSAGES -> {
                rvResults.adapter = messageSearchAdapter
            }
        }

        if (prevFocused == etSearchInput) {
            etSearchInput.requestFocus()
        } else if (isTabView(prevFocused)) {
            focusActiveTab()
        }

        triggerImmediateSearch()
    }

    internal fun focusActiveTab() {
        when (currentTab) {
            SearchTab.CHATS -> tabChats.requestFocus()
            SearchTab.CONTACTS -> tabContacts.requestFocus()
            SearchTab.MESSAGES -> tabMessages.requestFocus()
        }
    }

    private fun triggerImmediateSearch() {
        searchJob?.cancel()
        resetMessagePaginationState()
        val requestId = ++searchSequence
        performSearch(currentQuery.trim(), requestId)
    }

    private fun canRunCurrentSearch(trimmed: String): Boolean {
        return if (currentTab == SearchTab.MESSAGES) {
            SearchFilterPolicy.canExecuteSearch(
                query = trimmed,
                attachmentFilter = currentAttachmentFilter,
                senderUserId = currentSenderUserId,
                minDateSec = currentDateBounds.minDateSec,
                maxDateSec = currentDateBounds.maxDateSec,
            )
        } else {
            trimmed.isNotEmpty()
        }
    }

    private fun onQueryChanged(query: String) {
        searchJob?.cancel()
        resetMessagePaginationState()
        val requestId = ++searchSequence
        val trimmed = query.trim()

        if (!canRunCurrentSearch(trimmed)) {
            showPromptEmptyState(requestId)
            return
        }

        searchJob =
            dialogScope.launch {
                delay(DEBOUNCE_DELAY_MS)
                performSearch(trimmed, requestId)
            }
    }

    private fun showPromptEmptyState(requestId: Long) {
        progressBar.visibility = View.GONE
        chatAdapter?.submitList(emptyList())
        messageSearchAdapter?.submitList(emptyList())
        tvEmptyTitle.text =
            if (currentTab == SearchTab.MESSAGES) {
                "Type a keyword or choose a filter"
            } else {
                "Type a keyword to search"
            }
        if (isChatScoped || currentTab != SearchTab.CHATS) {
            recentsHelper.hideAll()
            layoutEmpty.visibility = View.VISIBLE
            return
        }
        recentsHelper.showBlankState(
            telegramManager = telegramManager,
            layoutEmpty = layoutEmpty,
            isStillBlankChatsState = { requestId == searchSequence && currentQuery.trim().isEmpty() && currentTab == SearchTab.CHATS },
        ) { recentChats ->
            val focusedBefore = currentFocus
            chatAdapter?.submitList(recentChats)
            restoreFocusIfNeeded(focusedBefore)
        }
    }

    private fun canLoadMoreMessages(totalItemCount: Int): Boolean {
        if (isMessageLoading || totalItemCount >= maxResultsLimit) return false
        return if (isChatScoped) chatNextFromMessageId != 0L else messageNextOffset.isNotEmpty()
    }

    private fun restoreFocusIfNeeded(focusedBefore: View?) {
        if (focusedBefore == etSearchInput) {
            etSearchInput.requestFocus()
        } else if (isTabView(focusedBefore) || isFilterView(focusedBefore)) {
            focusedBefore?.requestFocus()
        }
    }

    private fun performSearch(
        trimmed: String,
        requestId: Long,
    ) {
        if (!canRunCurrentSearch(trimmed)) {
            showPromptEmptyState(requestId)
            return
        }

        recentsHelper.hideAll()
        progressBar.visibility = View.VISIBLE
        layoutEmpty.visibility = View.GONE
        @Suppress("DEPRECATION")
        progressBar.announceForAccessibility("Searching")

        when (currentTab) {
            SearchTab.CHATS -> performChatSearch(trimmed, requestId)
            SearchTab.CONTACTS -> performContactSearch(trimmed, requestId)
            SearchTab.MESSAGES -> performMessageSearch(trimmed, requestId)
        }
    }

    private fun performContactSearch(
        trimmed: String,
        requestId: Long,
    ) {
        telegramManager.searchContacts(trimmed) { results ->
            if (requestId != searchSequence || trimmed != currentQuery.trim()) return@searchContacts
            val focusedBefore = currentFocus
            progressBar.visibility = View.GONE
            chatAdapter?.submitList(results)
            if (results.isEmpty()) {
                showEmptyMessage("No contacts found for \"$trimmed\"")
            } else {
                layoutEmpty.visibility = View.GONE
            }
            restoreFocusIfNeeded(focusedBefore)
        }
    }

    private fun performMessageSearch(
        trimmed: String,
        requestId: Long,
    ) {
        isMessageLoading = true
        messageNextOffset = ""
        chatNextFromMessageId = 0L
        messageSearchAdapter?.setLoadingMore(false)
        dispatchMessageSearch(trimmed, offset = "", fromMessageId = 0L, limit = 20, requestId = requestId) { results ->
            finishMessageSearch(trimmed, results)
        }
    }

    private fun dispatchMessageSearch(
        trimmed: String,
        offset: String,
        fromMessageId: Long,
        limit: Int,
        requestId: Long,
        onResults: (List<MessageSearchResult>) -> Unit,
    ) {
        val chat = scopedChat
        if (chat != null) {
            val params =
                TelegramManager.ChatMessageSearchParams(
                    chatId = chat.id,
                    query = trimmed,
                    attachmentFilter = currentAttachmentFilter,
                    senderUserId = currentSenderUserId,
                    senderNameFilter = currentSenderName,
                    minDate = currentDateBounds.minDateSec,
                    maxDate = currentDateBounds.maxDateSec,
                    fromMessageId = fromMessageId,
                    limit = limit,
                )
            telegramManager.searchChatMessagesFiltered(params) { _, results, nextFromId ->
                if (requestId == searchSequence && trimmed == currentQuery.trim()) {
                    chatNextFromMessageId = nextFromId
                    onResults(results)
                }
            }
        } else {
            telegramManager.searchMessages(
                query = trimmed,
                offset = offset,
                limit = limit,
                attachmentFilter = currentAttachmentFilter,
                minDate = currentDateBounds.minDateSec,
                maxDate = currentDateBounds.maxDateSec,
            ) { _, results, nextOffset ->
                if (requestId == searchSequence && trimmed == currentQuery.trim()) {
                    messageNextOffset = nextOffset
                    onResults(results)
                }
            }
        }
    }

    private fun finishMessageSearch(
        trimmed: String,
        results: List<MessageSearchResult>,
    ) {
        val focusedBefore = currentFocus
        isMessageLoading = false
        progressBar.visibility = View.GONE
        val truncated = results.take(maxResultsLimit)
        messageSearchAdapter?.submitList(truncated)
        if (truncated.isEmpty()) {
            showEmptyMessage(
                SearchFilterPolicy.buildEmptyResultsMessage(
                    trimmed,
                    currentAttachmentFilter,
                    currentDateBounds,
                    currentSenderName,
                ),
            )
        } else {
            layoutEmpty.visibility = View.GONE
        }
        restoreFocusIfNeeded(focusedBefore)
    }

    @Suppress("DEPRECATION")
    private fun showEmptyMessage(message: String) {
        layoutEmpty.visibility = View.VISIBLE
        tvEmptyTitle.text = message
        tvEmptyTitle.announceForAccessibility(message)
    }

    /**
     * Chats tab: own chats first, then public groups/channels the user
     * is not in yet.
     */
    private fun performChatSearch(
        trimmed: String,
        requestId: Long,
    ) {
        telegramManager.searchChats(trimmed) { results ->
            if (requestId != searchSequence || trimmed != currentQuery.trim()) return@searchChats
            telegramManager.searchPublicChats(trimmed) { public ->
                if (requestId != searchSequence || trimmed != currentQuery.trim()) return@searchPublicChats
                val merged = (results + public).distinctBy { it.id }.take(maxResultsLimit)
                val focusedBefore = currentFocus
                progressBar.visibility = View.GONE
                chatAdapter?.submitList(merged)
                if (merged.isEmpty()) {
                    showEmptyMessage("No chats found for \"$trimmed\"")
                } else {
                    layoutEmpty.visibility = View.GONE
                }
                restoreFocusIfNeeded(focusedBefore)
            }
        }
    }

    private fun resetMessagePaginationState() {
        isMessageLoading = false
        messageNextOffset = ""
        chatNextFromMessageId = 0L
        messageSearchAdapter?.setLoadingMore(false)
    }

    internal fun loadMoreMessageResults() {
        val currentCount = messageSearchAdapter?.itemCount ?: 0
        val trimmed = currentQuery.trim()
        if (!canLoadMoreMessages(currentCount) || !canRunCurrentSearch(trimmed)) return

        isMessageLoading = true
        val limitToFetch = (maxResultsLimit - currentCount).coerceAtMost(20)
        val requestId = searchSequence
        if (rvResults.isComputingLayout) {
            rvResults.post {
                if (isMessageLoading && requestId == searchSequence) {
                    messageSearchAdapter?.setLoadingMore(true)
                }
            }
        } else {
            messageSearchAdapter?.setLoadingMore(true)
        }
        dispatchMessageSearch(trimmed, messageNextOffset, chatNextFromMessageId, limitToFetch, requestId) { results ->
            isMessageLoading = false
            messageSearchAdapter?.setLoadingMore(false)
            val remaining = maxResultsLimit - (messageSearchAdapter?.itemCount ?: 0)
            if (remaining > 0 && results.isNotEmpty()) messageSearchAdapter?.addMoreItems(results.take(remaining))
        }
    }

    override fun onStop() {
        super.onStop()
        searchJob?.cancel()
        dialogScope.cancel()
        if (::rvResults.isInitialized) {
            rvResults.detachAdapter()
        }
    }

    override fun dismiss() {
        searchJob?.cancel()
        dialogScope.cancel()
        if (::rvResults.isInitialized) {
            rvResults.detachAdapter()
        }
        super.dismiss()
    }

    override fun <T : View> findViewById(id: Int): T {
        val mappedId =
            when (id) {
                R.id.tv_search_softkey_left -> R.id.tv_softkey_left
                R.id.tv_search_softkey_center -> R.id.tv_softkey_center
                R.id.tv_search_softkey_right -> R.id.tv_softkey_right
                else -> id
            }
        return super.findViewById(mappedId)
    }

    internal fun handleCenterPress(): Boolean {
        val focused = currentFocus
        if (isFilterView(focused) || recentsHelper.isChipView(focused)) {
            focused?.performClick()
            return true
        }
        val itemView =
            if (focused != null && focused !== etSearchInput && !isTabView(focused)) {
                rvResults.findContainingItemView(focused)
            } else {
                null
            }
        val pos = itemView?.let { rvResults.getChildAdapterPosition(it) } ?: RecyclerView.NO_POSITION
        if (pos != RecyclerView.NO_POSITION && openResultAt(pos)) {
            return true
        }
        if ((rvResults.adapter?.itemCount ?: 0) > 0) {
            keyRouter.focusResultAt(0)
            return true
        }
        return false
    }

    internal fun openResultAt(index: Int): Boolean {
        if (index < 0) return false
        if (currentTab == SearchTab.MESSAGES) {
            val msgItem = messageSearchAdapter?.getItemAt(index) ?: return false
            recentsHelper.recordQuery(currentQuery)
            dismiss()
            onMessageSelected(msgItem.chatId, msgItem.messageId)
            return true
        }
        val chatItem = chatAdapter?.getItemAt(index) ?: return false
        openSelectedChat(chatItem)
        return true
    }

    private fun openSelectedChat(chat: ChatModel) {
        recentsHelper.recordQuery(currentQuery)
        telegramManager.addRecentlyFoundChat(chat.id)
        dismiss()
        onChatSelected(chat)
    }

    override fun resolveKeypadEngine(event: KeyEvent): KeypadInputEngine? = keyRouter.resolveKeypadEngine(event, isKeypadInputKey(event.keyCode))

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = keyRouter.handleKeyDown(keyCode, event) { super.onKeyDown(keyCode, event) }
}

private fun bindSearchFilterButtons(
    dialog: SearchDialog,
    btnFilterType: TextView,
    btnFilterDate: TextView,
    btnFilterSender: TextView,
    scopedChat: ChatModel?,
    telegramManager: TelegramManager,
    onJumpToDate: ((Int) -> Unit)?,
) {
    btnFilterType.setOnClickListener {
        dialog.keypadEngine?.commitCurrentChar()
        SearchFilterMenus.showAttachmentFilterMenu(dialog.context, dialog.currentAttachmentFilter) { dialog.setAttachmentFilter(it) }
    }
    btnFilterDate.setOnClickListener {
        dialog.keypadEngine?.commitCurrentChar()
        val jumpCallback: ((Int) -> Unit)? =
            onJumpToDate?.let { cb ->
                { epochSec ->
                    dialog.dismiss()
                    cb(epochSec)
                }
            }
        SearchFilterMenus.showDateFilterMenu(dialog.context, dialog.currentDateBounds, { dialog.setDateBounds(it) }, jumpCallback)
    }
    btnFilterSender.setOnClickListener {
        val chat = scopedChat ?: return@setOnClickListener
        dialog.keypadEngine?.commitCurrentChar()
        SearchFilterMenus.showSenderFilterMenu(dialog.context, chat.id, telegramManager, dialog.currentSenderUserId) { userId, name ->
            dialog.setSenderFilter(userId, name)
        }
    }
}

private fun attachMessagePagination(
    rvResults: RecyclerView,
    isMessagesTab: () -> Boolean,
    canLoadMore: (Int) -> Boolean,
    onLoadMore: () -> Unit,
) {
    rvResults.addOnScrollListener(
        object : RecyclerView.OnScrollListener() {
            override fun onScrolled(
                recyclerView: RecyclerView,
                dx: Int,
                dy: Int,
            ) {
                if (dy > 0 && isMessagesTab()) {
                    val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    val total = lm.itemCount
                    if (canLoadMore(total) && lm.childCount + lm.findFirstVisibleItemPosition() >= total - 2) {
                        onLoadMore()
                    }
                }
            }
        },
    )
}
