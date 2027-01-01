// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.NetworkUsageCategory
import com.teleflip.app.storage.NetworkUsageScope
import com.teleflip.app.storage.NetworkUsageSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatOpsNetworkUsageTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var chatMap: MutableMap<Long, ChatModel>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(SupervisorJob() + testDispatcher)
        chatMap = mutableMapOf()
    }

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun buildFlow(client: Client?): ChatOpsFlow =
        ChatOpsFlow(
            scope = scope,
            tdClient = { client },
            context = context,
            resultHandler = Client.ResultHandler {},
            tag = "TestTag",
            messages = MutableStateFlow(emptyMap<Long, List<MessageModel>>()),
            mutateChat = { _, _ -> false },
            chatMap = chatMap,
        )

    @Test
    fun getNetworkStatisticsMapsFileAndCallEntriesAcrossNetworkTypes() {
        val client = mock(Client::class.java)
        var capturedOnlyCurrent: Boolean? = null
        doAnswer { invocation ->
            val req = invocation.arguments[0] as TdApi.GetNetworkStatistics
            capturedOnlyCurrent = req.onlyCurrent
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(
                TdApi.NetworkStatistics(
                    1_796_083_200,
                    arrayOf(
                        TdApi.NetworkStatisticsEntryFile(
                            TdApi.FileTypeVideo(),
                            TdApi.NetworkTypeWiFi(),
                            10_000_000L,
                            40_000_000L,
                        ),
                        TdApi.NetworkStatisticsEntryFile(
                            TdApi.FileTypePhoto(),
                            TdApi.NetworkTypeMobile(),
                            2_000_000L,
                            6_000_000L,
                        ),
                        TdApi.NetworkStatisticsEntryCall(
                            TdApi.NetworkTypeMobile(),
                            1_000_000L,
                            1_500_000L,
                            180.0,
                        ),
                        TdApi.NetworkStatisticsEntryFile(
                            TdApi.FileTypeDocument(),
                            TdApi.NetworkTypeMobileRoaming(),
                            500_000L,
                            1_500_000L,
                        ),
                        TdApi.NetworkStatisticsEntryFile(
                            TdApi.FileTypeSticker(),
                            TdApi.NetworkTypeOther(),
                            100_000L,
                            400_000L,
                        ),
                    ),
                ),
            )
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        var received: NetworkUsageSummary? = null
        var receivedError: String? = "unexpected"
        buildFlow(client).getNetworkStatistics(onlyCurrent = true) { summary, error ->
            received = summary
            receivedError = error
        }

        assertEquals(true, capturedOnlyCurrent)
        assertNull(receivedError)
        assertNotNull(received)
        assertEquals(1_796_083_200, received!!.sinceDateSeconds)
        assertEquals(63_000_000L, received!!.all.totalBytes)
        assertEquals(50_000_000L, received!!.wifi.totalBytes)
        assertEquals(10_500_000L, received!!.mobile.totalBytes)
        assertEquals(180.0, received!!.mobile.durationSeconds, 0.001)
        assertEquals(2_000_000L, received!!.roaming.totalBytes)
        assertEquals(500_000L, received!!.other.totalBytes)
        assertEquals(5, received!!.visibleScopes().size)
        assertEquals(NetworkUsageScope.OTHER, received!!.visibleScopes().last().scope)
        assertEquals(NetworkUsageCategory.VIDEOS, received!!.all.byCategory.first().category)
    }

    @Test
    fun getNetworkStatisticsHandlesTdErrorAndDisconnectedClient() {
        val client = mock(Client::class.java)
        doAnswer { invocation ->
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.Error(500, "Backend failure"))
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        var summaryResult: NetworkUsageSummary? = null
        var errorResult: String? = null
        buildFlow(client).getNetworkStatistics { summary, error ->
            summaryResult = summary
            errorResult = error
        }
        assertNull(summaryResult)
        assertEquals("Backend failure", errorResult)

        buildFlow(null).getNetworkStatistics { summary, error ->
            summaryResult = summary
            errorResult = error
        }
        assertNull(summaryResult)
        assertEquals("Not connected", errorResult)
    }

    @Test
    fun resetNetworkStatisticsHandlesOkErrorAndDisconnectedClient() {
        val okClient = mock(Client::class.java)
        var sentReset = false
        doAnswer { invocation ->
            assertTrue(invocation.arguments[0] is TdApi.ResetNetworkStatistics)
            sentReset = true
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.Ok())
            null
        }.`when`(okClient).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        var okResult = false
        var errorResult: String? = "unexpected"
        buildFlow(okClient).resetNetworkStatistics { ok, error ->
            okResult = ok
            errorResult = error
        }
        assertTrue(sentReset)
        assertTrue(okResult)
        assertNull(errorResult)

        val errClient = mock(Client::class.java)
        doAnswer { invocation ->
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.Error(400, "Reset denied"))
            null
        }.`when`(errClient).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        buildFlow(errClient).resetNetworkStatistics { ok, error ->
            okResult = ok
            errorResult = error
        }
        assertFalse(okResult)
        assertEquals("Reset denied", errorResult)

        buildFlow(null).resetNetworkStatistics { ok, error ->
            okResult = ok
            errorResult = error
        }
        assertFalse(okResult)
        assertEquals("Not connected", errorResult)
    }
}
