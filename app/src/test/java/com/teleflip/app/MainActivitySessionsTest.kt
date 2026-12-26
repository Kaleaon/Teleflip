package com.teleflip.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Button
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.PromptDialog
import com.teleflip.app.ui.ShareDeepLinkDialogs
import com.teleflip.app.ui.StatusMessageDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class MainActivitySessionsTest {
    private lateinit var activityController: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client

    @Before
    fun setUp() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
        TelegramManager.resetInstanceForTesting()
        activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = activityController.get()
        mockClient = mock(Client::class.java)

        val tgField = MainActivity::class.java.getDeclaredField("telegramManager")
        tgField.isAccessible = true
        telegramManager = tgField.get(activity) as TelegramManager
        telegramManager.setTdClientForTesting(mockClient)
    }

    @After
    fun tearDown() {
        activityController.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
        TelegramManager.resetInstanceForTesting()
    }

    private fun sampleSessionsResponse(ttlDays: Int = 90): TdApi.Sessions {
        val session1 =
            TdApi.Session().apply {
                id = 101L
                isCurrent = true
                deviceModel = "Linux"
                platform = "Android"
                systemVersion = "14.0"
                applicationName = "Teleflip"
                applicationVersion = "1.0"
                lastActiveDate = 1700000
                ipAddress = "127.0.0.1"
                location = "US"
            }
        val session2 =
            TdApi.Session().apply {
                id = 102L
                isCurrent = false
                deviceModel = "MacBook Pro"
                platform = "macOS"
                systemVersion = "14.2"
                applicationName = "Teleflip Mac"
                applicationVersion = "2.0"
                lastActiveDate = 1690000
                ipAddress = "192.168.1.50"
                location = "US"
            }
        return TdApi.Sessions().apply {
            sessions = arrayOf(session1, session2)
            inactiveSessionTtlDays = ttlDays
        }
    }

    private fun extractOptions(dialog: OptionsMenuDialog): List<com.teleflip.app.ui.MenuOption> {
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return optionsField.get(dialog) as List<com.teleflip.app.ui.MenuOption>
    }

    @Test
    fun testActiveSessionsMenuCurrentSessionNoticeAndNewControls() {
        val method = MainActivity::class.java.getDeclaredMethod("showActiveSessionsMenu")
        method.isAccessible = true
        method.invoke(activity)

        val functionCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(functionCaptor.capture(), handlerCaptor.capture())

        handlerCaptor.value.onResult(sampleSessionsResponse(ttlDays = 90))
        ShadowLooper.idleMainLooper()

        val latestDialog = ShadowAlertDialog.getLatestDialog()
        assertNotNull(latestDialog)
        assertTrue(latestDialog is OptionsMenuDialog)

        val options = extractOptions(latestDialog as OptionsMenuDialog)
        assertEquals(5, options.size)
        assertTrue(options[0].title.contains("Link Desktop Device"))
        assertTrue(options[1].title.contains("Auto-Terminate Inactive (3 months)"))
        assertTrue(options[2].title.contains("Terminate All Other Sessions"))

        // Click Option 4 (Current session)
        options[3].action.invoke()
        ShadowLooper.idleMainLooper()

        assertEquals("Current device session cannot be removed", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }

    @Test
    fun testActiveSessionsMenuNonCurrentSessionTerminationConfirmation() {
        val method = MainActivity::class.java.getDeclaredMethod("showActiveSessionsMenu")
        method.isAccessible = true
        method.invoke(activity)

        val functionCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(functionCaptor.capture(), handlerCaptor.capture())

        handlerCaptor.value.onResult(sampleSessionsResponse(ttlDays = 180))
        ShadowLooper.idleMainLooper()

        val optionsDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(optionsDialog)

        // Click Option 5 (Non-current session)
        options[4].action.invoke()
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowAlertDialog.getLatestDialog() as PromptDialog
        assertNotNull(confirmDialog)
        assertTrue(confirmDialog.isShowing)

        // Destructive prompt places initial focus on Cancel
        val cancelButton = confirmDialog.findViewById<Button>(R.id.btn_prompt_negative)
        assertNotNull(cancelButton)
        assertTrue(cancelButton.hasFocus())

        // Click "Stop Session" positive button
        val stopButton = confirmDialog.findViewById<Button>(R.id.btn_prompt_positive)
        assertNotNull(stopButton)
        assertEquals("Stop Session", stopButton.text)
        stopButton.performClick()
        ShadowLooper.idleMainLooper()

        // Verify terminateSession query sent
        val termFunctionCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val termHandlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000).times(2)).send(termFunctionCaptor.capture(), termHandlerCaptor.capture())

        val sentTermQuery = termFunctionCaptor.allValues.last()
        assertTrue(sentTermQuery is TdApi.TerminateSession)
        assertEquals(102L, (sentTermQuery as TdApi.TerminateSession).sessionId)

        // Simulate OK response
        termHandlerCaptor.allValues.last().onResult(TdApi.Ok())
        ShadowLooper.idleMainLooper()

        assertEquals("Session terminated", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }

    @Test
    fun testAutoTerminateInactivePresetUpdatesTdlibTtl() {
        val method = MainActivity::class.java.getDeclaredMethod("showActiveSessionsMenu")
        method.isAccessible = true
        method.invoke(activity)

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())

        handlerCaptor.value.onResult(sampleSessionsResponse(ttlDays = 180))
        ShadowLooper.idleMainLooper()

        val optionsDialog = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val options = extractOptions(optionsDialog)
        options[1].action.invoke()
        ShadowLooper.idleMainLooper()

        val ttlMenu = ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val ttlOptions = extractOptions(ttlMenu)
        assertEquals(5, ttlOptions.size)
        assertTrue(ttlOptions[3].title.startsWith("✓ "))

        // Select "1 week" (7 days)
        ttlOptions[0].action.invoke()
        ShadowLooper.idleMainLooper()

        verify(mockClient, timeout(1000).times(2)).send(fnCaptor.capture(), handlerCaptor.capture())
        val setTtlQuery = fnCaptor.allValues.last()
        assertTrue(setTtlQuery is TdApi.SetInactiveSessionTtl)
        assertEquals(7, (setTtlQuery as TdApi.SetInactiveSessionTtl).inactiveSessionTtlDays)

        handlerCaptor.allValues.last().onResult(TdApi.Ok())
        ShadowLooper.idleMainLooper()

        assertEquals("Auto-terminate set to 1 week", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }

    @Test
    fun testCameraPermissionDeniedFallsBackToClipboardPrefilledManualDialog() {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("qr", "tg://login?token=ClipToken_42"))

        val contactsField = MainActivity::class.java.getDeclaredField("contactsProfileDialogs\$delegate")
        contactsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val dialogs = (contactsField.get(activity) as Lazy<com.teleflip.app.ui.ContactsProfileDialogs>).value

        dialogs.onQrCameraPermissionResult(granted = false)
        ShadowLooper.idleMainLooper()

        val manualDialog = ShadowAlertDialog.getLatestDialog()
        assertTrue(manualDialog is KeypadTextDialog)
        val submitBtn = (manualDialog as KeypadTextDialog).findViewById<Button>(R.id.btn_keypad_text_submit)
        submitBtn.performClick()
        ShadowLooper.idleMainLooper()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.value is TdApi.ConfirmQrCodeAuthentication)
        assertEquals("tg://login?token=ClipToken_42", (fnCaptor.value as TdApi.ConfirmQrCodeAuthentication).link)
    }

    @Test
    fun testExternalTgLoginDeepLinkPromptsConfirmationBeforeSendingTdlibRequest() {
        val authFlowField = TelegramManager::class.java.getDeclaredField("_authState")
        authFlowField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val authFlow = authFlowField.get(telegramManager) as MutableStateFlow<AuthState>
        authFlow.value = AuthState.Ready

        val shareField = MainActivity::class.java.getDeclaredField("shareDeepLinkDialogs\$delegate")
        shareField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val shareDialogs = (shareField.get(activity) as Lazy<ShareDeepLinkDialogs>).value

        shareDialogs.handleTelegramDeepLink(Uri.parse("tg://login?token=DeepLinkToken99"))
        ShadowLooper.idleMainLooper()

        // Confirmation PromptDialog must appear before any TDLib call is sent
        verify(mockClient, never()).send(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())
        val promptDialog = ShadowAlertDialog.getLatestDialog()
        assertTrue(promptDialog is PromptDialog)

        val confirmBtn = (promptDialog as PromptDialog).findViewById<Button>(R.id.btn_prompt_positive)
        assertEquals("Log In", confirmBtn.text)
        confirmBtn.performClick()
        ShadowLooper.idleMainLooper()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.value is TdApi.ConfirmQrCodeAuthentication)
        assertEquals("tg://login?token=DeepLinkToken99", (fnCaptor.value as TdApi.ConfirmQrCodeAuthentication).link)
    }

    @Test
    fun testExternalTgLoginDeepLinkQueuesUntilSignedIn() {
        val authFlowField = TelegramManager::class.java.getDeclaredField("_authState")
        authFlowField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val authFlow = authFlowField.get(telegramManager) as MutableStateFlow<AuthState>
        authFlow.value = AuthState.WaitPhoneNumber()

        val shareField = MainActivity::class.java.getDeclaredField("shareDeepLinkDialogs\$delegate")
        shareField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val shareDialogs = (shareField.get(activity) as Lazy<ShareDeepLinkDialogs>).value

        shareDialogs.handleTelegramDeepLink(Uri.parse("tg://login?token=QueuedToken77"))
        ShadowLooper.idleMainLooper()

        verify(mockClient, never()).send(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())
        val signInNotice = ShadowAlertDialog.getLatestDialog() as PromptDialog
        signInNotice.dismiss()

        // Once signed in and pending links drain, confirmation prompt appears
        authFlow.value = AuthState.Ready
        shareDialogs.maybeOpenPendingTelegramLink()
        ShadowLooper.idleMainLooper()

        val confirmPrompt = ShadowAlertDialog.getLatestDialog() as PromptDialog
        val confirmBtn = confirmPrompt.findViewById<Button>(R.id.btn_prompt_positive)
        assertEquals("Log In", confirmBtn.text)
        confirmBtn.performClick()
        ShadowLooper.idleMainLooper()

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient, timeout(1000)).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.value is TdApi.ConfirmQrCodeAuthentication)
        assertEquals("tg://login?token=QueuedToken77", (fnCaptor.value as TdApi.ConfirmQrCodeAuthentication).link)
    }
}
