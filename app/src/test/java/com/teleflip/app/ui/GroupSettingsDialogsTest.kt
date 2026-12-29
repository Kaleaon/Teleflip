package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupSettingsLabels
import com.teleflip.app.model.GroupSettingsPolicy
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class GroupSettingsDialogsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: GroupSettingsDialogs
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    private val chat =
        ChatModel(
            id = 55L,
            title = "Team HQ",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "TH",
        )

    private lateinit var currentSettings: GroupSettingsPolicy.Settings

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        notifications.clear()
        currentSettings = fullSettings()

        doAnswer { invocation ->
            val callback = invocation.getArgument<(GroupSettingsPolicy.Settings?, String?) -> Unit>(1)
            callback(currentSettings, null)
            null
        }.`when`(telegramManager).loadGroupSettings(anyLong(), anyKotlin())

        doAnswer { invocation ->
            val enabled = invocation.getArgument<Boolean>(1)
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            currentSettings = currentSettings.copy(flags = currentSettings.flags.copy(hasProtectedContent = enabled))
            callback(true, null)
            null
        }.`when`(telegramManager).toggleGroupProtectedContent(anyLong(), anyBoolean(), anyKotlin())

        doAnswer { invocation ->
            val visible = invocation.getArgument<Boolean>(1)
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            currentSettings = currentSettings.copy(flags = currentSettings.flags.copy(isAllHistoryAvailable = visible))
            callback(true, null)
            null
        }.`when`(telegramManager).toggleGroupHistoryVisibility(anyLong(), anyBoolean(), anyKotlin())

        doAnswer { invocation ->
            val sign = invocation.getArgument<Boolean>(1)
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            currentSettings = currentSettings.copy(flags = currentSettings.flags.copy(signMessages = sign))
            callback(true, null)
            null
        }.`when`(telegramManager).toggleChannelSignMessages(anyLong(), anyBoolean(), anyKotlin())

        doAnswer { invocation ->
            val forum = invocation.getArgument<Boolean>(1)
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            currentSettings = currentSettings.copy(flags = currentSettings.flags.copy(isForum = forum))
            callback(true, null)
            null
        }.`when`(telegramManager).toggleGroupTopicsMode(anyLong(), anyBoolean(), anyKotlin())

        doAnswer { invocation ->
            val enabled = invocation.getArgument<Boolean>(1)
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            currentSettings =
                currentSettings.copy(flags = currentSettings.flags.copy(hasAggressiveAntiSpamEnabled = enabled))
            callback(true, null)
            null
        }.`when`(telegramManager).toggleGroupAggressiveAntiSpam(anyLong(), anyBoolean(), anyKotlin())

        doAnswer { invocation ->
            val hidden = invocation.getArgument<Boolean>(1)
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            currentSettings = currentSettings.copy(flags = currentSettings.flags.copy(hasHiddenMembers = hidden))
            callback(true, null)
            null
        }.`when`(telegramManager).toggleGroupHideMembers(anyLong(), anyBoolean(), anyKotlin())

        doAnswer { invocation ->
            val callback = invocation.getArgument<(List<GroupSettingsPolicy.DiscussionChatOption>, String?) -> Unit>(1)
            callback(listOf(GroupSettingsPolicy.DiscussionChatOption(chatId = 900L, title = "General Chat")), null)
            null
        }.`when`(telegramManager).loadSuitableDiscussionChats(anyLong(), anyKotlin())

        dialogs =
            GroupSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { message, isError -> notifications.add(message to isError) },
                commitInputEngines = {},
            )
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun booleanToggles_updateDialogInPlaceAndPreserveFocus() {
        dialogs.showGroupSettingsMenu(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val settingsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = settingsDialog.findViewById<RecyclerView>(R.id.rv_menu_options)

        // Row 1: Protected Content, Row 2: History Visibility, Row 3: Sign Messages, Row 5: Topics Mode
        val toggleRows = listOf(1, 2, 3, 5)
        for (rowIndex in toggleRows) {
            val rowView = rv.findViewHolderForAdapterPosition(rowIndex)?.itemView
            assertNotNull("Expected row $rowIndex to be bound", rowView)
            val beforeLabel = rowView!!.findViewById<TextView>(R.id.tv_option_label).text.toString()
            rowView.requestFocus()
            assertTrue(settingsDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            assertSame("Toggle at row $rowIndex must update existing dialog in place", settingsDialog, ShadowDialog.getLatestDialog())
            assertTrue(settingsDialog.isShowing)
            assertEquals("Focus must stay on toggled row $rowIndex", rowIndex, focusedAdapterPosition(settingsDialog, rv))
            val afterLabel =
                rv.findViewHolderForAdapterPosition(rowIndex)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()
            assertFalse("Label at row $rowIndex should change after toggle", beforeLabel == afterLabel)
        }
    }

    @Test
    fun nestedSubmenus_backAndRightSoftkeyReturnToImmediateParentWithoutStacking() {
        var parentBackCount = 0
        dialogs.showGroupSettingsMenu(chat, onBack = { parentBackCount++ })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val settingsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

        // 1. Username dialog -> Back returns to Group Settings
        clickOptionByPrefix(settingsDialog, GroupSettingsLabels.usernameRowLabel(currentSettings.username))
        assertFalse("Parent settings dialog must dismiss before opening username dialog", settingsDialog.isShowing)
        val usernameDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(usernameDialog.isShowing)
        usernameDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val afterUsername = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(afterUsername.isShowing)
        assertEquals(GroupSettingsLabels.submenuTitle(currentSettings.title, currentSettings.isChannel), titleOf(afterUsername))

        // 2. Discussion Group menu -> Right softkey returns to Group Settings
        clickOptionByPrefix(
            afterUsername,
            GroupSettingsLabels.linkedDiscussionRowLabel(currentSettings.linkedChat.chatId, currentSettings.linkedChat.title),
        )
        assertFalse("Parent settings dialog must dismiss before opening discussion menu", afterUsername.isShowing)
        val discussionDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(titleOf(discussionDialog).startsWith("Discussion Group:"))
        discussionDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val afterDiscussion = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(afterDiscussion.isShowing)
        assertEquals(GroupSettingsLabels.submenuTitle(currentSettings.title, currentSettings.isChannel), titleOf(afterDiscussion))

        // 3. Allowed Reactions -> Selected Reactions Picker -> Right softkey returns to Allowed Reactions -> Back returns to Group Settings
        clickOptionByPrefix(afterDiscussion, GroupSettingsLabels.allowedReactionsRowLabel(currentSettings.reactions.mode))
        assertFalse("Parent settings dialog must dismiss before opening allowed reactions", afterDiscussion.isShowing)
        val allowedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(titleOf(allowedDialog).startsWith("Allowed Reactions:"))

        clickOptionByPrefix(
            allowedDialog,
            GroupSettingsLabels.reactionModeMenuLabel(GroupSettingsPolicy.ReactionMode.LIMITED, currentSettings.reactions.mode),
        )
        val selectedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(titleOf(selectedDialog).startsWith("Select Reactions:"))

        selectedDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedAllowed = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedAllowed.isShowing)
        assertTrue(titleOf(returnedAllowed).startsWith("Allowed Reactions:"))

        returnedAllowed.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedSettings = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedSettings.isShowing)
        assertEquals(GroupSettingsLabels.submenuTitle(currentSettings.title, currentSettings.isChannel), titleOf(returnedSettings))
        assertEquals(0, parentBackCount)

        // 4. Back from Group Settings invokes caller's onBack
        returnedSettings.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, parentBackCount)
    }

    @Test
    fun supergroupAntiSpamAndHideMembersToggles_renderInDesignOrderAndUpdateInPlace() {
        currentSettings =
            GroupSettingsPolicy.Settings(
                chatId = chat.id,
                title = "Flip Phone Dev",
                supergroupId = 1001L,
                isChannel = false,
                username = "flipphonedev",
                flags =
                    GroupSettingsPolicy.Flags(
                        hasProtectedContent = false,
                        isAllHistoryAvailable = true,
                        isForum = false,
                        hasAggressiveAntiSpamEnabled = true,
                        hasHiddenMembers = false,
                    ),
                reactions = GroupSettingsPolicy.ReactionSettings(mode = GroupSettingsPolicy.ReactionMode.ALL),
                capabilities =
                    GroupSettingsPolicy.Capabilities(
                        canEditUsername = true,
                        canToggleProtectedContent = true,
                        canToggleHistory = true,
                        canToggleTopics = true,
                        canToggleAggressiveAntiSpam = true,
                        canHideMembers = true,
                        canManageReactions = true,
                    ),
            )

        dialogs.showGroupSettingsMenu(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val settingsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = settingsDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(7, rv.adapter?.itemCount)

        val expectedInitialLabels =
            listOf(
                "Public Username (@flipphonedev)",
                "Protect Content: Off",
                "Chat History: Visible",
                "Topics Mode: Off",
                "Aggressive Anti-Spam: On",
                "Hide Members: Off",
                "Allowed Reactions: All",
            )
        expectedInitialLabels.forEachIndexed { index, expected ->
            val label = rv.findViewHolderForAdapterPosition(index)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()
            assertEquals("Row $index label mismatch", expected, label)
        }

        // Toggle row 4 (Aggressive Anti-Spam: On -> Off) and row 5 (Hide Members: Off -> On)
        for ((rowIndex, expectedAfter) in listOf(4 to "Aggressive Anti-Spam: Off", 5 to "Hide Members: On")) {
            val rowView = rv.findViewHolderForAdapterPosition(rowIndex)?.itemView
            assertNotNull("Expected row $rowIndex to be bound", rowView)
            rowView!!.requestFocus()
            assertTrue(settingsDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            assertSame(settingsDialog, ShadowDialog.getLatestDialog())
            assertTrue(settingsDialog.isShowing)
            assertEquals(rowIndex, focusedAdapterPosition(settingsDialog, rv))
            val afterLabel =
                rv.findViewHolderForAdapterPosition(rowIndex)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()
            assertEquals(expectedAfter, afterLabel)
        }
    }

    @Test
    fun groupAdminEditInfo_backFromGroupSettingsReturnsToEditInfoMenu() {
        val info =
            GroupInfoEditPolicy.Info(
                title = "Team HQ",
                description = "",
                hasPhoto = false,
                canEdit = true,
                canManageGroupSettings = true,
            )
        doAnswer { invocation ->
            val callback = invocation.getArgument<(GroupInfoEditPolicy.Info?, String?) -> Unit>(1)
            callback(info, null)
            null
        }.`when`(telegramManager).loadGroupInfo(anyLong(), anyKotlin())

        val adminDialogs =
            GroupAdminDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : GroupAdminHost {
                        override fun showAddMember(chat: ChatModel) = Unit

                        override fun showInviteLinks(chat: ChatModel) = Unit

                        override fun showJoinRequests(chat: ChatModel) = Unit

                        override fun showChatStatistics(chat: ChatModel) = Unit

                        override fun showChatBoost(chat: ChatModel) = Unit

                        override fun showRecentActions(chat: ChatModel) = Unit

                        override fun openConversation(chat: ChatModel) = Unit

                        override fun launchGroupPhotoPicker(chatId: Long): Boolean = false
                    },
            )

        adminDialogs.showGroupInfoEditMenu(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val editInfoDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Edit Info: Team HQ", titleOf(editInfoDialog))

        clickOptionByPrefix(editInfoDialog, GroupSettingsLabels.entryRowLabel(info.isChannel))
        val settingsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(GroupSettingsLabels.submenuTitle(currentSettings.title, currentSettings.isChannel), titleOf(settingsDialog))

        settingsDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedEditInfo = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedEditInfo.isShowing)
        assertEquals("Edit Info: Team HQ", titleOf(returnedEditInfo))
    }

    private fun fullSettings(): GroupSettingsPolicy.Settings =
        GroupSettingsPolicy.Settings(
            chatId = chat.id,
            title = chat.title,
            supergroupId = 1001L,
            isChannel = false,
            username = "team_hq",
            flags = GroupSettingsPolicy.Flags(),
            linkedChat = GroupSettingsPolicy.LinkedChat(),
            reactions = GroupSettingsPolicy.ReactionSettings(mode = GroupSettingsPolicy.ReactionMode.ALL),
            capabilities =
                GroupSettingsPolicy.Capabilities(
                    canEditUsername = true,
                    canToggleProtectedContent = true,
                    canToggleHistory = true,
                    canToggleSignMessages = true,
                    canManageDiscussionGroup = true,
                    canToggleTopics = true,
                    canManageReactions = true,
                ),
        )

    private fun titleOf(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    private fun focusedAdapterPosition(
        dialog: OptionsMenuDialog,
        rv: RecyclerView,
    ): Int {
        val focused = dialog.currentFocus ?: dialog.window?.decorView?.findFocus()
        val vh = focused?.let { rv.findContainingViewHolder(it) }
        return vh?.adapterPosition ?: -1
    }

    private fun clickOptionByPrefix(
        dialog: OptionsMenuDialog,
        prefix: String,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val count = rv.adapter?.itemCount ?: 0
        for (i in 0 until count) {
            val itemView = rv.findViewHolderForAdapterPosition(i)?.itemView ?: continue
            val label = itemView.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
            if (label.startsWith(prefix) || label.contains(prefix)) {
                itemView.performClick()
                ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
                return
            }
        }
        throw AssertionError("Option matching '$prefix' not found in dialog '${titleOf(dialog)}'")
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }
}
