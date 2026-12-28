package com.teleflip.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.View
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
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h480dp")
class CallsScreenErrorRetryTest {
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

    private fun launchMainActivity(): MainActivity {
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
        ShadowLooper.idleMainLooper()
        return activity
    }

    private fun callMessage(
        id: Long,
        chatId: Long,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = id
            this.chatId = chatId
            this.isOutgoing = false
            this.date = 1_700_000_000 + id.toInt()
            this.content = TdApi.MessageCall(id, false, TdApi.CallDiscardReasonDisconnected(), 12)
        }

    @Test
    fun initialLoadFailure_showsInlineErrorAndRetryInsteadOfEmptyCopy() {
        launchMainActivity()
        activity.callsScreen.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()

        val firstIdx = sentFunctions.indexOfLast { it is TdApi.SearchCallMessages }
        assertTrue(firstIdx >= 0)
        sentHandlers[firstIdx].onResult(TdApi.Error(503, "Network unreachable"))
        ShadowLooper.idleMainLooper()

        val emptyTitle = activity.findViewById<TextView>(R.id.tv_calls_empty_title).text.toString()
        val retryBtn = activity.findViewById<View>(R.id.btn_calls_retry)
        val centerSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertFalse("Must not show 'No calls yet' on failure", emptyTitle.contains("No calls yet"))
        assertEquals("Couldn't reach Telegram", emptyTitle)
        assertEquals(View.VISIBLE, retryBtn.visibility)
        assertEquals("Retry", centerSoftkey.text.toString())

        val beforeRetryCount = sentFunctions.count { it is TdApi.SearchCallMessages }
        retryBtn.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(beforeRetryCount + 1, sentFunctions.count { it is TdApi.SearchCallMessages })

        val retryIdx = sentFunctions.indexOfLast { it is TdApi.SearchCallMessages }
        sentHandlers[retryIdx].onResult(TdApi.FoundMessages(1, arrayOf(callMessage(10L, 100L)), ""))
        ShadowLooper.idleMainLooper()

        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        assertEquals(View.VISIBLE, rv.visibility)
        assertEquals(1, rv.adapter?.itemCount)
        assertEquals(View.GONE, retryBtn.visibility)
    }

    @Test
    fun paginationFailure_preservesLoadedCalls() {
        launchMainActivity()
        activity.callsScreen.showCallsScreen(onlyMissed = false)
        ShadowLooper.idleMainLooper()

        val firstIdx = sentFunctions.indexOfLast { it is TdApi.SearchCallMessages }
        sentHandlers[firstIdx].onResult(TdApi.FoundMessages(2, arrayOf(callMessage(1L, 100L)), "cursor_2"))
        ShadowLooper.idleMainLooper()

        val rv = activity.findViewById<RecyclerView>(R.id.rv_calls)
        assertEquals(1, rv.adapter?.itemCount)

        // Trigger pagination by scrolling / pressing DPAD_DOWN from the last item
        activity.callsScreen.handleKeyDown(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        ShadowLooper.idleMainLooper()

        val secondIdx = sentFunctions.indexOfLast { it is TdApi.SearchCallMessages }
        assertTrue("Expected pagination SearchCallMessages", secondIdx > firstIdx)
        sentHandlers[secondIdx].onResult(TdApi.Error(408, "Request timed out"))
        ShadowLooper.idleMainLooper()

        assertEquals("Existing calls must remain visible on pagination error", View.VISIBLE, rv.visibility)
        assertEquals(1, rv.adapter?.itemCount)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.layout_calls_empty).visibility)
    }
}
