package com.teleflip.app.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
) {
    var currentChatTypeFilter: ChatType? = null
    var isArchivedTabSelected: Boolean = false
    var isFoldersTabSelected: Boolean = false
    var activeFolderId: Int? = null
    var activeFolderFilter: String? = null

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

    fun isTabView(view: View): Boolean =
        when (view.id) {
            R.id.tab_all,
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
            isFoldersTabSelected -> {
                val folders = telegramManager().chatFolders.value.filterNot { isFolderHidden(it.id) }
                val folderChatIdsMap = telegramManager().folderChatIds.value
                val folderModel =
                    activeFolderId?.let { id -> folders.find { it.id == id } }
                        ?: activeFolderFilter?.takeIf { it.isNotBlank() }?.let { title ->
                            folders.find { it.title.equals(title, ignoreCase = true) }
                        }
                when {
                    folderModel != null ->
                        com.teleflip.app.model.ChatFolderPolicy.filterAndSortForFolder(
                            allChats = visibleChats,
                            folder = folderModel,
                            serverFolderChatIds = folderChatIdsMap[folderModel.id].orEmpty(),
                        )
                    !activeFolderFilter.isNullOrBlank() ->
                        visibleChats.filter { !it.isArchived && it.folderName.equals(activeFolderFilter, ignoreCase = true) }
                    else ->
                        visibleChats.filter { chat ->
                            chat.folderName.isNotBlank() ||
                                folders.any { folder ->
                                    com.teleflip.app.model.ChatFolderPolicy.isChatInFolder(
                                        chat = chat,
                                        folder = folder,
                                        serverFolderChatIds = folderChatIdsMap[folder.id].orEmpty(),
                                    )
                                }
                        }
                }
            }
            currentChatTypeFilter != null -> visibleChats.filter { !it.isArchived && it.chatType == currentChatTypeFilter }
            else -> visibleChats.filter { !it.isArchived }
        }
    }

    fun applyChatFilterAndDebounce(
        filter: ChatType?,
        archivedMode: Boolean = false,
        foldersMode: Boolean = false,
    ) {
        getTabDebounceJob()?.cancel()
        setTabDebounceJob(null)
        currentChatTypeFilter = filter
        isArchivedTabSelected = archivedMode
        isFoldersTabSelected = foldersMode

        val tabAll = activity.findViewById<TextView>(R.id.tab_all)
        val tabDirect = activity.findViewById<TextView>(R.id.tab_direct)
        val tabGroups = activity.findViewById<TextView>(R.id.tab_groups)
        val tabChannels = activity.findViewById<TextView>(R.id.tab_channels)
        val tabBots = activity.findViewById<TextView>(R.id.tab_bots)
        val tabFolders = activity.findViewById<TextView>(R.id.tab_folders)
        val tabArchived = activity.findViewById<TextView>(R.id.tab_archived)

        tabAll?.isSelected = (filter == null && !archivedMode && !foldersMode)
        tabDirect?.isSelected = (filter == ChatType.DIRECT && !archivedMode && !foldersMode)
        tabGroups?.isSelected = (filter == ChatType.GROUP && !archivedMode && !foldersMode)
        tabChannels?.isSelected = (filter == ChatType.CHANNEL && !archivedMode && !foldersMode)
        tabBots?.isSelected = (filter == ChatType.BOT && !archivedMode && !foldersMode)
        tabFolders?.isSelected = (foldersMode && activeFolderFilter.isNullOrBlank())
        tabArchived?.isSelected = archivedMode

        val layoutTabs = activity.findViewById<LinearLayout>(R.id.layout_tabs)
        if (layoutTabs != null) {
            for (i in 0 until layoutTabs.childCount) {
                val child = layoutTabs.getChildAt(i)
                if (child.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG && child is TextView) {
                    child.isSelected = foldersMode && matchesActiveFolder(child)
                }
            }
        }

        tabFolders?.text = if (!activeFolderFilter.isNullOrBlank()) "📁 $activeFolderFilter" else "📁 Folders"

        val activeTabView = findSelectedTabView()
        val scrollTabs = activity.findViewById<android.widget.HorizontalScrollView>(R.id.scroll_tabs)
        if (scrollTabs != null && activeTabView != null) {
            scrollTabs.post {
                val targetScrollX = (activeTabView.left + activeTabView.right - scrollTabs.width) / 2
                scrollTabs.smoothScrollTo(targetScrollX.coerceAtLeast(0), 0)
            }
        }

        val allChats = telegramManager().chats.value
        val filtered = filterChatsForCurrentTab(allChats)
        getChatListAdapter()?.submitList(filtered)

        val emptyView = activity.findViewById<View>(R.id.layout_empty_state)
        val progressView = activity.findViewById<View>(R.id.progress_chats)

        if (filtered.isNotEmpty()) {
            progressView?.visibility = View.GONE
            emptyView?.visibility = View.GONE
        } else {
            progressView?.visibility = View.VISIBLE
            emptyView?.visibility = View.GONE

            setTabDebounceJob(
                activity.lifecycleScope.launch {
                    kotlinx.coroutines.delay(200)
                    val reCheckedChats = telegramManager().chats.value
                    val reCheckedFiltered = filterChatsForCurrentTab(reCheckedChats)
                    if (reCheckedFiltered.isEmpty()) {
                        activity.findViewById<View>(R.id.progress_chats)?.visibility = View.GONE
                        activity.findViewById<View>(R.id.layout_empty_state)?.visibility = View.VISIBLE
                    } else {
                        activity.findViewById<View>(R.id.progress_chats)?.visibility = View.GONE
                        activity.findViewById<View>(R.id.layout_empty_state)?.visibility = View.GONE
                    }
                },
            )
        }
    }
}
