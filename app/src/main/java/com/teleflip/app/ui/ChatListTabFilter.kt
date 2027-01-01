package com.teleflip.app.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.LoadState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job

/**
 * Chat-list tab state and filtering: which tab/folder is selected,
 * the filtered chat list for it, tab highlighting, and paging.
 *
 * CODE-01 slice 43 (standards gap list section 5): extracted verbatim from
 * `MainActivity`, which keeps delegating properties for the state
 * fields and delegating stubs for the four functions, so every call
 * site is unchanged. The manager and undo-hidden check arrive as
 * providers so the holder can be created before either exists.
 */
class ChatListTabFilter(
    private val activity: AppCompatActivity,
    private val telegramManager: () -> TelegramManager,
    private val isChatHidden: (Long) -> Boolean,
    private val isFolderHidden: (Int) -> Boolean = { false },
    private val getChatListAdapter: () -> ChatListAdapter? = { null },
    private val getTabDebounceJob: () -> Job? = { null },
    private val setTabDebounceJob: (Job?) -> Unit = {},
    private val onTabChanged: () -> Unit = {},
) {
    var currentChatTypeFilter: ChatType? = null
    var isUnreadTabSelected: Boolean = false
    var isArchivedTabSelected: Boolean = false
    var isFoldersTabSelected: Boolean = false
    var activeFolderId: Int? = null
        set(value) {
            if (field == value) return
            field = value
            telegramManager().setActiveFolderId(value)
        }
    var activeFolderFilter: String? = null

    fun activeTabDisplayName(): String =
        when {
            isArchivedTabSelected -> "Archive"
            isFoldersTabSelected -> activeFolderFilter?.takeIf { it.isNotBlank() } ?: "Folders"
            isUnreadTabSelected -> "Unread"
            currentChatTypeFilter == ChatType.DIRECT -> "Direct"
            currentChatTypeFilter == ChatType.GROUP -> "Groups"
            currentChatTypeFilter == ChatType.CHANNEL -> "Channels"
            currentChatTypeFilter == ChatType.BOT -> "Bots"
            else -> "All"
        }

    fun countUnreadChats(allChats: List<ChatModel>): Int = allChats.count { !isChatHidden(it.id) && !it.isArchived && UnreadJumpPolicy.isUnread(it) }

    fun updateUnreadTabBadge(allChats: List<ChatModel>) {
        val tabUnread = activity.findViewById<TextView>(R.id.tab_unread) ?: return
        val count = countUnreadChats(allChats)
        val newLabel = ChatFolderTabs.formatUnreadTabLabel(count)
        val newDesc = ChatFolderTabs.formatUnreadTabContentDescription(count)
        if (tabUnread.text.toString() != newLabel) {
            tabUnread.text = newLabel
        }
        if (tabUnread.contentDescription?.toString() != newDesc) {
            tabUnread.contentDescription = newDesc
        }
    }

    fun updateEmptyStateText() {
        val tvTitle = activity.findViewById<TextView>(R.id.tv_empty_title)
        val tvSubtitle = activity.findViewById<TextView>(R.id.tv_empty_subtitle)
        if (isUnreadTabSelected) {
            tvTitle?.setText(R.string.ui_chatlisttabfilter_all_caught_up)
            tvSubtitle?.setText(R.string.ui_chatlisttabfilter_no_unread_chats_right_now)
        } else {
            tvTitle?.setText(R.string.ui_chatlisttabfilter_no_chats_found)
            tvSubtitle?.setText(R.string.ui_chatlisttabfilter_press_options_to_start_a_new_chat)
        }
    }

    fun activeChatListTarget(): ChatListTarget {
        if (isArchivedTabSelected) return ChatListTarget.Archive
        if (isFoldersTabSelected) {
            val resolvedFolderId =
                activeFolderId
                    ?: activeFolderFilter?.takeIf { it.isNotBlank() }?.let { title ->
                        telegramManager()
                            .chatFolders
                            .value
                            .filterNot { isFolderHidden(it.id) }
                            .find { it.title.equals(title, ignoreCase = true) }
                            ?.id
                    }
            if (resolvedFolderId != null) {
                return ChatListTarget.Folder(resolvedFolderId)
            }
        }
        return ChatListTarget.Main
    }

    fun isAllFoldersAggregateTab(): Boolean = isFoldersTabSelected && activeChatListTarget() !is ChatListTarget.Folder

    fun isTabView(view: View): Boolean =
        when (view.id) {
            R.id.tab_all,
            R.id.tab_unread,
            R.id.tab_direct,
            R.id.tab_groups,
            R.id.tab_channels,
            R.id.tab_bots,
            R.id.tab_folders,
            R.id.tab_archived,
            -> true
            else -> view.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG
        }

    fun isTabViewFocused(): Boolean {
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus() ?: return false
        return isTabView(focused)
    }

    private fun matchesActiveFolder(child: View): Boolean {
        if (child.tag != ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG) return false
        val taggedFolderId = child.getTag(R.id.tag_folder_tab_id) as? Int
        val taggedFolderTitle = child.getTag(R.id.tag_folder_tab_title) as? String
        return when {
            activeFolderId != null -> taggedFolderId == activeFolderId
            !activeFolderFilter.isNullOrBlank() ->
                taggedFolderTitle != null && activeFolderFilter.equals(taggedFolderTitle, ignoreCase = true)
            else -> false
        }
    }

    private fun findSelectedFolderTabView(): View? {
        val tabFolders = activity.findViewById<View>(R.id.tab_folders)?.takeIf { it.visibility == View.VISIBLE }
        val tabAll = activity.findViewById<View>(R.id.tab_all)?.takeIf { it.visibility == View.VISIBLE }
        val layoutTabs = activity.findViewById<LinearLayout>(R.id.layout_tabs)
        val visibleDynamicTabs =
            layoutTabs?.let { layout ->
                (0 until layout.childCount)
                    .map { layout.getChildAt(it) }
                    .filter { it.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG && it.visibility == View.VISIBLE }
            }.orEmpty()

        val hasSpecificFolder = activeFolderId != null || !activeFolderFilter.isNullOrBlank()
        return if (hasSpecificFolder) {
            visibleDynamicTabs.firstOrNull { matchesActiveFolder(it) } ?: tabFolders ?: tabAll
        } else {
            tabFolders ?: visibleDynamicTabs.firstOrNull() ?: tabAll
        }
    }

    fun findSelectedTabView(): View? {
        val target =
            when {
                isArchivedTabSelected -> activity.findViewById<View>(R.id.tab_archived)
                isFoldersTabSelected -> findSelectedFolderTabView()
                isUnreadTabSelected -> activity.findViewById<View>(R.id.tab_unread)
                currentChatTypeFilter == ChatType.BOT -> activity.findViewById<View>(R.id.tab_bots)
                currentChatTypeFilter == ChatType.CHANNEL -> activity.findViewById<View>(R.id.tab_channels)
                currentChatTypeFilter == ChatType.GROUP -> activity.findViewById<View>(R.id.tab_groups)
                currentChatTypeFilter == ChatType.DIRECT -> activity.findViewById<View>(R.id.tab_direct)
                else -> activity.findViewById<View>(R.id.tab_all)
            }
        return target?.takeIf { it.visibility == View.VISIBLE }
            ?: activity.findViewById<View>(R.id.tab_all)?.takeIf { it.visibility == View.VISIBLE }
    }

    fun loadMoreChatsForActiveTab() {
        val folderId = activeFolderId
        if (isFoldersTabSelected && folderId != null) {
            val nextLimit = ((getChatListAdapter()?.itemCount ?: 0) + 50).coerceAtLeast(100)
            telegramManager().loadFolderChats(folderId, nextLimit)
        } else {
            telegramManager().loadMoreChats()
        }
    }

    fun filterChatsForCurrentTab(allChats: List<ChatModel>): List<ChatModel> {
        val visibleChats = allChats.filterNot { isChatHidden(it.id) }
        return when {
            isArchivedTabSelected -> visibleChats.filter { it.isArchived }
            isFoldersTabSelected -> filterChatsForFoldersTab(visibleChats)
            isUnreadTabSelected -> visibleChats.filter { !it.isArchived && UnreadJumpPolicy.isUnread(it) }
            currentChatTypeFilter != null -> visibleChats.filter { !it.isArchived && it.chatType == currentChatTypeFilter }
            else -> visibleChats.filter { !it.isArchived }
        }
    }

    private fun filterChatsForFoldersTab(visibleChats: List<ChatModel>): List<ChatModel> {
        val folders = telegramManager().chatFolders.value.filterNot { isFolderHidden(it.id) }
        val folderChatIdsMap = telegramManager().folderChatIds.value
        val folderModel =
            activeFolderId?.let { id -> folders.find { it.id == id } }
                ?: activeFolderFilter?.takeIf { it.isNotBlank() }?.let { title ->
                    folders.find { it.title.equals(title, ignoreCase = true) }
                }
        return when {
            folderModel != null ->
                com.teleflip.app.model.ChatFolderPolicy.filterAndSortForFolder(
                    allChats = visibleChats,
                    folder = folderModel,
                    serverFolderChatIds = folderChatIdsMap[folderModel.id].orEmpty(),
                )
            !activeFolderFilter.isNullOrBlank() ->
                visibleChats.filter { !it.isArchived && it.folderName.equals(activeFolderFilter, ignoreCase = true) }
            else ->
                com.teleflip.app.model.ChatFolderPolicy.filterForFoldersOverview(
                    allChats = visibleChats,
                    folders = folders,
                    folderChatIdsByFolderId = folderChatIdsMap,
                )
        }
    }

    fun applyChatFilterAndDebounce(
        filter: ChatType?,
        archivedMode: Boolean = false,
        foldersMode: Boolean = false,
        unreadMode: Boolean = false,
    ) {
        getTabDebounceJob()?.cancel()
        setTabDebounceJob(null)
        val tabChanged =
            filter != currentChatTypeFilter ||
                archivedMode != isArchivedTabSelected ||
                foldersMode != isFoldersTabSelected ||
                unreadMode != isUnreadTabSelected
        currentChatTypeFilter = filter
        isArchivedTabSelected = archivedMode
        isFoldersTabSelected = foldersMode
        isUnreadTabSelected = unreadMode
        if (tabChanged) {
            onTabChanged()
        }

        updateTabSelectionStates(filter, archivedMode, foldersMode, unreadMode)

        val allChats = telegramManager().chats.value
        updateUnreadTabBadge(allChats)
        updateEmptyStateText()
        scrollSelectedTabIntoView()

        val filtered = filterChatsForCurrentTab(allChats)
        getChatListAdapter()?.submitList(filtered)
        updateEmptyStateOrDebounce(filtered)
    }

    private fun updateTabSelectionStates(
        filter: ChatType?,
        archivedMode: Boolean,
        foldersMode: Boolean,
        unreadMode: Boolean,
    ) {
        val isTypeMode = !archivedMode && !foldersMode && !unreadMode
        AccessibilitySemantics.applyTabSelection(
            activity.findViewById(R.id.tab_all),
            isTypeMode && filter == null,
        )
        AccessibilitySemantics.applyTabSelection(
            activity.findViewById(R.id.tab_unread),
            unreadMode && !archivedMode && !foldersMode,
        )
        AccessibilitySemantics.applyTabSelection(
            activity.findViewById(R.id.tab_direct),
            isTypeMode && filter == ChatType.DIRECT,
        )
        AccessibilitySemantics.applyTabSelection(
            activity.findViewById(R.id.tab_groups),
            isTypeMode && filter == ChatType.GROUP,
        )
        AccessibilitySemantics.applyTabSelection(
            activity.findViewById(R.id.tab_channels),
            isTypeMode && filter == ChatType.CHANNEL,
        )
        AccessibilitySemantics.applyTabSelection(
            activity.findViewById(R.id.tab_bots),
            isTypeMode && filter == ChatType.BOT,
        )
        AccessibilitySemantics.applyTabSelection(
            activity.findViewById(R.id.tab_archived),
            archivedMode,
        )
        updateDynamicFolderTabSelections(foldersMode)
        ChatFolderTabs.applyTabSemantics(activity.findViewById(R.id.layout_tabs))
    }

    private fun updateDynamicFolderTabSelections(foldersMode: Boolean) {
        val tabFolders = activity.findViewById<TextView>(R.id.tab_folders)
        AccessibilitySemantics.applyTabSelection(
            tabFolders,
            foldersMode && activeFolderFilter.isNullOrBlank(),
        )
        val layoutTabs = activity.findViewById<LinearLayout>(R.id.layout_tabs)
        if (layoutTabs != null) {
            for (i in 0 until layoutTabs.childCount) {
                val child = layoutTabs.getChildAt(i)
                if (child.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG && child is TextView) {
                    AccessibilitySemantics.applyTabSelection(
                        child,
                        foldersMode && matchesActiveFolder(child),
                    )
                }
            }
        }
        val activeFilterLabel = activeFolderFilter?.takeIf { it.isNotBlank() }
        tabFolders?.text = if (activeFilterLabel != null) "📁 $activeFilterLabel" else "📁 Folders"
        tabFolders?.contentDescription = activeFilterLabel ?: "Folders"
    }

    private fun scrollSelectedTabIntoView() {
        val activeTabView = findSelectedTabView()
        val scrollTabs = activity.findViewById<android.widget.HorizontalScrollView>(R.id.scroll_tabs)
        if (scrollTabs != null && activeTabView != null) {
            scrollTabs.post {
                val targetScrollX = (activeTabView.left + activeTabView.right - scrollTabs.width) / 2
                scrollTabs.smoothScrollTo(targetScrollX.coerceAtLeast(0), 0)
            }
        }
    }

    private fun updateEmptyStateOrDebounce(filtered: List<ChatModel>) {
        val emptyView = activity.findViewById<View>(R.id.layout_empty_state)
        val progressView = activity.findViewById<View>(R.id.progress_chats)
        if (filtered.isNotEmpty()) {
            progressView?.visibility = View.GONE
            emptyView?.visibility = View.GONE
            return
        }
        val isLoading = telegramManager().chatListLoadState.value == LoadState.LOADING
        if (isLoading) {
            progressView?.visibility = View.VISIBLE
            emptyView?.visibility = View.GONE
        } else {
            progressView?.visibility = View.GONE
            emptyView?.visibility = View.VISIBLE
            if (!isTabViewFocused()) {
                findSelectedTabView()?.requestFocus()
            }
        }
    }
}
