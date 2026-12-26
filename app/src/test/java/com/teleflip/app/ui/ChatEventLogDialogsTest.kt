package com.teleflip.app.ui

import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatEventLogPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ChatEventLogDialogsTest {
    private fun supergroupChat(): ChatModel =
        ChatModel(
            id = 500L,
            title = "Moderators",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "MO",
        )

    @Suppress("UNCHECKED_CAST")
    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    @Test
    fun showRecentActionsMenu_rendersControlsEventsAndOpensDetailInspection() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val capturedRequests = mutableListOf<ChatEventLogPolicy.Request>()

        val firstPage =
            ChatEventLogPolicy.Page(
                events =
                    listOf(
                        ChatEventLogPolicy.EventItem(
                            id = 200L,
                            dateSeconds = 1_700_000_000,
                            actorUserId = 10L,
                            actorName = "Alex",
                            summary = "deleted message — Free crypto...",
                            fullDescription = "Deleted a message",
                            deletedMessageText = "Free crypto giveaway link",
                        ),
                    ),
                oldestEventId = 200L,
                hasMore = true,
            )
        val secondPage =
            ChatEventLogPolicy.Page(
                events =
                    listOf(
                        ChatEventLogPolicy.EventItem(
                            id = 150L,
                            dateSeconds = 1_699_990_000,
                            actorUserId = 11L,
                            actorName = "Maya",
                            summary = "edited message — Meeting at 4pm",
                            fullDescription = "Edited a message",
                            oldMessageText = "Meeting at 3pm",
                            newMessageText = "Meeting at 4pm",
                        ),
                    ),
                oldestEventId = 150L,
                hasMore = false,
            )

        doAnswer { invocation ->
            val request = invocation.getArgument<ChatEventLogPolicy.Request>(1)
            val callback = invocation.getArgument<(ChatEventLogPolicy.Page?, String?) -> Unit>(2)
            capturedRequests.add(request)
            if (request.fromEventId == 0L) {
                callback(firstPage, null)
            } else {
                callback(secondPage, null)
            }
            null
        }.`when`(tm).loadChatEventLog(org.mockito.Mockito.anyLong(), anyKotlin(), anyKotlin())

        val dialogs =
            ChatEventLogDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
            )
        dialogs.showRecentActionsMenu(supergroupChat())
        ShadowLooper.idleMainLooper()

        val logDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(logDialog)
        val options = extractOptions(logDialog!!)
        assertEquals("Filter Events: All", options[0].title)
        assertEquals("Filter by Admin: All Admins", options[1].title)
        assertEquals("Search Log...", options[2].title)
        assertTrue(options[3].title.contains("Alex deleted message"))
        assertEquals("Load Older Events...", options[4].title)

        // Open event detail view for deleted message
        logDialog.dismiss()
        options[3].action.invoke()
        ShadowLooper.idleMainLooper()

        val detailDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(detailDialog)
        val detailTitle = detailDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue(detailTitle.contains("Actor: Alex"))
        assertTrue(detailTitle.contains("Free crypto giveaway link"))
        detailDialog.dismiss()

        // Load older events using fromEventId = 200L
        options[4].action.invoke()
        ShadowLooper.idleMainLooper()
        assertEquals(2, capturedRequests.size)
        assertEquals(200L, capturedRequests[1].fromEventId)

        val pagedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(pagedDialog)
        val pagedOptions = extractOptions(pagedDialog!!)
        assertTrue(pagedOptions.any { it.title.contains("Maya edited message") })
        pagedDialog.dismiss()
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun groupMembersMenu_includesRecentActionsAndInvokesHostCallback() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            val callback = invocation.getArgument<(com.teleflip.app.model.GroupMembersPage, String?) -> Unit>(3)
            callback(com.teleflip.app.model.GroupMembersPage(emptyList(), 0, hasMore = false, nextOffset = 0), null)
            null
        }.`when`(tm).loadGroupMembersPage(
            org.mockito.Mockito.anyLong(),
            org.mockito.Mockito.anyInt(),
            org.mockito.Mockito.anyInt(),
            anyKotlin(),
        )

        var recentActionsOpened = false
        val host =
            object : GroupAdminHost {
                override fun showAddMember(chat: ChatModel) = Unit

                override fun showInviteLinks(chat: ChatModel) = Unit

                override fun showJoinRequests(chat: ChatModel) = Unit

                override fun showChatStatistics(chat: ChatModel) = Unit

                override fun showChatBoost(chat: ChatModel) = Unit

                override fun showRecentActions(chat: ChatModel) {
                    recentActionsOpened = true
                }

                override fun openConversation(chat: ChatModel) = Unit

                override fun launchGroupPhotoPicker(chatId: Long): Boolean = false
            }

        val groupDialogs =
            GroupAdminDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
                host = host,
            )
        groupDialogs.showGroupMembersMenu(supergroupChat())
        ShadowLooper.idleMainLooper()

        val membersDialog = ShadowDialog.getLatestDialog() as? GroupMembersDialog
        assertNotNull(membersDialog)
        membersDialog!!.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MENU))
        ShadowLooper.idleMainLooper()

        val toolsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(toolsDialog)
        val options = extractOptions(toolsDialog!!)
        assertEquals(8, options.size)
        val recentOption = options.firstOrNull { it.title.contains("Recent Actions") }
        assertNotNull(recentOption)
        recentOption!!.action.invoke()
        assertTrue(recentActionsOpened)

        toolsDialog.dismiss()
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun filterEventsAdminAndSearch_reloadLogWithMatchingParameters() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val capturedRequests = mutableListOf<ChatEventLogPolicy.Request>()

        doAnswer { invocation ->
            val request = invocation.getArgument<ChatEventLogPolicy.Request>(1)
            val callback = invocation.getArgument<(ChatEventLogPolicy.Page?, String?) -> Unit>(2)
            capturedRequests.add(request)
            callback(ChatEventLogPolicy.Page(emptyList(), 0L, false), null)
            null
        }.`when`(tm).loadChatEventLog(org.mockito.Mockito.anyLong(), anyKotlin(), anyKotlin())

        doAnswer { invocation ->
            val callback = invocation.getArgument<(List<ChatEventLogPolicy.AdminOption>, String?) -> Unit>(1)
            callback(listOf(ChatEventLogPolicy.AdminOption(77L, "Maya", "Admin")), null)
            null
        }.`when`(tm).loadChatEventLogAdmins(org.mockito.Mockito.anyLong(), anyKotlin())

        val dialogs =
            ChatEventLogDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
            )
        dialogs.showRecentActionsMenu(supergroupChat())
        ShadowLooper.idleMainLooper()

        // 1. Open Filter Events, clear all, enable Deletions & Edits, and apply
        val initialDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val initialOptions = extractOptions(initialDialog)
        initialDialog.dismiss()
        initialOptions[0].action.invoke()
        ShadowLooper.idleMainLooper()

        val filterDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        extractOptions(filterDialog)[1].action.invoke() // Clear All Filters
        extractOptions(filterDialog)[2].action.invoke() // Message Deletions
        extractOptions(filterDialog)[3].action.invoke() // Message Edits
        extractOptions(filterDialog)[0].action.invoke() // Apply Filters
        ShadowLooper.idleMainLooper()

        assertEquals(2, capturedRequests.size)
        assertTrue(capturedRequests[1].filters.isEnabled(ChatEventLogPolicy.FilterKey.MESSAGE_DELETIONS))
        assertTrue(capturedRequests[1].filters.isEnabled(ChatEventLogPolicy.FilterKey.MESSAGE_EDITS))
        assertEquals(2, capturedRequests[1].filters.enabledCount())

        // 2. Open Filter by Admin and pick Maya (77L)
        val afterFilterDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val afterFilterOptions = extractOptions(afterFilterDialog)
        afterFilterDialog.dismiss()
        afterFilterOptions[1].action.invoke()
        ShadowLooper.idleMainLooper()

        val adminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val mayaOption = extractOptions(adminDialog).first { it.title.contains("Maya") }
        adminDialog.dismiss()
        mayaOption.action.invoke()
        ShadowLooper.idleMainLooper()

        assertEquals(3, capturedRequests.size)
        assertEquals(listOf(77L), capturedRequests[2].userIds)

        // 3. Open Search Log and confirm KeypadTextDialog opens
        val afterAdminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val searchOption = extractOptions(afterAdminDialog)[2]
        afterAdminDialog.dismiss()
        searchOption.action.invoke()
        ShadowLooper.idleMainLooper()

        val searchDialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull(searchDialog)
        searchDialog!!.dismiss()
        (ShadowDialog.getLatestDialog() as? OptionsMenuDialog)?.dismiss()

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun buildSyntheticPage(
        startId: Long,
        count: Int,
        hasMore: Boolean,
    ): ChatEventLogPolicy.Page {
        val events =
            (0 until count).map { offset ->
                val id = startId - offset
                ChatEventLogPolicy.EventItem(
                    id = id,
                    dateSeconds = 1_700_000_000 - offset,
                    actorUserId = 10L,
                    actorName = "Admin",
                    summary = "event #$id",
                    fullDescription = "Full description for event #$id",
                )
            }
        return ChatEventLogPolicy.Page(
            events = events,
            oldestEventId = events.lastOrNull()?.id ?: 0L,
            hasMore = hasMore,
        )
    }

    private fun readField(
        target: Any,
        name: String,
    ): Any? {
        val field = target::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(target)
    }

    @Test
    fun loadOlderEvents_evictsHeadPastCapAndKeepsOldestEventIdAnchored() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val capturedRequests = mutableListOf<ChatEventLogPolicy.Request>()

        val page1 = buildSyntheticPage(startId = 1000L, count = 50, hasMore = true)
        val page2 = buildSyntheticPage(startId = 950L, count = 50, hasMore = true)
        val page3 = buildSyntheticPage(startId = 900L, count = 50, hasMore = true)
        val page4 = buildSyntheticPage(startId = 850L, count = 10, hasMore = false)

        doAnswer { invocation ->
            val request = invocation.getArgument<ChatEventLogPolicy.Request>(1)
            val callback = invocation.getArgument<(ChatEventLogPolicy.Page?, String?) -> Unit>(2)
            capturedRequests.add(request)
            when (request.fromEventId) {
                0L -> callback(page1, null)
                951L -> callback(page2, null)
                901L -> callback(page3, null)
                851L -> callback(page4, null)
                else -> callback(ChatEventLogPolicy.Page(emptyList(), 0L, false), null)
            }
            null
        }.`when`(tm).loadChatEventLog(org.mockito.Mockito.anyLong(), anyKotlin(), anyKotlin())

        val dialogs =
            ChatEventLogDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
            )
        dialogs.showRecentActionsMenu(supergroupChat())
        ShadowLooper.idleMainLooper()

        // Page 1: 50 events, no Back to Latest row
        val dialog1 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options1 = extractOptions(dialog1)
        val staleEvictedRowAction = options1[3].action // Event #1000, will be evicted on page 3
        assertFalse(options1.any { it.title == ChatEventLogDialogs.BACK_TO_LATEST_LABEL })
        dialog1.dismiss()

        // Page 2: 100 events (at cap), still no Back to Latest row
        options1.last().action.invoke()
        ShadowLooper.idleMainLooper()
        val dialog2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options2 = extractOptions(dialog2)
        assertEquals(3 + ChatEventLogDialogs.MAX_RETAINED_EVENTS + 1, options2.size)
        assertFalse(options2.any { it.title == ChatEventLogDialogs.BACK_TO_LATEST_LABEL })
        dialog2.dismiss()

        // Page 3: 150 -> trimmed to 100 (IDs 950..851), Back to Latest row appears at index 3
        options2.last().action.invoke()
        ShadowLooper.idleMainLooper()
        val dialog3 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options3 = extractOptions(dialog3)
        assertEquals(ChatEventLogDialogs.BACK_TO_LATEST_LABEL, options3[3].title)
        assertEquals(3 + 1 + ChatEventLogDialogs.MAX_RETAINED_EVENTS + 1, options3.size)
        assertTrue(options3[4].title.contains("event #950"))
        assertFalse(options3.any { it.title.contains("event #1000") })
        assertTrue(options3[options3.size - 2].title.contains("event #851"))
        // First newly appended row is at index 3 (controls) + 1 (Back to Latest) + 50 (retained prior) = 54 -> page 6
        assertEquals(6, dialog3.currentPage)
        dialog3.dismiss()

        // Clicking an evicted row's stale lambda returns safely to the log dialog without crashing
        staleEvictedRowAction.invoke()
        ShadowLooper.idleMainLooper()
        val recoveredDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(extractOptions(recoveredDialog).any { it.title == ChatEventLogDialogs.BACK_TO_LATEST_LABEL })
        recoveredDialog.dismiss()

        // Page 4 request stays anchored to oldestEventId = 851L
        options3.last().action.invoke()
        ShadowLooper.idleMainLooper()
        assertEquals(4, capturedRequests.size)
        assertEquals(851L, capturedRequests[3].fromEventId)
        val dialog4 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options4 = extractOptions(dialog4)
        assertEquals(3 + 1 + ChatEventLogDialogs.MAX_RETAINED_EVENTS, options4.size)
        assertTrue(options4[4].title.contains("event #940"))
        assertTrue(options4.last().title.contains("event #841"))
        dialog4.dismiss()

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun backToLatestEvents_reloadsFromZeroAndClearsTrimmedRow() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val capturedRequests = mutableListOf<ChatEventLogPolicy.Request>()

        val page1 = buildSyntheticPage(startId = 1000L, count = 50, hasMore = true)
        val page2 = buildSyntheticPage(startId = 950L, count = 50, hasMore = true)
        val page3 = buildSyntheticPage(startId = 900L, count = 50, hasMore = true)

        doAnswer { invocation ->
            val request = invocation.getArgument<ChatEventLogPolicy.Request>(1)
            val callback = invocation.getArgument<(ChatEventLogPolicy.Page?, String?) -> Unit>(2)
            capturedRequests.add(request)
            when (request.fromEventId) {
                0L -> callback(page1, null)
                951L -> callback(page2, null)
                901L -> callback(page3, null)
                else -> callback(ChatEventLogPolicy.Page(emptyList(), 0L, false), null)
            }
            null
        }.`when`(tm).loadChatEventLog(org.mockito.Mockito.anyLong(), anyKotlin(), anyKotlin())

        val dialogs =
            ChatEventLogDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
            )
        dialogs.showRecentActionsMenu(supergroupChat())
        ShadowLooper.idleMainLooper()

        // Advance two pages to trigger head eviction
        val dialog1 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options1 = extractOptions(dialog1)
        dialog1.dismiss()
        options1.last().action.invoke()
        ShadowLooper.idleMainLooper()

        val dialog2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options2 = extractOptions(dialog2)
        dialog2.dismiss()
        options2.last().action.invoke()
        ShadowLooper.idleMainLooper()

        val trimmedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val trimmedOptions = extractOptions(trimmedDialog)
        assertEquals(ChatEventLogDialogs.BACK_TO_LATEST_LABEL, trimmedOptions[3].title)
        trimmedDialog.dismiss()

        // Click "Back to Latest Events"
        trimmedOptions[3].action.invoke()
        ShadowLooper.idleMainLooper()

        assertEquals(4, capturedRequests.size)
        assertEquals(0L, capturedRequests[3].fromEventId)
        val reloadedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val reloadedOptions = extractOptions(reloadedDialog)
        assertEquals(0, reloadedDialog.currentPage)
        assertFalse(reloadedOptions.any { it.title == ChatEventLogDialogs.BACK_TO_LATEST_LABEL })
        assertTrue(reloadedOptions[3].title.contains("event #1000"))
        reloadedDialog.dismiss()

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun cancelRootDialog_clearsCoordinatorStateAndDropsStaleCallbacks() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val notifications = mutableListOf<String>()
        val pendingCallbacks = mutableListOf<(ChatEventLogPolicy.Page?, String?) -> Unit>()

        doAnswer { invocation ->
            val callback = invocation.getArgument<(ChatEventLogPolicy.Page?, String?) -> Unit>(2)
            pendingCallbacks.add(callback)
            null
        }.`when`(tm).loadChatEventLog(org.mockito.Mockito.anyLong(), anyKotlin(), anyKotlin())

        val dialogs =
            ChatEventLogDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { msg, _ -> notifications.add(msg) },
                commitInputEngines = {},
            )
        dialogs.showRecentActionsMenu(supergroupChat())
        ShadowLooper.idleMainLooper()
        assertEquals(1, pendingCallbacks.size)

        // Deliver initial page
        pendingCallbacks[0].invoke(buildSyntheticPage(startId = 200L, count = 2, hasMore = true), null)
        ShadowLooper.idleMainLooper()
        val logDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertNotNull(readField(dialogs, "activeChat"))
        assertNotNull(readField(dialogs, "currentState"))

        // Start a second load, then cancel the root dialog before it returns
        val options = extractOptions(logDialog)
        options.last().action.invoke()
        assertEquals(2, pendingCallbacks.size)
        logDialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        assertNull(readField(dialogs, "activeChat"))
        assertNull(readField(dialogs, "currentState"))

        // Delivering the stale in-flight callback must not show a dialog or notify
        val dialogsBefore = ShadowDialog.getShownDialogs().size
        pendingCallbacks[1].invoke(buildSyntheticPage(startId = 198L, count = 2, hasMore = false), null)
        ShadowLooper.idleMainLooper()
        assertEquals(dialogsBefore, ShadowDialog.getShownDialogs().size)
        assertTrue(notifications.isEmpty())

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun asyncCallbacks_droppedAfterActivityDestroyed() {
        // 1. reloadLog callback dropped after activity destruction
        run {
            val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
            val activity = controller.get()
            activity.setTheme(R.style.Theme_TeleFlip)
            val tm = mock(TelegramManager::class.java)
            val notifications = mutableListOf<String>()
            var pendingCallback: ((ChatEventLogPolicy.Page?, String?) -> Unit)? = null

            doAnswer { invocation ->
                pendingCallback = invocation.getArgument(2)
                null
            }.`when`(tm).loadChatEventLog(org.mockito.Mockito.anyLong(), anyKotlin(), anyKotlin())

            val dialogs =
                ChatEventLogDialogs(
                    activity = activity,
                    telegramManager = tm,
                    notify = { msg, _ -> notifications.add(msg) },
                    commitInputEngines = {},
                )
            dialogs.showRecentActionsMenu(supergroupChat())
            assertNotNull(pendingCallback)

            val dialogsBefore = ShadowDialog.getShownDialogs().size
            controller.pause().stop().destroy()
            ShadowLooper.idleMainLooper()

            pendingCallback!!.invoke(buildSyntheticPage(startId = 100L, count = 1, hasMore = false), null)
            pendingCallback!!.invoke(null, "Network error")
            ShadowLooper.idleMainLooper()

            assertEquals(dialogsBefore, ShadowDialog.getShownDialogs().size)
            assertTrue(notifications.isEmpty())
        }

        // 2. loadOlderEvents & showFilterAdminMenu callbacks dropped after activity destruction
        run {
            val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
            val activity = controller.get()
            activity.setTheme(R.style.Theme_TeleFlip)
            val tm = mock(TelegramManager::class.java)
            val notifications = mutableListOf<String>()
            var olderCallback: ((ChatEventLogPolicy.Page?, String?) -> Unit)? = null
            var adminCallback: ((List<ChatEventLogPolicy.AdminOption>, String?) -> Unit)? = null

            doAnswer { invocation ->
                val request = invocation.getArgument<ChatEventLogPolicy.Request>(1)
                val callback = invocation.getArgument<(ChatEventLogPolicy.Page?, String?) -> Unit>(2)
                if (request.fromEventId == 0L) {
                    callback(buildSyntheticPage(startId = 300L, count = 1, hasMore = true), null)
                } else {
                    olderCallback = callback
                }
                null
            }.`when`(tm).loadChatEventLog(org.mockito.Mockito.anyLong(), anyKotlin(), anyKotlin())

            doAnswer { invocation ->
                adminCallback = invocation.getArgument(1)
                null
            }.`when`(tm).loadChatEventLogAdmins(org.mockito.Mockito.anyLong(), anyKotlin())

            val dialogs =
                ChatEventLogDialogs(
                    activity = activity,
                    telegramManager = tm,
                    notify = { msg, _ -> notifications.add(msg) },
                    commitInputEngines = {},
                )
            dialogs.showRecentActionsMenu(supergroupChat())
            ShadowLooper.idleMainLooper()

            val logDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            val options = extractOptions(logDialog)
            logDialog.dismiss()

            // Fire both older-events and filter-admin requests
            options.last().action.invoke()
            options[1].action.invoke()
            assertNotNull(olderCallback)
            assertNotNull(adminCallback)

            val dialogsBefore = ShadowDialog.getShownDialogs().size
            controller.pause().stop().destroy()
            ShadowLooper.idleMainLooper()

            olderCallback!!.invoke(buildSyntheticPage(startId = 299L, count = 1, hasMore = false), null)
            adminCallback!!.invoke(listOf(ChatEventLogPolicy.AdminOption(1L, "Alex", "Admin")), null)
            ShadowLooper.idleMainLooper()

            assertEquals(dialogsBefore, ShadowDialog.getShownDialogs().size)
            assertTrue(notifications.isEmpty())
        }
    }
}
