package com.teleflip.app.ui

import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class AttachMenuDialogsTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var composeHost: AttachComposeHost
    private lateinit var chatHost: AttachChatHost
    private lateinit var historyHost: AttachHistoryHost
    private lateinit var featureMenus: TelegramFeatureMenus
    private lateinit var sendOptionsDialogs: SendOptionsDialogs
    private lateinit var forumTopicDialogs: ForumTopicDialogs
    private lateinit var attachMenuDialogs: AttachMenuDialogs

    private val directChat =
        ChatModel(
            id = 101L,
            title = "Alice",
            lastMessage = "Hello",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    private val groupChat =
        ChatModel(
            id = 202L,
            title = "Team Flip",
            lastMessage = "Ship it",
            time = "10:05",
            unreadCount = 2,
            chatType = ChatType.GROUP,
            avatarLetters = "TF",
        )

    private val channelChat =
        ChatModel(
            id = 303L,
            title = "Flip News",
            lastMessage = "Update",
            time = "10:10",
            unreadCount = 1,
            chatType = ChatType.CHANNEL,
            avatarLetters = "FN",
        )

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.connectionState).thenReturn(MutableStateFlow("Connected"))
        `when`(telegramManager.getEnabledProxy()).thenReturn(null)
        composeHost = mock(AttachComposeHost::class.java)
        chatHost = mock(AttachChatHost::class.java)
        historyHost = mock(AttachHistoryHost::class.java)
        featureMenus = mock(TelegramFeatureMenus::class.java)
        sendOptionsDialogs = mock(SendOptionsDialogs::class.java)
        forumTopicDialogs = mock(ForumTopicDialogs::class.java)
        attachMenuDialogs =
            AttachMenuDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                composeHost = composeHost,
                chatHost = chatHost,
                historyHost = historyHost,
                menus =
                    AttachMenuMenus(
                        featureMenus = featureMenus,
                        sendOptionsDialogs = sendOptionsDialogs,
                        forumTopicDialogs = forumTopicDialogs,
                        chatMuteBlockedUsersDialogs = mock(ChatMuteBlockedUsersDialogs::class.java),
                        sharedMediaDialogs = mock(SharedMediaDialogs::class.java),
                    ),
            )
    }

    @Test
    fun attachMenu_fitsOnSinglePageWithCoreComposeActionsAcrossAllChatTypes() {
        for (chatType in listOf(ChatType.DIRECT, ChatType.GROUP, ChatType.BOT, ChatType.CHANNEL)) {
            val chat = directChat.copy(id = chatType.ordinal.toLong() + 1L, chatType = chatType)
            attachMenuDialogs.showAttachMenu(chat)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            val options = extractOptions(dialog)
            val titles = options.map { it.title }

            assertTrue("Expected <= 9 items for $chatType, got ${options.size}", options.size <= 9)
            assertEquals("Attach", dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
            assertEquals("Chat", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text?.toString())
            assertTrue("Expected zero destructive rows in Attach for $chatType", options.none { it.isDestructive })
            assertTrue("Expected no duplicate Chat & Admin... row in Attach", titles.none { it.contains("Chat & Admin") })
            assertEquals("Expected exactly one GIF/Sticker row", 1, titles.count { it.contains("GIF", ignoreCase = true) })
            assertTrue("Expected Send Photo on page 1", "Send Photo" in titles)
            assertTrue("Expected Send Video on page 1", "Send Video" in titles)
            assertTrue("Expected Send File / Document on page 1", "Send File / Document" in titles)
            assertTrue("Expected Send Sticker / GIF on page 1", "Send Sticker / GIF" in titles)
            assertTrue("Expected Record Voice Message on page 1", "Record Voice Message" in titles)
            assertTrue("Expected Quick Replies on page 1", "Quick Replies" in titles)
            assertTrue("Expected More Attachments... on page 1", "More Attachments..." in titles)
            assertEquals("Call Contact should appear only in DIRECT chats", chatType == ChatType.DIRECT, "Call Contact" in titles)

            dialog.dismiss()
        }
    }

    @Test
    fun attachMenu_sendStickerGifAndSendVideoRouteCorrectly() {
        attachMenuDialogs.showAttachMenu(directChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(dialog)

        options.first { it.title == "Send Sticker / GIF" }.action.invoke()
        verify(composeHost).showGifStickerPicker(directChat, false)

        options.first { it.title == "Send Video" }.action.invoke()
        verify(sendOptionsDialogs).showSendVideoOrGifPicker(directChat)

        dialog.dismiss()
    }

    @Test
    fun moreAttachments_fitsOnSinglePageRoutesToHostsAndBackReturnsToAttach() {
        attachMenuDialogs.showAttachMenu(directChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val attachDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

        extractOptions(attachDialog).first { it.title == "More Attachments..." }.action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val moreDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("More Attachments", moreDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        val options = extractOptions(moreDialog)
        assertEquals(9, options.size)

        options.first { it.title == "Send Photo Album (2–10 photos)" }.action.invoke()
        verify(historyHost).pickPhotoAlbum(directChat)
        options.first { it.title == "Record Video Note" }.action.invoke()
        verify(composeHost).startVideoNote(directChat)
        options.first { it.title == "Speech-to-Text" }.action.invoke()
        verify(composeHost).startDictation(directChat)
        options.first { it.title == "Share a Contact" }.action.invoke()
        verify(featureMenus).contactPicker(directChat.id)
        options.first { it.title == "Insert Formatting" }.action.invoke()
        verify(historyHost).showFormattingMenu()
        options.first { it.title == "Create Poll" }.action.invoke()
        verify(sendOptionsDialogs).showCreatePollDialog(directChat)
        options.first { it.title == "Create Checklist" }.action.invoke()
        verify(sendOptionsDialogs).showCreateChecklistDialog(directChat)
        options.first { it.title == "Send Dice / Game..." }.action.invoke()
        verify(sendOptionsDialogs).showDiceGameMenu(directChat)
        options.first { it.title == "Send GPS Location" }.action.invoke()
        verify(composeHost).sendLocation(directChat)

        moreDialog.findViewById<TextView>(R.id.tv_softkey_right)?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedAttach = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Attach", returnedAttach.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        returnedAttach.dismiss()
        attachDialog.dismiss()
    }

    @Test
    fun chatMenu_fitsOnSinglePageWithZeroDestructiveRowsAndBackReturnsToAttach() {
        for (chatType in listOf(ChatType.DIRECT, ChatType.GROUP, ChatType.BOT, ChatType.CHANNEL)) {
            val chat = directChat.copy(id = chatType.ordinal.toLong() + 10L, chatType = chatType)
            attachMenuDialogs.showAttachMenu(chat)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val attachDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

            attachDialog.findViewById<TextView>(R.id.tv_softkey_left)?.performClick()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            assertFalse("Attach dialog should dismiss when switching to Chat", attachDialog.isShowing)
            val chatDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            assertEquals("Chat", chatDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
            val options = extractOptions(chatDialog)

            assertTrue("Expected <= 9 items in Chat for $chatType, got ${options.size}", options.size <= 9)
            assertTrue("Expected zero destructive rows on Chat page 1 for $chatType", options.none { it.isDestructive })
            assertTrue(options.any { it.title.contains("View Profile / Details") })
            assertTrue(options.any { it.title.contains("Search in This Chat") })
            assertTrue(options.any { it.title.contains("Shared Media") })
            assertTrue(options.any { it.title.contains("Mute Notifications") })
            assertTrue(options.any { it.title.contains("Send Options") })
            assertTrue(options.any { it.title == "Select Messages" })
            assertTrue(options.any { it.title == "Admin & History..." })

            chatDialog.findViewById<TextView>(R.id.tv_softkey_right)?.performClick()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val returnedAttach = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            assertEquals("Attach", returnedAttach.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
            returnedAttach.dismiss()
        }
    }

    @Test
    fun adminAndHistory_fitsOnSinglePageFlattensExportAndReturnsToChatOnBack() {
        for (chat in listOf(directChat, groupChat, channelChat, directChat.copy(id = 404L, chatType = ChatType.BOT))) {
            attachMenuDialogs.showChatAndAdminMenu(chat)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val chatDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

            extractOptions(chatDialog).first { it.title == "Admin & History..." }.action.invoke()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            val adminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            assertEquals("Admin & History", adminDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
            val adminOptions = extractOptions(adminDialog)
            assertTrue("Expected <= 9 items in Admin & History for ${chat.chatType}, got ${adminOptions.size}", adminOptions.size <= 9)

            val exportRows = adminOptions.filter { it.title.contains("Export", ignoreCase = true) }
            assertEquals("Expected exactly one export row", 1, exportRows.size)
            assertEquals("💾 Export Chat History", exportRows.first().title)

            exportRows.first().action.invoke()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            verify(historyHost).showExportChatHistory(chat)
            assertEquals(
                "Export should launch directly without an intermediate submenu",
                adminDialog,
                ShadowDialog.getLatestDialog(),
            )

            adminDialog.findViewById<TextView>(R.id.tv_softkey_right)?.performClick()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val returnedChat = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            assertEquals("Chat", returnedChat.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
            returnedChat.dismiss()
            chatDialog.dismiss()
        }
    }

    @Test
    fun adminAndHistory_groupAdminToolsSubmenuRoutesAndReturnsToAdminAndHistory() {
        attachMenuDialogs.showChatAndAdminMenu(groupChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val chatDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

        extractOptions(chatDialog).first { it.title == "Admin & History..." }.action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val adminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

        extractOptions(adminDialog).first { it.title == "Group Admin Tools..." }.action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val toolsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Group Admin Tools", toolsDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        val toolsOptions = extractOptions(toolsDialog)
        assertTrue(toolsOptions.size <= 9)

        toolsOptions.first { it.title.contains("Forum Topics") }.action.invoke()
        verify(forumTopicDialogs).showForumTopicsMenu(groupChat)
        toolsOptions.first { it.title == GroupInfoEditPolicy.menuLabel(false) }.action.invoke()
        verify(chatHost).showGroupInfoEdit(groupChat)
        toolsOptions.first { it.title.contains("Recent Actions") }.action.invoke()
        verify(chatHost).showRecentActions(groupChat)

        toolsDialog.findViewById<TextView>(R.id.tv_softkey_right)?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedAdmin = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Admin & History", returnedAdmin.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        returnedAdmin.dismiss()
        adminDialog.dismiss()
        chatDialog.dismiss()
    }

    @Test
    fun adminAndHistory_marksDestructiveActionsAndRendersErrorRedText() {
        for (chat in listOf(directChat, groupChat)) {
            attachMenuDialogs.showChatAndAdminMenu(chat)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val chatDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

            extractOptions(chatDialog).first { it.title == "Admin & History..." }.action.invoke()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val adminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            val options = extractOptions(adminDialog)

            val clearOpt = options.find { it.title == "🗑️ Clear Chat History" }
            val deleteOpt = options.find { it.title == ChatDeletionPolicy.deleteMenuLabel(chat) }
            val reportOpt = options.find { it.title == ReportChatPolicy.menuLabel(chat.title) }

            assertNotNull("Clear Chat History must exist for ${chat.chatType}", clearOpt)
            assertNotNull("Delete/Leave Chat must exist for ${chat.chatType}", deleteOpt)
            assertNotNull("Report Chat must exist for ${chat.chatType}", reportOpt)
            assertTrue("Clear Chat History must be destructive", clearOpt!!.isDestructive)
            assertTrue("Delete/Leave Chat must be destructive", deleteOpt!!.isDestructive)
            assertTrue("Report Chat must be destructive", reportOpt!!.isDestructive)

            val rv = adminDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
            assertNotNull(rv)
            rv!!.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(533, android.view.View.MeasureSpec.EXACTLY),
            )
            rv.layout(0, 0, 320, 533)

            val expectedErrorColor = ContextCompat.getColor(activity, R.color.text_error)
            val clearPos = options.indexOf(clearOpt)
            val vh = rv.findViewHolderForAdapterPosition(clearPos)
            assertNotNull("Expected ViewHolder for Clear Chat History on page 1", vh)
            val labelView = vh!!.itemView.findViewById<TextView>(R.id.tv_option_label)
            assertEquals("Clear Chat History should render in R.color.text_error", expectedErrorColor, labelView.currentTextColor)

            adminDialog.dismiss()
            chatDialog.dismiss()
        }
    }

    @Test
    fun adminAndHistory_omitsReportForSecretChatWhileKeepingDeleteAndClearDestructive() {
        val secretChat = directChat.copy(id = 303L, isSecretChat = true)
        attachMenuDialogs.showChatAndAdminMenu(secretChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val chatDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

        extractOptions(chatDialog).first { it.title == "Admin & History..." }.action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val adminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(adminDialog)

        assertTrue(options.none { it.title == ReportChatPolicy.menuLabel(secretChat.title) })
        assertTrue(options.first { it.title == "🗑️ Clear Chat History" }.isDestructive)
        assertTrue(options.first { it.title == ChatDeletionPolicy.deleteMenuLabel(secretChat) }.isDestructive)

        adminDialog.dismiss()
        chatDialog.dismiss()
    }

    @Test
    fun chatMenu_gatesJoinGroupChannelOnNonMembershipState() {
        // Joined group & channel do not show Join group / channel
        for (joined in listOf(groupChat.copy(isMember = true), channelChat.copy(isMember = true))) {
            attachMenuDialogs.showChatAndAdminMenu(joined)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            assertTrue(
                "Joined ${joined.chatType} must not show Join group / channel",
                extractOptions(dialog).none { it.title == "Join group / channel" },
            )
            dialog.dismiss()
        }

        // Unjoined group & channel show Join group / channel on page 1 and route to featureMenus.join
        for (unjoined in listOf(groupChat.copy(isMember = false), channelChat.copy(isMember = false))) {
            attachMenuDialogs.showChatAndAdminMenu(unjoined)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            val options = extractOptions(dialog)
            assertTrue("Unjoined ${unjoined.chatType} Chat menu must fit on 1 page", options.size <= 9)
            val joinOpt = options.find { it.title == "Join group / channel" }
            assertNotNull("Unjoined ${unjoined.chatType} must show Join group / channel", joinOpt)
            joinOpt!!.action.invoke()
            verify(featureMenus).join(unjoined)
            dialog.dismiss()
        }

        // Direct & Bot chats never show Join group / channel
        for (nonGroup in listOf(directChat.copy(isMember = false), directChat.copy(chatType = ChatType.BOT, isMember = false))) {
            attachMenuDialogs.showChatAndAdminMenu(nonGroup)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            assertTrue(extractOptions(dialog).none { it.title == "Join group / channel" })
            dialog.dismiss()
        }
    }

    @Test
    fun attachMenu_keepsDynamicRecoveryOptionsAtTopWhenConnectionDegraded() {
        `when`(telegramManager.connectionState).thenReturn(MutableStateFlow("Connecting..."))
        attachMenuDialogs.showAttachMenu(directChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(dialog)
        assertEquals("🔄 Reconnect", options[0].title)
        assertEquals("🌐 Proxy Settings", options[1].title)
        assertEquals("Send Photo", options[2].title)
        dialog.dismiss()
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }
}
