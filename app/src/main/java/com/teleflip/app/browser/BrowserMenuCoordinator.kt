// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.StatusMessageDispatcher

/** Logical groups for browser LSK menu entries and single-level category submenus. */
enum class BrowserMenuGroup {
    STOP_LOADING,
    OPEN_EXTERNAL,
    PAGE_AND_SHARE,
    DISPLAY_AND_ZOOM,
    PRIVACY_AND_DATA,
    FONTS_AND_LAYOUT,
    SCROLLBARS,
    PAGE_ERRORS,
}

/** Activity callbacks needed by [BrowserMenuCoordinator] to build the browser LSK menu. */
data class BrowserMenuCallbacks(
    val currentPageUrl: () -> String?,
    val currentTitle: () -> String,
    val onReload: () -> Unit,
    val onShowBookmarks: () -> Unit,
    val onShowHistory: () -> Unit,
    val onClose: () -> Unit,
    val onEditAddress: () -> Unit,
    val onToggleReaderMode: () -> Unit,
    val onToggleLinkMode: () -> Unit,
)

/**
 * Assembles the browser LSK root menu and its five single-level category submenus
 * outside [BrowserActivity] so the Activity stays under Detekt's LargeClass limit.
 *
 * Page 1 of the root menu holds core navigation and daily actions (Stop loading,
 * Back, Forward, Reload, Bookmarks, History, Add/Remove bookmark, Close). Page 2
 * holds secondary daily tools and the five category submenus (or direct zoom and
 * page-error entries in Mini App sessions where `allowModes` is false).
 */
class BrowserMenuCoordinator(
    private val activity: Activity,
    private val miniAppSession: Boolean,
    private val miniAppBridge: MiniAppBridgeController?,
    private val modeControllers: BrowserModeControllers,
    private val lightModeController: BrowserLightModeController,
    private val findController: BrowserFindController,
    private val zoomController: BrowserZoomController,
    private val callbacks: BrowserMenuCallbacks,
) {
    /** Opens the root browser LSK menu. */
    fun showRootMenu() {
        OptionsMenuDialog(
            activity,
            activity.getString(R.string.browser_menu_title),
            buildRootOptions(),
        ).show()
    }

    /** Builds the root browser menu options in keypad page order. */
    internal fun buildRootOptions(): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        miniAppBridge?.addMenuEntry(options)

        // Page 1: core navigation and daily actions.
        modeControllers.addMenuEntries(BrowserMenuGroup.STOP_LOADING, options)
        modeControllers.addNavMenuEntries(options, callbacks.onReload)
        modeControllers.addMenuEntries(BrowserMenuGroup.OPEN_EXTERNAL, options)
        options.add(MenuOption(options.size + 1, "📑 Bookmarks") { callbacks.onShowBookmarks() })
        options.add(MenuOption(options.size + 1, "🕘 History") { callbacks.onShowHistory() })
        addBookmarkToggleOption(options)
        options.add(MenuOption(options.size + 1, "✖ Close") { callbacks.onClose() })

        // Page 2: secondary daily tools and category submenus.
        if (!miniAppSession) {
            options.add(MenuOption(options.size + 1, "✏️ Edit address") { callbacks.onEditAddress() })
        }
        findController.addMenuEntry(options)
        options.add(MenuOption(options.size + 1, "📖 Reader mode") { callbacks.onToggleReaderMode() })
        options.add(MenuOption(options.size + 1, "🔗 Toggle link mode") { callbacks.onToggleLinkMode() })
        lightModeController.addMenuEntry(options)

        if (modeControllers.allowModes) {
            addSubmenuEntries(options)
        } else {
            zoomController.addMenuEntries(options)
            modeControllers.addMenuEntries(BrowserMenuGroup.PAGE_ERRORS, options)
        }
        return options
    }

    /** Builds the options for one single-level category submenu. */
    internal fun buildSubmenuOptions(group: BrowserMenuGroup): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        when (group) {
            BrowserMenuGroup.DISPLAY_AND_ZOOM -> {
                zoomController.addMenuEntries(options)
                modeControllers.addMenuEntries(group, options)
            }
            BrowserMenuGroup.PRIVACY_AND_DATA -> {
                addSearchEngineOption(options)
                modeControllers.addMenuEntries(group, options)
            }
            BrowserMenuGroup.STOP_LOADING,
            BrowserMenuGroup.OPEN_EXTERNAL,
            BrowserMenuGroup.PAGE_AND_SHARE,
            BrowserMenuGroup.FONTS_AND_LAYOUT,
            BrowserMenuGroup.SCROLLBARS,
            BrowserMenuGroup.PAGE_ERRORS,
            -> modeControllers.addMenuEntries(group, options)
        }
        return options
    }

    private fun addSubmenuEntries(options: MutableList<MenuOption>) {
        addSubmenuOption(options, "📄", BrowserMenuGroup.PAGE_AND_SHARE)
        addSubmenuOption(options, "🖥️", BrowserMenuGroup.DISPLAY_AND_ZOOM)
        addSubmenuOption(options, "🔒", BrowserMenuGroup.PRIVACY_AND_DATA)
        addSubmenuOption(options, "🔤", BrowserMenuGroup.FONTS_AND_LAYOUT)
        addSubmenuOption(options, "↕", BrowserMenuGroup.SCROLLBARS)
    }

    private fun addSubmenuOption(
        options: MutableList<MenuOption>,
        icon: String,
        group: BrowserMenuGroup,
    ) {
        val title = submenuTitle(group)
        options.add(
            MenuOption(options.size + 1, "$icon $title") {
                showSubmenu(group)
            },
        )
    }

    private fun showSubmenu(group: BrowserMenuGroup) {
        OptionsMenuDialog(
            activity,
            submenuTitle(group),
            buildSubmenuOptions(group),
            onCancel = { showRootMenu() },
        ).show()
    }

    private fun submenuTitle(group: BrowserMenuGroup): String =
        when (group) {
            BrowserMenuGroup.PAGE_AND_SHARE -> activity.getString(R.string.browser_menu_page_and_share)
            BrowserMenuGroup.DISPLAY_AND_ZOOM -> activity.getString(R.string.browser_menu_display_and_zoom)
            BrowserMenuGroup.PRIVACY_AND_DATA -> activity.getString(R.string.browser_menu_privacy_and_data)
            BrowserMenuGroup.FONTS_AND_LAYOUT -> activity.getString(R.string.browser_menu_fonts_and_layout)
            BrowserMenuGroup.SCROLLBARS -> activity.getString(R.string.browser_menu_scrollbars)
            BrowserMenuGroup.STOP_LOADING,
            BrowserMenuGroup.OPEN_EXTERNAL,
            BrowserMenuGroup.PAGE_ERRORS,
            -> activity.getString(R.string.browser_menu_title)
        }

    private fun addBookmarkToggleOption(options: MutableList<MenuOption>) {
        val pageUrl = callbacks.currentPageUrl() ?: return
        val bookmarked = BrowserStorage.isBookmarked(activity, pageUrl)
        options.add(
            MenuOption(options.size + 1, if (bookmarked) "🔖 Remove bookmark" else "🔖 Add bookmark") {
                if (bookmarked) {
                    BrowserStorage.removeBookmark(activity, pageUrl)
                    StatusMessageDispatcher.showStatus(activity, activity.getString(R.string.browser_bookmark_removed))
                } else {
                    BrowserStorage.addBookmark(activity, BrowserEntry(pageUrl, callbacks.currentTitle()))
                    StatusMessageDispatcher.showStatus(activity, activity.getString(R.string.browser_bookmark_added))
                }
            },
        )
    }

    private fun addSearchEngineOption(options: MutableList<MenuOption>) {
        options.add(
            MenuOption(options.size + 1, "🔎 Search: ${BrowserStorage.getSearchEngine(activity).label}") {
                BrowserSearchEnginePicker.show(activity)
            },
        )
    }
}
