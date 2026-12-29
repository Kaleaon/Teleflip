package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.GroupMembersPage
import com.teleflip.app.telegram.GroupMembersFlow

/**
 * Tabbed group members browser for 12-key flip-phone keypads and D-pad navigation.
 * Supports live debounced search via `TdApi.SearchChatMembers`, an `Admins` tab backed
 * by `TdApi.SupergroupMembersFilterAdministrators` (or basic-group role filtering),
 * 9-row-per-page `1–9` direct selection when the list has focus, TDLib offset pagination,
 * and one-key access to group management tools via the left softkey (`Tools`).
 */
class GroupMembersDialog(
    context: Context,
    private val keypadTimeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val loadMembersPage: (offset: Int, limit: Int, onResult: (GroupMembersPage, String?) -> Unit) -> Unit,
    private val loadAdministrators: (onResult: (List<GroupMember>, String?) -> Unit) -> Unit,
    private val searchMembers: (query: String, limit: Int, onResult: (List<GroupMember>, String?) -> Unit) -> Unit,
    private val onMemberSelected: (GroupMember) -> Unit,
    private val onOpenTools: () -> Unit,
    private val onError: ((String) -> Unit)? = null,
    private val onCancel: (() -> Unit)? = null,
) : BaseDialog(context) {
    enum class Tab {
        ALL,
        ADMINS,
    }

    private lateinit var tvTitle: TextView
    private lateinit var etFilter: EditText
    private lateinit var tvInputMode: TextView
    private lateinit var tabAll: TextView
    private lateinit var tabAdmins: TextView
    private lateinit var rvMembers: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var tvHint: TextView

    private var keypadEngine: KeypadInputEngine? = null

    internal var currentTab: Tab = Tab.ALL
        private set
    internal var currentPage: Int = 0
        private set

    private val allMembers: MutableList<GroupMember> = mutableListOf()
    private val allMemberIds: MutableSet<Long> = HashSet()
    private var allTotalCount: Int = 0
    private var allHasMore: Boolean = false
    private var allNextOffset: Int = 0
    private var allLoadedOnce: Boolean = false
    private var isLoadingNextPage: Boolean = false

    private var admins: List<GroupMember> = emptyList()
    private var adminsLoadedOnce: Boolean = false

    private var searchResults: List<GroupMember> = emptyList()
    private var activeQuery: String = ""
    private var isSearchActive: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private var pendingSearchRunnable: Runnable? = null
    private var activeRequestId: Int = 0
    private var isCompleted: Boolean = false
    private var isDialogActive: Boolean = false

    internal var cachedDisplayedMembers: List<GroupMember> = emptyList()
        private set
    internal var cachedVisibleMembers: List<GroupMember> = emptyList()
        private set

    private val loadedPageCount: Int
        get() = ((cachedDisplayedMembers.size + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)

    private val headerPageCount: Int
        get() =
            if (canFetchMoreMembers()) {
                val browsableTotal = minOf(allTotalCount, MAX_LOADED_MEMBERS)
                maxOf(loadedPageCount, (browsableTotal + PAGE_SIZE - 1) / PAGE_SIZE)
            } else {
                loadedPageCount
            }

    private fun refreshMemberCaches(refreshDisplayed: Boolean = true) {
        if (refreshDisplayed) {
            cachedDisplayedMembers =
                when (currentTab) {
                    Tab.ALL -> if (isSearchActive) searchResults else allMembers
                    Tab.ADMINS -> filterMembersLocally(admins, activeQuery)
                }
        }
        val total = cachedDisplayedMembers.size
        val start = (currentPage * PAGE_SIZE).coerceIn(0, total)
        val end = (start + PAGE_SIZE).coerceAtMost(total)
        cachedVisibleMembers =
            if (start < end) {
                cachedDisplayedMembers.subList(start, end).toList()
            } else {
                emptyList()
            }
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_group_members)

        bindViews()
        setupKeypadAndFilter()
        setupTabsAndList()
        setupSoftkeys(
            left = "Tools",
            center = "Select",
            right = "Back",
            onLeft = { openToolsAndDismiss() },
            onCenter = { handleCenterPress() },
            onRight = { cancelAndDismiss() },
        )

        isDialogActive = true
        updateTabVisuals()
        updateHeaderAndHint()
        etFilter.requestFocus()
        loadInitialMembers()
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tv_group_members_title)
        val livFilter = findViewById<LabeledInputView>(R.id.liv_group_members_filter)
        etFilter = livFilter.editText
        tvInputMode = livFilter.modeView
        tabAll = findViewById(R.id.tab_group_members_all)
        tabAdmins = findViewById(R.id.tab_group_members_admins)
        rvMembers = findViewById(R.id.rv_group_members)
        tvEmpty = findViewById(R.id.tv_group_members_empty)
        tvHint = findViewById(R.id.tv_group_members_hint)
    }

    private fun setupKeypadAndFilter() {
        keypadEngine =
            KeypadInputEngine(
                editText = etFilter,
                modeIndicator = tvInputMode,
                timeoutMs = keypadTimeoutMs,
                onSymbolRequested = {
                    SymbolsDialog(context) { sym -> keypadEngine?.insertSymbol(sym) }.show()
                },
            )
        etFilter.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    onFilterQueryChanged(s?.toString().orEmpty())
                }

                override fun afterTextChanged(s: Editable?) = Unit
            },
        )
    }

    private fun setupTabsAndList() {
        tabAll.setOnClickListener { selectTab(Tab.ALL, focusActiveTab = false) }
        tabAdmins.setOnClickListener { selectTab(Tab.ADMINS, focusActiveTab = false) }
        rvMembers.layoutManager = LinearLayoutManager(context)
        rvMembers.itemAnimator = null
        rvMembers.adapter = MemberAdapter()
    }

    internal fun selectTab(
        tab: Tab,
        focusActiveTab: Boolean = false,
    ) {
        if (currentTab == tab) {
            if (focusActiveTab) focusTabView(tab)
            return
        }
        cancelPendingSearch()
        currentTab = tab
        currentPage = 0
        isLoadingNextPage = false
        refreshMemberCaches()
        updateTabVisuals()
        if (focusActiveTab) {
            focusTabView(tab)
        }
        when (tab) {
            Tab.ALL -> {
                if (activeQuery.isNotBlank()) {
                    executeSearch(activeQuery)
                } else if (!allLoadedOnce) {
                    loadInitialMembers()
                } else {
                    updatePage(focusFirstRow = false)
                }
            }
            Tab.ADMINS -> {
                if (!adminsLoadedOnce) {
                    loadAdminList()
                } else {
                    updatePage(focusFirstRow = false)
                }
            }
        }
    }

    private fun onFilterQueryChanged(raw: String) {
        val trimmed = raw.trim()
        activeQuery = trimmed
        cancelPendingSearch()
        if (currentTab == Tab.ADMINS) {
            currentPage = 0
            updatePage(focusFirstRow = false)
            return
        }
        if (trimmed.isEmpty()) {
            activeRequestId++
            isSearchActive = false
            searchResults = emptyList()
            currentPage = 0
            if (!allLoadedOnce) {
                refreshMemberCaches()
                loadInitialMembers()
            } else {
                updatePage(focusFirstRow = false)
            }
            return
        }
        val runnable = Runnable { executeSearch(trimmed) }
        pendingSearchRunnable = runnable
        handler.postDelayed(runnable, SEARCH_DEBOUNCE_MS)
    }

    private fun loadInitialMembers() {
        val requestId = ++activeRequestId
        isLoadingNextPage = false
        showLoadingState("Loading members…")
        loadMembersPage(0, PAGE_FETCH_LIMIT) { page, error ->
            if (!isDialogActive || requestId != activeRequestId) return@loadMembersPage
            if (error != null) onError?.invoke(error)
            allMembers.clear()
            allMemberIds.clear()
            appendAllMembers(page.members)
            allTotalCount = maxOf(page.totalCount, allMembers.size)
            allHasMore = page.hasMore && allMembers.size < MAX_LOADED_MEMBERS
            allNextOffset = page.nextOffset
            allLoadedOnce = true
            currentPage = 0
            updatePage(focusFirstRow = false)
        }
    }

    private fun loadAdminList() {
        val requestId = ++activeRequestId
        showLoadingState("Loading administrators…")
        loadAdministrators { loaded, error ->
            if (!isDialogActive || requestId != activeRequestId) return@loadAdministrators
            if (error != null) onError?.invoke(error)
            admins = loaded
            adminsLoadedOnce = true
            currentPage = 0
            updateTabVisuals()
            updatePage(focusFirstRow = currentFocus !== etFilter && !isTabFocused())
        }
    }

    private fun executeSearch(query: String) {
        val requestId = ++activeRequestId
        isLoadingNextPage = false
        showLoadingState("Searching members…")
        searchMembers(query, SEARCH_RESULT_LIMIT) { members, error ->
            if (!isDialogActive || requestId != activeRequestId) return@searchMembers
            if (error != null) onError?.invoke(error)
            isSearchActive = true
            searchResults = members
            currentPage = 0
            updatePage(focusFirstRow = currentFocus !== etFilter && !isTabFocused())
        }
    }

    private fun fetchNextMembersPage() {
        if (isLoadingNextPage || !canFetchMoreMembers()) return
        val expectedRequestId = activeRequestId
        isLoadingNextPage = true
        tvHint.setText(R.string.ui_groupmembersdialog_loading_more_members)
        loadMembersPage(allNextOffset, PAGE_FETCH_LIMIT) { page, error ->
            if (!isDialogActive || expectedRequestId != activeRequestId) return@loadMembersPage
            isLoadingNextPage = false
            if (error != null) onError?.invoke(error)
            val addedCount = appendAllMembers(page.members)
            allTotalCount = maxOf(allTotalCount, page.totalCount, allMembers.size)
            allNextOffset = page.nextOffset
            allHasMore = page.hasMore && addedCount > 0 && allMembers.size < MAX_LOADED_MEMBERS
            refreshMemberCaches()
            if (addedCount > 0 && currentPage + 1 < loadedPageCount) {
                currentPage++
                updatePage(focusFirstRow = true, refreshDisplayed = false)
            } else if (addedCount > 0) {
                updatePage(focusFirstRow = false, refreshDisplayed = false)
            } else {
                updateHeaderAndHint()
            }
        }
    }

    private fun appendAllMembers(members: List<GroupMember>): Int {
        var addedCount = 0
        for (member in members) {
            if (allMembers.size >= MAX_LOADED_MEMBERS) break
            if (allMemberIds.add(member.userId)) {
                allMembers.add(member)
                addedCount++
            }
        }
        return addedCount
    }

    private fun canFetchMoreMembers(): Boolean {
        if (currentTab != Tab.ALL || isSearchActive) return false
        return allHasMore && allMembers.size < MAX_LOADED_MEMBERS
    }

    private fun showLoadingState(message: String) {
        if (cachedDisplayedMembers.isEmpty()) {
            tvEmpty.text = message
            tvEmpty.visibility = View.VISIBLE
        }
    }

    private fun updateTabVisuals() {
        tabAll.isSelected = currentTab == Tab.ALL
        tabAdmins.isSelected = currentTab == Tab.ADMINS
        tabAdmins.text = if (adminsLoadedOnce) "Admins (${admins.size})" else "Admins"
    }

    private fun updateHeaderAndHint() {
        val label = if (currentTab == Tab.ADMINS) "Admins" else "Members"
        val count =
            if (currentTab == Tab.ALL && !isSearchActive) {
                maxOf(allTotalCount, allMembers.size)
            } else {
                cachedDisplayedMembers.size
            }
        val loaded = if (currentTab == Tab.ADMINS) adminsLoadedOnce else (allLoadedOnce || isSearchActive)
        val baseTitle = if (!loaded && count == 0) label else "$label ($count)"
        tvTitle.text = if (headerPageCount > 1) "$baseTitle • ${currentPage + 1}/$headerPageCount" else baseTitle
        tvHint.text =
            if (headerPageCount > 1 || canFetchMoreMembers()) {
                "▼: List • ◄/►: Pages • 1–9: Select • LSK: Tools"
            } else {
                "▼: List • 1–9: Select • LSK: Tools"
            }
    }

    private fun updatePage(
        focusFirstRow: Boolean,
        refreshDisplayed: Boolean = true,
    ) {
        refreshMemberCaches(refreshDisplayed = refreshDisplayed)
        updateHeaderAndHint()
        rvMembers.adapter?.notifyDataSetChanged()
        rvMembers.scrollToPosition(0)
        if (cachedDisplayedMembers.isEmpty()) {
            tvEmpty.text = emptyStateMessage()
            tvEmpty.visibility = View.VISIBLE
        } else {
            tvEmpty.visibility = View.GONE
            if (focusFirstRow) {
                focusFirstMemberRow()
            }
        }
    }

    private fun emptyStateMessage(): String =
        when {
            activeQuery.isNotBlank() -> "No matching members"
            currentTab == Tab.ADMINS -> "No administrators found"
            else -> "No members found"
        }

    private fun focusFirstMemberRow() {
        rvMembers.post {
            rvMembers.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun focusTabView(tab: Tab) {
        if (tab == Tab.ALL) tabAll.requestFocus() else tabAdmins.requestFocus()
    }

    private fun isTabFocused(): Boolean = currentFocus === tabAll || currentFocus === tabAdmins

    private fun selectMember(member: GroupMember) {
        if (isCompleted) return
        isCompleted = true
        cleanupTimers()
        dismiss()
        onMemberSelected(member)
    }

    private fun openToolsAndDismiss() {
        if (isCompleted) return
        isCompleted = true
        cleanupTimers()
        dismiss()
        onOpenTools()
    }

    private fun cancelAndDismiss() {
        if (isCompleted) return
        isCompleted = true
        cleanupTimers()
        onCancel?.invoke()
        dismiss()
    }

    private fun cancelPendingSearch() {
        pendingSearchRunnable?.let { handler.removeCallbacks(it) }
        pendingSearchRunnable = null
    }

    private fun cleanupTimers() {
        cancelPendingSearch()
        activeRequestId++
        keypadEngine?.commitCurrentChar()
    }

    private fun handleCenterPress() {
        val focused = currentFocus
        when {
            focused === tabAll -> {
                if (currentTab != Tab.ALL) selectTab(Tab.ALL, focusActiveTab = true) else focusFirstMemberRow()
            }
            focused === tabAdmins -> {
                if (currentTab != Tab.ADMINS) selectTab(Tab.ADMINS, focusActiveTab = true) else focusFirstMemberRow()
            }
            focused != null && focused !== etFilter -> {
                val pos = rvMembers.findContainingViewHolder(focused)?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
                if (pos in cachedVisibleMembers.indices) {
                    selectMember(cachedVisibleMembers[pos])
                }
            }
            cachedVisibleMembers.isNotEmpty() -> {
                keypadEngine?.commitCurrentChar()
                selectMember(cachedVisibleMembers.first())
            }
        }
    }

    override fun onStop() {
        isDialogActive = false
        cleanupTimers()
        super.onStop()
    }

    override fun handleBackPress() {
        cancelAndDismiss()
        super.onBackPressed()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (softkeyManager?.handleKeyEvent(event.keyCode, event) == true) {
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            cancelAndDismiss()
            return true
        }
        if (etFilter.hasFocus() && handleFilterKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleFilterKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                keypadEngine?.commitCurrentChar()
                if (cachedVisibleMembers.isNotEmpty()) {
                    rvMembers.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                } else {
                    focusTabView(currentTab)
                }
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                return handleFilterHorizontalDpad(keyCode, event)
            }
        }
        return keypadEngine?.handleKeyEvent(keyCode, event) == true
    }

    private fun handleFilterHorizontalDpad(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keypadEngine?.hasPendingInput == true) {
            return keypadEngine?.handleKeyEvent(keyCode, event) == true
        }
        val selStart = etFilter.selectionStart
        val selEnd = etFilter.selectionEnd
        val textLen = etFilter.text?.length ?: 0
        val canMoveCursor =
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                selStart > 0 || selEnd > 0
            } else {
                selStart < textLen || selEnd < textLen
            }
        if (canMoveCursor) return false
        val target = if (currentTab == Tab.ALL) Tab.ADMINS else Tab.ALL
        selectTab(target, focusActiveTab = false)
        return true
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (isBackOrRightSoftKey(keyCode)) {
            cancelAndDismiss()
            return true
        }
        if (etFilter.hasFocus()) {
            return super.onKeyDown(keyCode, event)
        }
        if (isTabFocused()) {
            return handleTabKeyDown(keyCode) || super.onKeyDown(keyCode, event)
        }
        if (handleListPaginationKey(keyCode, event)) return true
        if (handleListShortcutKey(keyCode, event)) return true
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && isFocusedAtTopRow()) {
            focusTabView(currentTab)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            etFilter.requestFocus()
            return keypadEngine?.handleKeyEvent(keyCode, event) == true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleTabKeyDown(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val target = if (currentTab == Tab.ALL) Tab.ADMINS else Tab.ALL
                selectTab(target, focusActiveTab = true)
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                etFilter.requestFocus()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (cachedVisibleMembers.isNotEmpty()) {
                    rvMembers.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
                true
            }
            else -> false
        }

    private fun handleListPaginationKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val isNext = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_POUND
        val isPrev = keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_STAR
        if (!isNext && !isPrev) return false
        if (loadedPageCount <= 1 && !(isNext && canFetchMoreMembers())) return false
        if (event.repeatCount == 0) {
            if (isNext) {
                advanceToNextPage()
            } else {
                currentPage = (currentPage - 1 + loadedPageCount) % loadedPageCount
                updatePage(focusFirstRow = true, refreshDisplayed = false)
            }
        }
        return true
    }

    private fun advanceToNextPage() {
        when {
            currentPage + 1 < loadedPageCount -> {
                currentPage++
                updatePage(focusFirstRow = true, refreshDisplayed = false)
            }
            canFetchMoreMembers() -> fetchNextMembersPage()
            loadedPageCount > 1 -> {
                currentPage = 0
                updatePage(focusFirstRow = true, refreshDisplayed = false)
            }
        }
    }

    private fun handleListShortcutKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode !in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) return false
        if (event.repeatCount > 0) return true
        val index = keyCode - KeyEvent.KEYCODE_1
        if (index in cachedVisibleMembers.indices) {
            selectMember(cachedVisibleMembers[index])
            return true
        }
        return false
    }

    private fun isFocusedAtTopRow(): Boolean {
        val focused = currentFocus ?: return false
        val vh = rvMembers.findContainingViewHolder(focused) ?: return false
        return vh.bindingAdapterPosition == 0
    }

    private inner class MemberAdapter : RecyclerView.Adapter<MemberAdapter.MemberViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): MemberViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.dialog_option_item, parent, false)
            return MemberViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: MemberViewHolder,
            position: Int,
        ) {
            val member = cachedVisibleMembers[position]
            val subtitle = "${member.role} • ${member.status}"
            holder.tvShortcut.text = context.getString(R.string.options_menu_shortcut_format, position + 1)
            holder.tvLabel.text = member.name
            holder.tvSubtitle?.text = subtitle
            holder.tvSubtitle?.visibility = View.VISIBLE
            holder.itemView.contentDescription = "${position + 1}. ${member.name}, $subtitle"
            holder.itemView.setOnClickListener { selectMember(member) }
        }

        override fun getItemCount(): Int = cachedVisibleMembers.size

        inner class MemberViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvShortcut: TextView = view.findViewById(R.id.tv_option_shortcut)
            val tvLabel: TextView = view.findViewById(R.id.tv_option_label)
            val tvSubtitle: TextView? = view.findViewById(R.id.tv_option_subtitle)
        }
    }

    companion object {
        const val MAX_LOADED_MEMBERS = 600
        private const val PAGE_SIZE = 9
        private const val SEARCH_DEBOUNCE_MS = 200L
        private const val SEARCH_RESULT_LIMIT = 50
        private const val PAGE_FETCH_LIMIT = GroupMembersFlow.DEFAULT_PAGE_LIMIT
    }
}

private fun filterMembersLocally(
    members: List<GroupMember>,
    query: String,
): List<GroupMember> {
    val needle = query.trim().removePrefix("@").lowercase()
    if (needle.isEmpty()) return members
    return members.filter { member ->
        member.name.lowercase().contains(needle) ||
            member.username.lowercase().contains(needle)
    }
}
