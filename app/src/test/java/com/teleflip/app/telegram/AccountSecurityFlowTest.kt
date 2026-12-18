package com.teleflip.app.telegram

import com.teleflip.app.model.SessionModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AccountSecurityFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var mockClient: Client
    private lateinit var flow: AccountSecurityFlow

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockClient = mock(Client::class.java)
        flow =
            AccountSecurityFlow(
                scope = CoroutineScope(SupervisorJob() + testDispatcher),
                tdClient = { mockClient },
                formatTime = { "2026-12-18" },
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadActiveSessionsWithTtlReturnsSessionsAndInactiveTtlDays() {
        var result: AccountSecurityFlow.ActiveSessionsResult? = null
        flow.loadActiveSessionsWithTtl { result = it }

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.value is TdApi.GetActiveSessions)

        val session =
            TdApi.Session().apply {
                id = 42L
                isCurrent = true
                deviceModel = "Schok Classic"
                platform = "Android"
                systemVersion = "8.1"
                applicationName = "TeleFlip"
                applicationVersion = "1.2.2"
                lastActiveDate = 1700000
                ipAddress = "10.0.0.1"
                location = "US"
            }
        handlerCaptor.value.onResult(
            TdApi.Sessions().apply {
                sessions = arrayOf(session)
                inactiveSessionTtlDays = 90
            },
        )

        assertNotNull(result)
        assertEquals(1, result!!.sessions.size)
        assertEquals("Schok Classic", result!!.sessions[0].deviceModel)
        assertEquals(90, result!!.inactiveSessionTtlDays)
    }

    @Test
    fun confirmQrCodeAuthenticationSuccessReturnsMappedSession() {
        var linked: SessionModel? = null
        var error: String? = "unset"
        flow.confirmQrCodeAuthentication("tg://login?token=abc123") { s, err ->
            linked = s
            error = err
        }

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.value is TdApi.ConfirmQrCodeAuthentication)
        assertEquals("tg://login?token=abc123", (fnCaptor.value as TdApi.ConfirmQrCodeAuthentication).link)

        handlerCaptor.value.onResult(
            TdApi.Session().apply {
                id = 99L
                isCurrent = false
                deviceModel = "MacBook Pro"
                platform = "macOS"
                systemVersion = "15.0"
                applicationName = "Telegram Desktop"
                applicationVersion = "5.8"
                lastActiveDate = 1700001
                ipAddress = "192.168.1.2"
                location = "Austin, US"
            },
        )

        assertNotNull(linked)
        assertNull(error)
        assertEquals("MacBook Pro", linked!!.deviceModel)
        assertEquals("Austin, US", linked!!.country)
    }

    @Test
    fun confirmQrCodeAuthenticationRejectsInvalidLinkWithoutCallingTdlib() {
        var linked: SessionModel? = null
        var error: String? = null
        flow.confirmQrCodeAuthentication("https://example.com") { s, err ->
            linked = s
            error = err
        }

        verify(mockClient, never()).send(any(), any())
        assertNull(linked)
        assertNotNull(error)
        assertTrue(error!!.contains("tg://login?token="))
    }

    @Test
    fun confirmQrCodeAuthenticationPropagatesTdlibError() {
        var linked: SessionModel? = null
        var error: String? = null
        flow.confirmQrCodeAuthentication("tg://login?token=expired") { s, err ->
            linked = s
            error = err
        }

        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(any(), handlerCaptor.capture())
        handlerCaptor.value.onResult(TdApi.Error(400, "AUTH_TOKEN_EXPIRED"))

        assertNull(linked)
        assertEquals("AUTH_TOKEN_EXPIRED", error)
    }

    @Test
    fun setInactiveSessionTtlSendsTdlibRequestForValidRange() {
        var okResult = false
        var errResult: String? = "unset"
        flow.setInactiveSessionTtl(30) { ok, err ->
            okResult = ok
            errResult = err
        }

        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        val handlerCaptor = ArgumentCaptor.forClass(Client.ResultHandler::class.java)
        verify(mockClient).send(fnCaptor.capture(), handlerCaptor.capture())
        assertTrue(fnCaptor.value is TdApi.SetInactiveSessionTtl)
        assertEquals(30, (fnCaptor.value as TdApi.SetInactiveSessionTtl).inactiveSessionTtlDays)

        handlerCaptor.value.onResult(TdApi.Ok())
        assertTrue(okResult)
        assertNull(errResult)
    }

    @Test
    fun setInactiveSessionTtlRejectsOutOfRangeDaysWithoutCallingTdlib() {
        var lowOk = true
        var lowErr: String? = null
        flow.setInactiveSessionTtl(0) { ok, err ->
            lowOk = ok
            lowErr = err
        }
        assertFalse(lowOk)
        assertNotNull(lowErr)

        var highOk = true
        var highErr: String? = null
        flow.setInactiveSessionTtl(367) { ok, err ->
            highOk = ok
            highErr = err
        }
        assertFalse(highOk)
        assertNotNull(highErr)
        verify(mockClient, never()).send(any(), any())
    }

    @Test
    fun disconnectedClientReturnsErrorImmediately() {
        val disconnected =
            AccountSecurityFlow(
                scope = CoroutineScope(SupervisorJob() + testDispatcher),
                tdClient = { null },
                formatTime = { "" },
            )
        var qrErr: String? = null
        disconnected.confirmQrCodeAuthentication("tg://login?token=abc") { _, err -> qrErr = err }
        assertEquals("Not connected", qrErr)

        var ttlErr: String? = null
        disconnected.setInactiveSessionTtl(30) { _, err -> ttlErr = err }
        assertEquals("Not connected", ttlErr)
    }
}
