package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.SessionModel
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.telegram.AccountSecurityFlow
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h480dp-mdpi")
class AsyncOptionsMenuTest {
    private lateinit var activityController: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager

    private val testChat =
        ChatModel(
            id = 42L,
            title = "Product Team",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "PT",
            isForum = true,
        )

    @Before
    fun setUp() {
        activityController = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = activityController.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.getChatCacheMaxBytes()).thenReturn(200L * 1024 * 1024)
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        if (!activity.isDestroyed) {
            activityController.pause().stop().destroy()
        }
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun loadingState_opensImmediatelyIgnoresNonInteractiveTriggersAndUpdatesInPlace() {
        var pendingComplete: ((AsyncMenuResult) -> Unit)? = null
        var actionTriggered = false

        val controller =
            AsyncOptionsMenu.show(
                activity = activity,
                config =
                    AsyncMenuConfig(
                        title = "Forum Topics (Product Team)",
                        loadingLabel = "⏳ Loading forum topics...",
                        loadingSubtitle = "Fetching topic threads from Telegram...",
                    ),
            ) { complete ->
                pendingComplete = complete
            }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertNotNull(controller)
        val dialog = controller!!.dialog
        assertTrue(dialog.isShowing)
        assertEquals("Forum Topics (Product Team)", titleOf(dialog))
        assertEquals("", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
        assertEquals("RSK: Cancel and return", dialog.findViewById<TextView>(R.id.tv_menu_hint).text.toString())

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        layoutRecyclerView(rv)
        assertEquals(1, rv.adapter?.itemCount)
        val loadingHolder = rv.findViewHolderForAdapterPosition(0)!!
        assertEquals(View.GONE, loadingHolder.itemView.findViewById<TextView>(R.id.tv_option_shortcut).visibility)
        assertEquals("⏳ Loading forum topics...", loadingHolder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString())
        assertEquals(
            "Fetching topic threads from Telegram...",
            loadingHolder.itemView.findViewById<TextView>(R.id.tv_option_subtitle).text.toString(),
        )

        // Center key, number key 1, and click must all be ignored on the loading row
        loadingHolder.itemView.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        loadingHolder.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("Loading row must not dismiss on select", dialog.isShowing)

        pendingComplete!!.invoke(
            AsyncMenuResult.Loaded(
                options = listOf(MenuOption(1, "General") { actionTriggered = true }),
                title = "Forum Topics (1)",
            ),
        )
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertSame(dialog, ShadowDialog.getLatestDialog())
        assertTrue(dialog.isShowing)
        assertEquals("Forum Topics (1)", titleOf(dialog))
        assertEquals("Select", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        layoutRecyclerView(rv)
        val loadedHolder = rv.findViewHolderForAdapterPosition(0)!!
        assertEquals(View.VISIBLE, loadedHolder.itemView.findViewById<TextView>(R.id.tv_option_shortcut).visibility)
        assertEquals("1.", loadedHolder.itemView.findViewById<TextView>(R.id.tv_option_shortcut).text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(actionTriggered)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun dismissWithBackOrRightSoftkey_cancelsAndDropsLateCallbacks() {
        var pendingBack: ((AsyncMenuResult) -> Unit)? = null
        val backController =
            AsyncOptionsMenu.show(
                activity = activity,
                config = AsyncMenuConfig(title = "Contacts", loadingLabel = "⏳ Loading contacts..."),
            ) { complete ->
                pendingBack = complete
            }!!
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        backController.dialog.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(backController.isActive())
        assertFalse(backController.dialog.isShowing)

        pendingBack!!.invoke(AsyncMenuResult.Loaded(listOf(MenuOption(1, "Alice") {}), title = "Contacts (1)"))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(backController.dialog.isShowing)
        assertEquals("Contacts", titleOf(backController.dialog))

        var pendingRsk: ((AsyncMenuResult) -> Unit)? = null
        val rskController =
            AsyncOptionsMenu.show(
                activity = activity,
                config = AsyncMenuConfig(title = "Sessions", loadingLabel = "⏳ Loading sessions..."),
            ) { complete ->
                pendingRsk = complete
            }!!
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        rskController.dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(rskController.isActive())
        assertFalse(rskController.dialog.isShowing)

        pendingRsk!!.invoke(AsyncMenuResult.Loaded(listOf(MenuOption(1, "Pixel") {}), title = "Sessions (1)"))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(rskController.dialog.isShowing)
    }

    @Test
    fun destroyedActivity_suppressesLateUpdatesAndPreventsNewDialogs() {
        var pendingComplete: ((AsyncMenuResult) -> Unit)? = null
        val controller =
            AsyncOptionsMenu.show(
                activity = activity,
                config = AsyncMenuConfig(title = "Members", loadingLabel = "⏳ Loading members..."),
            ) { complete ->
                pendingComplete = complete
            }!!
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        activityController.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        assertFalse(controller.isActive())

        pendingComplete!!.invoke(AsyncMenuResult.Loaded(listOf(MenuOption(1, "Bob") {}), title = "Members (1)"))
        ShadowLooper.idleMainLooper()
        assertEquals("Members", titleOf(controller.dialog))

        val blocked =
            AsyncOptionsMenu.show(
                activity = activity,
                config = AsyncMenuConfig(title = "Should Not Open", loadingLabel = "⏳ Loading..."),
            ) {}
        assertNull(blocked)
    }

    @Test
    fun emptyState_rendersNonInteractiveRowInPlace() {
        val controller =
            AsyncOptionsMenu.show(
                activity = activity,
                config = AsyncMenuConfig(title = "Banned", loadingLabel = "⏳ Loading banned..."),
            ) { complete ->
                complete(AsyncMenuResult.Empty("✓ No banned members", title = "Banned (0)"))
            }!!
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = controller.dialog
        assertTrue(dialog.isShowing)
        assertEquals("Banned (0)", titleOf(dialog))
        assertEquals(listOf("✓ No banned members"), optionLabels(dialog))
        assertEquals("", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("Empty row must remain open on number key", dialog.isShowing)
    }

    @Test
    fun errorState_showsInPlaceRetryAndPreventsDuplicateReloads() {
        val callbacks = mutableListOf<(AsyncMenuResult) -> Unit>()
        val controller =
            AsyncOptionsMenu.show(
                activity = activity,
                config = AsyncMenuConfig(title = "Group Info", loadingLabel = "⏳ Loading group info..."),
            ) { complete ->
                callbacks.add(complete)
            }!!
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, callbacks.size)

        callbacks[0].invoke(AsyncMenuResult.Error("Network timeout"))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = controller.dialog
        assertTrue(dialog.isShowing)
        assertEquals(listOf("⚠ Network timeout", "🔄 Retry"), optionLabels(dialog))
        assertEquals("Retry", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        // Key 1 on error text row is ignored
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, callbacks.size)
        assertTrue(dialog.isShowing)

        // Key 2 triggers Retry in place without closing dialog
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("Retry must keep same dialog open", dialog.isShowing)
        assertEquals(2, callbacks.size)
        assertEquals(listOf("⏳ Loading group info..."), optionLabels(dialog))

        // Duplicate retry while already loading is ignored
        controller.retry()
        assertEquals(2, callbacks.size)

        // Second attempt succeeds in place
        callbacks[1].invoke(AsyncMenuResult.Loaded(listOf(MenuOption(1, "Edit Title") {}), title = "Edit Info: Team"))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(dialog.isShowing)
        assertEquals("Edit Info: Team", titleOf(dialog))
        assertEquals(listOf("Edit Title"), optionLabels(dialog))
    }

    @Test
    fun migratedContactsAndForumDialogs_openLoadingStateImmediatelyBeforeCallbacksFire() {
        var contactsCb: ((ListLoadOutcome<List<ContactModel>>) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            contactsCb = invocation.arguments[0] as (ListLoadOutcome<List<ContactModel>>) -> Unit
            null
        }.`when`(telegramManager).loadContactsOutcome(anyKotlin())

        var sessionsCb: ((ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            sessionsCb = invocation.arguments[0] as (ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>) -> Unit
            null
        }.`when`(telegramManager).loadActiveSessionsWithTtlOutcome(anyKotlin())

        var topicsCb: ((List<ForumTopicModel>) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            topicsCb = invocation.arguments[1] as (List<ForumTopicModel>) -> Unit
            null
        }.`when`(telegramManager).loadForumTopics(anyLong(), anyKotlin())

        val contactsDialogs =
            ContactsProfileDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : ContactsProfileHost {
                        override fun openConversation(chat: ChatModel) = Unit

                        override fun launchProfilePhotoPicker(): Boolean = false

                        override fun refreshSettingsScreenIfShowing() = Unit
                    },
            )
        contactsDialogs.showContactsMenu()
        val contactsLoadingDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading contacts..."), optionLabels(contactsLoadingDialog))
        contactsCb!!.invoke(ListLoadOutcome.Success(emptyList()))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(contactsLoadingDialog.isShowing)
        val contactsDialog = ShadowDialog.getLatestDialog() as ContactsDialog
        assertEquals("Contacts (0)", contactsDialog.headerTitleForTesting())
        contactsDialog.dismiss()

        contactsDialogs.showActiveSessionsMenu()
        val sessionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading active sessions..."), optionLabels(sessionsDialog))
        sessionsCb!!.invoke(
            ListLoadOutcome.Success(
                AccountSecurityFlow.ActiveSessionsResult(
                    listOf(
                        SessionModel(
                            id = 1L,
                            isCurrent = true,
                            deviceModel = "Pixel",
                            platform = "Android",
                            systemVersion = "14",
                            appName = "TeleFlip",
                            appVersion = "1.0",
                            ip = "1.2.3.4",
                            country = "US",
                            activeDate = "Now",
                        ),
                    ),
                    180,
                ),
            ),
        )
        assertEquals("📱 Active Sessions (1)", titleOf(sessionsDialog))
        sessionsDialog.dismiss()

        val forumDialogs =
            ForumTopicDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : ForumTopicHost {
                        override fun openConversation(
                            chat: ChatModel,
                            forceConversation: Boolean,
                        ) = Unit
                    },
            )
        forumDialogs.showForumTopicsMenu(testChat)
        val forumDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading forum topics..."), optionLabels(forumDialog))
        topicsCb!!.invoke(emptyList())
        assertTrue(optionLabels(forumDialog).any { it.contains("No topics yet") })
        forumDialog.dismiss()
    }

    @Test
    fun migratedGroupModerationAndStorageDialogs_openLoadingStateImmediatelyBeforeCallbacksFire() {
        var bannedCb: ((List<GroupMember>, String?) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            bannedCb = invocation.arguments[1] as (List<GroupMember>, String?) -> Unit
            null
        }.`when`(telegramManager).loadBannedMembers(anyLong(), anyKotlin())

        var infoCb: ((GroupInfoEditPolicy.Info?, String?) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            infoCb = invocation.arguments[1] as (GroupInfoEditPolicy.Info?, String?) -> Unit
            null
        }.`when`(telegramManager).loadGroupInfo(anyLong(), anyKotlin())

        var blockedCb: ((ListLoadOutcome<List<ContactModel>>) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            blockedCb = invocation.arguments[0] as (ListLoadOutcome<List<ContactModel>>) -> Unit
            null
        }.`when`(telegramManager).loadBlockedUsersOutcome(anyKotlin())

        var restrictedCb: ((List<GroupMember>, String?) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            restrictedCb = invocation.arguments[1] as (List<GroupMember>, String?) -> Unit
            null
        }.`when`(telegramManager).loadRestrictedMembers(anyLong(), anyKotlin())

        var cacheCb: ((Long) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            cacheCb = invocation.arguments[0] as (Long) -> Unit
            null
        }.`when`(telegramManager).getChatCacheUsageBytes(anyKotlin())

        val groupDialogs =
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
        groupDialogs.showBannedMembersMenu(testChat)
        val bannedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading banned members..."), optionLabels(bannedDialog))
        bannedCb!!.invoke(emptyList(), "Server unavailable")
        assertTrue(optionLabels(bannedDialog).any { it.contains("Retry") })
        bannedDialog.dismiss()

        groupDialogs.showGroupInfoEditMenu(testChat)
        val infoDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading group info..."), optionLabels(infoDialog))
        infoCb!!.invoke(null, "Offline")
        assertTrue(optionLabels(infoDialog).any { it.contains("Retry") })
        infoDialog.dismiss()

        val blockedDialogs = ChatMuteBlockedUsersDialogs(activity, telegramManager, { _, _ -> }, {}, { true })
        blockedDialogs.showBlockedUsersDialog()
        val blockedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading blocked users..."), optionLabels(blockedDialog))
        blockedCb!!.invoke(ListLoadOutcome.Success(emptyList()))
        assertEquals("🚫 Blocked Users (0)", titleOf(blockedDialog))
        assertTrue(optionLabels(blockedDialog).any { it.contains("No blocked users") })
        blockedDialog.dismiss()

        val moderationDialogs = MemberModerationDialogs(activity, telegramManager, { _, _ -> }, {})
        moderationDialogs.showRestrictedMembersMenu(testChat)
        val restrictedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading restricted members..."), optionLabels(restrictedDialog))
        restrictedCb!!.invoke(emptyList(), null)
        assertEquals("🔇 Restricted (0)", titleOf(restrictedDialog))
        assertEquals(listOf("✓ No restricted members in Product Team"), optionLabels(restrictedDialog))
        restrictedDialog.dismiss()

        val storageDialogs = StorageSettingsDialogs(activity, telegramManager, { _, _ -> }, 1001)
        storageDialogs.showChatCacheSizeDialog {}
        val cacheDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Calculating chat cache size..."), optionLabels(cacheDialog))
        cacheCb!!.invoke(12L * 1024 * 1024)
        assertTrue(titleOf(cacheDialog).contains("12 MB used"))
        cacheDialog.dismiss()
    }

    @Test
    fun sharedMedia_loadCategoryAndLoadMoreUpdateInPlaceAndRespectCancelGuard() {
        val pendingPages = mutableListOf<(SharedMediaPolicy.Page?) -> Unit>()
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingPages.add(invocation.arguments[3] as (SharedMediaPolicy.Page?) -> Unit)
            null
        }.`when`(telegramManager).loadSharedMedia(anyLong(), anyKotlin(), anyLong(), anyKotlin())

        val dialogs =
            SharedMediaDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                onJumpToMessage = { _, _ -> },
            )

        dialogs.showCategories(100L, "Design")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val categoriesDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        categoriesDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val mediaDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("⏳ Loading 🖼️ Photos..."), optionLabels(mediaDialog))
        assertEquals(1, pendingPages.size)

        val page1 =
            SharedMediaPolicy.Page(
                totalCount = 3,
                items =
                    listOf(
                        SharedMediaPolicy.Item(30L, "Photo 1", "Alice", "Dec 26"),
                        SharedMediaPolicy.Item(20L, "Photo 2", "Bob", "Dec 25"),
                    ),
                nextFromMessageId = 20L,
            )
        pendingPages[0].invoke(page1)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertSame(mediaDialog, ShadowDialog.getLatestDialog())
        assertEquals("🖼️ Photos (3)", titleOf(mediaDialog))
        assertEquals(3, optionLabels(mediaDialog).size)
        assertTrue(optionLabels(mediaDialog)[2].contains("Load more"))

        // Trigger Load more (row 3 / key 3) -> updates in place without dismissing
        mediaDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("Load more must keep active dialog open", mediaDialog.isShowing)
        assertSame(mediaDialog, ShadowDialog.getLatestDialog())
        assertEquals(2, pendingPages.size)
        assertTrue(optionLabels(mediaDialog)[2].contains("Loading more"))

        // Second page arrives -> appends in place inside the same dialog
        val page2 =
            SharedMediaPolicy.Page(
                totalCount = 3,
                items = listOf(SharedMediaPolicy.Item(10L, "Photo 3", "Cara", "Dec 24")),
                nextFromMessageId = 0L,
            )
        pendingPages[1].invoke(page2)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertSame(mediaDialog, ShadowDialog.getLatestDialog())
        assertTrue(mediaDialog.isShowing)
        assertEquals(3, optionLabels(mediaDialog).size)
        assertTrue(optionLabels(mediaDialog)[2].contains("Photo 3"))

        mediaDialog.dismiss()
    }

    private fun titleOf(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    private fun layoutRecyclerView(rv: RecyclerView) {
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.AT_MOST),
        )
        rv.layout(0, 0, 320, 480)
    }

    private fun optionLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        layoutRecyclerView(rv)
        val count = rv.adapter?.itemCount ?: 0
        return (0 until count).map { idx ->
            rv.findViewHolderForAdapterPosition(idx)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }
}
