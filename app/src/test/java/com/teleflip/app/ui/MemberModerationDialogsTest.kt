package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MemberModerationContext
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
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class MemberModerationDialogsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: MemberModerationDialogs
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    private val chat =
        ChatModel(
            id = 42L,
            title = "Moderators",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "MO",
        )

    private val member = GroupMember(userId = 7L, name = "Alice", isRestricted = false)

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        notifications.clear()
        dialogs =
            MemberModerationDialogs(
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
    fun restrictEditor_togglesInPlaceAcrossPagesAndSavesViaLeftSoftkeyFromPageTwo() {
        val capturedPermissions = mutableListOf<GroupInfoEditPolicy.MemberPermissions>()
        doAnswer { invocation ->
            capturedPermissions.add(invocation.getArgument(2))
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(4)
            callback(true, null)
            null
        }.`when`(telegramManager).restrictChatMember(anyLong(), anyLong(), anyKotlin(), anyInt(), anyKotlin())

        dialogs.openRestrictMemberEditor(chat, member, creatorContext())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(0, dialog.currentPage)

        // Focus row 2 (first permission on page 1) and toggle via Center key
        val page1Row = rv.findViewHolderForAdapterPosition(2)?.itemView
        assertNotNull(page1Row)
        val beforePage1Label = page1Row!!.findViewById<TextView>(R.id.tv_option_label).text.toString()
        page1Row.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertSame("Toggle on page 1 must update dialog in place", dialog, ShadowDialog.getLatestDialog())
        assertTrue(dialog.isShowing)
        assertEquals(0, dialog.currentPage)
        assertEquals(2, focusedAdapterPosition(dialog, rv))
        val afterPage1Label = rv.findViewHolderForAdapterPosition(2)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text.toString()
        assertFalse("Permission label should flip after toggle", beforePage1Label == afterPage1Label)

        // Page to page 2, focus row 1, and toggle in place
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, dialog.currentPage)

        val page2Row = rv.findViewHolderForAdapterPosition(1)?.itemView
        assertNotNull(page2Row)
        val beforePage2Label = page2Row!!.findViewById<TextView>(R.id.tv_option_label).text.toString()
        page2Row.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertSame("Toggle on page 2 must update dialog in place", dialog, ShadowDialog.getLatestDialog())
        assertEquals(1, dialog.currentPage)
        assertEquals(1, focusedAdapterPosition(dialog, rv))
        val afterPage2Label = rv.findViewHolderForAdapterPosition(1)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text.toString()
        assertFalse("Page 2 permission label should flip after toggle", beforePage2Label == afterPage2Label)
        verify(telegramManager, never()).restrictChatMember(anyLong(), anyLong(), anyKotlin(), anyInt(), anyKotlin())

        // Save from page 2 using Left softkey
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse("Left softkey Save should dismiss editor", dialog.isShowing)
        assertEquals(1, capturedPermissions.size)
        assertEquals(false, capturedPermissions.single().isAllowed(GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES))
    }

    @Test
    fun restrictEditor_durationChildAndBackNavigationPreserveStateAndReturnToParent() {
        var backCalled = 0
        dialogs.openRestrictMemberEditor(chat, member, creatorContext(), onBack = { backCalled++ })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val editor = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = editor.findViewById<RecyclerView>(R.id.rv_menu_options)

        // Toggle row 2 (Send Messages)
        val row2 = rv.findViewHolderForAdapterPosition(2)!!.itemView
        row2.requestFocus()
        editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val toggledLabel = rv.findViewHolderForAdapterPosition(2)!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()

        // Open Duration child modal from row 0
        rv.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val durationDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(durationDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Restriction Duration"))
        assertEquals("Opening child modal must not invoke parent onBack", 0, backCalled)

        // Press Back in duration modal -> returns to editor with toggled draft preserved
        durationDialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedEditor = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedEditor.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Restrict: Alice"))
        val restoredLabel =
            returnedEditor
                .findViewById<RecyclerView>(R.id.rv_menu_options)
                .findViewHolderForAdapterPosition(2)!!
                .itemView
                .findViewById<TextView>(R.id.tv_option_label)
                .text
                .toString()
        assertEquals(toggledLabel, restoredLabel)

        // Press Back in editor -> invokes parent onBack
        returnedEditor.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, backCalled)
        assertFalse(returnedEditor.isShowing)
    }

    @Test
    fun restrictEditor_withoutParentClosesCleanlyOnBack() {
        dialogs.openRestrictMemberEditor(chat, member, creatorContext())
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse(dialog.isShowing)
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
    }

    @Test
    fun adminRightsEditor_togglesInPlaceSavesFromPageTwoAndReturnsToParentOnBack() {
        val capturedRights = mutableListOf<AdminRightsPolicy.AdminRights>()
        doAnswer { invocation ->
            capturedRights.add(invocation.getArgument(2))
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(4)
            callback(true, null)
            null
        }.`when`(telegramManager).setChatMemberAdminRights(anyLong(), anyLong(), anyKotlin(), anyKotlin(), anyKotlin())

        var backCalled = 0
        dialogs.openAdminRightsEditor(chat, member, creatorContext(), onBack = { backCalled++ })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(0, dialog.currentPage)

        // Toggle right at row 2 on page 1
        val page1Row = rv.findViewHolderForAdapterPosition(2)!!.itemView
        val beforePage1 = page1Row.findViewById<TextView>(R.id.tv_option_label).text.toString()
        page1Row.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertSame(dialog, ShadowDialog.getLatestDialog())
        assertEquals(0, dialog.currentPage)
        assertEquals(2, focusedAdapterPosition(dialog, rv))
        val afterPage1 = rv.findViewHolderForAdapterPosition(2)!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        assertFalse(beforePage1 == afterPage1)

        // Move to page 2 and toggle row 0
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, dialog.currentPage)

        val page2Row = rv.findViewHolderForAdapterPosition(0)!!.itemView
        val beforePage2 = page2Row.findViewById<TextView>(R.id.tv_option_label).text.toString()
        page2Row.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertSame(dialog, ShadowDialog.getLatestDialog())
        assertEquals(1, dialog.currentPage)
        assertEquals(0, focusedAdapterPosition(dialog, rv))
        val afterPage2 = rv.findViewHolderForAdapterPosition(0)!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        assertFalse(beforePage2 == afterPage2)

        // Save from page 2 via Left softkey
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse(dialog.isShowing)
        assertEquals(1, capturedRights.size)
        assertEquals(0, backCalled)

        // Reopen and verify Right softkey returns to parent menu
        dialogs.openAdminRightsEditor(chat, member, creatorContext(), onBack = { backCalled++ })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val reopened = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(reopened.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, backCalled)
        assertFalse(reopened.isShowing)
    }

    @Test
    fun adminRightsEditor_customTitleChildPreservesDraftAndParentBack() {
        var backCalled = 0
        dialogs.openAdminRightsEditor(chat, member, creatorContext(), onBack = { backCalled++ })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val editor = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = editor.findViewById<RecyclerView>(R.id.rv_menu_options)
        val rightRow = rv.findViewHolderForAdapterPosition(2)!!.itemView
        rightRow.requestFocus()
        editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val toggledLabel = rv.findViewHolderForAdapterPosition(2)!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()

        // Open custom title child modal from row 0
        rv.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val titleDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(titleDialog.isShowing)
        assertEquals(0, backCalled)

        // Back in custom title modal returns to admin rights editor with toggled draft preserved
        titleDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedEditor = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedEditor.isShowing)
        val restoredLabel =
            returnedEditor
                .findViewById<RecyclerView>(R.id.rv_menu_options)
                .findViewHolderForAdapterPosition(2)!!
                .itemView
                .findViewById<TextView>(R.id.tv_option_label)
                .text
                .toString()
        assertEquals(toggledLabel, restoredLabel)

        // Back in returned editor still reaches parent onBack
        returnedEditor.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, backCalled)
        assertFalse(returnedEditor.isShowing)
    }

    @Test
    fun restrictedMemberActionsMenu_backReturnsToRestrictedMembersList() {
        val restricted = listOf(GroupMember(userId = 7L, name = "Alice", isRestricted = true))
        doAnswer { invocation ->
            val callback = invocation.getArgument<(List<GroupMember>, String?) -> Unit>(1)
            callback(restricted, null)
            null
        }.`when`(telegramManager).loadRestrictedMembers(anyLong(), anyKotlin())

        dialogs.showRestrictedMembersMenu(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val listDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(listDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Restricted (1)"))

        listDialog.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(actionsDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Alice"))

        actionsDialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedList = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedList.isShowing)
        assertTrue(returnedList.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Restricted (1)"))
    }

    private fun creatorContext(): MemberModerationContext =
        MemberModerationContext(
            isSupergroup = true,
            isChannel = false,
            selfStatus = GroupInfoEditPolicy.SelfStatus.CREATOR,
            selfAdminRights = AdminRightsPolicy.AdminRights.creatorDefaultRights(isChannel = false),
            targetIsSelf = false,
            targetIsCreator = false,
            targetIsAdmin = false,
            targetIsRestricted = false,
            targetCanBeEdited = true,
            targetPermissions = GroupInfoEditPolicy.MemberPermissions(List(GroupInfoEditPolicy.PermissionKey.values().size) { true }),
            targetRestrictedUntilDate = 0,
            targetAdminRights = AdminRightsPolicy.AdminRights.empty(),
            targetCustomTitle = "",
        )

    private fun focusedAdapterPosition(
        dialog: OptionsMenuDialog,
        rv: RecyclerView,
    ): Int {
        val focused = dialog.currentFocus ?: dialog.window?.decorView?.findFocus()
        assertNotNull("Expected a focused option row", focused)
        val vh = rv.findContainingViewHolder(focused!!)
        assertNotNull("Expected focused view inside RecyclerView", vh)
        return vh!!.adapterPosition
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }
}
