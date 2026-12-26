package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class SecretChatFlowKeyHashTest {
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        setTestMainDispatcher(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildFlow(
        client: Client? = mock(Client::class.java),
        sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() },
    ): SecretChatFlow =
        SecretChatFlow(
            scope = CoroutineScope(testDispatcher),
            tdClient = { client },
            chats = MutableStateFlow(emptyList<ChatModel>()),
            mutateChat = { _, _ -> false },
            sendQuery = sendQuery,
            cacheCreatedChat = { error("Unused in key hash tests") },
            reportOperationError = {},
        )

    @Test
    fun getSecretChatKeyHashReturnsErrorWhenTdLibUninitialized() {
        val flow = buildFlow(client = null)
        var receivedHash: ByteArray? = byteArrayOf(1)
        var receivedErr: String? = null

        flow.getSecretChatKeyHash(42) { hash, err ->
            receivedHash = hash
            receivedErr = err
        }

        assertNull(receivedHash)
        assertEquals("Connecting to Telegram. Try again in a moment.", receivedErr)
    }

    @Test
    fun getSecretChatKeyHashReturnsErrorWhenSecretChatIdIsZero() {
        val flow = buildFlow()
        var receivedHash: ByteArray? = byteArrayOf(1)
        var receivedErr: String? = null

        flow.getSecretChatKeyHash(0) { hash, err ->
            receivedHash = hash
            receivedErr = err
        }

        assertNull(receivedHash)
        assertNotNull(receivedErr)
    }

    @Test
    fun getSecretChatKeyHashReturnsBytesWhenReady() {
        val expectedBytes = ByteArray(36) { idx -> (idx + 1).toByte() }
        var queriedSecretChatId = -1
        val flow =
            buildFlow { query ->
                val req = query as TdApi.GetSecretChat
                queriedSecretChatId = req.secretChatId
                TdApi.SecretChat().apply {
                    id = req.secretChatId
                    state = TdApi.SecretChatStateReady()
                    keyHash = expectedBytes
                }
            }

        var receivedHash: ByteArray? = null
        var receivedErr: String? = "unexpected"

        flow.getSecretChatKeyHash(77) { hash, err ->
            receivedHash = hash
            receivedErr = err
        }

        assertEquals(77, queriedSecretChatId)
        assertNull(receivedErr)
        assertArrayEquals(expectedBytes, receivedHash)
    }

    @Test
    fun getSecretChatKeyHashReturnsErrorWhenReadyButKeyHashEmpty() {
        val flow =
            buildFlow {
                TdApi.SecretChat().apply {
                    id = 77
                    state = TdApi.SecretChatStateReady()
                    keyHash = ByteArray(0)
                }
            }

        var receivedHash: ByteArray? = byteArrayOf(1)
        var receivedErr: String? = null

        flow.getSecretChatKeyHash(77) { hash, err ->
            receivedHash = hash
            receivedErr = err
        }

        assertNull(receivedHash)
        assertNotNull(receivedErr)
        assertTrue(receivedErr!!.contains("not available", ignoreCase = true))
    }

    @Test
    fun getSecretChatKeyHashReturnsErrorWhenPending() {
        val flow =
            buildFlow {
                TdApi.SecretChat().apply {
                    id = 88
                    state = TdApi.SecretChatStatePending()
                    keyHash = ByteArray(0)
                }
            }

        var receivedHash: ByteArray? = byteArrayOf(1)
        var receivedErr: String? = null

        flow.getSecretChatKeyHash(88) { hash, err ->
            receivedHash = hash
            receivedErr = err
        }

        assertNull(receivedHash)
        assertNotNull(receivedErr)
        assertTrue(receivedErr!!.contains("accepts", ignoreCase = true))
    }

    @Test
    fun getSecretChatKeyHashReturnsErrorWhenClosed() {
        val flow =
            buildFlow {
                TdApi.SecretChat().apply {
                    id = 99
                    state = TdApi.SecretChatStateClosed()
                    keyHash = ByteArray(16) { 9 }
                }
            }

        var receivedHash: ByteArray? = byteArrayOf(1)
        var receivedErr: String? = null

        flow.getSecretChatKeyHash(99) { hash, err ->
            receivedHash = hash
            receivedErr = err
        }

        assertNull(receivedHash)
        assertNotNull(receivedErr)
        assertTrue(receivedErr!!.contains("closed", ignoreCase = true))
    }

    @Test
    fun getSecretChatKeyHashReturnsErrorWhenQueryThrows() {
        val flow =
            buildFlow {
                throw IllegalStateException("Network timeout")
            }

        var receivedHash: ByteArray? = byteArrayOf(1)
        var receivedErr: String? = null

        flow.getSecretChatKeyHash(55) { hash, err ->
            receivedHash = hash
            receivedErr = err
        }

        assertNull(receivedHash)
        assertEquals("Network timeout", receivedErr)
    }
}
