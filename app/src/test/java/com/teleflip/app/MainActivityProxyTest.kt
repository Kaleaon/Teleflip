package com.teleflip.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.ProxyType
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.storage.ProxyStorage
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.AttachMenuDialogs
import com.teleflip.app.ui.ChatListOptionsDialogs
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.ProxySettingsDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@Suppress("LargeClass")
@RunWith(RobolectricTestRunner::class)
class MainActivityProxyTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        // #294 made unlock verify async (PBKDF2 offloaded);
        // unconfined dispatchers keep it synchronous in tests.
        val testDispatcher = UnconfinedTestDispatcher()
        PasscodeManager.defaultDispatcher = testDispatcher
        PasscodeManager.ioDispatcher = testDispatcher
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
    }

    @After
    fun tearDown() {
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
    }

    private fun assertBidirectionalFocusChain(views: List<View>) {
        assertTrue("Focus chain must not be empty", views.isNotEmpty())
        assertEquals("First view must clamp nextFocusUpId to itself", views.first().id, views.first().nextFocusUpId)
        assertEquals("Last view must clamp nextFocusDownId to itself", views.last().id, views.last().nextFocusDownId)
        for (i in 0 until views.lastIndex) {
            val current = views[i]
            val next = views[i + 1]
            assertEquals(
                "View ${current.id} should link down to ${next.id}",
                next.id,
                current.nextFocusDownId,
            )
            assertEquals(
                "View ${next.id} should link up to ${current.id}",
                current.id,
                next.nextFocusUpId,
            )
        }
    }

    private fun setLoginState(
        activity: MainActivity,
        authState: AuthState,
        connectionState: String = "Offline",
    ) {
        activity.telegramManager.setConnectionStateForTesting(connectionState)
        activity.telegramManager.setAuthStateForTesting(authState)
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun testPreLoginScreenIncludesProxySettingsButtonWithFocusChain() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        setLoginState(activity, AuthState.WaitPhoneNumber(null))

        val btnCountry = activity.findViewById<Button>(R.id.btn_login_country)
        val etInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnRetry = activity.findViewById<Button>(R.id.btn_retry_connection)
        val btnPhoneLogin = activity.findViewById<Button>(R.id.btn_phone_login)
        val btnQr = activity.findViewById<Button>(R.id.btn_qr_login)
        val btnProxy = activity.findViewById<Button>(R.id.btn_login_proxy)
        val btnConfig = activity.findViewById<Button>(R.id.btn_config_credentials)

        assertNotNull("btn_login_proxy must exist in view_login.xml", btnProxy)
        assertEquals(View.VISIBLE, btnProxy.visibility)
        assertEquals("Proxy Settings", btnProxy.text.toString())

        assertBidirectionalFocusChain(listOf(btnCountry, etInput, btnSubmit, btnQr, btnProxy, btnConfig))
        assertEquals(View.NO_ID, btnPhoneLogin.nextFocusUpId)
        assertEquals(View.NO_ID, btnPhoneLogin.nextFocusDownId)
        assertEquals(View.NO_ID, btnRetry.nextFocusUpId)
        assertEquals(View.NO_ID, btnRetry.nextFocusDownId)

        // Live Init error transition inserts btn_retry_connection without dropping secondary links
        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertEquals(View.VISIBLE, btnRetry.visibility)
        assertBidirectionalFocusChain(listOf(btnCountry, etInput, btnSubmit, btnRetry, btnQr, btnProxy, btnConfig))

        // Recovering from Init error removes btn_retry_connection and restores links
        activity.telegramManager.setConnectionStateForTesting("Connected")
        ShadowLooper.idleMainLooper()
        assertEquals(View.GONE, btnRetry.visibility)
        assertBidirectionalFocusChain(listOf(btnCountry, etInput, btnSubmit, btnQr, btnProxy, btnConfig))
    }

    @Test
    fun testLoginFocusChainAcrossAllSixAuthStatesAndInitErrorTransitions() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        // 1. WaitCode
        setLoginState(activity, AuthState.WaitCode())
        var etInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        var btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)
        var btnRetry = activity.findViewById<Button>(R.id.btn_retry_connection)
        var btnProxy = activity.findViewById<Button>(R.id.btn_login_proxy)
        var btnConfig = activity.findViewById<Button>(R.id.btn_config_credentials)
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnEditPhone, btnProxy, btnConfig))

        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnEditPhone, btnRetry, btnProxy, btnConfig))

        // 2. WaitPassword
        setLoginState(activity, AuthState.WaitPassword(hint = "hint"), "Offline")
        etInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        btnSubmit = activity.findViewById(R.id.btn_login_submit)
        btnRetry = activity.findViewById(R.id.btn_retry_connection)
        val btnForgot = activity.findViewById<Button>(R.id.btn_forgot_password)
        val btnReset = activity.findViewById<Button>(R.id.btn_reset_account)
        btnProxy = activity.findViewById(R.id.btn_login_proxy)
        btnConfig = activity.findViewById(R.id.btn_config_credentials)
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnForgot, btnReset, btnProxy, btnConfig))

        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnRetry, btnForgot, btnReset, btnProxy, btnConfig))

        // 3. WaitPasswordRecoveryCode
        setLoginState(activity, AuthState.WaitPasswordRecoveryCode("a***@b.com"), "Offline")
        etInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        btnSubmit = activity.findViewById(R.id.btn_login_submit)
        val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
        btnRetry = activity.findViewById(R.id.btn_retry_connection)
        val btnResetRecovery = activity.findViewById<Button>(R.id.btn_reset_account)
        btnProxy = activity.findViewById(R.id.btn_login_proxy)
        btnConfig = activity.findViewById(R.id.btn_config_credentials)
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnResend, btnResetRecovery, btnProxy, btnConfig))

        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnResend, btnRetry, btnResetRecovery, btnProxy, btnConfig))

        // 4. Error
        setLoginState(activity, AuthState.Error("Network failed"), "Offline")
        etInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        btnSubmit = activity.findViewById(R.id.btn_login_submit)
        btnRetry = activity.findViewById(R.id.btn_retry_connection)
        btnProxy = activity.findViewById(R.id.btn_login_proxy)
        btnConfig = activity.findViewById(R.id.btn_config_credentials)
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnProxy, btnConfig))

        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertBidirectionalFocusChain(listOf(etInput, btnSubmit, btnRetry, btnProxy, btnConfig))

        // 5. WaitOtherDeviceConfirmation (QR mode)
        setLoginState(activity, AuthState.WaitOtherDeviceConfirmation("tg://login?token=abc"), "Offline")
        etInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val btnPhoneLogin = activity.findViewById<Button>(R.id.btn_phone_login)
        btnRetry = activity.findViewById(R.id.btn_retry_connection)
        btnProxy = activity.findViewById(R.id.btn_login_proxy)
        btnConfig = activity.findViewById(R.id.btn_config_credentials)
        assertBidirectionalFocusChain(listOf(btnPhoneLogin, btnProxy, btnConfig))
        assertEquals(View.NO_ID, etInput.nextFocusUpId)
        assertEquals(View.NO_ID, etInput.nextFocusDownId)

        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertBidirectionalFocusChain(listOf(btnPhoneLogin, btnRetry, btnProxy, btnConfig))
    }

    @Test
    fun testLoginFocusChainIncludesOptionalPasteAndSimButtons() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("phone", "+15551234567"))

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        setLoginState(activity, AuthState.WaitPhoneNumber(null))

        val btnCountry = activity.findViewById<Button>(R.id.btn_login_country)
        val etInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val btnPaste = activity.findViewById<Button>(R.id.btn_paste_login)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnUseSim = activity.findViewById<Button>(R.id.btn_use_sim_number)
        val btnQr = activity.findViewById<Button>(R.id.btn_qr_login)
        val btnProxy = activity.findViewById<Button>(R.id.btn_login_proxy)
        val btnConfig = activity.findViewById<Button>(R.id.btn_config_credentials)

        assertEquals(View.VISIBLE, btnPaste.visibility)
        btnUseSim.visibility = View.VISIBLE
        activity.telegramManager.setConnectionStateForTesting("Connected")
        ShadowLooper.idleMainLooper()

        assertBidirectionalFocusChain(listOf(btnCountry, etInput, btnPaste, btnSubmit, btnUseSim, btnQr, btnProxy, btnConfig))
    }

    @Test
    fun testLoginFocusUpdatesSoftkeysAndRoutesCenterTapAndCallKey() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        // WaitPhoneNumber softkeys & button focus routing
        setLoginState(activity, AuthState.WaitPhoneNumber(null), "Init error")
        assertEquals("Settings", tvLeft.text.toString())
        assertEquals("Send", tvCenter.text.toString())
        assertEquals("Exit", tvRight.text.toString())

        val btnQr = activity.findViewById<Button>(R.id.btn_qr_login)
        val btnProxy = activity.findViewById<Button>(R.id.btn_login_proxy)
        val btnRetry = activity.findViewById<Button>(R.id.btn_retry_connection)
        val btnConfig = activity.findViewById<Button>(R.id.btn_config_credentials)

        var qrClicks = 0
        btnQr.setOnClickListener { qrClicks++ }
        btnQr.requestFocus()
        assertEquals("QR Login", tvCenter.text.toString())
        assertEquals("Settings", tvLeft.text.toString())
        assertEquals("Exit", tvRight.text.toString())

        tvCenter.performClick()
        assertEquals("Center softkey tap should click focused btn_qr_login", 1, qrClicks)

        assertTrue(
            "KEYCODE_CALL should be handled on login screen",
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL)),
        )
        assertEquals("KEYCODE_CALL should click focused btn_qr_login", 2, qrClicks)

        var proxyClicks = 0
        btnProxy.setOnClickListener { proxyClicks++ }
        btnProxy.requestFocus()
        assertEquals("Proxy", tvCenter.text.toString())
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL))
        assertEquals("KEYCODE_CALL should click focused btn_login_proxy", 1, proxyClicks)

        btnRetry.requestFocus()
        assertEquals("Retry", tvCenter.text.toString())

        btnConfig.requestFocus()
        assertEquals("Settings", tvCenter.text.toString())

        // WaitPassword preserves Symbols left softkey and Exit right softkey across button focus
        setLoginState(activity, AuthState.WaitPassword(hint = "cloud"), "Offline")
        assertEquals("Symbols", tvLeft.text.toString())
        assertEquals("Submit", tvCenter.text.toString())
        assertEquals("Exit", tvRight.text.toString())

        val btnForgot = activity.findViewById<Button>(R.id.btn_forgot_password)
        val btnReset = activity.findViewById<Button>(R.id.btn_reset_account)

        var forgotClicks = 0
        btnForgot.setOnClickListener { forgotClicks++ }
        btnForgot.requestFocus()
        assertEquals("Symbols", tvLeft.text.toString())
        assertEquals("Forgot", tvCenter.text.toString())
        assertEquals("Exit", tvRight.text.toString())
        tvCenter.performClick()
        assertEquals(1, forgotClicks)

        btnReset.requestFocus()
        assertEquals("Symbols", tvLeft.text.toString())
        assertEquals("Reset", tvCenter.text.toString())
        assertEquals("Exit", tvRight.text.toString())
    }

    @Test
    fun testProxyDeepLinkParsesAndSetsPendingProxyWhenLocked() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val deepLinkIntent = Intent(Intent.ACTION_VIEW, Uri.parse("tg://proxy?server=10.0.0.1&port=1080&secret=abc"))

        val controller = Robolectric.buildActivity(MainActivity::class.java, deepLinkIntent).setup()
        val activity = controller.get()

        assertEquals(Screen.PASSCODE_LOCK, activity.currentScreen)
        assertNotNull(activity.pendingProxyItem)
        assertEquals("10.0.0.1", activity.pendingProxyItem?.server)
        assertEquals(1080, activity.pendingProxyItem?.port)
        assertEquals(ProxyType.MTPROTO, activity.pendingProxyItem?.type)
        assertEquals("abc", activity.pendingProxyItem?.secret)

        activity.passcodeEntry = "1234"
        activity.attemptPasscodeUnlock()

        assertNull("pendingProxyItem should be cleared after unlock", activity.pendingProxyItem)
    }

    @Test
    fun testProxySocksDeepLinkParsesSuccessfully() {
        val deepLinkIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/socks?server=192.168.1.1&port=1080&user=usr&pass=pwd"))

        val controller = Robolectric.buildActivity(MainActivity::class.java, deepLinkIntent).setup()
        val activity = controller.get()

        activity.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber(null))

        val parsed = activity.telegramManager.parseProxyUri(deepLinkIntent.data!!)
        assertNotNull(parsed)
        assertEquals("192.168.1.1", parsed?.server)
        assertEquals(1080, parsed?.port)
        assertEquals(ProxyType.SOCKS5, parsed?.type)
        assertEquals("usr", parsed?.username)
        assertEquals("pwd", parsed?.password)
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractMenuOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    private fun <T> extractLazyHolder(
        activity: MainActivity,
        fieldName: String,
    ): T {
        val field = MainActivity::class.java.getDeclaredField("$fieldName\$delegate")
        field.isAccessible = true
        val lazyHolder = field.get(activity) as Lazy<*>
        @Suppress("UNCHECKED_CAST")
        return lazyHolder.value as T
    }

    @Test
    fun testChatListConnectionStatusIsInteractiveAndPreservesLiveRegion() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        activity.telegramManager.setConnectionStateForTesting("Waiting for network")
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
        val tvStatus = activity.findViewById<TextView>(R.id.tv_connection_status)
        assertNotNull("tv_connection_status should exist on chat list", tvStatus)
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, tvStatus.accessibilityLiveRegion)
        assertTrue("tv_connection_status should be focusable", tvStatus.isFocusable)
        assertTrue("tv_connection_status should be clickable", tvStatus.isClickable)
        assertEquals("Waiting for network", tvStatus.text.toString())
        assertNotEquals(
            "tv_connection_status must not steal initial D-pad focus from chat list",
            R.id.tv_connection_status,
            activity.currentFocus?.id,
        )

        tvStatus.performClick()
        ShadowLooper.idleMainLooper()

        val recoveryDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Clicking tv_connection_status should open recovery OptionsMenuDialog", recoveryDialog)
        val options = extractMenuOptions(recoveryDialog!!)
        assertTrue("Recovery menu must include Reconnect", options.any { it.title.contains("Reconnect") })
        val proxyOption = options.firstOrNull { it.title.contains("Proxy Settings") }
        assertNotNull("Recovery menu must include Proxy Settings", proxyOption)

        recoveryDialog.dismiss()
        proxyOption!!.action()
        ShadowLooper.idleMainLooper()

        val proxyDialog = ShadowDialog.getLatestDialog() as? ProxySettingsDialog
        assertNotNull("Proxy Settings action should open ProxySettingsDialog", proxyDialog)
        proxyDialog?.dismiss()
    }

    @Test
    fun testChatListConnectionStatusDpadRoutingAndSoftkeys() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        val tabAll = activity.findViewById<View>(R.id.tab_all)
        val tvStatus = activity.findViewById<TextView>(R.id.tv_connection_status)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())
        assertEquals("Open", tvCenter.text.toString())

        // DPAD_UP from tab focuses tv_connection_status and updates Center softkey to Status
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("DPAD_UP from tab should focus tv_connection_status", tvStatus.hasFocus())
        assertEquals("Status", tvCenter.text.toString())

        // DPAD_LEFT and DPAD_RIGHT on tv_connection_status are no-ops and do not cycle tabs
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue("DPAD_LEFT should keep focus on tv_connection_status", tvStatus.hasFocus())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue("DPAD_RIGHT should keep focus on tv_connection_status", tvStatus.hasFocus())

        // DPAD_DOWN from tv_connection_status returns to the selected tab (tab_all) and restores Open
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("DPAD_DOWN from tv_connection_status should focus selected tab", tabAll.hasFocus())
        assertEquals("Open", tvCenter.text.toString())
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun testChatListConnectionStatusActiveCallTraversalAndHiddenFallback() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        val call =
            ActiveCall(
                callId = 701,
                userId = 42L,
                userName = "Alice",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 10,
            )
        val lastCallField = MainActivity::class.java.getDeclaredField("lastHandledCallId")
        lastCallField.isAccessible = true
        lastCallField.set(activity, call.callId)
        val callFlowField = TelegramManager::class.java.getDeclaredField("_activeCall")
        callFlowField.isAccessible = true
        val callFlow = callFlowField.get(activity.telegramManager) as MutableStateFlow<ActiveCall?>
        callFlow.value = call
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val tabAll = activity.findViewById<View>(R.id.tab_all)
        val tvStatus = activity.findViewById<TextView>(R.id.tv_connection_status)
        val overlay = activity.findViewById<View>(R.id.layout_active_call_overlay)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("First DPAD_UP from tab should focus tv_connection_status", tvStatus.hasFocus())
        assertEquals("Status", tvCenter.text.toString())

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("Second DPAD_UP should focus active call overlay", overlay.hasFocus())
        assertEquals("Mute", tvCenter.text.toString())

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("First DPAD_DOWN from overlay should focus tv_connection_status", tvStatus.hasFocus())
        assertEquals("Status", tvCenter.text.toString())

        // Hidden tv_connection_status falls back directly between tab and overlay
        tvStatus.visibility = View.GONE
        assertTrue(tabAll.requestFocus() || tabAll.requestFocusFromTouch())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("DPAD_UP should skip hidden tv_connection_status to overlay", overlay.hasFocus())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("DPAD_DOWN should skip hidden tv_connection_status to tab", tabAll.hasFocus())
        assertEquals("Open", tvCenter.text.toString())

        callFlow.value = null
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    @Test
    fun testConversationHeaderSubtitleOverridesWhileDegradedAndRestoresWhenOnline() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        activity.telegramManager.setConnectionStateForTesting("Online")
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        val groupChat =
            ChatModel(
                id = 9001L,
                title = "TeleFlip Dev",
                lastMessage = "Hello",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "TD",
            )
        activity.openConversation(groupChat)
        ShadowLooper.idleMainLooper()

        val tvSubtitle = activity.findViewById<TextView>(R.id.tv_conv_subtitle)
        assertNotNull("tv_conv_subtitle should exist in conversation", tvSubtitle)
        assertEquals("Group", tvSubtitle.text.toString())

        // Degraded state overrides conversation header subtitle live
        activity.telegramManager.setConnectionStateForTesting("Waiting for network")
        ShadowLooper.idleMainLooper()
        assertEquals("Waiting for network", tvSubtitle.text.toString())

        activity.telegramManager.setConnectionStateForTesting("Connecting via Proxy...")
        ShadowLooper.idleMainLooper()
        assertEquals("Connecting via Proxy...", tvSubtitle.text.toString())

        // Returning to Online or Online via Proxy restores base/peer subtitle
        activity.telegramManager.setConnectionStateForTesting("Online")
        ShadowLooper.idleMainLooper()
        assertEquals("Group", tvSubtitle.text.toString())

        activity.telegramManager.setConnectionStateForTesting("Offline")
        ShadowLooper.idleMainLooper()
        assertEquals("Offline", tvSubtitle.text.toString())

        activity.telegramManager.setConnectionStateForTesting("Online via Proxy")
        ShadowLooper.idleMainLooper()
        assertEquals("Group", tvSubtitle.text.toString())
    }

    @Test
    fun testChatListOptionsMenuExposesReconnectInMoreToolsAndOmitsRedundantProxySettings() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        activity.telegramManager.setConnectionStateForTesting("Online")
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        val optionsDialogs = extractLazyHolder<ChatListOptionsDialogs>(activity, "chatListOptionsDialogs")
        optionsDialogs.showChatListOptionsMenu()
        ShadowLooper.idleMainLooper()

        val rootDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected Chat Options dialog to open", rootDialog)
        val rootOptions = extractMenuOptions(rootDialog!!)
        assertFalse("Root Chat Options should omit redundant Proxy Settings", rootOptions.any { it.title.contains("Proxy Settings") })
        val moreTools = rootOptions.firstOrNull { it.title.contains("More Tools") }
        assertNotNull("Root Chat Options must include More Tools", moreTools)

        rootDialog.dismiss()
        moreTools!!.action.invoke()
        ShadowLooper.idleMainLooper()

        val moreToolsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected More Tools dialog to open", moreToolsDialog)
        val moreToolsOptions = extractMenuOptions(moreToolsDialog!!)
        assertTrue("More Tools must include Reconnect", moreToolsOptions.any { it.title.contains("Reconnect") })
        moreToolsDialog.dismiss()
    }

    @Test
    fun testConversationAttachMenuExposesRecoveryActionsWhenDegradedOrProxyEnabled() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        ProxyStorage.getProxies(context).forEach { ProxyStorage.deleteProxy(context, it.id) }
        activity.telegramManager.setConnectionStateForTesting("Online")
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        val chat =
            ChatModel(
                id = 9002L,
                title = "Alice",
                lastMessage = "Hi",
                time = "10:05",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "AL",
            )
        activity.openConversation(chat)
        ShadowLooper.idleMainLooper()

        val attachDialogs = extractLazyHolder<AttachMenuDialogs>(activity, "attachMenuDialogs")

        // Online without enabled proxy: recovery actions omitted
        attachDialogs.showAttachMenu(chat)
        ShadowLooper.idleMainLooper()
        val onlineDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(onlineDialog)
        val onlineOptions = extractMenuOptions(onlineDialog!!)
        assertFalse("Reconnect should be omitted when online without proxy", onlineOptions.any { it.title.contains("Reconnect") })
        assertFalse("Proxy Settings should be omitted when online without proxy", onlineOptions.any { it.title.contains("Proxy Settings") })
        onlineDialog.dismiss()

        // Degraded connection: recovery actions shown
        activity.telegramManager.setConnectionStateForTesting("Waiting for network")
        ShadowLooper.idleMainLooper()
        attachDialogs.showAttachMenu(chat)
        ShadowLooper.idleMainLooper()
        val degradedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(degradedDialog)
        val degradedOptions = extractMenuOptions(degradedDialog!!)
        assertTrue("Reconnect should be shown when degraded", degradedOptions.any { it.title.contains("Reconnect") })
        assertTrue("Proxy Settings should be shown when degraded", degradedOptions.any { it.title.contains("Proxy Settings") })
        degradedDialog.dismiss()

        // Online via Proxy with enabled proxy configured: recovery actions shown
        val savedProxy =
            ProxyStorage.saveProxy(
                context,
                ProxyItem(
                    id = 42,
                    server = "127.0.0.1",
                    port = 1080,
                    type = ProxyType.SOCKS5,
                    isEnabled = true,
                ),
            )
        try {
            activity.telegramManager.setConnectionStateForTesting("Online via Proxy")
            ShadowLooper.idleMainLooper()
            attachDialogs.showAttachMenu(chat)
            ShadowLooper.idleMainLooper()
            val proxyDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull(proxyDialog)
            val proxyOptions = extractMenuOptions(proxyDialog!!)
            assertTrue("Reconnect should be shown when proxy is enabled", proxyOptions.any { it.title.contains("Reconnect") })
            assertTrue("Proxy Settings should be shown when proxy is enabled", proxyOptions.any { it.title.contains("Proxy Settings") })
            proxyDialog.dismiss()
        } finally {
            ProxyStorage.deleteProxy(context, savedProxy.id)
        }
    }
}
