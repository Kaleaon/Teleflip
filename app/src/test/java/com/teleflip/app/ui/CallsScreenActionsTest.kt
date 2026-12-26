package com.teleflip.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallTonePlayer
import com.teleflip.app.calls.CallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h640dp")
class CallsScreenActionsTest {
    private lateinit var context: Context
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var tdClient: Client
    private val sentFunctions = mutableListOf<TdApi.Function<*>>()
    private val sentHandlers = mutableListOf<Client.ResultHandler>()

    private class NoOpTransport : CallTransport {
        override fun protocol() = TdApi.CallProtocol(true, true, 92, 220, arrayOf("supported"))

        override fun start(
            callId: Int,
            isOutgoing: Boolean,
            ready: TdApi.CallStateReady,
            initiallyMuted: Boolean,
            onSignaling: (ByteArray) -> Unit,
            onState: (TransportState) -> Unit,
        ) = Unit

        override fun receiveSignaling(
            callId: Int,
            data: ByteArray,
        ) = Unit

        override fun setMuted(
            callId: Int,
            muted: Boolean,
        ) = Unit

        override fun stop(callId: Int) = Unit
    }

    @Before
    fun setUp() {
        val testDispatcher = UnconfinedTestDispatcher()
        PasscodeManager.defaultDispatcher = testDispatcher
        PasscodeManager.ioDispatcher = testDispatcher
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        PasscodeManager.disablePasscode(context)
        NotificationHelper.resetChannelsCreatedForTests()
        sentFunctions.clear()
        sentHandlers.clear()

        tdClient = mock(Client::class.java)
        `when`(tdClient.send(any(), any())).thenAnswer { invocation ->
            sentFunctions.add(invocation.getArgument(0))
            sentHandlers.add(invocation.getArgument(1))
            Unit
        }
    }

    @After
    fun tearDown() {
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
        if (::controller.isInitialized) {
            runCatching {
                controller.get().telegramManager.clearMissedCallCount()
                controller.pause().stop().destroy()
            }
        }
        PasscodeManager.disablePasscode(context)
        TelegramManager.resetInstanceForTesting()
        ShadowLooper.idleMainLooper()
    }

    private fun launchOnCallsScreen(): MainActivity {
        val tm =
            TelegramManager(
                context,
                transportFactory = { NoOpTransport() },
                audioFactory = { mock(CallAudioSession::class.java) },
                tonePlayerFactory = { mock(CallTonePlayer::class.java) },
                protocolProvider = { NoOpTransport().protocol() },
            )
        TelegramManager.setInstanceForTesting(tm)
        tm.setTdClientForTesting(tdClient)
        tm.setAuthStateForTesting(AuthState.Ready)
        tm.setConnectionStateForTesting("Ready")
        tm.setAuthQueryInProgressForTesting(false)

        controller = Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup()
        activity = controller.get()
        activity.telegramManager.setTdClientForTesting(tdClient)
        activity.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()
        return activity
    }

    private fun respondLatestCallSearch(
        messages: Array<TdApi.Message>,
        nextOffset: String = "",
    ) {
        val idx = sentFunctions.indexOfLast { it is TdApi.SearchCallMessages }
        assertTrue("Expected a SearchCallMessages request", idx >= 0)
        sentHandlers[idx].onResult(TdApi.FoundMessages(messages.size, messages, nextOffset))
        ShadowLooper.idleMainLooper()
    }

    private fun awaitAdapterCount(
        rv: RecyclerView,
        expected: Int,
    ) {
        repeat(40) {
            ShadowLooper.idleMainLooper()
            if (rv.adapter?.itemCount == expected) return
            Thread.sleep(15)
        }
        ShadowLooper.idleMainLooper()
        assertEquals(expected, rv.adapter?.itemCount)
    }

    private fun callMessage(
        id: Long,
        chatId: Long,
        isOutgoing: Boolean,
        reason: TdApi.CallDiscardReason = TdApi.CallDiscardReasonHungUp(),
        duration: Int = 30,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            this.isOutgoing = isOutgoing
            this.date = 1_700_000_000 + id.toInt()
            this.content = TdApi.MessageCall(id, false, reason, duration)
        }

    private fun layoutOptionsDialog(dialog: OptionsMenuDialog): List<View> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 640)
        return (0 until (rv.adapter?.itemCount ?: 0)).mapNotNull {
            rv.findViewHolderForAdapterPosition(it)?.itemView
        }
    }

    @Test
    fun emptyCallsOptionsMenuShowsNewCallAndRefresh() {
        launchOnCallsScreen()
        respondLatestCallSearch(emptyArray())

        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val rows = layoutOptionsDialog(dialog!!)
        val labels = rows.map { it.findViewById<TextView>(R.id.tv_option_label).text.toString() }
        assertEquals(2, labels.size)
        assertTrue(labels[0].contains("New Call..."))
        assertTrue(labels[1].contains("Refresh Calls"))
        dialog.dismiss()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun populatedCallsOptionsMenuShowsAllEightActionsWithDestructiveStyling() {
        launchOnCallsScreen()
        respondLatestCallSearch(arrayOf(callMessage(10L, 4242L, false)))
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val rows = layoutOptionsDialog(dialog!!)
        val labels = rows.map { it.findViewById<TextView>(R.id.tv_option_label).text.toString() }
        assertEquals(8, labels.size)
        assertTrue(labels[0].contains("Telegram Call"))
        assertTrue(labels[1].contains("Cellular Dialer"))
        assertTrue(labels[2].contains("Open Chat"))
        assertTrue(labels[3].contains("View Profile"))
        assertTrue(labels[4].contains("New Call..."))
        assertTrue(labels[5].contains("Delete Call..."))
        assertTrue(labels[6].contains("Clear Call History..."))
        assertTrue(labels[7].contains("Refresh Calls"))

        val errorColor = ThemeApplier.resolveColor(activity, R.attr.tfTextError)
        assertEquals(errorColor, rows[5].findViewById<TextView>(R.id.tv_option_label).currentTextColor)
        assertEquals(errorColor, rows[6].findViewById<TextView>(R.id.tv_option_label).currentTextColor)

        dialog.dismiss()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun newCallPickerLoadsContactsAndStartsAudioCallWithKeypadShortcut() {
        launchOnCallsScreen()
        respondLatestCallSearch(emptyArray())

        // Open Options and press 1 for New Call...
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        optionsDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val contactsIdx = sentFunctions.indexOfLast { it is TdApi.GetContacts }
        assertTrue("Expected GetContacts request", contactsIdx >= 0)
        sentHandlers[contactsIdx].onResult(TdApi.Users(1, longArrayOf(777L)))

        // Respond to GetUser hydration
        repeat(30) {
            if (sentFunctions.any { it is TdApi.GetUser && it.userId == 777L }) return@repeat
            Thread.sleep(15)
        }
        val getUserIdx = sentFunctions.indexOfLast { it is TdApi.GetUser && it.userId == 777L }
        assertTrue("Expected GetUser for contact 777", getUserIdx >= 0)
        sentHandlers[getUserIdx].onResult(
            TdApi.User().apply {
                id = 777L
                firstName = "Jordan"
                lastName = "Lee"
                phoneNumber = "+15550199"
                status = TdApi.UserStatusOnline(Int.MAX_VALUE)
            },
        )

        // Wait for picker dialog to appear
        var picker: OptionsMenuDialog? = null
        repeat(40) {
            ShadowLooper.idleMainLooper()
            val latest = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            if (latest != null && latest !== optionsDialog && latest.isShowing) {
                picker = latest
                return@repeat
            }
            Thread.sleep(15)
        }
        assertNotNull("Expected contact picker OptionsMenuDialog", picker)
        val rows = layoutOptionsDialog(picker!!)
        assertEquals(1, rows.size)
        assertTrue(rows[0].findViewById<TextView>(R.id.tv_option_label).text.toString().contains("Jordan Lee"))

        // Press keypad 1 to call Jordan Lee
        picker!!.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val createIdx = sentFunctions.indexOfLast { it is TdApi.CreateCall }
        assertTrue("Expected TdApi.CreateCall for contact 777", createIdx >= 0)
        assertEquals(777L, (sentFunctions[createIdx] as TdApi.CreateCall).userId)
        sentHandlers[createIdx].onResult(TdApi.Error(500, "test_cleanup"))
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun deleteCallOpensDestructiveDialogFocusedOnCancelAndRemovesRowOnConfirm() {
        launchOnCallsScreen()
        respondLatestCallSearch(
            arrayOf(
                callMessage(101L, 5001L, false),
                callMessage(102L, 5002L, true),
            ),
        )
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 2)

        // Open options and press 6 for Delete Call...
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        optionsDialog.onKeyDown(KeyEvent.KEYCODE_6, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6))
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("Expected DestructiveActionDialog", confirmDialog)
        val btnCancel = confirmDialog!!.findViewById<Button>(R.id.btn_destructive_cancel)
        val btnConfirm = confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm)
        val rgScopes = confirmDialog.findViewById<RadioGroup>(R.id.rg_destructive_scopes)
        assertTrue("Initial focus must land on Cancel", btnCancel.hasFocus())
        assertEquals(2, rgScopes.childCount)

        // Select "Delete for everyone" (index 1) and confirm
        (rgScopes.getChildAt(1) as RadioButton).isChecked = true
        btnConfirm.performClick()
        ShadowLooper.idleMainLooper()

        val deleteIdx = sentFunctions.indexOfLast { it is TdApi.DeleteMessages }
        assertTrue("Expected TdApi.DeleteMessages request", deleteIdx >= 0)
        val deleteReq = sentFunctions[deleteIdx] as TdApi.DeleteMessages
        assertEquals(5001L, deleteReq.chatId)
        assertEquals(listOf(101L), deleteReq.messageIds.toList())
        assertTrue(deleteReq.revoke)

        sentHandlers[deleteIdx].onResult(TdApi.Ok())
        awaitAdapterCount(rv, 1)
        val remainingRow = rv.findViewHolderForAdapterPosition(0)?.itemView
        assertNotNull(remainingRow)
        assertTrue("Focus should move to the next available row", remainingRow!!.hasFocus())
    }

    @Test
    fun clearCallHistoryClearsListMissedBadgeAndFocusesActiveTab() {
        launchOnCallsScreen()
        activity.telegramManager.handleCallUpdate(
            TdApi.Call().apply {
                id = 808
                userId = 5001L
                isOutgoing = false
                state = TdApi.CallStateDiscarded(TdApi.CallDiscardReasonMissed(), false, false, false)
            },
        )
        assertEquals(1, activity.telegramManager.missedCallCount.value)

        respondLatestCallSearch(
            arrayOf(callMessage(201L, 5001L, false)),
            nextOffset = "page_2",
        )
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        // Open options and press 7 for Clear Call History...
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        optionsDialog.onKeyDown(KeyEvent.KEYCODE_7, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7))
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("Expected DestructiveActionDialog", confirmDialog)
        val btnCancel = confirmDialog!!.findViewById<Button>(R.id.btn_destructive_cancel)
        val btnConfirm = confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm)
        assertTrue("Initial focus must land on Cancel", btnCancel.hasFocus())

        // Keep default scope ("Delete only for me", revoke = false) and confirm
        btnConfirm.performClick()
        ShadowLooper.idleMainLooper()

        val clearIdx = sentFunctions.indexOfLast { it is TdApi.DeleteAllCallMessages }
        assertTrue("Expected TdApi.DeleteAllCallMessages request", clearIdx >= 0)
        val clearReq = sentFunctions[clearIdx] as TdApi.DeleteAllCallMessages
        assertFalse(clearReq.revoke)

        sentHandlers[clearIdx].onResult(TdApi.Ok())
        awaitAdapterCount(rv, 0)

        assertEquals(0, activity.telegramManager.missedCallCount.value)
        assertEquals(View.GONE, rv.visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_calls_empty).visibility)
        assertTrue("Active tab should receive focus when history is cleared", activity.findViewById<View>(R.id.tab_calls_all).hasFocus())
    }

    @Test
    fun emptyContactsNotifiesErrorWithoutOpeningPicker() {
        launchOnCallsScreen()
        respondLatestCallSearch(emptyArray())

        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        optionsDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val contactsIdx = sentFunctions.indexOfLast { it is TdApi.GetContacts }
        assertTrue("Expected GetContacts request", contactsIdx >= 0)
        sentHandlers[contactsIdx].onResult(TdApi.Users(0, LongArray(0)))
        repeat(10) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }

        val latest = ShadowDialog.getLatestDialog()
        assertFalse("No contact picker dialog should be showing when contacts are empty", latest != null && latest.isShowing)
    }

    @Test
    fun deleteCallErrorKeepsRowAndCancelRestoresFocus() {
        launchOnCallsScreen()
        respondLatestCallSearch(arrayOf(callMessage(301L, 6001L, false)))
        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        awaitAdapterCount(rv, 1)

        // Open Delete Call dialog and cancel it
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onKeyDown(
            KeyEvent.KEYCODE_6,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6),
        )
        ShadowLooper.idleMainLooper()
        val cancelDialog = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        cancelDialog.findViewById<Button>(R.id.btn_destructive_cancel).performClick()
        ShadowLooper.idleMainLooper()

        assertFalse("Cancel must not send DeleteMessages", sentFunctions.any { it is TdApi.DeleteMessages })
        assertEquals(1, rv.adapter?.itemCount)
        assertTrue(rv.findViewHolderForAdapterPosition(0)?.itemView?.hasFocus() == true)

        // Open Delete Call dialog again, confirm, and return TdApi.Error
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onKeyDown(
            KeyEvent.KEYCODE_6,
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6),
        )
        ShadowLooper.idleMainLooper()
        val errorDialog = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        errorDialog.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        ShadowLooper.idleMainLooper()

        val deleteIdx = sentFunctions.indexOfLast { it is TdApi.DeleteMessages }
        assertTrue(deleteIdx >= 0)
        sentHandlers[deleteIdx].onResult(TdApi.Error(403, "Forbidden"))
        ShadowLooper.idleMainLooper()

        assertEquals("Failed delete must keep row in adapter", 1, rv.adapter?.itemCount)
        assertEquals(View.VISIBLE, rv.visibility)
    }
}
