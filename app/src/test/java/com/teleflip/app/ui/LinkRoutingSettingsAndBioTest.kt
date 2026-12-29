// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.browser.LinkRoutingMode
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class LinkRoutingSettingsAndBioTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ShadowDialog.reset()
    }

    @After
    fun tearDown() {
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ShadowDialog.reset()
    }

    private fun dispatchKey(
        activity: MainActivity,
        keyCode: Int,
    ) {
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractMenuOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options").apply { isAccessible = true }
        return field.get(dialog) as List<MenuOption>
    }

    @Test
    fun testLinkRoutingModeSelectionPersistsViaSettingsHubKeypadShortcut() {
        val activity = Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup().visible().get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        dispatchKey(activity, KeyEvent.KEYCODE_0)
        assertEquals(Screen.SETTINGS, activity.currentScreen)

        // Key 4 opens Appearance & Keypad.
        dispatchKey(activity, KeyEvent.KEYCODE_4)
        assertEquals(
            SettingsCategory.APPEARANCE_KEYPAD,
            activity.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory,
        )

        val btnLinkRouting = activity.findViewById<Button>(R.id.btn_link_routing)
        assertNotNull(btnLinkRouting)
        assertTrue(btnLinkRouting.text.toString().contains("In-app browser"))
        assertEquals(LinkRoutingMode.IN_APP_BROWSER, BrowserStorage.getLinkRoutingMode(context))

        // Key 9 activates btn_link_routing (9th slot in APPEARANCE_KEYPAD).
        dispatchKey(activity, KeyEvent.KEYCODE_9)
        val picker = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected Open Links OptionsMenuDialog", picker)
        val options = extractMenuOptions(picker!!)
        assertEquals(3, options.size)
        assertTrue(options[0].title.contains("Native apps first"))
        assertTrue(options[1].title.contains("In-app browser"))
        assertTrue(options[2].title.contains("External browser"))

        // Select Native apps first and verify persistence across cache clear (simulating restart).
        picker.dismiss()
        options[0].action()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(btnLinkRouting.text.toString().contains("Native apps first"))
        BrowserStorage.clearCache()
        assertEquals(LinkRoutingMode.NATIVE_APPS_FIRST, BrowserStorage.getLinkRoutingMode(context))
    }

    @Test
    fun testProfileBioWithoutLinksCopiesImmediately() {
        val openedLinks = mutableListOf<String>()
        val notifications = mutableListOf<String>()
        val (activity, container) =
            renderProfileWithBio(
                bio = "Just a plain bio with no links",
                openedLinks = openedLinks,
                notifications = notifications,
            )

        val rowBio = container.findViewById<View>(R.id.layout_profile_bio_row)
        assertEquals(View.VISIBLE, rowBio.visibility)
        rowBio.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull("Bio without links must not open OptionsMenuDialog", ShadowDialog.getLatestDialog())
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("Just a plain bio with no links", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue(notifications.any { it.contains("Copied bio") })
        assertTrue(openedLinks.isEmpty())
    }

    @Test
    fun testProfileBioWithLinksOpensOptionsMenuWithCopyAndRoutedUrls() {
        val openedLinks = mutableListOf<String>()
        val notifications = mutableListOf<String>()
        val (_, container) =
            renderProfileWithBio(
                bio = "Updates at https://example.com/news and t.me/teleflip",
                openedLinks = openedLinks,
                notifications = notifications,
            )

        val rowBio = container.findViewById<View>(R.id.layout_profile_bio_row)
        assertEquals(View.VISIBLE, rowBio.visibility)
        rowBio.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Bio with URLs must open OptionsMenuDialog", dialog)
        val options = extractMenuOptions(dialog!!)
        assertEquals(3, options.size)
        assertTrue(options[0].title.contains("Copy bio"))
        assertTrue(options[1].title.contains("https://example.com/news"))
        assertTrue(options[2].title.contains("t.me/teleflip"))

        dialog.dismiss()
        options[1].action()
        options[2].action()
        assertEquals(listOf("https://example.com/news", "t.me/teleflip"), openedLinks)
    }

    private fun renderProfileWithBio(
        bio: String,
        openedLinks: MutableList<String>,
        notifications: MutableList<String>,
    ): Pair<AppCompatActivity, FrameLayout> {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val container = FrameLayout(activity)
        val softkeyBar = View(activity)
        val softkeyManager = SoftkeyManager(softkeyBar, TextView(activity), TextView(activity), TextView(activity))
        val telegramManager = mock(TelegramManager::class.java)
        val chat =
            ChatModel(
                id = 42L,
                title = "Channel",
                lastMessage = "",
                time = "10:00",
                unreadCount = 0,
                avatarLetters = "CH",
                chatType = ChatType.CHANNEL,
            )
        val profile =
            ChatProfile(
                chatId = 42L,
                title = "Channel",
                chatType = ChatType.CHANNEL,
                statusText = "100 subscribers",
                username = "@channel",
                phoneNumber = "",
                bio = bio,
                isMuted = false,
            )

        @Suppress("UNCHECKED_CAST")
        fun <T> anyKotlin(): T {
            any<T>()
            return null as T
        }

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[1] as (ChatProfile) -> Unit
            cb(profile)
            null
        }.`when`(telegramManager).loadChatProfile(anyLong(), anyKotlin())

        val flow =
            ProfileScreenFlow(
                activity = activity,
                state =
                    ProfileScreenState(
                        telegramManager = { telegramManager },
                        activeChat = { chat },
                        setCurrentScreen = {},
                        swapScreenBinding = { binding ->
                            container.removeAllViews()
                            container.addView(binding.rootView)
                        },
                    ),
                views =
                    ProfileScreenViews(
                        mainContainer = { container },
                        softkeyManager = { softkeyManager },
                    ),
                actions =
                    ProfileScreenActions(
                        commitActiveInputEngines = {},
                        openConversation = {},
                        showChatListScreen = {},
                        rebuildProfileFocusChain = {},
                        updateActiveCallOverlay = {},
                        formatAutoDeleteTimer = { "" },
                        showSelfDestructTimerMenu = {},
                        notify = { msg, _ -> notifications.add(msg) },
                        openLink = { url -> openedLinks.add(url) },
                    ),
                dialogs =
                    ProfileScreenDialogs(
                        chatHistoryDialogs = { mock(ChatHistoryDialogs::class.java) },
                        chatListOptionsDialogs = { mock(ChatListOptionsDialogs::class.java) },
                        chatMuteBlockedUsersDialogs = { mock(ChatMuteBlockedUsersDialogs::class.java) },
                        groupAdminDialogs = { mock(GroupAdminDialogs::class.java) },
                        forumTopicDialogs = { mock(ForumTopicDialogs::class.java) },
                        inCallScreen = { mock(InCallScreen::class.java) },
                        mediaMessageActions = { mock(MediaMessageActions::class.java) },
                    ),
            )
        flow.renderProfileScreen(chat)
        shadowOf(Looper.getMainLooper()).idle()
        return activity to container
    }
}
