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
import org.junit.Assert.assertNotNull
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
            val callback = invocation.getArgument<(List<com.teleflip.app.model.GroupMember>, String?) -> Unit>(1)
            callback(emptyList(), null)
            null
        }.`when`(tm).loadGroupMembers(org.mockito.Mockito.anyLong(), anyKotlin())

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

        val membersDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(membersDialog)
        val options = extractOptions(membersDialog!!)
        val recentOption = options.firstOrNull { it.title.contains("Recent Actions") }
        assertNotNull(recentOption)
        recentOption!!.action.invoke()
        assertTrue(recentActionsOpened)

        membersDialog.dismiss()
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
}
