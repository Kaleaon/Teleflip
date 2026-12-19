package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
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
                        sendOptionsDialogs = mock(SendOptionsDialogs::class.java),
                        forumTopicDialogs = mock(ForumTopicDialogs::class.java),
                        chatMuteBlockedUsersDialogs = mock(ChatMuteBlockedUsersDialogs::class.java),
                        sharedMediaDialogs = mock(SharedMediaDialogs::class.java),
                    ),
            )
    }

    @Test
    fun attachMenu_fitsInTwoPagesWithOnlyComposeActionsAcrossAllChatTypes() {
        for (chatType in listOf(ChatType.DIRECT, ChatType.GROUP, ChatType.BOT, ChatType.CHANNEL)) {
            val chat = directChat.copy(id = chatType.ordinal.toLong() + 1L, chatType = chatType)
            attachMenuDialogs.showAttachMenu(chat)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            val options = extractOptions(dialog)
            val pageCount = (options.size + 8) / 9

            assertTrue("Expected <= 18 items for $chatType, got ${options.size}", options.size <= 18)
            assertTrue("Expected <= 2 pages for $chatType, got $pageCount", pageCount <= 2)
            assertEquals("Attach • 1/2", dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
            assertEquals("Chat", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text?.toString())
            assertTrue("Expected zero destructive rows in Attach for $chatType", options.none { it.isDestructive })
            assertTrue("Expected Symbols & Emoji (*) to be removed", options.none { it.title.contains("Symbols & Emoji") })
            assertTrue("Expected no Export rows in Attach", options.none { it.title.contains("Export Chat History") })
            assertTrue("Expected no Clear Chat History in Attach", options.none { it.title.contains("Clear Chat History") })
            assertTrue("Expected Chat & Admin... entry in Attach", options.any { it.title == "Chat & Admin..." })

            val albumIdx = options.indexOfFirst { it.title == "Send photo album (2–10 photos)" }
            val contactIdx = options.indexOfFirst { it.title == "Share a contact" }
            val formattingIdx = options.indexOfFirst { it.title == "Insert formatting" }
            assertTrue("Send photo album must be on page 1 or 2 for $chatType", albumIdx in 0..17)
            assertTrue("Share a contact must be on page 1 or 2 for $chatType", contactIdx in 0..17)
            assertTrue("Insert formatting must be on page 1 or 2 for $chatType", formattingIdx in 0..17)

            dialog.dismiss()
        }
    }

    @Test
    fun attachMenu_composeActionsRouteToHosts() {
        attachMenuDialogs.showAttachMenu(directChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(dialog)

        options.first { it.title == "Send photo album (2–10 photos)" }.action.invoke()
        verify(historyHost).pickPhotoAlbum(directChat)

        options.first { it.title == "Insert formatting" }.action.invoke()
        verify(historyHost).showFormattingMenu()

        dialog.dismiss()
    }

    @Test
    fun attachMenu_leftSoftkeyAndChatAdminRowOpenSubmenuAndBackReturnsToAttach() {
        attachMenuDialogs.showAttachMenu(groupChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val attachDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

        // Pressing Left Softkey ("Chat") opens "Chat & Admin"
        attachDialog.findViewById<TextView>(R.id.tv_softkey_left)?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse("Attach dialog should dismiss when switching to Chat & Admin", attachDialog.isShowing)
        val chatAdminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val titleText = chatAdminDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue("Expected Chat & Admin title, got '$titleText'", titleText.startsWith("Chat & Admin"))

        val groupOptions = extractOptions(chatAdminDialog)
        assertTrue("Expected group members in Chat & Admin", groupOptions.any { it.title.contains("Group Members") })
        assertTrue("Expected search in Chat & Admin", groupOptions.any { it.title.contains("Search in This Chat") })
        assertTrue("Expected Symbols & Emoji (*) to stay removed", groupOptions.none { it.title.contains("Symbols & Emoji") })

        // Pressing Right Softkey ("Back") returns to "Attach"
        chatAdminDialog.findViewById<TextView>(R.id.tv_softkey_right)?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedAttach = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val returnedTitle = returnedAttach.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue("Expected Back to return to Attach, got '$returnedTitle'", returnedTitle.startsWith("Attach"))

        // Selecting "Chat & Admin..." row also opens "Chat & Admin"
        extractOptions(returnedAttach).first { it.title == "Chat & Admin..." }.action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val reopenedAdmin = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(
            reopenedAdmin.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty().startsWith("Chat & Admin"),
        )
        reopenedAdmin.dismiss()
        returnedAttach.dismiss()
    }

    @Test
    fun chatAndAdmin_consolidatesExportIntoSubmenuRoutingBothExportFlows() {
        attachMenuDialogs.showChatAndAdminMenu(directChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val adminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val adminOptions = extractOptions(adminDialog)

        val exportRows = adminOptions.filter { it.title.contains("Export", ignoreCase = true) || it.title.contains("Download Chat", ignoreCase = true) }
        assertEquals("Expected exactly one consolidated export row", 1, exportRows.size)
        assertTrue(exportRows.first().title.contains("Export Chat History..."))

        // Open export submenu
        exportRows.first().action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val exportDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Export Chat History", exportDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        val exportChoices = extractOptions(exportDialog)
        assertEquals(2, exportChoices.size)

        // Choice 1: full storage archive
        exportChoices[0].action.invoke()
        verify(historyHost).showExportChatHistory(directChat)

        // Choice 2: quick format export
        exportChoices[1].action.invoke()
        verify(historyHost).showChatExportFormat(directChat.id, directChat.title)

        exportDialog.dismiss()
        adminDialog.dismiss()
    }

    @Test
    fun chatAndAdmin_marksDestructiveActionsAndRendersErrorRedText() {
        for (chat in listOf(directChat, groupChat)) {
            attachMenuDialogs.showChatAndAdminMenu(chat)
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

            // Navigate to the last page where the destructive rows sit and verify error-red text color
            val pageCount = (options.size + 8) / 9
            repeat(pageCount - 1) {
                adminDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
                ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            }
            val rv = adminDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
            assertNotNull(rv)
            rv!!.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(533, android.view.View.MeasureSpec.EXACTLY),
            )
            rv.layout(0, 0, 320, 533)

            val expectedErrorColor = ContextCompat.getColor(activity, R.color.text_error)
            val lastPageStart = (pageCount - 1) * 9
            val clearPosOnPage = options.indexOf(clearOpt) - lastPageStart
            val vh = rv.findViewHolderForAdapterPosition(clearPosOnPage)
            assertNotNull("Expected ViewHolder for Clear Chat History on last page", vh)
            val labelView = vh!!.itemView.findViewById<TextView>(R.id.tv_option_label)
            assertEquals("Clear Chat History should render in R.color.text_error", expectedErrorColor, labelView.currentTextColor)

            adminDialog.dismiss()
        }
    }

    @Test
    fun chatAndAdmin_omitsReportForSecretChatWhileKeepingDeleteAndClearDestructive() {
        val secretChat = directChat.copy(id = 303L, isSecretChat = true)
        attachMenuDialogs.showChatAndAdminMenu(secretChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val adminDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(adminDialog)

        assertTrue(options.none { it.title == ReportChatPolicy.menuLabel(secretChat.title) })
        assertTrue(options.first { it.title == "🗑️ Clear Chat History" }.isDestructive)
        assertTrue(options.first { it.title == ChatDeletionPolicy.deleteMenuLabel(secretChat) }.isDestructive)

        adminDialog.dismiss()
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }
}
