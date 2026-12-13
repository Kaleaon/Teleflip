package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.widget.Button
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
}
