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
import com.teleflip.app.accessibility.AccessibilityAction
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.InChatSearchSession
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchErrorReason
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Suppress("LongParameterList")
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
    private val initialSearchSession: InChatSearchSession? = null,
    private val onChatSearchSessionSelected: ((InChatSearchSession) -> Unit)? = null,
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
    internal lateinit var errorHelper: SearchErrorViewHelper
    internal lateinit var progressBar: ProgressBar
    internal lateinit var recentsHelper: SearchRecentsViewHelper

    internal var keypadEngine: KeypadInputEngine? = null
    internal lateinit var keyRouter: SearchDialogKeyRouter

    internal var chatAdapter: ChatListAdapter? = null
    internal var messageSearchAdapter: MessageSearchResultAdapter? = null

    internal var currentQuery: String = ""
    private var messageNextOffset: String = ""
    internal var chatNextFromMessageId: Long = 0L
    internal var lastChatTotalCount: Int = 0
    private var isMessageLoading: Boolean = false
    internal var isOpeningDirectChat: Boolean = false
    internal val maxResultsLimit = InChatSearchSession.MAX_RESULTS

    private var searchJob: Job? = null
    private var dialogScope: CoroutineScope =
        CoroutineScope(
            Dispatchers.Main + SupervisorJob() +
                CoroutineFailureHandler.handler("SearchDialog"),
        )
    internal var searchSequence: Long = 0L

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
        applySoftkeyProfile(
            DialogSoftkeyProfile.Navigation(
                leftLabel = "Clear",
                centerLabel = "Select",
                onLeft = { handleClearPress() },
                onCenter = { handleCenterPress() },
                onBack = {
                    keypadEngine?.commitCurrentChar()
                    dismiss()
                },
            ),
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
        updateSearchFilterChips(this, btnFilterType, btnFilterDate, btnFilterSender)
        etSearchInput.doOnTextChanged { s, _, _, _ ->
            val text = s?.toString() ?: ""
            if (text != currentQuery) {
                currentQuery = text
                onQueryChanged(text)
            }
        }
        attachMessagePagination(rvResults, { currentTab == SearchDialog.SearchTab.MESSAGES }, ::canLoadMoreMessages, ::loadMoreMessageResults)
        keyRouter = SearchDialogKeyRouter(this)

        val restoredSession = initialSearchSession?.takeIf { isChatScoped && it.chatId == scopedChat?.id }
        if (restoredSession != null) {
            restoreChatSearchSessionState(this, restoredSession, progressBar, messageSearchAdapter) {
                updateSearchFilterChips(this, btnFilterType, btnFilterDate, btnFilterSender)
            }
        } else {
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
        errorHelper = SearchErrorViewHelper.attach(this) { retryCurrentSearch() }
        progressBar = findViewById(R.id.progress_search)
        recentsHelper =
            SearchRecentsViewHelper.attach(
                dialog = this,
                onQuerySelected = { query ->
                    keypadEngine?.commitCurrentChar()
                    etSearchInput.setText(query)
                    etSearchInput.setSelection(query.length)
                    currentQuery = query
                    etSearchInput.requestFocus()
                    triggerImmediateSearch()
                },
                onQueryRemoved = { query, index -> removeRecentQueryForDialog(this, query, index) },
                onClearRecentQueries = { clearRecentQueriesForDialog(this) },
                onClearRecentChats = { clearRecentChatsForDialog(this, telegramManager) },
            )
        configureScopedSearchHeader(scopedChat, tvSearchTitle, layoutTabs, layoutFilters, btnFilterSender)
    }

    private fun setupAdapters() {
        rvResults.layoutManager = LinearLayoutManager(context)
        rvResults.itemAnimator = null
        val (chats, messages) =
            createSearchAdapters(
                context = context,
                isChatScoped = isChatScoped,
                isBlankRecentChatsState = { isBlankGlobalChatsState && recentsHelper.isClearRecentChatsVisible() },
                onChatSelected = { openSelectedChat(it) },
                onRemoveRecentChat = { chat -> removeRecentChatForDialog(this, telegramManager, chat) },
                onMessageSelected = { result ->
                    val resolvedIndex = messageSearchAdapter?.indexOfMessageId(result.messageId) ?: 0
                    dispatchOpenMessageMatch(result, resolvedIndex.coerceAtLeast(0))
                },
                onRetryLoadMore = { retryLoadMoreMessageResults() },
            )
        chatAdapter = chats
        messageSearchAdapter = messages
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

    private fun applyFilterChange() {
        updateSearchFilterChips(this, btnFilterType, btnFilterDate, btnFilterSender)
        val text = SearchFilterPolicy.buildFilterAnnouncement(currentAttachmentFilter, currentDateBounds, currentSenderName)
        AccessibilityAnnouncer.announce(layoutFilters, text)
        triggerImmediateSearch()
    }

    internal val isBlankGlobalChatsState: Boolean
        get() = !isChatScoped && currentTab == SearchTab.CHATS && currentQuery.trim().isEmpty()

    internal fun handleClearPress() {
        keypadEngine?.commitCurrentChar()
        val hasFilters =
            currentAttachmentFilter != SearchFilterPolicy.AttachmentFilter.ALL ||
                currentDateBounds.isActive ||
                currentSenderUserId != null
        if (etSearchInput.text?.isNotEmpty() == true) {
            etSearchInput.setText("")
            etSearchInput.requestFocus()
        } else if (hasFilters) {
            currentAttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL
            currentDateBounds = SearchFilterPolicy.DateBounds()
            currentSenderUserId = null
            currentSenderName = null
            updateSearchFilterChips(this, btnFilterType, btnFilterDate, btnFilterSender)
            AccessibilityAnnouncer.announce(layoutFilters, "Filters cleared")
            triggerImmediateSearch()
            etSearchInput.requestFocus()
        } else if (isBlankGlobalChatsState && handleBlankRecentsClearPressForDialog(this, telegramManager)) {
            return
        } else {
            etSearchInput.requestFocus()
        }
    }

    internal fun visibleFilterViews(): List<View> {
        if (layoutFilters.visibility != View.VISIBLE) return emptyList()
        return listOf(btnFilterType, btnFilterDate, btnFilterSender).filter { it.visibility == View.VISIBLE }
    }

    internal fun isTabView(view: View?): Boolean = view == tabChats || view == tabContacts || view == tabMessages

    internal fun isFilterView(view: View?): Boolean = view == btnFilterType || view == btnFilterDate || view == btnFilterSender

    fun selectTab(
        tab: SearchTab,
        triggerSearch: Boolean = true,
    ) {
        val focusTarget = keyRouter.captureTabSwitchFocusTarget(currentFocus)
        val effectiveTab = if (isChatScoped) SearchTab.MESSAGES else tab
        currentTab = effectiveTab
        AccessibilitySemantics.applyTabContainer(layoutTabs, SearchTab.values().size)
        AccessibilitySemantics.applyTabSelection(tabChats, effectiveTab == SearchTab.CHATS)
        AccessibilitySemantics.applyTabSelection(tabContacts, effectiveTab == SearchTab.CONTACTS)
        AccessibilitySemantics.applyTabSelection(tabMessages, effectiveTab == SearchTab.MESSAGES)
        AccessibilitySemantics.applyTabRole(tabChats, selected = effectiveTab == SearchTab.CHATS, index = 0)
        AccessibilitySemantics.applyTabRole(tabContacts, selected = effectiveTab == SearchTab.CONTACTS, index = 1)
        AccessibilitySemantics.applyTabRole(tabMessages, selected = effectiveTab == SearchTab.MESSAGES, index = 2)

        layoutFilters.visibility = if (effectiveTab == SearchTab.MESSAGES) View.VISIBLE else View.GONE

        when (effectiveTab) {
            SearchTab.CHATS, SearchTab.CONTACTS -> {
                rvResults.adapter = chatAdapter
            }
            SearchTab.MESSAGES -> {
                rvResults.adapter = messageSearchAdapter
            }
        }

        keyRouter.restoreTabSwitchFocus(focusTarget)

        if (triggerSearch) {
            triggerImmediateSearch()
        }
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
        errorHelper.hideErrorUi()
        chatAdapter?.submitList(emptyList())
        messageSearchAdapter?.submitList(emptyList())
        errorHelper.setPromptText(currentTab == SearchTab.MESSAGES)
        if (isChatScoped || currentTab != SearchTab.CHATS) {
            recentsHelper.hideAll()
            errorHelper.layoutEmpty.visibility = View.VISIBLE
            return
        }
        recentsHelper.showBlankState(
            telegramManager = telegramManager,
            layoutEmpty = errorHelper.layoutEmpty,
            isStillBlankChatsState = { requestId == searchSequence && currentQuery.trim().isEmpty() && currentTab == SearchTab.CHATS },
        ) { recentChats ->
            val focusedBefore = currentFocus
            chatAdapter?.submitList(recentChats)
            restoreFocusIfNeeded(focusedBefore)
        }
    }

    private fun canLoadMoreMessages(totalItemCount: Int): Boolean {
        if (isMessageLoading || totalItemCount >= maxResultsLimit) return false
        if (messageSearchAdapter?.retryFooterMessage != null) return false
        return if (isChatScoped) chatNextFromMessageId != 0L else messageNextOffset.isNotEmpty()
    }

    internal fun restoreFocusIfNeeded(focusedBefore: View?) {
        keyRouter.restoreFocusAfterSearchResults(focusedBefore, searchSequence)
    }

    private fun performSearch(
        trimmed: String,
        requestId: Long,
    ) {
        if (!canRunCurrentSearch(trimmed)) {
            showPromptEmptyState(requestId)
            return
        }

        keyRouter.prepareForSearchStart()
        recentsHelper.hideAll()
        errorHelper.hideAllStatus()
        progressBar.visibility = View.VISIBLE
        AccessibilityAnnouncer.announce(progressBar, "Searching")

        when (currentTab) {
            SearchTab.CHATS -> performChatSearch(trimmed, requestId)
            SearchTab.CONTACTS -> performContactSearch(trimmed, requestId)
            SearchTab.MESSAGES -> performMessageSearch(trimmed, requestId)
        }
    }

    private fun retryCurrentSearch() {
        keyRouter.onInlineRetryTriggered(searchSequence + 1)
        errorHelper.announceRetryingSearch()
        triggerImmediateSearch()
    }

    internal fun retryLoadMoreMessageResults() {
        keyRouter.prepareForPaginationRetry(searchSequence)
        messageSearchAdapter?.setRetryFooter(null)
        AccessibilityAnnouncer.announce(rvResults, "Retrying loading more messages")
        loadMoreMessageResults()
    }

    private fun performContactSearch(
        trimmed: String,
        requestId: Long,
    ) {
        telegramManager.searchContacts(trimmed) { outcome ->
            if (requestId != searchSequence || trimmed != currentQuery.trim()) return@searchContacts
            val focusedBefore = currentFocus
            progressBar.visibility = View.GONE
            errorHelper.renderOutcome(
                outcome = outcome,
                maxItems = maxResultsLimit,
                emptyMessage = { "No contacts found for \"$trimmed\"" },
                submitItems = { chatAdapter?.submitList(it) },
                onNonFailureRendered = { restoreFocusIfNeeded(focusedBefore) },
            )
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
        messageSearchAdapter?.setRetryFooter(null)
        dispatchMessageSearch(trimmed, offset = "", fromMessageId = 0L, limit = 20, requestId = requestId) { outcome ->
            finishMessageSearch(trimmed, outcome)
        }
    }

    private fun dispatchMessageSearch(
        trimmed: String,
        offset: String,
        fromMessageId: Long,
        limit: Int,
        requestId: Long,
        onOutcome: (SearchOutcome<MessageSearchResult>) -> Unit,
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
            telegramManager.searchChatMessagesFiltered(params) { outcome ->
                if (requestId == searchSequence && trimmed == currentQuery.trim()) {
                    if (outcome !is SearchOutcome.Failure) {
                        chatNextFromMessageId = outcome.nextFromMessageId
                        lastChatTotalCount = maxOf(lastChatTotalCount, outcome.totalCount)
                    }
                    onOutcome(outcome)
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
            ) { outcome ->
                if (requestId == searchSequence && trimmed == currentQuery.trim()) {
                    if (outcome !is SearchOutcome.Failure) {
                        messageNextOffset = outcome.nextOffset
                    }
                    onOutcome(outcome)
                }
            }
        }
    }

    private fun finishMessageSearch(
        trimmed: String,
        outcome: SearchOutcome<MessageSearchResult>,
    ) {
        val focusedBefore = currentFocus
        isMessageLoading = false
        progressBar.visibility = View.GONE
        errorHelper.renderOutcome(
            outcome = outcome,
            maxItems = maxResultsLimit,
            emptyMessage = {
                SearchFilterPolicy.buildEmptyResultsMessage(
                    trimmed,
                    currentAttachmentFilter,
                    currentDateBounds,
                    currentSenderName,
                )
            },
            submitItems = { messageSearchAdapter?.submitList(it) },
            onNonFailureRendered = { restoreFocusIfNeeded(focusedBefore) },
        )
    }

    private fun performChatSearch(
        trimmed: String,
        requestId: Long,
    ) = dispatchParallelChatSearch(this, telegramManager, trimmed, requestId)

    private fun resetMessagePaginationState() {
        isMessageLoading = false
        messageNextOffset = ""
        chatNextFromMessageId = 0L
        lastChatTotalCount = 0
        keyRouter.clearPendingPaginationRetry()
        messageSearchAdapter?.setLoadingMore(false)
        messageSearchAdapter?.setRetryFooter(null)
    }

    internal fun loadMoreMessageResults() {
        val currentCount = messageSearchAdapter?.resultCount ?: 0
        val trimmed = currentQuery.trim()
        if (!canLoadMoreMessages(currentCount) || !canRunCurrentSearch(trimmed)) {
            keyRouter.clearPendingPaginationRetry()
            return
        }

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
        dispatchMessageSearch(trimmed, messageNextOffset, chatNextFromMessageId, limitToFetch, requestId) { outcome ->
            isMessageLoading = false
            if (outcome is SearchOutcome.Failure) {
                messageSearchAdapter?.setRetryFooter(outcome.error.paginationRetryText)
                AccessibilityAnnouncer.announce(rvResults, outcome.error.paginationRetryText)
                keyRouter.restoreFocusAfterPagination(requestId, appendedItems = false, retryFooterVisible = true)
            } else {
                messageSearchAdapter?.setLoadingMore(false)
                messageSearchAdapter?.setRetryFooter(null)
                val remaining = maxResultsLimit - (messageSearchAdapter?.resultCount ?: 0)
                val appended = remaining > 0 && outcome.items.isNotEmpty()
                if (appended) {
                    messageSearchAdapter?.addMoreItems(outcome.items.take(remaining))
                }
                keyRouter.restoreFocusAfterPagination(requestId, appendedItems = appended, retryFooterVisible = false)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        isOpeningDirectChat = false
        searchJob?.cancel()
        dialogScope.cancel()
        if (::rvResults.isInitialized) {
            rvResults.detachAdapter()
        }
    }

    override fun dismiss() {
        isOpeningDirectChat = false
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
        if (isFilterView(focused) || recentsHelper.isRecentControlView(focused) || errorHelper.isActionableErrorView(focused)) {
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
        if (pos != RecyclerView.NO_POSITION && activateAdapterPosition(pos)) {
            return true
        }
        if (errorHelper.isRetryButtonVisible()) {
            errorHelper.btnSearchRetry.performClick()
            return true
        }
        if ((rvResults.adapter?.itemCount ?: 0) > 0) {
            keyRouter.focusResultAt(0)
            return true
        }
        return false
    }

    private fun activateAdapterPosition(pos: Int): Boolean {
        if (currentTab == SearchTab.MESSAGES && messageSearchAdapter?.isRetryFooterPosition(pos) == true) {
            retryLoadMoreMessageResults()
            return true
        }
        return openResultAt(pos)
    }

    internal fun openResultAt(index: Int): Boolean {
        if (index < 0) return false
        if (currentTab == SearchTab.MESSAGES) {
            val msgItem = messageSearchAdapter?.getItemAt(index) ?: return false
            dispatchOpenMessageMatch(msgItem, index)
            return true
        }
        val chatItem = chatAdapter?.getItemAt(index) ?: return false
        openSelectedChat(chatItem)
        return true
    }

    private fun dispatchOpenMessageMatch(
        result: MessageSearchResult,
        index: Int,
    ) = handleOpenMessageMatch(
        this,
        scopedChat,
        messageSearchAdapter?.currentItems().orEmpty(),
        result,
        index,
        onChatSearchSessionSelected,
        onMessageSelected,
    )

    private fun openSelectedChat(chat: ChatModel) = openSelectedSearchChat(this, telegramManager, chat, onChatSelected)

    override fun resolveKeypadEngine(event: KeyEvent): KeypadInputEngine? = keyRouter.resolveKeypadEngine(event, isKeypadInputKey(event.keyCode))

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = keyRouter.handleKeyDown(keyCode, event) { super.onKeyDown(keyCode, event) }
}

private fun openSelectedSearchChat(
    dialog: SearchDialog,
    telegramManager: TelegramManager,
    chat: ChatModel,
    onChatSelected: (ChatModel) -> Unit,
) {
    dialog.recentsHelper.recordQuery(dialog.currentQuery)
    val isContactPreview =
        dialog.currentTab == SearchDialog.SearchTab.CONTACTS &&
            chat.chatType == ChatType.DIRECT &&
            !chat.isSecretChat
    if (!isContactPreview || telegramManager.hasCachedChat(chat.id)) {
        telegramManager.addRecentlyFoundChat(chat.id)
        dialog.dismiss()
        onChatSelected(chat)
    } else if (!dialog.isOpeningDirectChat) {
        dialog.isOpeningDirectChat = true
        dialog.progressBar.visibility = View.VISIBLE
        telegramManager.openDirectChat(chat.id) { createdChat, error ->
            dialog.isOpeningDirectChat = false
            if (!dialog.isShowing) return@openDirectChat
            dialog.progressBar.visibility = View.GONE
            if (createdChat != null) {
                telegramManager.addRecentlyFoundChat(createdChat.id)
                dialog.dismiss()
                onChatSelected(createdChat)
            } else {
                dialog.errorHelper.showPartialBanner(SearchErrorReason.fromTdError(0, error))
            }
        }
    }
}

private fun dispatchParallelChatSearch(
    dialog: SearchDialog,
    telegramManager: TelegramManager,
    trimmed: String,
    requestId: Long,
) {
    var chatOutcome: SearchOutcome<ChatModel>? = null
    var publicOutcome: SearchOutcome<ChatModel>? = null

    fun renderIfReady() {
        val own = chatOutcome
        val pub = publicOutcome
        val focusedBefore = dialog.currentFocus
        if (own != null && pub != null) {
            dialog.progressBar.visibility = View.GONE
            dialog.errorHelper.renderMergedChatOutcomes(
                chatOutcome = own,
                publicOutcome = pub,
                maxItems = dialog.maxResultsLimit,
                trimmed = trimmed,
                submitItems = { dialog.chatAdapter?.submitList(it) },
                onNonFailureRendered = { dialog.restoreFocusIfNeeded(focusedBefore) },
            )
        } else if (own != null && own.items.isNotEmpty()) {
            dialog.errorHelper.hideAllStatus()
            dialog.chatAdapter?.submitList(own.items.distinctBy { it.id }.take(dialog.maxResultsLimit))
            dialog.restoreFocusIfNeeded(focusedBefore)
        }
    }

    telegramManager.searchChats(trimmed) { outcome ->
        if (requestId != dialog.searchSequence || trimmed != dialog.currentQuery.trim()) return@searchChats
        chatOutcome = outcome
        renderIfReady()
    }
    telegramManager.searchPublicChats(trimmed) { outcome ->
        if (requestId != dialog.searchSequence || trimmed != dialog.currentQuery.trim()) return@searchPublicChats
        publicOutcome = outcome
        renderIfReady()
    }
}

private fun createSearchAdapters(
    context: Context,
    isChatScoped: Boolean,
    isBlankRecentChatsState: () -> Boolean,
    onChatSelected: (ChatModel) -> Unit,
    onRemoveRecentChat: (ChatModel) -> Unit,
    onMessageSelected: (MessageSearchResult) -> Unit,
    onRetryLoadMore: () -> Unit,
): Pair<ChatListAdapter, MessageSearchResultAdapter> {
    val removeRecentLabel = context.getString(R.string.ui_searchrecentsviewhelper_remove_chat_action)
    val chatAdapter =
        ChatListAdapter(
            onChatSelected = onChatSelected,
            onChatAction = { actionId, chat ->
                when (actionId) {
                    R.id.action_chat_open -> {
                        onChatSelected(chat)
                        true
                    }
                    R.id.action_search_remove_recent_chat -> {
                        if (isBlankRecentChatsState()) {
                            onRemoveRecentChat(chat)
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            },
            onChatLongPressed = { chat ->
                if (isBlankRecentChatsState()) {
                    onRemoveRecentChat(chat)
                }
            },
        ).apply {
            extraAccessibilityActions = { _ ->
                if (isBlankRecentChatsState()) {
                    listOf(
                        AccessibilityAction(R.id.action_search_remove_recent_chat, removeRecentLabel) { chat ->
                            onRemoveRecentChat(chat)
                            true
                        },
                    )
                } else {
                    emptyList()
                }
            }
        }
    val messageAdapter =
        MessageSearchResultAdapter(
            onItemClick = onMessageSelected,
            onSearchResultAccessibilityAction = { actionId, result ->
                if (actionId == R.id.action_search_jump) {
                    onMessageSelected(result)
                    true
                } else {
                    false
                }
            },
            isChatScoped = isChatScoped,
            onRetryLoadMore = onRetryLoadMore,
        )
    return chatAdapter to messageAdapter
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

private fun configureScopedSearchHeader(
    scopedChat: ChatModel?,
    tvSearchTitle: TextView,
    layoutTabs: View,
    layoutFilters: View,
    btnFilterSender: View,
) {
    if (scopedChat != null) {
        tvSearchTitle.text = tvSearchTitle.context.getString(R.string.ui_searchdialog_search_in, scopedChat.title)
        layoutTabs.visibility = View.GONE
        layoutFilters.visibility = View.VISIBLE
        btnFilterSender.visibility = if (scopedChat.chatType != ChatType.DIRECT) View.VISIBLE else View.GONE
    } else {
        layoutTabs.visibility = View.VISIBLE
        btnFilterSender.visibility = View.GONE
    }
}

private fun restoreChatSearchSessionState(
    dialog: SearchDialog,
    session: InChatSearchSession,
    progressBar: ProgressBar,
    messageSearchAdapter: MessageSearchResultAdapter?,
    onUpdateFilterChips: () -> Unit,
) {
    dialog.currentAttachmentFilter = session.attachmentFilter
    dialog.currentDateBounds = session.dateBounds
    dialog.currentSenderUserId = session.senderUserId
    dialog.currentSenderName = session.senderName
    dialog.currentQuery = session.query
    val cappedResults =
        if (session.results.size > dialog.maxResultsLimit) {
            session.results.take(dialog.maxResultsLimit)
        } else {
            session.results
        }
    dialog.chatNextFromMessageId =
        if (cappedResults.size >= dialog.maxResultsLimit) {
            0L
        } else {
            session.nextFromMessageId
        }
    dialog.lastChatTotalCount = maxOf(session.totalCount, cappedResults.size)
    onUpdateFilterChips()
    dialog.etSearchInput.setText(session.query)
    dialog.etSearchInput.setSelection(session.query.length)
    dialog.selectTab(SearchDialog.SearchTab.MESSAGES, triggerSearch = false)
    dialog.recentsHelper.hideAll()
    dialog.errorHelper.hideAllStatus()
    progressBar.visibility = View.GONE
    messageSearchAdapter?.submitList(cappedResults)
    if (cappedResults.isNotEmpty()) {
        val targetIdx = session.currentIndex.coerceIn(0, cappedResults.lastIndex)
        dialog.rvResults.scrollToPosition(targetIdx)
        dialog.rvResults.post {
            dialog.rvResults.findViewHolderForAdapterPosition(targetIdx)?.itemView?.requestFocus()
                ?: dialog.etSearchInput.requestFocus()
        }
    } else {
        dialog.etSearchInput.requestFocus()
    }
}

private fun buildInChatSearchSession(
    dialog: SearchDialog,
    chatId: Long,
    loadedItems: List<MessageSearchResult>,
    selectedResult: MessageSearchResult,
    selectedIndex: Int,
): InChatSearchSession {
    val rawItems = loadedItems.ifEmpty { listOf(selectedResult) }
    val items =
        if (rawItems.size > dialog.maxResultsLimit) {
            rawItems.take(dialog.maxResultsLimit)
        } else {
            rawItems
        }
    val resolvedIndex =
        if (selectedIndex in items.indices && items[selectedIndex].messageId == selectedResult.messageId) {
            selectedIndex
        } else {
            items.indexOfFirst { it.messageId == selectedResult.messageId }.coerceAtLeast(0)
        }
    val nextCursor =
        if (items.size >= dialog.maxResultsLimit) {
            0L
        } else {
            dialog.chatNextFromMessageId
        }
    dialog.chatNextFromMessageId = nextCursor
    return InChatSearchSession(
        chatId = chatId,
        query = dialog.currentQuery.trim(),
        attachmentFilter = dialog.currentAttachmentFilter,
        dateBounds = dialog.currentDateBounds,
        senderUserId = dialog.currentSenderUserId,
        senderName = dialog.currentSenderName,
        results = items,
        currentIndex = resolvedIndex,
        nextFromMessageId = nextCursor,
        totalCount = maxOf(dialog.lastChatTotalCount, items.size),
        maxResults = dialog.maxResultsLimit,
    )
}

private fun updateSearchFilterChips(
    dialog: SearchDialog,
    btnFilterType: TextView,
    btnFilterDate: TextView,
    btnFilterSender: TextView,
) {
    btnFilterType.text = btnFilterType.context.getString(R.string.ui_searchdialog_type, dialog.currentAttachmentFilter.chipLabel)
    AccessibilitySemantics.applyFilterChipRole(
        view = btnFilterType,
        active = dialog.currentAttachmentFilter != SearchFilterPolicy.AttachmentFilter.ALL,
        label = "Attachment filter: ${dialog.currentAttachmentFilter.spokenLabel}",
    )

    btnFilterDate.text = btnFilterDate.context.getString(R.string.ui_searchdialog_date, dialog.currentDateBounds.chipLabel)
    AccessibilitySemantics.applyFilterChipRole(
        view = btnFilterDate,
        active = dialog.currentDateBounds.isActive,
        label = "Date filter: ${dialog.currentDateBounds.spokenLabel}",
    )

    val senderLabel = dialog.currentSenderName?.takeIf { it.isNotBlank() } ?: "Any"
    btnFilterSender.text = btnFilterSender.context.getString(R.string.ui_searchdialog_sender, senderLabel)
    AccessibilitySemantics.applyFilterChipRole(
        view = btnFilterSender,
        active = dialog.currentSenderUserId != null,
        label = "Sender filter: $senderLabel",
    )
}

private fun handleOpenMessageMatch(
    dialog: SearchDialog,
    scopedChat: ChatModel?,
    loadedItems: List<MessageSearchResult>,
    result: MessageSearchResult,
    index: Int,
    onChatSearchSessionSelected: ((InChatSearchSession) -> Unit)?,
    onMessageSelected: (chatId: Long, messageId: Long) -> Unit,
) {
    dialog.recentsHelper.recordQuery(dialog.currentQuery)
    if (scopedChat != null && onChatSearchSessionSelected != null) {
        val session = buildInChatSearchSession(dialog, scopedChat.id, loadedItems, result, index)
        dialog.dismiss()
        onChatSearchSessionSelected(session)
        return
    }
    dialog.dismiss()
    onMessageSelected(result.chatId, result.messageId)
}
