package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.SessionModel
import com.teleflip.app.telegram.AccountSecurityFlow
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class ContactsProfileDialogsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: ContactsProfileDialogs

    private val sampleContacts =
        listOf(
            ContactModel(userId = 1L, firstName = "Alice", lastName = "Smith", phoneNumber = "+15551234567", isOnline = true),
            ContactModel(userId = 2L, firstName = "Bob", lastName = "Jones", phoneNumber = "+15559876543", isOnline = false),
        )

    private val sampleSessions =
        listOf(
            SessionModel(
                id = 10L,
                isCurrent = true,
                deviceModel = "Schok Classic",
                platform = "Android",
                systemVersion = "8.1",
                appName = "TeleFlip",
                appVersion = "1.1",
                ip = "127.0.0.1",
                country = "US",
                activeDate = "Today",
            ),
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)

        doAnswer { invocation ->
            val callback = invocation.getArgument<(List<ContactModel>) -> Unit>(0)
            callback(sampleContacts)
            null
        }.`when`(telegramManager).loadContacts(anyKotlin())

        doAnswer { invocation ->
            val callback = invocation.getArgument<(ListLoadOutcome<List<ContactModel>>) -> Unit>(0)
            callback(ListLoadOutcome.Success(sampleContacts))
            null
        }.`when`(telegramManager).loadContactsOutcome(anyKotlin())

        doAnswer { invocation ->
            val callback = invocation.getArgument<(AccountSecurityFlow.ActiveSessionsResult) -> Unit>(0)
            callback(AccountSecurityFlow.ActiveSessionsResult(sessions = sampleSessions, inactiveSessionTtlDays = 180))
            null
        }.`when`(telegramManager).loadActiveSessionsWithTtl(anyKotlin())

        doAnswer { invocation ->
            val callback = invocation.getArgument<(ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>) -> Unit>(0)
            callback(
                ListLoadOutcome.Success(
                    AccountSecurityFlow.ActiveSessionsResult(sessions = sampleSessions, inactiveSessionTtlDays = 180),
                ),
            )
            null
        }.`when`(telegramManager).loadActiveSessionsWithTtlOutcome(anyKotlin())

        dialogs =
            ContactsProfileDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : ContactsProfileHost {
                        override fun openConversation(chat: ChatModel) = Unit

                        override fun launchProfilePhotoPicker(): Boolean = false

                        override fun refreshSettingsScreenIfShowing() = Unit
                    },
            )
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun contactActionsMenu_backAndRightSoftkeyReturnToContactsList() {
        dialogs.showContactsMenu()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val contactsDialog = ShadowDialog.getLatestDialog() as ContactsDialog
        assertEquals("Contacts (2)", contactsDialog.headerTitleForTesting())

        // Select Alice (row index 0 in ContactsDialog)
        assertTrue(contactsDialog.openContactAt(0))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("👤 Alice Smith", titleOf(actionsDialog))

        // Back key returns to Contacts list
        actionsDialog.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedContacts = ShadowDialog.getLatestDialog() as ContactsDialog
        assertTrue(returnedContacts.isShowing)
        assertEquals("Contacts (2)", returnedContacts.headerTitleForTesting())

        // Select Bob (row index 1) and cancel via Right Softkey
        assertTrue(returnedContacts.openContactAt(1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val bobActions = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("👤 Bob Jones", titleOf(bobActions))

        bobActions.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedContactsAgain = ShadowDialog.getLatestDialog() as ContactsDialog
        assertTrue(returnedContactsAgain.isShowing)
        assertEquals("Contacts (2)", returnedContactsAgain.headerTitleForTesting())
    }

    @Test
    fun inactiveSessionTtlMenu_backAndRightSoftkeyReturnToActiveSessionsMenu() {
        dialogs.showActiveSessionsMenu()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val sessionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("📱 Active Sessions (1)", titleOf(sessionsDialog))

        // Row 1: Auto-Terminate Inactive
        clickOptionAt(sessionsDialog, 1)
        val ttlDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("⏳ Auto-Terminate Inactive", titleOf(ttlDialog))

        // Back key returns to Active Sessions
        ttlDialog.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedSessions = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedSessions.isShowing)
        assertEquals("📱 Active Sessions (1)", titleOf(returnedSessions))

        // Reopen TTL menu and cancel via Right Softkey
        clickOptionAt(returnedSessions, 1)
        val ttlDialogAgain = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("⏳ Auto-Terminate Inactive", titleOf(ttlDialogAgain))

        ttlDialogAgain.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedSessionsAgain = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedSessionsAgain.isShowing)
        assertEquals("📱 Active Sessions (1)", titleOf(returnedSessionsAgain))
    }

    private fun titleOf(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    private fun clickOptionAt(
        dialog: OptionsMenuDialog,
        index: Int,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.findViewHolderForAdapterPosition(index)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }
}
