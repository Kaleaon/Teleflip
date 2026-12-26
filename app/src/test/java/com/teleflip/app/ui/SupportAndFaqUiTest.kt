package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.setTestMainDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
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
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class SupportAndFaqUiTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun openSettingsActivity(authState: AuthState = AuthState.Ready): MainActivity {
        val intent = Intent(context, MainActivity::class.java)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible().get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0))
        ShadowLooper.idleMainLooper()
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_6))
        ShadowLooper.idleMainLooper()
        if (authState !is AuthState.Ready) {
            activity.telegramManager.setAuthStateForTesting(authState)
        }
        return activity
    }

    @Test
    fun faqContentHasCategorizedEntriesAndOfficialUrl() {
        assertTrue(TelegramFaqContent.CATEGORIES.size >= 4)
        TelegramFaqContent.CATEGORIES.forEach { category ->
            assertTrue(category.title.isNotBlank())
            assertTrue(category.entries.isNotEmpty())
            val formatted = TelegramFaqContent.formatCategoryText(category)
            assertTrue(formatted.contains("Q:"))
            assertTrue(formatted.contains("A:"))
            assertTrue(formatted.contains(TelegramFaqContent.OFFICIAL_FAQ_URL))
        }
    }

    @Test
    fun settingsDisplaysHelpAndSupportButtons() {
        val activity = openSettingsActivity()
        val header = activity.findViewById<TextView>(R.id.tv_settings_help_header)
        val btnAsk = activity.findViewById<Button>(R.id.btn_ask_question)
        val btnFaq = activity.findViewById<Button>(R.id.btn_telegram_faq)

        assertNotNull(header)
        assertEquals("Help & Support", header.text.toString())
        assertNotNull(btnAsk)
        assertTrue(btnAsk.isFocusable)
        assertTrue(btnAsk.text.toString().contains("Ask a Question"))
        assertNotNull(btnFaq)
        assertTrue(btnFaq.isFocusable)
        assertTrue(btnFaq.text.toString().contains("Telegram FAQ"))
    }

    @Test
    fun telegramFaqDialogSupportsDpadCategoryNavigationAndDismiss() {
        val activity = openSettingsActivity()
        val btnFaq = activity.findViewById<Button>(R.id.btn_telegram_faq)
        btnFaq.performClick()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? TelegramFaqDialog
        assertNotNull("Expected TelegramFaqDialog to open", dialog)
        assertTrue(dialog!!.isShowing)
        assertEquals(0, dialog.currentCategoryIndex)

        val tvCategory = dialog.findViewById<TextView>(R.id.tv_faq_category)
        val tvContent = dialog.findViewById<TextView>(R.id.tv_faq_content)
        assertTrue(tvCategory.text.toString().contains("1/"))
        assertTrue(tvContent.text.toString().contains("Q:"))

        // Navigate forward with D-pad Right
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(1, dialog.currentCategoryIndex)
        assertTrue(tvCategory.text.toString().contains("2/"))

        // Navigate back with D-pad Left
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(0, dialog.currentCategoryIndex)

        // Jump directly to category 3 using keypad key 3
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        assertEquals(2, dialog.currentCategoryIndex)

        // Dismiss with Back key
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertFalse(dialog.isShowing)
    }

    @Test
    fun askQuestionShowsVolunteerDialogAndOpensSupportConversationOnConfirm() {
        val activity = openSettingsActivity(AuthState.Ready)
        val client = mock(Client::class.java)
        val supportUser =
            TdApi.User().apply {
                id = 424000L
                firstName = "Telegram"
                lastName = "Support"
            }
        val supportChat =
            TdApi.Chat().apply {
                id = 424000L
                title = "Telegram Support"
                type = TdApi.ChatTypePrivate(424000L)
            }
        val supportChatCreated = java.util.concurrent.CountDownLatch(1)
        Mockito.doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (query) {
                is TdApi.GetSupportUser -> handler.onResult(supportUser)
                is TdApi.CreatePrivateChat -> {
                    handler.onResult(supportChat)
                    supportChatCreated.countDown()
                }
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())
        activity.telegramManager.setTdClientForTesting(client)

        activity.findViewById<Button>(R.id.btn_ask_question).performClick()
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Expected volunteer confirmation PromptDialog", confirmDialog)
        assertTrue(confirmDialog!!.isShowing)
        assertEquals("Continue", confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).text.toString())
        assertEquals("Cancel", confirmDialog.findViewById<Button>(R.id.btn_prompt_negative).text.toString())
        assertEquals("Continue", confirmDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Cancel", confirmDialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(
            "Expected CreatePrivateChat to be dispatched",
            supportChatCreated.await(3, java.util.concurrent.TimeUnit.SECONDS),
        )
        // Allow Dispatchers.Main callback to complete openConversation()
        repeat(20) {
            ShadowLooper.idleMainLooper()
            if (activity.currentScreen == Screen.CONVERSATION) return@repeat
            Thread.sleep(25)
        }

        assertEquals(Screen.CONVERSATION, activity.currentScreen)
    }

    @Test
    fun askQuestionWhenUnauthenticatedDoesNotOpenDialogOrCrash() {
        val activity = openSettingsActivity(AuthState.WaitPhoneNumber())
        activity.findViewById<Button>(R.id.btn_ask_question).performClick()
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog()
        assertTrue(confirmDialog == null || !confirmDialog.isShowing)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
    }

    @Test
    fun askQuestionWhenTdlibUninitializedStaysOnSettingsWithoutCrash() {
        val activity = openSettingsActivity(AuthState.Ready)
        activity.telegramManager.setTdClientForTesting(null)

        activity.findViewById<Button>(R.id.btn_ask_question).performClick()
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(confirmDialog)
        confirmDialog!!.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(Screen.SETTINGS, activity.currentScreen)
    }

    @Test
    fun dpadNavigationFromCheckUpdatesReachesAndActivatesHelpAndSupportDialogs() {
        val activity = openSettingsActivity(AuthState.Ready)
        val btnCheckUpdates = activity.findViewById<Button>(R.id.btn_check_updates)
        val btnAsk = activity.findViewById<Button>(R.id.btn_ask_question)
        val btnFaq = activity.findViewById<Button>(R.id.btn_telegram_faq)
        val btnSendBugReports = activity.findViewById<Button>(R.id.btn_send_bug_reports)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(btnCheckUpdates.requestFocus())
        ShadowLooper.idleMainLooper()

        val firstDown = btnCheckUpdates.focusSearch(View.FOCUS_DOWN)
        assertEquals(btnAsk, firstDown)
        assertTrue(btnAsk.requestFocus())
        ShadowLooper.idleMainLooper()
        assertEquals("Open", tvCenter.text.toString())

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.idleMainLooper()

        val askDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Expected Ask a Question PromptDialog on DPAD_CENTER", askDialog)
        assertTrue(askDialog!!.isShowing)
        askDialog.dismiss()
        ShadowLooper.idleMainLooper()

        val secondDown = btnAsk.focusSearch(View.FOCUS_DOWN)
        assertEquals(btnFaq, secondDown)
        assertTrue(btnFaq.requestFocus())
        ShadowLooper.idleMainLooper()
        assertEquals("Open", tvCenter.text.toString())

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.idleMainLooper()

        val faqDialog = ShadowDialog.getLatestDialog() as? TelegramFaqDialog
        assertNotNull("Expected TelegramFaqDialog on DPAD_CENTER", faqDialog)
        assertTrue(faqDialog!!.isShowing)
        faqDialog.dismiss()
        ShadowLooper.idleMainLooper()

        assertEquals(btnSendBugReports, btnFaq.focusSearch(View.FOCUS_DOWN))
        assertEquals(btnFaq, btnSendBugReports.focusSearch(View.FOCUS_UP))
    }

    @Test
    fun telegramFaqDialogDpadScrollBoundaryHandoffAndFocusAwareCenterKey() {
        val activity = openSettingsActivity()
        val dialog = TelegramFaqDialog(activity)
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.height)

        val scrollFaq = dialog.findViewById<ScrollView>(R.id.scroll_faq)
        val tvContent = dialog.findViewById<TextView>(R.id.tv_faq_content)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_faq)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(scrollFaq.isFocused)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollFaq.descendantFocusability)
        assertEquals("Next", tvCenter.text.toString())

        scrollFaq.layout(0, 0, 240, 140)
        tvContent.layout(0, 0, 240, 560)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected scroll_faq to scroll down", scrollFaq.scrollY > 0)
        assertTrue(scrollFaq.isFocused)

        val scrolledDownY = scrollFaq.scrollY
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected scroll_faq to scroll up", scrollFaq.scrollY < scrolledDownY)

        // Pressing Center while scroll_faq is focused advances to the next category.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(1, dialog.currentCategoryIndex)
        assertTrue(dialog.isShowing)
        assertTrue(scrollFaq.isFocused)
        assertEquals("Next", tvCenter.text.toString())

        // Scroll to bottom and press D-pad Down to hand focus to btn_close_faq.
        scrollFaq.layout(0, 0, 240, 140)
        tvContent.layout(0, 0, 240, 560)
        val maxScroll = tvContent.height - (scrollFaq.height - scrollFaq.paddingTop - scrollFaq.paddingBottom)
        scrollFaq.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("D-pad Down at bottom should focus btn_close_faq", btnClose.isFocused)
        assertEquals("Close", tvCenter.text.toString())

        // D-pad Up from btn_close_faq returns focus to scroll_faq and restores Next softkey.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("D-pad Up from btn_close_faq should return focus to scroll_faq", scrollFaq.isFocused)
        assertEquals("Next", tvCenter.text.toString())

        // Hand focus back to btn_close_faq and press Center to dismiss cleanly.
        scrollFaq.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(btnClose.isFocused)
        assertEquals("Close", tvCenter.text.toString())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse("Pressing Center on focused btn_close_faq should dismiss dialog", dialog.isShowing)
    }

    @Test
    fun telegramFaqDialogNonOverflowingHandoffAndCategorySwitchFromCloseButton() {
        val activity = openSettingsActivity()
        val dialog = TelegramFaqDialog(activity)
        dialog.show()
        ShadowLooper.idleMainLooper()

        val scrollFaq = dialog.findViewById<ScrollView>(R.id.scroll_faq)
        val tvContent = dialog.findViewById<TextView>(R.id.tv_faq_content)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_faq)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        // Content fits without scrolling: D-pad Down should immediately focus btn_close_faq.
        scrollFaq.layout(0, 0, 240, 200)
        tvContent.layout(0, 0, 240, 80)
        assertTrue(scrollFaq.isFocused)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("Non-overflowing scroll_faq should still hand focus to btn_close_faq", btnClose.isFocused)
        assertEquals("Close", tvCenter.text.toString())

        // Switching categories via LSK, *, #, and number key while btn_close_faq is focused
        // must reset scroll position, return focus to scroll_faq, and restore Center="Next".
        val switchKeys =
            listOf(
                KeyEvent.KEYCODE_SOFT_LEFT,
                KeyEvent.KEYCODE_STAR,
                KeyEvent.KEYCODE_POUND,
                KeyEvent.KEYCODE_4,
            )
        for (keyCode in switchKeys) {
            scrollFaq.scrollTo(0, 45)
            btnClose.requestFocus()
            assertTrue(btnClose.isFocused)
            assertEquals("Close", tvCenter.text.toString())

            assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            assertEquals("Scroll position should reset on category switch ($keyCode)", 0, scrollFaq.scrollY)
            assertTrue("Focus should return to scroll_faq on category switch ($keyCode)", scrollFaq.isFocused)
            assertEquals("Next", tvCenter.text.toString())
        }
        assertEquals(3, dialog.currentCategoryIndex)

        // RSK still dismisses cleanly.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(dialog.isShowing)
    }

    @Test
    fun keypadReferenceDialogDpadScrollBoundaryHandoffAndFocusAwareCenterKey() {
        val activity = openSettingsActivity()
        val dialog = KeypadReferenceDialog(activity)
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.height)

        val scrollRef = dialog.findViewById<ScrollView>(R.id.scroll_keypad_ref)
        val tvRef = dialog.findViewById<TextView>(R.id.tv_keypad_ref)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_keypad)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(scrollRef.isFocused)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollRef.descendantFocusability)
        assertEquals("", tvCenter.text.toString())

        // Pressing Center while scroll_keypad_ref is focused must not dismiss the dialog.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(dialog.isShowing)

        scrollRef.layout(0, 0, 240, 140)
        tvRef.layout(0, 0, 240, 560)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected scroll_keypad_ref to scroll down", scrollRef.scrollY > 0)
        assertTrue(scrollRef.isFocused)

        val scrolledDownY = scrollRef.scrollY
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected scroll_keypad_ref to scroll up", scrollRef.scrollY < scrolledDownY)

        // Scroll to bottom and press D-pad Down to hand focus to btn_close_keypad.
        val maxScroll = tvRef.height - (scrollRef.height - scrollRef.paddingTop - scrollRef.paddingBottom)
        scrollRef.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("D-pad Down at bottom should focus btn_close_keypad", btnClose.isFocused)
        assertEquals("Close", tvCenter.text.toString())

        // D-pad Up from btn_close_keypad returns focus to scroll_keypad_ref and clears Center label.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("D-pad Up from btn_close_keypad should return focus to scroll_keypad_ref", scrollRef.isFocused)
        assertEquals("", tvCenter.text.toString())

        // Hand focus back to btn_close_keypad and press Center to dismiss cleanly.
        scrollRef.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(btnClose.isFocused)
        assertEquals("Close", tvCenter.text.toString())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse("Pressing Center on focused btn_close_keypad should dismiss dialog", dialog.isShowing)
    }

    @Test
    fun keypadReferenceDialogNonOverflowingHandoffAndRskBackDismiss() {
        val activity = openSettingsActivity()
        val dialog = KeypadReferenceDialog(activity)
        dialog.show()
        ShadowLooper.idleMainLooper()

        val scrollRef = dialog.findViewById<ScrollView>(R.id.scroll_keypad_ref)
        val tvRef = dialog.findViewById<TextView>(R.id.tv_keypad_ref)
        val btnClose = dialog.findViewById<Button>(R.id.btn_close_keypad)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        scrollRef.layout(0, 0, 240, 200)
        tvRef.layout(0, 0, 240, 80)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("Non-overflowing scroll_keypad_ref should still hand focus to btn_close_keypad", btnClose.isFocused)
        assertEquals("Close", tvCenter.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(dialog.isShowing)

        val backDialog = KeypadReferenceDialog(activity)
        backDialog.show()
        ShadowLooper.idleMainLooper()
        assertTrue(backDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(backDialog.isShowing)
    }

    @Test
    fun helpDialogsFit240x320And320x240ScreensWithoutClipping() {
        val activity = openSettingsActivity()
        val density = activity.resources.displayMetrics.density
        val screenSizesDp = listOf(240 to 320, 320 to 240)

        for ((widthDp, heightDp) in screenSizesDp) {
            val widthPx = (widthDp * density).toInt()
            val heightPx = (heightDp * density).toInt()

            val faqDialog = TelegramFaqDialog(activity)
            faqDialog.show()
            ShadowLooper.idleMainLooper()
            assertDialogFitsBounds(
                root = faqDialog.findViewById<View>(R.id.scroll_faq).parent as View,
                scrollView = faqDialog.findViewById(R.id.scroll_faq),
                closeButton = faqDialog.findViewById(R.id.btn_close_faq),
                softkeyBar = faqDialog.findViewById(R.id.softkey_bar),
                widthPx = widthPx,
                heightPx = heightPx,
                label = "TelegramFaqDialog ${widthDp}x${heightDp}dp",
            )
            faqDialog.dismiss()

            val keypadDialog = KeypadReferenceDialog(activity)
            keypadDialog.show()
            ShadowLooper.idleMainLooper()
            assertDialogFitsBounds(
                root = keypadDialog.findViewById<View>(R.id.scroll_keypad_ref).parent as View,
                scrollView = keypadDialog.findViewById(R.id.scroll_keypad_ref),
                closeButton = keypadDialog.findViewById(R.id.btn_close_keypad),
                softkeyBar = keypadDialog.findViewById(R.id.softkey_bar),
                widthPx = widthPx,
                heightPx = heightPx,
                label = "KeypadReferenceDialog ${widthDp}x${heightDp}dp",
            )
            keypadDialog.dismiss()
        }
    }

    private fun assertDialogFitsBounds(
        root: View,
        scrollView: ScrollView,
        closeButton: Button,
        softkeyBar: View,
        widthPx: Int,
        heightPx: Int,
        label: String,
    ) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        root.measure(widthSpec, heightSpec)
        root.layout(0, 0, widthPx, heightPx)

        assertEquals("$label root height must match viewport", heightPx, root.height)
        assertTrue("$label scrollView must have positive height", scrollView.height > 0)
        assertTrue("$label close button must have positive height", closeButton.height > 0)
        assertTrue("$label softkey bar must have positive height", softkeyBar.height > 0)
        assertTrue("$label close button must not clip past bottom", closeButton.bottom <= heightPx)
        assertTrue("$label softkey bar must not clip past bottom", softkeyBar.bottom <= heightPx)
        assertTrue("$label scrollView must sit above close button", scrollView.bottom <= closeButton.top)
        assertTrue("$label close button must sit above softkey bar", closeButton.bottom <= softkeyBar.top)
    }
}
