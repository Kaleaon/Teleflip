// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class CustomFolderTabDpadTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var rootView: View
    private lateinit var tabFilter: ChatListTabFilter

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        rootView = LayoutInflater.from(activity).inflate(R.layout.view_chat_list, null)
        activity.setContentView(rootView)
        val mockTm = mock(TelegramManager::class.java)
        tabFilter =
            ChatListTabFilter(
                activity = activity,
                telegramManager = { mockTm },
                isChatHidden = { false },
            )
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
    }

    private fun createFolderTabs(
        onSelectFolder: (Int, String) -> Unit = { _, _ -> },
        onShowMenu: () -> Unit = {},
    ): ChatFolderTabs =
        ChatFolderTabs(
            activity = activity,
            host =
                object : ChatFolderTabsHost {
                    override fun isFoldersTabSelected(): Boolean = tabFilter.isFoldersTabSelected

                    override fun activeFolderId(): Int? = tabFilter.activeFolderId

                    override fun activeFolderFilter(): String? = tabFilter.activeFolderFilter

                    override fun selectFolder(
                        folderId: Int,
                        folderTitle: String,
                    ) {
                        tabFilter.isFoldersTabSelected = true
                        tabFilter.activeFolderId = folderId
                        tabFilter.activeFolderFilter = folderTitle
                        onSelectFolder(folderId, folderTitle)
                    }

                    override fun selectTab(
                        filter: ChatType?,
                        archivedMode: Boolean,
                        unreadMode: Boolean,
                    ) {
                        tabFilter.currentChatTypeFilter = filter
                        tabFilter.isArchivedTabSelected = archivedMode
                        tabFilter.isUnreadTabSelected = unreadMode
                        tabFilter.isFoldersTabSelected = false
                        tabFilter.activeFolderId = null
                        tabFilter.activeFolderFilter = null
                    }

                    override fun showFolderFilterMenu() {
                        onShowMenu()
                    }
                },
        )

    private fun dynamicTabs(): List<TextView> {
        val layoutTabs = rootView.findViewById<LinearLayout>(R.id.layout_tabs)
        return (0 until layoutTabs.childCount)
            .map { layoutTabs.getChildAt(it) }
            .filter { it.tag == "dynamic_folder_tab" }
            .filterIsInstance<TextView>()
    }

    @Test
    fun isTabViewIdentifiesStaticAndDynamicTabsAndRejectsChatList() {
        val folders = listOf(ChatFolderModel(id = 10, title = "Work"))
        createFolderTabs().renderChatFolderTabs(rootView, folders)

        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_all)))
        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_unread)))
        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_direct)))
        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_groups)))
        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_channels)))
        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_bots)))
        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_folders)))
        assertTrue(tabFilter.isTabView(rootView.findViewById(R.id.tab_archived)))
        assertTrue(tabFilter.isTabView(dynamicTabs().first()))
        assertFalse(tabFilter.isTabView(rootView.findViewById(R.id.rv_chats)))
    }

    @Test
    fun findSelectedTabViewMatchesDynamicFolderAndSkipsHiddenStaticTab() {
        val folders =
            listOf(
                ChatFolderModel(id = 10, title = "Work"),
                ChatFolderModel(id = 20, title = "Family"),
            )
        createFolderTabs().renderChatFolderTabs(rootView, folders)
        assertEquals(View.GONE, rootView.findViewById<View>(R.id.tab_folders).visibility)

        val tabs = dynamicTabs()
        assertEquals(2, tabs.size)

        // Matches by folder ID
        tabFilter.isFoldersTabSelected = true
        tabFilter.activeFolderId = 20
        tabFilter.activeFolderFilter = "Family"
        assertSame(tabs[1], tabFilter.findSelectedTabView())

        // "All Folder Chats" (activeFolderId == null) falls back to first visible dynamic folder tab
        tabFilter.activeFolderId = null
        tabFilter.activeFolderFilter = null
        assertSame(tabs[0], tabFilter.findSelectedTabView())

        // Deleted folder falls back cleanly to tab_all instead of hidden tab_folders
        tabFilter.activeFolderId = 999
        tabFilter.activeFolderFilter = "Deleted"
        assertSame(rootView.findViewById<View>(R.id.tab_all), tabFilter.findSelectedTabView())
    }

    @Test
    fun findSelectedTabViewUsesStaticFoldersTabWhenNoCustomFoldersExist() {
        createFolderTabs().renderChatFolderTabs(rootView, emptyList())
        val tabFolders = rootView.findViewById<View>(R.id.tab_folders)
        assertEquals(View.VISIBLE, tabFolders.visibility)

        tabFilter.isFoldersTabSelected = true
        tabFilter.activeFolderId = null
        tabFilter.activeFolderFilter = null
        assertSame(tabFolders, tabFilter.findSelectedTabView())
    }

    @Test
    fun clickingDynamicFolderTabSelectsWhenUnselectedAndOpensMenuWhenAlreadySelected() {
        val selectedCalls = mutableListOf<Pair<Int, String>>()
        var menuOpenCount = 0
        val folders =
            listOf(
                ChatFolderModel(id = 10, title = "Work"),
                ChatFolderModel(id = 20, title = "Family"),
            )
        createFolderTabs(
            onSelectFolder = { id, title -> selectedCalls.add(id to title) },
            onShowMenu = { menuOpenCount++ },
        ).renderChatFolderTabs(rootView, folders)

        val workTab = dynamicTabs()[0]

        // First click selects the folder
        workTab.performClick()
        assertEquals(listOf(10 to "Work"), selectedCalls)
        assertEquals(0, menuOpenCount)

        // Second click while already selected opens the folder filter menu
        workTab.performClick()
        assertEquals(1, selectedCalls.size)
        assertEquals(1, menuOpenCount)
    }

    @Test
    fun chatListCenterSoftkeyPerformsClickOnFocusedTabInsteadOfOpeningFirstChat() {
        var menuOpenCount = 0
        var openedChat: ChatModel? = null
        val folders = listOf(ChatFolderModel(id = 10, title = "Work"))
        tabFilter.isFoldersTabSelected = true
        tabFilter.activeFolderId = 10
        tabFilter.activeFolderFilter = "Work"
        createFolderTabs(onShowMenu = { menuOpenCount++ }).renderChatFolderTabs(rootView, folders)

        val workTab = dynamicTabs().first()
        assertTrue(workTab.requestFocus() || workTab.requestFocusFromTouch())

        val softkeyLeft = TextView(activity)
        val softkeyCenter = TextView(activity)
        val softkeyRight = TextView(activity)
        val softkeyManager = SoftkeyManager(softkeyLeft, softkeyCenter, softkeyRight)

        val chatListAdapter = ChatListAdapter { openedChat = it }
        chatListAdapter.submitList(
            listOf(
                ChatModel(
                    id = 1L,
                    title = "Alice",
                    lastMessage = "Hi",
                    time = "10:00",
                    unreadCount = 0,
                    chatType = ChatType.DIRECT,
                    avatarLetters = "AL",
                ),
            ),
        )
        val rvChats = rootView.findViewById<RecyclerView>(R.id.rv_chats)
        val overlaySync =
            OverlaySoftkeySync(
                activity = activity,
                telegramManager = { mock(TelegramManager::class.java) },
                siblings =
                    OverlaySoftkeySiblings(
                        softkeyManager = { softkeyManager },
                        inCallScreen = { mock(InCallScreen::class.java) },
                    ),
                voicePlayer = { mock(VoicePlayer::class.java) },
                state =
                    OverlaySoftkeyState(
                        currentScreen = { Screen.CHAT_LIST },
                        activeDialogCount = { 0 },
                        activeChat = { null },
                        settingsSoftkeyUpdater = { null },
                        profileSoftkeyUpdater = { null },
                        focusedMessageId = { null },
                        setFocusedMessageId = {},
                        pendingVoiceRecording = { null },
                        audioCaptureMode = { AudioCaptureMode.NONE },
                    ),
                views =
                    OverlaySoftkeyViews(
                        rvChats = { rvChats },
                        chatListAdapter = { chatListAdapter },
                        messageAdapter = { null },
                        etComposeInput = { null },
                        layoutPinnedBanner = { null },
                        mainContainer = { FrameLayout(activity) },
                        profileFocusControls = { emptyList() },
                        settingsFocusControls = { emptyList() },
                    ),
                host =
                    object : OverlaySoftkeyHost {
                        override fun showChatListOptionsMenu() {}

                        override fun openConversation(chat: ChatModel) {
                            openedChat = chat
                        }

                        override fun updateVoiceReviewSoftkeys(
                            chat: ChatModel,
                            isPlaying: Boolean,
                        ) {}

                        override fun updateDictationSoftkeys(chat: ChatModel) {}

                        override fun updateSoftkeysForFocusedMessage(
                            chat: ChatModel,
                            msg: MessageModel,
                        ) {}

                        override fun isConversationControlFocused(): Boolean = false

                        override fun updateComposeSoftkeys(chat: ChatModel) {}
                    },
                focusHost =
                    object : OverlayFocusHost {
                        override fun focusSelectedTabView() {
                            tabFilter.findSelectedTabView()?.requestFocus()
                        }

                        override fun isTabViewFocused(): Boolean = tabFilter.isTabViewFocused()

                        override fun focusChatAt(position: Int) {}

                        override fun isViewVisible(view: View?): Boolean = view?.visibility == View.VISIBLE

                        override fun focusMessageAt(
                            position: Int,
                            fromDirection: Int,
                        ) {}

                        override fun focusConversationZoneBelowMessages(): Boolean = false

                        override fun rebuildProfileFocusChain(allViews: List<View>) {}
                    },
            )

        overlaySync.applyChatListSoftkeys()
        softkeyCenter.performClick()

        assertEquals(1, menuOpenCount)
        assertEquals(null, openedChat)
    }
}
