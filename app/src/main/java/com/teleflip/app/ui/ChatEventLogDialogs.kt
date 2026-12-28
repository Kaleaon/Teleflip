package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatEventLogPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.UiText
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
        val hasTrimmedNewer: Boolean = false,
    )

    private var activeChat: ChatModel? = null
    private var currentState: LogState? = null
    private var requestGeneration: Long = 0L

    fun showRecentActionsMenu(chat: ChatModel) {
        commitInputEngines()
        if (isActivityGone()) return
        activeChat = chat
        currentState = LogState()
        reloadLog(targetPage = 0)
    }

    private fun reloadLog(targetPage: Int) {
        if (isActivityGone()) return
        val chat = activeChat ?: return
        val state = currentState ?: return
        val generation = nextGeneration()
        val request =
            ChatEventLogPolicy.Request(
                query = state.searchQuery,
                fromEventId = 0L,
                limit = ChatEventLogPolicy.DEFAULT_LIMIT,
                filters = state.filters,
                userIds = state.selectedAdmin?.let { listOf(it.userId) } ?: emptyList(),
            )
        telegramManager.loadChatEventLog(chat.id, request) { page, error ->
            if (isStaleCallback(generation)) return@loadChatEventLog
            if (error != null) {
                notify(error, true)
                return@loadChatEventLog
            }
            val latestState = currentState ?: return@loadChatEventLog
            val loaded = page ?: ChatEventLogPolicy.Page(emptyList(), 0L, false)
            val truncated = loaded.events.size > MAX_RETAINED_EVENTS
            val retained = if (truncated) loaded.events.take(MAX_RETAINED_EVENTS) else loaded.events
            val oldestId = if (truncated) retained.last().id else loaded.oldestEventId
            currentState =
                latestState.copy(
                    events = retained,
                    oldestEventId = oldestId,
                    hasMore = loaded.hasMore || truncated,
                    hasTrimmedNewer = false,
                )
            renderLogDialog(initialPage = targetPage)
        }
    }

    private fun loadOlderEvents() {
        if (isActivityGone()) return
        val chat = activeChat ?: return
        val state = currentState ?: return
        if (state.oldestEventId == 0L) {
            notify("No older events in the last 48 hours", false)
            currentState = state.copy(hasMore = false)
            renderLogDialog(initialPage = 0)
            return
        }
        val generation = nextGeneration()
        val request =
            ChatEventLogPolicy.Request(
                query = state.searchQuery,
                fromEventId = state.oldestEventId,
                limit = ChatEventLogPolicy.DEFAULT_LIMIT,
                filters = state.filters,
                userIds = state.selectedAdmin?.let { listOf(it.userId) } ?: emptyList(),
            )
        telegramManager.loadChatEventLog(chat.id, request) { page, error ->
            if (isStaleCallback(generation)) return@loadChatEventLog
            val latestState = currentState ?: return@loadChatEventLog
            if (error != null) {
                notify(error, true)
                renderLogDialog(initialPage = lastPageIndex(latestState))
                return@loadChatEventLog
            }
            val older = page?.events.orEmpty()
            val existingIds = latestState.events.mapTo(HashSet(latestState.events.size)) { it.id }
            val appended = older.filterNot { it.id in existingIds }
            if (appended.isEmpty()) {
                notify("No older events in the last 48 hours", false)
                val finished = latestState.copy(hasMore = false)
                currentState = finished
                renderLogDialog(initialPage = lastPageIndex(finished))
                return@loadChatEventLog
            }
            val combined = latestState.events + appended
            val trimmedCount = (combined.size - MAX_RETAINED_EVENTS).coerceAtLeast(0)
            val retained = if (trimmedCount > 0) combined.drop(trimmedCount) else combined
            val hasTrimmedNewer = latestState.hasTrimmedNewer || trimmedCount > 0
            val updated =
                latestState.copy(
                    events = retained,
                    oldestEventId = appended.last().id,
                    hasMore = page?.hasMore == true,
                    hasTrimmedNewer = hasTrimmedNewer,
                )
            currentState = updated
            val reloadRowOffset = if (updated.hasTrimmedNewer) 1 else 0
            val firstNewIndexInRetained = (retained.size - appended.size).coerceAtLeast(0)
            val firstNewRowIndex = TOP_CONTROL_COUNT + reloadRowOffset + firstNewIndexInRetained
            renderLogDialog(initialPage = firstNewRowIndex / PAGE_SIZE)
        }
    }

    private fun renderLogDialog(initialPage: Int) {
        if (isActivityGone()) return
        if (activeChat == null) return
        val state = currentState ?: return
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, ChatEventLogPolicy.filterEventsRowLabel(state.filters)) {
                showFilterEventsMenu(page = 0)
            },
        )
        options.add(
            MenuOption(options.size + 1, ChatEventLogPolicy.filterAdminRowLabel(state.selectedAdmin)) {
                showFilterAdminMenu()
            },
        )
        options.add(
            MenuOption(options.size + 1, ChatEventLogPolicy.searchRowLabel(state.searchQuery)) {
                showSearchLogDialog()
            },
        )
        if (state.events.isEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_event_log_dialogs_no_matching_events_in_the)) {
                    renderLogDialog(initialPage = 0)
                },
            )
        } else {
            if (state.hasTrimmedNewer) {
                options.add(
                    MenuOption(options.size + 1, BACK_TO_LATEST_LABEL) {
                        reloadLog(targetPage = 0)
                    },
                )
            }
            state.events.forEach { event ->
                val rowIndex = options.size
                val eventId = event.id
                val returnPage = rowIndex / PAGE_SIZE
                options.add(
                    MenuOption(rowIndex + 1, ChatEventLogPolicy.formatRowLabel(event)) {
                        showEventDetailDialog(eventId = eventId, returnPage = returnPage)
                    },
                )
            }
            if (state.hasMore) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_event_log_dialogs_load_older_events)) {
                        loadOlderEvents()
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
            onCancel = { clearSessionState() },
        ).show()
    }

    private fun showFilterEventsMenu(page: Int) {
        if (isActivityGone()) return
        val state = currentState ?: return
        var currentDraft = state.filters
        lateinit var dialog: OptionsMenuDialog

        fun saveAndReload() {
            if (!currentDraft.hasAnyEnabled()) {
                notify("Select at least one event filter", true)
                return
            }
            dialog.dismiss()
            val latestState = currentState ?: return
            currentState = latestState.copy(filters = currentDraft)
            reloadLog(targetPage = 0)
        }

        fun buildOptions(): List<MenuOption> {
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_event_log_dialogs_apply_filters)) {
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
                onCancel = { renderLogDialog(initialPage = 0) },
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

    private fun showFilterAdminMenu() {
        if (isActivityGone()) return
        val chat = activeChat ?: return
        val generation = nextGeneration()
        telegramManager.loadChatEventLogAdmins(chat.id) { admins, error ->
            if (isStaleCallback(generation)) return@loadChatEventLogAdmins
            val state = currentState ?: return@loadChatEventLogAdmins
            if (error != null) {
                notify(error, true)
                renderLogDialog(initialPage = 0)
                return@loadChatEventLogAdmins
            }
            val options = mutableListOf<MenuOption>()
            val allMarker = if (state.selectedAdmin == null) "✅ " else ""
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_event_log_dialogs_all_admins, allMarker)) {
                    val latestState = currentState ?: return@MenuOption
                    currentState = latestState.copy(selectedAdmin = null)
                    reloadLog(targetPage = 0)
                },
            )
            admins.forEach { admin ->
                val marker = if (state.selectedAdmin?.userId == admin.userId) "✅ " else ""
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_event_log_dialogs_option, marker, admin.displayName, admin.roleLabel)) {
                        val latestState = currentState ?: return@MenuOption
                        currentState = latestState.copy(selectedAdmin = admin)
                        reloadLog(targetPage = 0)
                    },
                )
            }
            OptionsMenuDialog(
                context = activity,
                title = "Filter by Admin",
                options = options,
                onCancel = { renderLogDialog(initialPage = 0) },
            ).show()
        }
    }

    private fun showSearchLogDialog() {
        if (isActivityGone()) return
        val state = currentState ?: return
        KeypadTextDialog(
            context = activity,
            title = "Search Recent Actions (empty clears)",
            initial = state.searchQuery,
            submitLabel = "Search",
            onCancel = { renderLogDialog(initialPage = 0) },
        ) { rawQuery ->
            val latestState = currentState ?: return@KeypadTextDialog
            currentState = latestState.copy(searchQuery = rawQuery.trim())
            reloadLog(targetPage = 0)
        }.show()
    }

    private fun showEventDetailDialog(
        eventId: Long,
        returnPage: Int,
    ) {
        if (isActivityGone()) return
        val state = currentState ?: return
        val event = state.events.firstOrNull { it.id == eventId }
        if (event == null) {
            renderLogDialog(initialPage = returnPage.coerceIn(0, lastPageIndex(state)))
            return
        }
        val header = ChatEventLogPolicy.formatDetailHeader(event)
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_chat_event_log_dialogs_back_to_recent_actions)) {
                    renderLogDialog(initialPage = returnPage)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = header,
            options = options,
            onCancel = { renderLogDialog(initialPage = returnPage) },
        ).show()
    }

    private fun clearSessionState() {
        activeChat = null
        currentState = null
        requestGeneration++
    }

    private fun nextGeneration(): Long {
        requestGeneration++
        return requestGeneration
    }

    private fun isStaleCallback(generation: Long): Boolean {
        if (isActivityGone()) return true
        return generation != requestGeneration || activeChat == null || currentState == null
    }

    private fun isActivityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    private fun lastPageIndex(state: LogState): Int {
        val reloadRow = if (state.hasTrimmedNewer && state.events.isNotEmpty()) 1 else 0
        val loadMoreRow = if (state.hasMore && state.events.isNotEmpty()) 1 else 0
        val totalRows = TOP_CONTROL_COUNT + reloadRow + state.events.size.coerceAtLeast(1) + loadMoreRow
        return ((totalRows - 1) / PAGE_SIZE).coerceAtLeast(0)
    }

    companion object {
        private const val PAGE_SIZE = 9
        private const val TOP_CONTROL_COUNT = 3
        internal const val MAX_RETAINED_EVENTS = 100
        internal const val BACK_TO_LATEST_LABEL = "Back to Latest Events"
    }
}
