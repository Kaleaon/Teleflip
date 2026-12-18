package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatEventLogPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager

/**
 * D-pad Recent Actions audit-log dialogs for supergroup and channel administrators.
 *
 * Uses [OptionsMenuDialog] (9-row paginated menu with 1-9 keypad select, left/right paging,
 * softkeys, and D-pad scrollable headers) and [KeypadTextDialog] for T9 search entry.
 */
class ChatEventLogDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
) {
    private data class LogState(
        val filters: ChatEventLogPolicy.FilterState = ChatEventLogPolicy.FilterState.allEnabled(),
        val selectedAdmin: ChatEventLogPolicy.AdminOption? = null,
        val searchQuery: String = "",
        val events: List<ChatEventLogPolicy.EventItem> = emptyList(),
        val oldestEventId: Long = 0L,
        val hasMore: Boolean = false,
    )

    fun showRecentActionsMenu(chat: ChatModel) {
        commitInputEngines()
        reloadLog(chat, LogState(), targetPage = 0)
    }

    private fun reloadLog(
        chat: ChatModel,
        state: LogState,
        targetPage: Int,
    ) {
        val request =
            ChatEventLogPolicy.Request(
                query = state.searchQuery,
                fromEventId = 0L,
                limit = ChatEventLogPolicy.DEFAULT_LIMIT,
                filters = state.filters,
                userIds = state.selectedAdmin?.let { listOf(it.userId) } ?: emptyList(),
            )
        telegramManager.loadChatEventLog(chat.id, request) { page, error ->
            if (error != null) {
                notify(error, true)
                return@loadChatEventLog
            }
            val loaded = page ?: ChatEventLogPolicy.Page(emptyList(), 0L, false)
            val updated =
                state.copy(
                    events = loaded.events,
                    oldestEventId = loaded.oldestEventId,
                    hasMore = loaded.hasMore,
                )
            renderLogDialog(chat, updated, initialPage = targetPage)
        }
    }

    private fun loadOlderEvents(
        chat: ChatModel,
        state: LogState,
    ) {
        if (state.oldestEventId == 0L) {
            notify("No older events in the last 48 hours", false)
            renderLogDialog(chat, state.copy(hasMore = false), initialPage = 0)
            return
        }
        val request =
            ChatEventLogPolicy.Request(
                query = state.searchQuery,
                fromEventId = state.oldestEventId,
                limit = ChatEventLogPolicy.DEFAULT_LIMIT,
                filters = state.filters,
                userIds = state.selectedAdmin?.let { listOf(it.userId) } ?: emptyList(),
            )
        telegramManager.loadChatEventLog(chat.id, request) { page, error ->
            if (error != null) {
                notify(error, true)
                renderLogDialog(chat, state, initialPage = lastPageIndex(state))
                return@loadChatEventLog
            }
            val older = page?.events.orEmpty()
            val existingIds = state.events.map { it.id }.toHashSet()
            val appended = older.filterNot { it.id in existingIds }
            if (appended.isEmpty()) {
                notify("No older events in the last 48 hours", false)
                val finished = state.copy(hasMore = false)
                renderLogDialog(chat, finished, initialPage = lastPageIndex(finished))
                return@loadChatEventLog
            }
            val previousCount = state.events.size
            val combined = state.events + appended
            val updated =
                state.copy(
                    events = combined,
                    oldestEventId = appended.last().id,
                    hasMore = page?.hasMore == true,
                )
            val firstNewRowIndex = TOP_CONTROL_COUNT + previousCount
            renderLogDialog(chat, updated, initialPage = firstNewRowIndex / PAGE_SIZE)
        }
    }

    private fun renderLogDialog(
        chat: ChatModel,
        state: LogState,
        initialPage: Int,
    ) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, ChatEventLogPolicy.filterEventsRowLabel(state.filters)) {
                showFilterEventsMenu(chat, state, draft = state.filters, page = 0)
            },
        )
        options.add(
            MenuOption(options.size + 1, ChatEventLogPolicy.filterAdminRowLabel(state.selectedAdmin)) {
                showFilterAdminMenu(chat, state)
            },
        )
        options.add(
            MenuOption(options.size + 1, ChatEventLogPolicy.searchRowLabel(state.searchQuery)) {
                showSearchLogDialog(chat, state)
            },
        )
        if (state.events.isEmpty()) {
            options.add(
                MenuOption(options.size + 1, "No matching events in the last 48 hours") {
                    renderLogDialog(chat, state, initialPage = 0)
                },
            )
        } else {
            state.events.forEach { event ->
                val rowIndex = options.size
                options.add(
                    MenuOption(rowIndex + 1, ChatEventLogPolicy.formatRowLabel(event)) {
                        showEventDetailDialog(chat, state, event, returnPage = rowIndex / PAGE_SIZE)
                    },
                )
            }
            if (state.hasMore) {
                options.add(
                    MenuOption(options.size + 1, "Load Older Events...") {
                        loadOlderEvents(chat, state)
                    },
                )
            }
        }
        val title =
            ChatEventLogPolicy.headerTitle(
                filters = state.filters,
                selectedAdmin = state.selectedAdmin,
                searchQuery = state.searchQuery,
            )
        OptionsMenuDialog(
            context = activity,
            title = title,
            options = options,
            initialPage = initialPage,
        ).show()
    }

    private fun showFilterEventsMenu(
        chat: ChatModel,
        state: LogState,
        draft: ChatEventLogPolicy.FilterState,
        page: Int,
    ) {
        var currentDraft = draft
        lateinit var dialog: OptionsMenuDialog

        fun saveAndReload() {
            if (!currentDraft.hasAnyEnabled()) {
                notify("Select at least one event filter", true)
                return
            }
            dialog.dismiss()
            reloadLog(chat, state.copy(filters = currentDraft), targetPage = 0)
        }

        fun buildOptions(): List<MenuOption> {
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(options.size + 1, "✅ Apply Filters") {
                    saveAndReload()
                },
            )
            val toggleAllLabel = if (currentDraft.isAllEnabled()) "⬜ Clear All Filters" else "✅ Select All Filters"
            options.add(
                MenuOption(options.size + 1, toggleAllLabel) {
                    currentDraft =
                        if (currentDraft.isAllEnabled()) {
                            ChatEventLogPolicy.FilterState.noneEnabled()
                        } else {
                            ChatEventLogPolicy.FilterState.allEnabled()
                        }
                    dialog.updateOptions(
                        newOptions = buildOptions(),
                        newTitle = filterDialogTitle(currentDraft),
                        preserveFocus = true,
                    )
                },
            )
            ChatEventLogPolicy.FilterKey.values().forEach { key ->
                val enabled = currentDraft.isEnabled(key)
                options.add(
                    MenuOption(options.size + 1, ChatEventLogPolicy.filterToggleLabel(key, enabled)) {
                        currentDraft = currentDraft.withFlag(key, !enabled)
                        dialog.updateOptions(
                            newOptions = buildOptions(),
                            newTitle = filterDialogTitle(currentDraft),
                            preserveFocus = true,
                        )
                    },
                )
            }
            return options
        }

        dialog =
            OptionsMenuDialog(
                context = activity,
                title = filterDialogTitle(currentDraft),
                options = buildOptions(),
                initialPage = page,
                onCancel = { renderLogDialog(chat, state, initialPage = 0) },
                dismissOnSelect = false,
                centerSoftkeyLabel = "Toggle",
                leftLabel = "Save",
                onLeft = { saveAndReload() },
            )
        dialog.show()
    }

    private fun filterDialogTitle(draft: ChatEventLogPolicy.FilterState): String {
        val total = ChatEventLogPolicy.FilterKey.values().size
        return "Filter Events (${draft.enabledCount()}/$total)"
    }

    private fun showFilterAdminMenu(
        chat: ChatModel,
        state: LogState,
    ) {
        telegramManager.loadChatEventLogAdmins(chat.id) { admins, error ->
            if (error != null) {
                notify(error, true)
                renderLogDialog(chat, state, initialPage = 0)
                return@loadChatEventLogAdmins
            }
            val options = mutableListOf<MenuOption>()
            val allMarker = if (state.selectedAdmin == null) "✅ " else ""
            options.add(
                MenuOption(options.size + 1, "${allMarker}All Admins") {
                    reloadLog(chat, state.copy(selectedAdmin = null), targetPage = 0)
                },
            )
            admins.forEach { admin ->
                val marker = if (state.selectedAdmin?.userId == admin.userId) "✅ " else ""
                options.add(
                    MenuOption(options.size + 1, "$marker${admin.displayName} (${admin.roleLabel})") {
                        reloadLog(chat, state.copy(selectedAdmin = admin), targetPage = 0)
                    },
                )
            }
            OptionsMenuDialog(
                context = activity,
                title = "Filter by Admin",
                options = options,
                onCancel = { renderLogDialog(chat, state, initialPage = 0) },
            ).show()
        }
    }

    private fun showSearchLogDialog(
        chat: ChatModel,
        state: LogState,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Search Recent Actions (empty clears)",
            initial = state.searchQuery,
            submitLabel = "Search",
            onCancel = { renderLogDialog(chat, state, initialPage = 0) },
        ) { rawQuery ->
            reloadLog(chat, state.copy(searchQuery = rawQuery.trim()), targetPage = 0)
        }.show()
    }

    private fun showEventDetailDialog(
        chat: ChatModel,
        state: LogState,
        event: ChatEventLogPolicy.EventItem,
        returnPage: Int,
    ) {
        val header = ChatEventLogPolicy.formatDetailHeader(event)
        val options =
            listOf(
                MenuOption(1, "Back to Recent Actions") {
                    renderLogDialog(chat, state, initialPage = returnPage)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = header,
            options = options,
            onCancel = { renderLogDialog(chat, state, initialPage = returnPage) },
        ).show()
    }

    private fun lastPageIndex(state: LogState): Int {
        val totalRows = TOP_CONTROL_COUNT + state.events.size.coerceAtLeast(1) + if (state.hasMore && state.events.isNotEmpty()) 1 else 0
        return ((totalRows - 1) / PAGE_SIZE).coerceAtLeast(0)
    }

    companion object {
        private const val PAGE_SIZE = 9
        private const val TOP_CONTROL_COUNT = 3
    }
}
