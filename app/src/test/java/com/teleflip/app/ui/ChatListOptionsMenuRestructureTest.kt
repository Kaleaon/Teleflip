// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatListOptionsMenuRestructureTest {
    private lateinit var context: Context
    private var controller: ActivityController<MainActivity>? = null

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        ShadowLooper.idleMainLooper()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        TelegramManager.resetInstanceForTesting()
    }

    private fun launchReadyActivity(chats: List<ChatModel> = emptyList()): MainActivity {
        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        controller = ctrl
        val activity = ctrl.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        if (chats.isNotEmpty()) {
            activity.telegramManager.setChatsForTesting(chats)
        }
        ShadowLooper.idleMainLooper()
        return activity
    }

    private fun extractOptionsDialogs(activity: MainActivity): ChatListOptionsDialogs {
        val field = MainActivity::class.java.getDeclaredField("chatListOptionsDialogs\$delegate")
        field.isAccessible = true
        val lazy = field.get(activity) as Lazy<*>
        return lazy.value as ChatListOptionsDialogs
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractMenuOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    private fun sampleChat(
        id: Long = 100L,
        title: String = "Mom",
        unreadCount: Int = 0,
        isMarkedUnread: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "Hello",
            time = "12:00",
            unreadCount = unreadCount,
            chatType = ChatType.DIRECT,
            avatarLetters = title.take(2).uppercase(),
            isMarkedUnread = isMarkedUnread,
        )

    @Test
    fun rootMenuWithPopulatedChatsFitsSinglePageInExactOrder() {
        val activity = launchReadyActivity(listOf(sampleChat(title = "Mom", unreadCount = 2)))
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val header = dialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString()
        assertEquals("Chat Options • 1/2", header)

        val options = extractMenuOptions(dialog)
        assertEquals(10, options.size)
        assertEquals("➕ New Chat / Group / Channel", options[0].title)
        assertEquals("🔍 Search (Chats, Contacts, Messages) (shortcut: *)", options[1].title)
        assertEquals("💬 This Chat: Mom ▸", options[2].title)
        assertEquals("☑ Select Chats", options[3].title)
        assertEquals("⭐ Saved Messages", options[4].title)
        assertEquals("👥 Telegram Contacts", options[5].title)
        assertTrue(options[6].title.startsWith("📞 Calls"))
        assertTrue(options[7].title.startsWith("📖 Stories"))
        assertEquals("⚙️ Settings (shortcut: 0)", options[8].title)
        assertEquals("⋯ More Tools ▸", options[9].title)

        val removedTitles = listOf("MCP Speech Test", "Diagnostics & Error Log", "Chat Folders", "Proxy Settings", "Log Out")
        removedTitles.forEach { forbidden ->
            assertFalse("Root menu should not contain $forbidden", options.any { it.title.contains(forbidden) })
        }
        dialog.dismiss()
    }

    @Test
    fun rootMenuWhenEmptyOmitsThisChatAndKeepsNewChatAtSlotOne() {
        val activity = launchReadyActivity(emptyList())
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        assertEquals("Chat Options", dialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())

        val options = extractMenuOptions(dialog)
        assertEquals(8, options.size)
        assertEquals("➕ New Chat / Group / Channel", options[0].title)
        assertEquals("🔍 Search (Chats, Contacts, Messages) (shortcut: *)", options[1].title)
        assertFalse(options.any { it.title.contains("This Chat:") })
        assertEquals("⋯ More Tools ▸", options.last().title)

        // Pressing keypad 1 launches NewChatDialog immediately
        dialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        val nextDialog = ShadowDialog.getLatestDialog()
        assertTrue("Pressing 1 should open NewChatDialog, got $nextDialog", nextDialog is NewChatDialog)
        nextDialog?.dismiss()
    }

    @Test
    fun thisChatSubmenuShowsUnifiedReadUnreadAndMoreChatSettingsAndReturnsOnBack() {
        val activity = launchReadyActivity(listOf(sampleChat(id = 1L, title = "Mom", unreadCount = 3)))
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()

        val rootDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Press 3 to open This Chat: Mom
        rootDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()

        val thisChatDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(thisChatDialog)
        assertEquals("This Chat: Mom • 1/2", thisChatDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        val chatOptions = extractMenuOptions(thisChatDialog)
        assertEquals(10, chatOptions.size)
        assertEquals("👁 Preview Chat", chatOptions[0].title)
        assertEquals("ℹ️ Chat Details", chatOptions[1].title)
        assertTrue(chatOptions[2].title.contains("Pin Mom"))
        assertTrue(chatOptions[3].title.contains("Mute Notifications"))
        assertEquals("✓✓ Mark Mom Read", chatOptions[4].title)
        assertTrue(chatOptions[5].title.contains("Archive Mom"))
        assertTrue(chatOptions[6].title.contains("Assign Mom to Folder"))
        assertTrue(chatOptions[7].title.contains("Delete"))
        assertEquals("☑ Select Multiple Chats", chatOptions[8].title)
        assertEquals("⚙️ More Chat Settings ▸", chatOptions[9].title)

        // Open More Chat Settings (page 2, slot 1)
        thisChatDialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.idleMainLooper()
        thisChatDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        val moreSettingsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(moreSettingsDialog)
        assertEquals("More Chat Settings", moreSettingsDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        val moreSettingsOptions = extractMenuOptions(moreSettingsDialog)
        assertEquals(3, moreSettingsOptions.size)
        assertEquals("🖼 Chat Wallpaper...", moreSettingsOptions[0].title)
        assertEquals("💬 Chat Theme...", moreSettingsOptions[1].title)
        assertEquals("📥 Export Chat History", moreSettingsOptions[2].title)

        // Back from More Chat Settings returns to This Chat: Mom
        moreSettingsDialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        val returnedThisChat = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertEquals("This Chat: Mom • 1/2", returnedThisChat?.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())

        // Back from This Chat: Mom returns to Chat Options
        returnedThisChat!!.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        val returnedRoot = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertEquals("Chat Options • 1/2", returnedRoot?.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        returnedRoot?.dismiss()
    }

    @Test
    fun thisChatUnifiedReadUnreadAdaptsToMarkedUnreadAndReadStates() {
        val activity = launchReadyActivity(listOf(sampleChat(id = 1L, title = "Mom", unreadCount = 0, isMarkedUnread = true)))
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onKeyDown(
            KeyEvent.KEYCODE_3,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3),
        )
        ShadowLooper.idleMainLooper()
        val markedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("✓✓ Clear unread mark", extractMenuOptions(markedDialog)[4].title)
        markedDialog.dismiss()

        activity.telegramManager.setChatsForTesting(listOf(sampleChat(id = 1L, title = "Mom", unreadCount = 0, isMarkedUnread = false)))
        repeat(20) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        ShadowLooper.idleMainLooper()
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onKeyDown(
            KeyEvent.KEYCODE_3,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3),
        )
        ShadowLooper.idleMainLooper()
        val readDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Mark as unread", extractMenuOptions(readDialog)[4].title)
        readDialog.dismiss()
    }

    @Test
    fun moreToolsSubmenuExposesSecondaryUtilitiesAndReturnsToChatOptionsOnBack() {
        val activity = launchReadyActivity(listOf(sampleChat(id = 1L, title = "Mom")))
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()

        val rootDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Page 2 slot 1 is More Tools
        rootDialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.idleMainLooper()
        rootDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val moreToolsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(moreToolsDialog)
        assertEquals("More Tools", moreToolsDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        val options = extractMenuOptions(moreToolsDialog)
        assertEquals(7, options.size)
        assertTrue(options.any { it.title.contains("Accounts") })
        assertTrue(options.any { it.title.contains("Open Telegram link / Join chat") })
        assertTrue(options.any { it.title.contains("Browser") })
        assertTrue(options.any { it.title.contains("Pictures") })
        assertTrue(options.any { it.title.contains("Premium, Stars & Gifts") })
        assertTrue(options.any { it.title.contains("Refresh Chats") })
        assertTrue(options.any { it.title.contains("Reconnect") })

        moreToolsDialog.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        val returnedRoot = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertEquals("Chat Options • 1/2", returnedRoot?.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        returnedRoot?.dismiss()
    }

    @Test
    fun settingsLaunchesMcpSpeechTestFromMcpSettingsAndDiagnosticsFromHelpAndSupport() {
        val activity = launchReadyActivity()
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0, 0))
        ShadowLooper.idleMainLooper()

        // 1. Developer & API -> Speech Server -> MCP Speech Test opens McpTestDialog
        activity.findViewById<View>(R.id.row_settings_cat_developer).performClick()
        ShadowLooper.idleMainLooper()
        activity.findViewById<Button>(R.id.btn_mcp_settings).performClick()
        ShadowLooper.idleMainLooper()
        val mcpSettings = ShadowDialog.getLatestDialog() as? McpSettingsDialog
        assertNotNull("Expected McpSettingsDialog to open from Settings", mcpSettings)
        mcpSettings!!.findViewById<Button>(R.id.btn_mcp_speech_test).performClick()
        ShadowLooper.idleMainLooper()
        val mcpTest = ShadowDialog.getLatestDialog() as? McpTestDialog
        assertNotNull("Expected McpTestDialog to open from McpSettingsDialog", mcpTest)
        mcpTest!!.dismiss()
        if (mcpSettings.isShowing) mcpSettings.dismiss()
        ShadowLooper.idleMainLooper()

        // 2. Backup & Support -> Diagnostics & Error Log opens DiagnosticsDialog
        activity.onBackPressed()
        ShadowLooper.idleMainLooper()
        activity.findViewById<View>(R.id.row_settings_cat_backup).performClick()
        ShadowLooper.idleMainLooper()
        val btnDiagnostics = activity.findViewById<Button>(R.id.btn_diagnostics)
        assertNotNull(btnDiagnostics)
        btnDiagnostics.performClick()
        ShadowLooper.idleMainLooper()
        val diagnosticsDialog = ShadowDialog.getLatestDialog() as? DiagnosticsDialog
        assertNotNull("Expected DiagnosticsDialog to open from Settings", diagnosticsDialog)
        diagnosticsDialog!!.dismiss()
    }

    @Test
    fun lockAppMenuOptionHiddenWhenPasscodeDisabledAndLocksWhenEnabled() {
        val disabledActivity = launchReadyActivity(listOf(sampleChat(id = 1L, title = "Mom")))
        val disabledLockBtn = disabledActivity.findViewById<View>(R.id.btn_quick_lock)
        assertNotNull(disabledLockBtn)
        assertEquals(View.GONE, disabledLockBtn.visibility)

        extractOptionsDialogs(disabledActivity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()
        val disabledDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(disabledDialog)
        assertFalse(
            "Lock App must not appear when Passcode Lock is disabled",
            extractMenuOptions(disabledDialog!!).any { it.title.contains("Lock App") },
        )
        disabledDialog.dismiss()

        controller?.pause()?.stop()?.destroy()
        controller = null
        ShadowLooper.idleMainLooper()

        PasscodeManager.setPasscode(context, "1234")
        assertTrue(PasscodeManager.unlock(context, "1234"))
        val enabledActivity = launchReadyActivity(listOf(sampleChat(id = 1L, title = "Mom")))
        val enabledLockBtn = enabledActivity.findViewById<View>(R.id.btn_quick_lock)
        assertNotNull(enabledLockBtn)
        assertEquals(View.VISIBLE, enabledLockBtn.visibility)
        assertEquals("Lock app", enabledLockBtn.contentDescription?.toString())

        extractOptionsDialogs(enabledActivity).showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()
        val enabledDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(enabledDialog)
        val options = extractMenuOptions(enabledDialog!!)
        val lockOption = options.firstOrNull { it.title.contains("Lock App") }
        assertNotNull("Lock App option should appear when Passcode Lock is enabled", lockOption)

        enabledDialog.dismiss()
        lockOption!!.action()
        ShadowLooper.idleMainLooper()

        assertTrue("Lock App should lock PasscodeManager", PasscodeManager.isLocked(context))
        assertEquals(Screen.PASSCODE_LOCK, enabledActivity.currentScreen)
    }
}
