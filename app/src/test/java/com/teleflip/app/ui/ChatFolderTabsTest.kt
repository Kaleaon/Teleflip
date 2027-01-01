// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderRules
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.FolderUnreadCount
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ChatFolderTabsTest {
    private lateinit var activity: MainActivity
    private lateinit var rootView: View
    private lateinit var telegramManager: TelegramManager

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val container = activity.findViewById<FrameLayout>(R.id.main_container)
        container.removeAllViews()
        rootView = LayoutInflater.from(activity).inflate(R.layout.view_chat_list, container, false)
        container.addView(rootView)
        telegramManager = TelegramManager(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun testHost(
        foldersSelected: Boolean = false,
        activeId: Int? = null,
        activeFilter: String? = null,
    ): ChatFolderTabsHost =
        object : ChatFolderTabsHost {
            override fun isFoldersTabSelected(): Boolean = foldersSelected

            override fun activeFolderId(): Int? = activeId

            override fun activeFolderFilter(): String? = activeFilter

            override fun selectFolder(
                folderId: Int,
                folderTitle: String,
            ) = Unit

            override fun selectTab(
                filter: ChatType?,
                archivedMode: Boolean,
                unreadMode: Boolean,
            ) = Unit

            override fun showFolderFilterMenu() = Unit
        }

    @Test
    fun formatFolderTabLabelAndContentDescriptionCoverZeroSingleMultipleAndOverflow() {
        assertEquals("📁 Work", ChatFolderTabs.formatFolderTabLabel("Work", 0))
        assertEquals("📁 Work (1)", ChatFolderTabs.formatFolderTabLabel("Work", 1))
        assertEquals("📁 Work (3)", ChatFolderTabs.formatFolderTabLabel("Work", 3))
        assertEquals("📁 Work (99)", ChatFolderTabs.formatFolderTabLabel("Work", 99))
        assertEquals("📁 Work (99+)", ChatFolderTabs.formatFolderTabLabel("Work", 100))

        assertEquals("Work folder", ChatFolderTabs.formatFolderTabContentDescription("Work", 0))
        assertEquals("Work folder, 1 unread chat", ChatFolderTabs.formatFolderTabContentDescription("Work", 1))
        assertEquals("Work folder, 3 unread chats", ChatFolderTabs.formatFolderTabContentDescription("Work", 3))
        assertEquals("Work folder, 99+ unread chats", ChatFolderTabs.formatFolderTabContentDescription("Work", 142))
    }

    @Test
    fun updateFolderUnreadBadgesUpdatesInPlaceWithoutDroppingFocus() {
        val tabs = ChatFolderTabs(activity, testHost())
        val folders =
            listOf(
                ChatFolderModel(id = 1, title = "Work"),
                ChatFolderModel(id = 2, title = "News"),
            )
        tabs.renderChatFolderTabs(
            rootView = rootView,
            folders = folders,
            unreadCounts = mapOf(1 to FolderUnreadCount(unreadCount = 2)),
        )

        val layoutTabs = rootView.findViewById<LinearLayout>(R.id.layout_tabs)
        val dynamicTabsBefore =
            (0 until layoutTabs.childCount)
                .map { layoutTabs.getChildAt(it) }
                .filter { it.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG }
                .map { it as TextView }

        assertEquals(2, dynamicTabsBefore.size)
        val workTab = dynamicTabsBefore[0]
        val newsTab = dynamicTabsBefore[1]
        assertEquals("📁 Work (2)", workTab.text.toString())
        assertEquals("Work folder, 2 unread chats", workTab.contentDescription.toString())
        assertEquals("📁 News", newsTab.text.toString())
        assertEquals("News folder", newsTab.contentDescription.toString())
        assertNull("Dynamic tabs must not attach OnFocusChangeListener", workTab.onFocusChangeListener)
        assertNull("Dynamic tabs must not attach OnFocusChangeListener", newsTab.onFocusChangeListener)

        // Focus Work tab and update unread counts in place
        workTab.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(workTab.hasFocus())

        tabs.updateFolderUnreadBadges(
            rootView = rootView,
            unreadCounts =
                mapOf(
                    1 to FolderUnreadCount(unreadCount = 120),
                    2 to FolderUnreadCount(unreadCount = 1),
                ),
        )

        val dynamicTabsAfter =
            (0 until layoutTabs.childCount)
                .map { layoutTabs.getChildAt(it) }
                .filter { it.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG }
                .map { it as TextView }

        assertSame("In-place update must not recreate tab views", workTab, dynamicTabsAfter[0])
        assertSame("In-place update must not recreate tab views", newsTab, dynamicTabsAfter[1])
        assertTrue("Focus must remain on the focused folder tab", workTab.hasFocus())
        assertEquals("📁 Work (99+)", workTab.text.toString())
        assertEquals("Work folder, 99+ unread chats", workTab.contentDescription.toString())
        assertEquals("📁 News (1)", newsTab.text.toString())
        assertEquals("News folder, 1 unread chat", newsTab.contentDescription.toString())

        // Fixed tabs must never receive unread badges
        assertFalse(rootView.findViewById<TextView>(R.id.tab_all).text.toString().contains("("))
        assertFalse(rootView.findViewById<TextView>(R.id.tab_direct).text.toString().contains("("))
        assertFalse(rootView.findViewById<TextView>(R.id.tab_archived).text.toString().contains("("))
    }

    @Test
    fun selectingBadgedDynamicFolderTabHighlightsActiveTabByFolderId() {
        val tabs = ChatFolderTabs(activity, testHost())
        val folders =
            listOf(
                ChatFolderModel(id = 10, title = "Work"),
                ChatFolderModel(id = 20, title = "Personal"),
            )
        telegramManager.setChatFoldersForTesting(folders)
        tabs.renderChatFolderTabs(
            rootView = rootView,
            folders = folders,
            unreadCounts =
                mapOf(
                    10 to FolderUnreadCount(unreadCount = 4),
                    20 to FolderUnreadCount(unreadCount = 7),
                ),
        )

        val filter =
            ChatListTabFilter(
                activity = activity,
                telegramManager = { telegramManager },
                isChatHidden = { false },
            )
        filter.activeFolderId = 10
        filter.activeFolderFilter = "Work"
        filter.applyChatFilterAndDebounce(filter = null, foldersMode = true)

        val layoutTabs = rootView.findViewById<LinearLayout>(R.id.layout_tabs)
        val dynamicTabs =
            (0 until layoutTabs.childCount)
                .map { layoutTabs.getChildAt(it) }
                .filter { it.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG }
                .map { it as TextView }

        assertEquals("📁 Work (4)", dynamicTabs[0].text.toString())
        assertTrue("Selected badged folder tab must remain highlighted by folder.id", dynamicTabs[0].isSelected)
        assertFalse("Unselected folder tab must not be highlighted", dynamicTabs[1].isSelected)
        assertEquals(10, telegramManager.getActiveFolderIdForTesting())
    }

    private fun createStateFlowForFolderTabsTest(
        container: FrameLayout,
        onRenderTabs: () -> Unit,
    ): TelegramStateFlow =
        TelegramStateFlow(
            activity = activity,
            stateA =
                TelegramStateStateA(
                    telegramManager = { telegramManager },
                    currentScreen = { Screen.CHAT_LIST },
                    setPendingRegisterFirstName = {},
                    setPendingRegisterLastName = {},
                    pendingTargetChatId = { 0L },
                    setPendingTargetChatId = {},
                    pendingOpenMissedCalls = { false },
                    setPendingOpenMissedCalls = {},
                    mainContainer = { container },
                ),
            stateB =
                TelegramStateStateB(
                    isFoldersTabSelected = { false },
                    activeFolderId = { null },
                    setActiveFolderId = {},
                    setActiveFolderFilter = {},
                    activeChat = { null },
                    setActiveChat = {},
                    chatListAdapter = { null },
                    rvChats = { null },
                    focusedChatId = { null },
                ),
            stateC =
                TelegramStateStateC(
                    setFocusedChatId = {},
                    tabDebounceJob = { null },
                    messageAdapter = { null },
                    rvMessages = { null },
                    etComposeInput = { null },
                    focusedMessageId = { null },
                    pendingTargetMessageId = { null },
                    setPendingTargetMessageId = {},
                    initialConversationScrollDone = { true },
                ),
            stateD =
                TelegramStateStateD(
                    setInitialConversationScrollDone = {},
                    lastAutoLoadedOldestMsgId = { 0L },
                    setLastAutoLoadedOldestMsgId = {},
                    lastHandledCallId = { null },
                    setLastHandledCallId = {},
                ),
            actionsA =
                TelegramStateActionsA(
                    showLoginScreen = {},
                    openConversation = {},
                    showCallsScreen = {},
                    showChatListScreen = {},
                    showToast = { _, _ -> },
                    updateLoginConnectionState = {},
                    updateLoginProgressState = {},
                    loginStatusOwnedByAuthState = { false },
                    visibleFolders = { it },
                ),
            actionsB =
                TelegramStateActionsB(
                    renderChatFolderTabs = { _, _ -> onRenderTabs() },
                    applyChatFilterAndDebounce = { _, _, _ -> },
                    startSlowModeTicker = {},
                    filterChatsForCurrentTab = { it },
                    isTabViewFocused = { false },
                    updatePinnedMessageBanner = { _, _ -> },
                    markVisibleConversationRead = {},
                    updateInCallUI = {},
                    showInCallScreen = {},
                ),
            actionsC = TelegramStateActionsC(updateActiveCallOverlay = {}, restoreCurrentScreenSoftkeys = {}),
            siblings =
                TelegramStateSiblings(
                    sessionBackupDialogs = { mock(SessionBackupDialogs::class.java) },
                    selfUpdateReportFlow = { mock(SelfUpdateReportFlow::class.java) },
                    shareDeepLinkDialogs = { mock(ShareDeepLinkDialogs::class.java) },
                    chatFolderTabs = { mock(ChatFolderTabs::class.java) },
                    chatFolderAppearanceDialogs = { mock(ChatFolderAppearanceDialogs::class.java) },
                    undoFlow = { mock(UndoFlow::class.java) },
                    pendingUndoController = { mock(PendingActionUndoController::class.java) },
                    inCallScreen = { mock(InCallScreen::class.java) },
                ),
        )

    @Test
    fun handleChatFoldersSkipsTabRebuildWhenOnlyNonTabMetadataChanges() {
        val container = activity.findViewById<FrameLayout>(R.id.main_container)
        var renderCalls = 0
        val stateFlow = createStateFlowForFolderTabsTest(container) { renderCalls++ }

        val initialFolders =
            listOf(
                ChatFolderModel(id = 1, title = "Work", colorId = 2, iconName = "Custom", isShareable = false),
                ChatFolderModel(id = 2, title = "News", colorId = -1, iconName = "", isShareable = true),
            )
        stateFlow.handleChatFolders(initialFolders)
        assertEquals("Initial folder list should render tabs once", 1, renderCalls)

        // Hydrating non-tab fields (rules, included/excluded/pinned chat IDs, hasMyInviteLinks) must NOT rebuild tabs.
        val hydratedFolders =
            listOf(
                initialFolders[0].copy(
                    includedChatIds = setOf(101L, 102L),
                    excludedChatIds = setOf(201L),
                    pinnedChatIds = listOf(101L),
                    rules = ChatFolderRules(includeGroups = true, excludeMuted = true),
                    hasMyInviteLinks = true,
                ),
                initialFolders[1].copy(
                    includedChatIds = setOf(301L),
                    rules = ChatFolderRules(includeChannels = true),
                ),
            )
        stateFlow.handleChatFolders(hydratedFolders)
        assertEquals("Metadata-only changes must not rebuild dynamic folder tabs", 1, renderCalls)

        // Changing a tab-visible field (title, colorId, iconName, isShareable, or order) MUST rebuild tabs.
        stateFlow.handleChatFolders(listOf(hydratedFolders[0].copy(title = "Work HQ"), hydratedFolders[1]))
        assertEquals("Tab-visible title change must rebuild tabs", 2, renderCalls)

        stateFlow.handleChatFolders(listOf(hydratedFolders[1], hydratedFolders[0].copy(title = "Work HQ")))
        assertEquals("Folder reorder must rebuild tabs", 3, renderCalls)
    }
}
