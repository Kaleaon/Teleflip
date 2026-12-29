package com.teleflip.app.ui

import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ProfileScreenFlowAsyncGuardTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var mainContainer: FrameLayout
    private lateinit var tvLeft: TextView
    private lateinit var tvCenter: TextView
    private lateinit var tvRight: TextView
    private lateinit var softkeyManager: SoftkeyManager
    private lateinit var telegramManager: TelegramManager
    private lateinit var muteDialogs: ChatMuteBlockedUsersDialogs

    private var activeDialogs = 0
    private var currentBinding: ProfileBinding? = null
    private var focusChainRebuildCount = 0
    private var overlayUpdateCount = 0
    private var loadProfileCallback: ((ChatProfile) -> Unit)? = null
    private var saveContactCallback: ((Boolean, String?) -> Unit)? = null
    private var removeContactCallback: ((Boolean, String?) -> Unit)? = null
    private var muteCallback: ((Boolean) -> Unit)? = null
    private var groupsInCommonUserId: Long? = null
    private var groupsInCommonCallback: ((List<ChatModel>, String?) -> Unit)? = null
    private val openedConversations = mutableListOf<ChatModel>()
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        mainContainer = FrameLayout(activity)
        activity.setContentView(mainContainer)

        tvLeft = TextView(activity)
        tvCenter = TextView(activity)
        tvRight = TextView(activity)
        softkeyManager =
            SoftkeyManager(
                softkeyBar = View(activity),
                tvLeft = tvLeft,
                tvCenter = tvCenter,
                tvRight = tvRight,
            )

        telegramManager = mock(TelegramManager::class.java)
        muteDialogs = mock(ChatMuteBlockedUsersDialogs::class.java)
        `when`(telegramManager.keypadTimeoutMs).thenReturn(500L)

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            loadProfileCallback = invocation.arguments[1] as (ChatProfile) -> Unit
            null
        }.`when`(telegramManager).loadChatProfile(anyLong(), anyKotlin())

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            saveContactCallback = invocation.arguments[5] as (Boolean, String?) -> Unit
            null
        }.`when`(telegramManager).saveContact(anyLong(), anyString(), anyString(), anyString(), anyBoolean(), anyKotlin())

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            removeContactCallback = invocation.arguments[1] as (Boolean, String?) -> Unit
            null
        }.`when`(telegramManager).removeContact(anyLong(), anyKotlin())

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            muteCallback = invocation.arguments[3] as ((Boolean) -> Unit)?
            null
        }.`when`(muteDialogs).showChatMuteDialog(anyLong(), anyBoolean(), anyString(), anyKotlin())

        doAnswer { invocation ->
            groupsInCommonUserId = invocation.arguments[0] as Long
            @Suppress("UNCHECKED_CAST")
            groupsInCommonCallback = invocation.arguments[3] as (List<ChatModel>, String?) -> Unit
            null
        }.`when`(telegramManager).loadGroupsInCommon(anyLong(), anyLong(), anyInt(), anyKotlin())
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    private fun createFlow(): ProfileScreenFlow =
        ProfileScreenFlow(
            activity = activity,
            state =
                ProfileScreenState(
                    telegramManager = { telegramManager },
                    activeChat = { null },
                    setCurrentScreen = {},
                    swapScreenBinding = { binding ->
                        currentBinding?.unbind()
                        currentBinding = binding
                        mainContainer.removeAllViews()
                        mainContainer.addView(binding.rootView)
                    },
                    activeDialogCount = { activeDialogs },
                ),
            views =
                ProfileScreenViews(
                    mainContainer = { mainContainer },
                    softkeyManager = { softkeyManager },
                ),
            actions =
                ProfileScreenActions(
                    commitActiveInputEngines = {},
                    openConversation = { openedConversations.add(it) },
                    showChatListScreen = {},
                    rebuildProfileFocusChain = { focusChainRebuildCount++ },
                    updateActiveCallOverlay = { overlayUpdateCount++ },
                    formatAutoDeleteTimer = { "Off" },
                    showSelfDestructTimerMenu = {},
                    notify = { msg, isError -> notifications.add(msg to isError) },
                ),
            dialogs =
                ProfileScreenDialogs(
                    chatHistoryDialogs = { mock(ChatHistoryDialogs::class.java) },
                    chatListOptionsDialogs = { mock(ChatListOptionsDialogs::class.java) },
                    chatMuteBlockedUsersDialogs = { muteDialogs },
                    groupAdminDialogs = { mock(GroupAdminDialogs::class.java) },
                    forumTopicDialogs = { mock(ForumTopicDialogs::class.java) },
                    inCallScreen = { mock(InCallScreen::class.java) },
                    mediaMessageActions = { mock(MediaMessageActions::class.java) },
                ),
        )

    private fun sampleChat(): ChatModel =
        ChatModel(
            id = 42L,
            title = "Alice",
            lastMessage = "Hi",
            time = "10:00",
            unreadCount = 0,
            avatarLetters = "AL",
            chatType = ChatType.DIRECT,
            isMuted = false,
        )

    private fun sampleProfile(
        isContact: Boolean = false,
        groupInCommonCount: Int = 0,
        chatType: ChatType = ChatType.DIRECT,
    ): ChatProfile =
        ChatProfile(
            chatId = 42L,
            title = "Alice Updated",
            chatType = chatType,
            statusText = "online",
            username = "@alice",
            phoneNumber = "+15550101",
            bio = "Hello world",
            isMuted = false,
            userId = if (chatType == ChatType.DIRECT) 42L else 0L,
            firstName = "Alice",
            lastName = "Updated",
            isContact = isContact,
            groupInCommonCount = groupInCommonCount,
        )

    private fun resetSoftkeysToDialogSentinel() {
        softkeyManager.update(
            left = "DialogLeft",
            center = "DialogCenter",
            right = "DialogRight",
            onLeft = {},
            onCenter = {},
            onRight = {},
        )
    }

    @Test
    fun postedInitialFocusSkipsRequestFocusWhenDialogOpensBeforeRunnableRuns() {
        createFlow().renderProfileScreen(sampleChat())
        val btnSendMsg = currentBinding!!.rootView.findViewById<Button>(R.id.btn_profile_send_msg)
        btnSendMsg.clearFocus()
        activeDialogs = 1

        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Posted initial focus must not steal focus while a dialog is open", btnSendMsg.hasFocus())
    }

    @Test
    fun postedInitialFocusSkipsRequestFocusWhenUnbound() {
        createFlow().renderProfileScreen(sampleChat())
        val btnSendMsg = currentBinding!!.rootView.findViewById<Button>(R.id.btn_profile_send_msg)
        btnSendMsg.clearFocus()
        currentBinding!!.unbind()

        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Posted initial focus must not request focus after unbind", btnSendMsg.hasFocus())
    }

    @Test
    fun postedInitialFocusRequestsFocusWhenNoDialogOpen() {
        createFlow().renderProfileScreen(sampleChat())
        val btnSendMsg = currentBinding!!.rootView.findViewById<Button>(R.id.btn_profile_send_msg)

        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Posted initial focus should focus btnSendMsg when no dialog is open", btnSendMsg.hasFocus())
        assertEquals("Open", tvLeft.text.toString())
    }

    @Test
    fun loadChatProfileUpdatesViewsButSkipsSoftkeysAndFocusWhenDialogOpen() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        val root = currentBinding!!.rootView
        val btnSendMsg = root.findViewById<Button>(R.id.btn_profile_send_msg)
        btnSendMsg.clearFocus()

        activeDialogs = 1
        resetSoftkeysToDialogSentinel()
        val priorChainCount = focusChainRebuildCount

        loadProfileCallback!!.invoke(sampleProfile(isContact = false))

        assertEquals("Alice Updated", root.findViewById<TextView>(R.id.tv_profile_title).text.toString())
        assertEquals("online", root.findViewById<TextView>(R.id.tv_profile_status).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.layout_profile_phone_row).visibility)
        assertTrue("Focus chain should still rebuild when bound", focusChainRebuildCount > priorChainCount)
        assertEquals("DialogLeft", tvLeft.text.toString())
        assertEquals("DialogCenter", tvCenter.text.toString())
        assertEquals("DialogRight", tvRight.text.toString())
        assertFalse("loadChatProfile must not request focus while a dialog is open", btnSendMsg.hasFocus())
    }

    @Test
    fun loadChatProfileSkipsAllMutationsWhenUnbound() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        val root = currentBinding!!.rootView
        val btnSendMsg = root.findViewById<Button>(R.id.btn_profile_send_msg)
        btnSendMsg.clearFocus()
        resetSoftkeysToDialogSentinel()
        val priorChainCount = focusChainRebuildCount

        currentBinding!!.unbind()
        loadProfileCallback!!.invoke(sampleProfile(isContact = false))

        assertEquals("Alice", root.findViewById<TextView>(R.id.tv_profile_title).text.toString())
        assertEquals(priorChainCount, focusChainRebuildCount)
        assertEquals("DialogLeft", tvLeft.text.toString())
        assertFalse(btnSendMsg.hasFocus())
    }

    @Test
    fun loadChatProfileUpdatesSoftkeysAndRequestsFocusWhenNoDialogOpen() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        val root = currentBinding!!.rootView
        val btnSendMsg = root.findViewById<Button>(R.id.btn_profile_send_msg)
        btnSendMsg.clearFocus()
        resetSoftkeysToDialogSentinel()

        loadProfileCallback!!.invoke(sampleProfile(isContact = false))

        assertEquals("Alice Updated", root.findViewById<TextView>(R.id.tv_profile_title).text.toString())
        assertEquals("Open", tvLeft.text.toString())
        assertTrue("loadChatProfile should restore fallback focus when no dialog is open", btnSendMsg.hasFocus())
    }

    @Test
    fun applySavedContactUpdatesViewsButSkipsSoftkeysAndFocusWhenDialogOpen() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        loadProfileCallback!!.invoke(sampleProfile(isContact = false))

        val root = currentBinding!!.rootView
        val btnAddContact = root.findViewById<Button>(R.id.btn_profile_add_contact)
        val btnEditContact = root.findViewById<Button>(R.id.btn_profile_edit_contact)

        btnAddContact.performClick()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("AddContactDialog should be shown", dialog)
        dialog.findViewById<Button>(R.id.btn_contact_save).performClick()
        assertNotNull("saveContact callback should be captured", saveContactCallback)

        activeDialogs = 1
        btnEditContact.clearFocus()
        root.findViewById<Button>(R.id.btn_profile_send_msg).clearFocus()
        resetSoftkeysToDialogSentinel()

        saveContactCallback!!.invoke(true, null)

        assertEquals(View.GONE, btnAddContact.visibility)
        assertEquals(View.VISIBLE, btnEditContact.visibility)
        assertEquals("DialogLeft", tvLeft.text.toString())
        assertFalse("applySavedContact must not steal focus while a dialog is open", btnEditContact.hasFocus())
    }

    @Test
    fun applySavedContactSkipsAllMutationsWhenUnbound() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        loadProfileCallback!!.invoke(sampleProfile(isContact = false))

        val root = currentBinding!!.rootView
        val btnAddContact = root.findViewById<Button>(R.id.btn_profile_add_contact)
        val btnEditContact = root.findViewById<Button>(R.id.btn_profile_edit_contact)

        btnAddContact.performClick()
        ShadowDialog.getLatestDialog().findViewById<Button>(R.id.btn_contact_save).performClick()

        currentBinding!!.unbind()
        resetSoftkeysToDialogSentinel()
        val priorChainCount = focusChainRebuildCount

        saveContactCallback!!.invoke(true, null)

        assertEquals(View.VISIBLE, btnAddContact.visibility)
        assertEquals(View.GONE, btnEditContact.visibility)
        assertEquals(priorChainCount, focusChainRebuildCount)
        assertEquals("DialogLeft", tvLeft.text.toString())
    }

    @Test
    fun applySavedContactRestoresFocusAndSoftkeysWhenNoDialogOpen() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        loadProfileCallback!!.invoke(sampleProfile(isContact = false))

        val root = currentBinding!!.rootView
        val btnAddContact = root.findViewById<Button>(R.id.btn_profile_add_contact)
        val btnEditContact = root.findViewById<Button>(R.id.btn_profile_edit_contact)

        btnAddContact.performClick()
        val dialog = ShadowDialog.getLatestDialog()
        dialog.findViewById<Button>(R.id.btn_contact_save).performClick()
        dialog.dismiss()

        activeDialogs = 0
        resetSoftkeysToDialogSentinel()

        saveContactCallback!!.invoke(true, null)

        assertEquals(View.VISIBLE, btnEditContact.visibility)
        assertEquals("Edit", tvLeft.text.toString())
        assertTrue("applySavedContact should focus btnEditContact when no dialog is open", btnEditContact.hasFocus())
    }

    @Test
    fun confirmProfileDeleteContactUpdatesViewsButSkipsSoftkeysAndFocusWhenDialogOpen() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        loadProfileCallback!!.invoke(sampleProfile(isContact = true))

        val root = currentBinding!!.rootView
        val btnAddContact = root.findViewById<Button>(R.id.btn_profile_add_contact)
        val btnDeleteContact = root.findViewById<Button>(R.id.btn_profile_delete_contact)

        btnDeleteContact.performClick()
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("PromptDialog should be shown", dialog)
        dialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        assertNotNull("removeContact callback should be captured", removeContactCallback)

        activeDialogs = 1
        btnAddContact.clearFocus()
        root.findViewById<Button>(R.id.btn_profile_send_msg).clearFocus()
        resetSoftkeysToDialogSentinel()

        removeContactCallback!!.invoke(true, null)

        assertEquals(View.VISIBLE, btnAddContact.visibility)
        assertEquals(View.GONE, btnDeleteContact.visibility)
        assertEquals("DialogLeft", tvLeft.text.toString())
        assertFalse("confirmProfileDeleteContact must not steal focus while a dialog is open", btnAddContact.hasFocus())
    }

    @Test
    fun confirmProfileDeleteContactSkipsAllMutationsWhenUnbound() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        loadProfileCallback!!.invoke(sampleProfile(isContact = true))

        val root = currentBinding!!.rootView
        val btnAddContact = root.findViewById<Button>(R.id.btn_profile_add_contact)
        val btnDeleteContact = root.findViewById<Button>(R.id.btn_profile_delete_contact)

        btnDeleteContact.performClick()
        ShadowDialog.getLatestDialog().findViewById<Button>(R.id.btn_prompt_positive).performClick()

        currentBinding!!.unbind()
        resetSoftkeysToDialogSentinel()
        val priorChainCount = focusChainRebuildCount

        removeContactCallback!!.invoke(true, null)

        assertEquals(View.GONE, btnAddContact.visibility)
        assertEquals(View.VISIBLE, btnDeleteContact.visibility)
        assertEquals(priorChainCount, focusChainRebuildCount)
        assertEquals("DialogLeft", tvLeft.text.toString())
    }

    @Test
    fun confirmProfileDeleteContactRestoresFocusAndSoftkeysWhenNoDialogOpen() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        loadProfileCallback!!.invoke(sampleProfile(isContact = true))

        val root = currentBinding!!.rootView
        val btnAddContact = root.findViewById<Button>(R.id.btn_profile_add_contact)
        val btnDeleteContact = root.findViewById<Button>(R.id.btn_profile_delete_contact)

        btnDeleteContact.performClick()
        val dialog = ShadowDialog.getLatestDialog()
        dialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        dialog.dismiss()

        activeDialogs = 0
        resetSoftkeysToDialogSentinel()

        removeContactCallback!!.invoke(true, null)

        assertEquals(View.VISIBLE, btnAddContact.visibility)
        assertEquals("Add", tvLeft.text.toString())
        assertTrue("confirmProfileDeleteContact should focus btnAddContact when no dialog is open", btnAddContact.hasFocus())
    }

    @Test
    fun muteCallbacksGuardSoftkeysBehindDialogAndUnbind() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        val root = currentBinding!!.rootView
        val btnToggleMute = root.findViewById<Button>(R.id.btn_profile_toggle_mute)

        // Initial mute listener before loadChatProfile completes
        btnToggleMute.performClick()
        activeDialogs = 1
        resetSoftkeysToDialogSentinel()
        muteCallback!!.invoke(true)
        assertEquals("🔔 Notifications: Muted", btnToggleMute.text.toString())
        assertEquals("DialogLeft", tvLeft.text.toString())

        // Post-load mute listener with no dialog open updates softkeys
        activeDialogs = 0
        loadProfileCallback!!.invoke(sampleProfile(isContact = false))
        btnToggleMute.performClick()
        resetSoftkeysToDialogSentinel()
        muteCallback!!.invoke(true)
        assertEquals("🔔 Notifications: Muted", btnToggleMute.text.toString())
        assertEquals("Unmute", tvLeft.text.toString())

        // Post-load mute listener after unbind skips both text and softkey updates
        currentBinding!!.unbind()
        resetSoftkeysToDialogSentinel()
        muteCallback!!.invoke(false)
        assertEquals("🔔 Notifications: Muted", btnToggleMute.text.toString())
        assertEquals("DialogLeft", tvLeft.text.toString())
    }

    @Test
    fun groupsInCommon_directWithSharedGroups_showsButtonUpdatesSoftkeysAndOpensSelectedGroup() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        val root = currentBinding!!.rootView
        val btnGroups = root.findViewById<Button>(R.id.btn_profile_groups_in_common)

        assertEquals(View.GONE, btnGroups.visibility)

        loadProfileCallback!!.invoke(sampleProfile(groupInCommonCount = 3))

        assertEquals(View.VISIBLE, btnGroups.visibility)
        assertEquals("Groups in Common (3)", btnGroups.text.toString())
        assertTrue(currentBinding!!.profileFocusControls.contains(btnGroups))

        btnGroups.requestFocus()
        assertEquals("Open", tvLeft.text.toString())
        assertEquals("Open", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        btnGroups.performClick()
        assertEquals(42L, groupsInCommonUserId)
        assertNotNull("loadGroupsInCommon callback should be captured", groupsInCommonCallback)

        val sharedGroup =
            ChatModel(
                id = -10055L,
                title = "Weekend Hikers",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                avatarLetters = "WH",
                chatType = ChatType.GROUP,
            )
        groupsInCommonCallback!!.invoke(listOf(sharedGroup), null)

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("OptionsMenuDialog should open with shared groups", dialog)
        val firstOption = dialog!!.getFocusedOption()
        assertNotNull(firstOption)
        assertEquals("Weekend Hikers", firstOption!!.title)
        firstOption.action()

        assertEquals(listOf(sharedGroup), openedConversations)
    }

    @Test
    fun groupsInCommon_hiddenWhenCountZeroOrGroupProfile() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        val directBtn = currentBinding!!.rootView.findViewById<Button>(R.id.btn_profile_groups_in_common)
        loadProfileCallback!!.invoke(sampleProfile(groupInCommonCount = 0))
        assertEquals(View.GONE, directBtn.visibility)

        val groupChat = sampleChat().copy(id = -10099L, title = "Flip Group", chatType = ChatType.GROUP)
        createFlow().renderProfileScreen(groupChat)
        shadowOf(Looper.getMainLooper()).idle()
        val groupBtn = currentBinding!!.rootView.findViewById<Button>(R.id.btn_profile_groups_in_common)
        loadProfileCallback!!.invoke(sampleProfile(groupInCommonCount = 4, chatType = ChatType.GROUP))
        assertEquals(View.GONE, groupBtn.visibility)
    }

    @Test
    fun groupsInCommon_errorEmptyAndUnboundGuards() {
        createFlow().renderProfileScreen(sampleChat())
        shadowOf(Looper.getMainLooper()).idle()
        val btnGroups = currentBinding!!.rootView.findViewById<Button>(R.id.btn_profile_groups_in_common)
        loadProfileCallback!!.invoke(sampleProfile(groupInCommonCount = 2))

        // Error notifies and does not show dialog
        btnGroups.performClick()
        groupsInCommonCallback!!.invoke(emptyList(), "Network unavailable")
        assertEquals(1, notifications.size)
        assertTrue(notifications[0].second)
        assertEquals(null, ShadowDialog.getLatestDialog())

        // Empty notifies non-error and does not show dialog
        btnGroups.performClick()
        groupsInCommonCallback!!.invoke(emptyList(), null)
        assertEquals(2, notifications.size)
        assertFalse(notifications[1].second)
        assertEquals(null, ShadowDialog.getLatestDialog())

        // Unbound callback does not notify or show dialog
        btnGroups.performClick()
        currentBinding!!.unbind()
        groupsInCommonCallback!!.invoke(
            listOf(
                ChatModel(
                    id = -10077L,
                    title = "Late Group",
                    lastMessage = "",
                    time = "",
                    unreadCount = 0,
                    avatarLetters = "LG",
                    chatType = ChatType.GROUP,
                ),
            ),
            null,
        )
        assertEquals(2, notifications.size)
        assertEquals(null, ShadowDialog.getLatestDialog())
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }
}
