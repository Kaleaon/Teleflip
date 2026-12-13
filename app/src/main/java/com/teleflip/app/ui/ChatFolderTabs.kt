package com.teleflip.app.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatType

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
                    host.activeFolderFilter().equals(folder.title, ignoreCase = true)
            )

    fun renderChatFolderTabs(
        rootView: View,
        folders: List<ChatFolderModel>,
    ) {
        val layoutTabs = rootView.findViewById<LinearLayout>(R.id.layout_tabs) ?: return
        val tabArchived = rootView.findViewById<View>(R.id.tab_archived) ?: return
        val tabFolders = rootView.findViewById<View>(R.id.tab_folders)

        for (i in layoutTabs.childCount - 1 downTo 0) {
            val child = layoutTabs.getChildAt(i)
            if (child.tag == "dynamic_folder_tab") {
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
            val tabView =
                TextView(activity).apply {
                    id = View.generateViewId()
                    tag = "dynamic_folder_tab"
                    setTag(R.id.tab_folders, folder.id)
                    text = "📁 ${folder.title}"
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 13f
                    gravity = android.view.Gravity.CENTER
                    minWidth = dpToPx(48)
                    minHeight = dpToPx(48)
                    setPadding(dpToPx(12), dpToPx(4), dpToPx(12), dpToPx(4))
                    background = ContextCompat.getDrawable(context, R.drawable.bg_tab_indicator)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isSelected = isFolderCurrentlySelected(folder)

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
        val tabDirect = rootView.findViewById<TextView>(R.id.tab_direct)
        val tabGroups = rootView.findViewById<TextView>(R.id.tab_groups)
        val tabChannels = rootView.findViewById<TextView>(R.id.tab_channels)
        val tabBots = rootView.findViewById<TextView>(R.id.tab_bots)
        val tabFolders = rootView.findViewById<TextView>(R.id.tab_folders)
        val tabArchived = rootView.findViewById<TextView>(R.id.tab_archived)

        tabAll?.setOnClickListener { host.selectTab(null, archivedMode = false) }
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
