package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.text.TextUtils
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ConnectedWebsitesDialogsTest {
    private lateinit var context: Context
    private lateinit var activityController: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var mockClient: Client

    @Before
    fun setUp() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
        TelegramManager.resetInstanceForTesting()
        val intent = Intent(context, MainActivity::class.java)
        activityController = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        activity = activityController.get()
        mockClient = mock(Client::class.java)
        activity.telegramManager.setTdClientForTesting(mockClient)
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
    }

    @After
    fun tearDown() {
        activityController.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        TelegramManager.resetInstanceForTesting()
    }

    private fun openPrivacySecuritySettings() {
        dispatchKey(KeyEvent.KEYCODE_0)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        dispatchKey(KeyEvent.KEYCODE_3)
        assertEquals(
            SettingsCategory.PRIVACY_SECURITY,
            activity.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory,
        )
        clearInvocations(mockClient)
    }

    private fun dispatchKey(keyCode: Int) {
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sampleWebsite(
        id: Long,
        domain: String,
        browser: String = "Chrome",
        platform: String = "macOS",
        ip: String = "203.0.113.14",
        location: String = "San Francisco, US",
    ): TdApi.ConnectedWebsite =
        TdApi.ConnectedWebsite().apply {
            this.id = id
            domainName = domain
            botUserId = 9000L + id
            this.browser = browser
            this.platform = platform
            logInDate = 1700000000
            lastActiveDate = 1700003600
            ipAddress = ip
            this.location = location
        }

    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return optionsField.get(dialog) as List<MenuOption>
    }

    @Test
    fun settingsButtonFocusChainSoftkeyAndBackFocusRestoration() {
        openPrivacySecuritySettings()
        val btnWebsites = activity.findViewById<Button>(R.id.btn_connected_websites)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertNotNull(btnWebsites)
        assertEquals(R.id.btn_active_sessions, btnWebsites.nextFocusUpId)
        assertEquals(R.id.btn_blocked_users, btnWebsites.nextFocusDownId)
        assertTrue(btnWebsites.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Open", tvCenter.text.toString())

        btnWebsites.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.value is TdApi.GetConnectedWebsites)

        handlerCaptor.value.onResult(
            TdApi.ConnectedWebsites(
                arrayOf(
                    sampleWebsite(1L, "comment.bot", "Chrome", "macOS", "203.0.113.14"),
                    sampleWebsite(2L, "fragment.com", "Firefox", "Linux", "198.51.100.8"),
                    sampleWebsite(3L, "t.me/discuss", "Safari", "iOS", "192.0.2.42"),
                ),
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        assertTrue(dialog!!.isShowing)
        assertEquals("Connected Websites (3)", dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())

        val options = extractOptions(dialog)
        assertEquals(4, options.size)
        assertEquals("Disconnect All Websites", options[0].title)
        assertTrue(options[0].isDestructive)
        assertEquals("comment.bot • Chrome • macOS • 203.0.113.14", options[1].title)
        assertTrue(options[1].singleLineTitle)

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val row1Label = rv?.findViewHolderForAdapterPosition(1)?.itemView?.findViewById<TextView>(R.id.tv_option_label)
        assertNotNull(row1Label)
        assertEquals(1, row1Label!!.maxLines)
        assertEquals(TextUtils.TruncateAt.END, row1Label.ellipsize)

        dialog.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertTrue("Back from Connected Websites menu must restore focus to btn_connected_websites", btnWebsites.hasFocus())
    }

    @Test
    fun singleSiteDisconnectShowsMetadataDefaultsFocusToCancelAndReloadsOnConfirm() {
        openPrivacySecuritySettings()
        activity.findViewById<Button>(R.id.btn_connected_websites).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())

        handlerCaptor.value.onResult(
            TdApi.ConnectedWebsites(
                arrayOf(sampleWebsite(55L, "comment.bot", "Chrome", "macOS", "203.0.113.14", "Austin, US")),
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()

        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(menuDialog)
        options[1].action.invoke()
        shadowOf(Looper.getMainLooper()).idle()

        val prompt = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(prompt)
        assertTrue(prompt!!.isShowing)
        val message = prompt.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertTrue(message.contains("comment.bot"))
        assertTrue(message.contains("Chrome"))
        assertTrue(message.contains("macOS"))
        assertTrue(message.contains("203.0.113.14"))
        assertTrue(message.contains("Austin, US"))
        assertTrue(message.contains("Logged in:"))
        assertTrue(message.contains("Last active:"))

        val cancelBtn = prompt.findViewById<Button>(R.id.btn_prompt_negative)
        val disconnectBtn = prompt.findViewById<Button>(R.id.btn_prompt_positive)
        assertTrue("Destructive prompt must default focus to Cancel", cancelBtn.hasFocus())
        assertEquals("Disconnect", disconnectBtn.text.toString())

        disconnectBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        verify(mockClient, timeout(1000).times(2)).send(fnCaptor.capture(), handlerCaptor.capture())
        val disconnectFn = fnCaptor.allValues.last()
        assertTrue(disconnectFn is TdApi.DisconnectWebsite)
        assertEquals(55L, (disconnectFn as TdApi.DisconnectWebsite).websiteId)

        handlerCaptor.allValues.last().onResult(TdApi.Ok())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Disconnected comment.bot", StatusMessageDispatcher.latestDispatchedMessageForTesting())

        // Reload triggered after disconnect
        verify(mockClient, timeout(1000).times(3)).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.allValues.last() is TdApi.GetConnectedWebsites)
    }

    @Test
    fun disconnectAllWebsitesPromptsAndShowsEmptyStateAfterConfirm() {
        openPrivacySecuritySettings()
        val btnWebsites = activity.findViewById<Button>(R.id.btn_connected_websites)
        btnWebsites.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())

        handlerCaptor.value.onResult(
            TdApi.ConnectedWebsites(
                arrayOf(
                    sampleWebsite(1L, "comment.bot"),
                    sampleWebsite(2L, "fragment.com"),
                ),
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()

        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        extractOptions(menuDialog)[0].action.invoke()
        shadowOf(Looper.getMainLooper()).idle()

        val confirmDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertTrue(confirmDialog.findViewById<Button>(R.id.btn_prompt_negative).hasFocus())
        val confirmBtn = confirmDialog.findViewById<Button>(R.id.btn_prompt_positive)
        assertEquals("Disconnect All", confirmBtn.text.toString())

        confirmBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        verify(mockClient, timeout(1000).times(2)).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.allValues.last() is TdApi.DisconnectAllWebsites)

        handlerCaptor.allValues.last().onResult(TdApi.Ok())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("All websites disconnected", StatusMessageDispatcher.latestDispatchedMessageForTesting())

        verify(mockClient, timeout(1000).times(3)).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.allValues.last() is TdApi.GetConnectedWebsites)

        handlerCaptor.allValues.last().onResult(TdApi.ConnectedWebsites(emptyArray()))
        shadowOf(Looper.getMainLooper()).idle()

        val emptyDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(emptyDialog)
        assertEquals("No connected websites", emptyDialog!!.findViewById<TextView>(R.id.tv_prompt_message).text.toString())

        emptyDialog.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(btnWebsites.hasFocus())
    }

    @Test
    fun moreThanEightWebsitesPaginatesAcrossPages() {
        openPrivacySecuritySettings()
        activity.findViewById<Button>(R.id.btn_connected_websites).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())

        val nineWebsites = Array(9) { idx -> sampleWebsite((idx + 1).toLong(), "site${idx + 1}.example.com") }
        handlerCaptor.value.onResult(TdApi.ConnectedWebsites(nineWebsites))
        shadowOf(Looper.getMainLooper()).idle()

        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Connected Websites (9) • 1/2", menuDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        assertEquals(0, menuDialog.currentPage)

        menuDialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, menuDialog.currentPage)
        assertEquals("Connected Websites (9) • 2/2", menuDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
    }

    @Test
    fun ignoresTdlibCallbackWhenActivityIsFinishing() {
        openPrivacySecuritySettings()
        activity.findViewById<Button>(R.id.btn_connected_websites).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())

        activity.finish()
        handlerCaptor.value.onResult(TdApi.ConnectedWebsites(arrayOf(sampleWebsite(1L, "comment.bot"))))
        shadowOf(Looper.getMainLooper()).idle()

        val latest = ShadowDialog.getLatestDialog()
        assertTrue(latest == null || !latest.isShowing)
    }
}
