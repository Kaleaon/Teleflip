package com.teleflip.app.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.FolderUnreadCount

/** Host seams back into `MainActivity` for [ChatFolderTabs]. */
interface ChatFolderTabsHost {
    fun isFoldersTabSelected(): Boolean

    fun activeFolderId(): Int?

    fun activeFolderFilter(): String?

    fun selectFolder(
        folderId: Int,
        folderTitle: String,
    )

    fun selectTab(
        filter: ChatType?,
        archivedMode: Boolean,
        unreadMode: Boolean = false,
    )

    fun showFolderFilterMenu()
}

/**
 * Chat-list tab strip: dynamic folder tabs, the left/right focus
 * chain across visible tabs, and the fixed tabs' click wiring.
 * Extracted verbatim from `MainActivity` (CODE-01 slice 31);
 * filter/folder state and filter application stay in
 * `MainActivity` behind [ChatFolderTabsHost]. Deliberately no
 * focus-change listeners (1.0.8 bug (i)) — see `setupTabs`.
 */
class ChatFolderTabs(
    private val activity: AppCompatActivity,
    private val host: ChatFolderTabsHost,
) {
    private fun dpToPx(dp: Int): Int {
        return (dp * activity.resources.displayMetrics.density).toInt()
    }

    private fun isFolderCurrentlySelected(folder: ChatFolderModel): Boolean =
        host.isFoldersTabSelected() &&
            (
                host.activeFolderId() == folder.id ||
                    (
                        host.activeFolderId() == null &&
                            host.activeFolderFilter().equals(folder.title, ignoreCase = true)
                    )
            )

    fun renderChatFolderTabs(
        rootView: View,
        folders: List<ChatFolderModel>,
        unreadCounts: Map<Int, FolderUnreadCount> = emptyMap(),
    ) {
        val layoutTabs = rootView.findViewById<LinearLayout>(R.id.layout_tabs) ?: return
        val tabArchived = rootView.findViewById<View>(R.id.tab_archived) ?: return
        val tabFolders = rootView.findViewById<View>(R.id.tab_folders)

        for (i in layoutTabs.childCount - 1 downTo 0) {
            val child = layoutTabs.getChildAt(i)
            if (child.tag == DYNAMIC_FOLDER_TAB_TAG) {
                layoutTabs.removeViewAt(i)
            }
        }

        var insertIdx = layoutTabs.indexOfChild(tabArchived)
        if (insertIdx < 0) insertIdx = layoutTabs.childCount

        if (folders.isNotEmpty()) {
            tabFolders?.visibility = View.GONE
        } else {
            tabFolders?.visibility = View.VISIBLE
        }

        folders.forEach { folder ->
            val unread = unreadCounts[folder.id]?.unreadCount ?: 0
            val tabView =
                TextView(activity).apply {
                    id = View.generateViewId()
                    tag = DYNAMIC_FOLDER_TAB_TAG
                    setTag(R.id.tag_folder_tab_id, folder.id)
                    setTag(R.id.tag_folder_tab_title, folder.title)
                    text = formatFolderTabLabel(folder.title, unread)
                    contentDescription = formatFolderTabContentDescription(folder.title, unread)
                    setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextPrimary))
                    textSize = 13f
                    gravity = android.view.Gravity.CENTER
                    minWidth = dpToPx(48)
                    minHeight = dpToPx(48)
                    setPadding(dpToPx(12), dpToPx(4), dpToPx(12), dpToPx(4))
                    background = ContextCompat.getDrawable(context, R.drawable.bg_tab_indicator)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    AccessibilitySemantics.applyTabSelection(this, isFolderCurrentlySelected(folder))

                    setOnClickListener {
                        if (isFolderCurrentlySelected(folder)) {
                            host.showFolderFilterMenu()
                        } else {
                            host.selectFolder(folder.id, folder.title)
                        }
                    }

                    // No OnFocusChangeListener here either (1.0.8 bug (i)):
                    // focus gain must not change the filter — see setupTabs.
                }

            val lp =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginEnd = dpToPx(6)
                }

            layoutTabs.addView(tabView, insertIdx, lp)
            insertIdx++
        }

        relinkTabFocusChain(layoutTabs)
        applyTabSemantics(layoutTabs)
    }

    /**
     * Updates dynamic folder tab unread badges and accessibility labels in place
     * without removing or recreating tab views, preserving D-pad focus.
     */
    fun updateFolderUnreadBadges(
        rootView: View,
        unreadCounts: Map<Int, FolderUnreadCount>,
    ) {
        val layoutTabs = rootView.findViewById<LinearLayout>(R.id.layout_tabs) ?: return
        for (i in 0 until layoutTabs.childCount) {
            val child = layoutTabs.getChildAt(i)
            if (child.tag == DYNAMIC_FOLDER_TAB_TAG && child is TextView) {
                val folderId = child.getTag(R.id.tag_folder_tab_id) as? Int ?: continue
                val folderTitle = child.getTag(R.id.tag_folder_tab_title) as? String ?: continue
                val unread = unreadCounts[folderId]?.unreadCount ?: 0
                val newLabel = formatFolderTabLabel(folderTitle, unread)
                val newDesc = formatFolderTabContentDescription(folderTitle, unread)
                if (child.text.toString() != newLabel) {
                    child.text = newLabel
                }
                if (child.contentDescription?.toString() != newDesc) {
                    child.contentDescription = newDesc
                }
            }
        }
    }

    /**
     * Updates the built-in Unread tab label and accessibility description in place
     * without disturbing D-pad focus.
     */
    fun updateUnreadTabBadge(
        rootView: View,
        unreadCount: Int,
    ) {
        val tabUnread = rootView.findViewById<TextView>(R.id.tab_unread) ?: return
        val newLabel = formatUnreadTabLabel(unreadCount)
        val newDesc = formatUnreadTabContentDescription(unreadCount)
        if (tabUnread.text.toString() != newLabel) {
            tabUnread.text = newLabel
        }
        if (tabUnread.contentDescription?.toString() != newDesc) {
            tabUnread.contentDescription = newDesc
        }
    }

    companion object {
        const val DYNAMIC_FOLDER_TAB_TAG = "dynamic_folder_tab"
        const val MAX_DISPLAY_UNREAD = 99

        fun formatUnreadTabLabel(unreadCount: Int): String =
            when {
                unreadCount <= 0 -> "Unread"
                unreadCount > MAX_DISPLAY_UNREAD -> "Unread ($MAX_DISPLAY_UNREAD+)"
                else -> "Unread ($unreadCount)"
            }

        fun formatUnreadTabContentDescription(unreadCount: Int): String =
            when {
                unreadCount <= 0 -> "Unread, no unread chats"
                unreadCount == 1 -> "Unread, 1 unread chat"
                unreadCount > MAX_DISPLAY_UNREAD -> "Unread, $MAX_DISPLAY_UNREAD+ unread chats"
                else -> "Unread, $unreadCount unread chats"
            }

        fun formatFolderTabLabel(
            title: String,
            unreadCount: Int,
        ): String =
            when {
                unreadCount <= 0 -> "📁 $title"
                unreadCount > MAX_DISPLAY_UNREAD -> "📁 $title ($MAX_DISPLAY_UNREAD+)"
                else -> "📁 $title ($unreadCount)"
            }

        fun formatFolderTabContentDescription(
            title: String,
            unreadCount: Int,
        ): String =
            when {
                unreadCount <= 0 -> "$title folder"
                unreadCount == 1 -> "$title folder, 1 unread chat"
                unreadCount > MAX_DISPLAY_UNREAD -> "$title folder, $MAX_DISPLAY_UNREAD+ unread chats"
                else -> "$title folder, $unreadCount unread chats"
            }

        fun applyTabSemantics(layoutTabs: LinearLayout?) {
            layoutTabs ?: return
            val visibleTabs = mutableListOf<View>()
            for (i in 0 until layoutTabs.childCount) {
                val child = layoutTabs.getChildAt(i)
                if (child.visibility == View.VISIBLE) {
                    visibleTabs.add(child)
                }
            }
            AccessibilitySemantics.applyTabContainer(layoutTabs, visibleTabs.size)
            for (index in visibleTabs.indices) {
                val tab = visibleTabs[index]
                val fallbackLabel =
                    when {
                        tab.id == R.id.tab_archived && tab.contentDescription.isNullOrBlank() -> "Archive"
                        tab.id == R.id.tab_folders && tab.contentDescription.isNullOrBlank() -> "Folders"
                        else -> null
                    }
                AccessibilitySemantics.applyTabRole(
                    view = tab,
                    selected = tab.isSelected,
                    index = index,
                    label = fallbackLabel,
                )
            }
        }
    }

    private fun relinkTabFocusChain(layoutTabs: LinearLayout) {
        val visibleTabs = mutableListOf<View>()
        for (i in 0 until layoutTabs.childCount) {
            val child = layoutTabs.getChildAt(i)
            if (child.visibility == View.VISIBLE) {
                visibleTabs.add(child)
            }
        }
        if (visibleTabs.isEmpty()) return

        for (i in visibleTabs.indices) {
            val current = visibleTabs[i]
            val prev = visibleTabs[(i - 1 + visibleTabs.size) % visibleTabs.size]
            val next = visibleTabs[(i + 1) % visibleTabs.size]

            current.nextFocusLeftId = prev.id
            current.nextFocusRightId = next.id
            current.nextFocusDownId = R.id.rv_chats
        }
    }

    fun setupTabs(rootView: View) {
        val tabAll = rootView.findViewById<TextView>(R.id.tab_all)
        val tabUnread = rootView.findViewById<TextView>(R.id.tab_unread)
        val tabDirect = rootView.findViewById<TextView>(R.id.tab_direct)
        val tabGroups = rootView.findViewById<TextView>(R.id.tab_groups)
        val tabChannels = rootView.findViewById<TextView>(R.id.tab_channels)
        val tabBots = rootView.findViewById<TextView>(R.id.tab_bots)
        val tabFolders = rootView.findViewById<TextView>(R.id.tab_folders)
        val tabArchived = rootView.findViewById<TextView>(R.id.tab_archived)

        tabAll?.setOnClickListener { host.selectTab(null, archivedMode = false) }
        tabUnread?.setOnClickListener { host.selectTab(null, archivedMode = false, unreadMode = true) }
        tabDirect?.setOnClickListener { host.selectTab(ChatType.DIRECT, archivedMode = false) }
        tabGroups?.setOnClickListener { host.selectTab(ChatType.GROUP, archivedMode = false) }
        tabChannels?.setOnClickListener { host.selectTab(ChatType.CHANNEL, archivedMode = false) }
        tabBots?.setOnClickListener { host.selectTab(ChatType.BOT, archivedMode = false) }
        tabFolders?.setOnClickListener { host.showFolderFilterMenu() }
        tabArchived?.setOnClickListener { host.selectTab(null, archivedMode = true) }

        // Deliberately NO OnFocusChangeListener on any tab (Joe-reported
        // 1.0.8 bug (i)): a tab gaining focus must not change the filter.
        // Cycling the filter from the list swaps the list contents, the
        // focused chat item is detached by the DiffUtil swap, and the
        // framework restores focus onto a tab — the old listeners then
        // re-applied that tab's filter (in practice All) and the view
        // snapped straight back. Only explicit actions change the filter:
        // click above, Center, and cycleTabs in dispatchKeyEvent.
    }
}
